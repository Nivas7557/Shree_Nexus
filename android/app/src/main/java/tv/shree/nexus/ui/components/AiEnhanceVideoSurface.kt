package tv.shree.nexus.ui.components

import android.content.Context
import android.graphics.SurfaceTexture
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.Matrix
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import android.view.SurfaceView
import android.view.TextureView
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import tv.shree.nexus.model.AiEnhanceMode
import tv.shree.nexus.model.StreamQualityCap
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.microedition.khronos.egl.EGL10
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.egl.EGLContext
import javax.microedition.khronos.egl.EGLDisplay
import javax.microedition.khronos.egl.EGLSurface

// Represents one real adaptive video quality rendition discovered from an HLS/DASH manifest
data class DetectedVideoQuality(
    val label: String,
    val height: Int,
    val bitrateBps: Int,
    val groupIndex: Int,
    val trackIndex: Int,
    val isSelected: Boolean
)

/**
 * Shared Media3 ExoPlayer adaptive streaming quality controller (strictly for network streams).
 * Selects lower/custom HTTP HLS/DASH variants directly at the network layer so zero data is wasted.
 */
object StreamQualityController {

    // Apply a max resolution + bitrate cap so ExoPlayer fetches only segments at or below the chosen tier
    @OptIn(UnstableApi::class)
    fun applyQualityCap(player: ExoPlayer, cap: StreamQualityCap) {
        runCatching {
            val builder = player.trackSelectionParameters.buildUpon()
                .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
            if (cap == StreamQualityCap.AUTO) {
                builder.clearVideoSizeConstraints()
                builder.setMaxVideoBitrate(Int.MAX_VALUE)
            } else {
                builder.setMaxVideoSize(cap.maxWidth, cap.maxHeight)
                builder.setMaxVideoBitrate(cap.maxBitrateBps)
            }
            player.trackSelectionParameters = builder.build()
        }
    }

    // Lock ExoPlayer directly onto one specific video rendition from an adaptive HLS/DASH manifest
    @OptIn(UnstableApi::class)
    fun selectExactVideoTrack(player: ExoPlayer, groupIndex: Int, trackIndex: Int) {
        runCatching {
            val group = player.currentTracks.groups.getOrNull(groupIndex) ?: return
            val params = player.trackSelectionParameters.buildUpon()
                .clearVideoSizeConstraints()
                .setMaxVideoBitrate(Int.MAX_VALUE)
                .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, false)
                .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, trackIndex))
                .build()
            player.trackSelectionParameters = params
        }
    }

    // Inspect current ExoPlayer tracks and return deduplicated adaptive video renditions sorted high -> low
    @OptIn(UnstableApi::class)
    fun collectVideoQualities(player: ExoPlayer): List<DetectedVideoQuality> {
        val out = mutableListOf<DetectedVideoQuality>()
        runCatching {
            player.currentTracks.groups.forEachIndexed { gIdx, group ->
                if (group.type == C.TRACK_TYPE_VIDEO) {
                    for (tIdx in 0 until group.length) {
                        if (group.isTrackSupported(tIdx)) {
                            val fmt = group.getTrackFormat(tIdx)
                            val h = fmt.height
                            if (h > 0) {
                                val br = fmt.bitrate.coerceAtLeast(0)
                                val tierTag = when {
                                    h >= 2100 -> "4K"
                                    h >= 1060 -> "FHD"
                                    h >= 700 -> "HD"
                                    else -> "SD"
                                }
                                val brText = if (br > 0) {
                                    if (br >= 1_000_000) String.format(Locale.US, " • %.1f Mbps", br / 1_000_000f)
                                    else " • ${br / 1000} kbps"
                                } else ""
                                out.add(
                                    DetectedVideoQuality(
                                        label = "${h}p $tierTag$brText",
                                        height = h,
                                        bitrateBps = br,
                                        groupIndex = gIdx,
                                        trackIndex = tIdx,
                                        isSelected = group.isTrackSelected(tIdx)
                                    )
                                )
                            }
                        }
                    }
                }
            }
        }
        return out.sortedWith(compareByDescending<DetectedVideoQuality> { it.height }.thenByDescending { it.bitrateBps })
    }

    // Human-readable active video resolution string (e.g. "720p HD" or "1080p")
    @OptIn(UnstableApi::class)
    fun activeResolutionBadge(player: ExoPlayer?, fallbackCap: StreamQualityCap): String {
        val h = runCatching { player?.videoFormat?.height ?: 0 }.getOrDefault(0)
        return when {
            h >= 2100 -> "4K"
            h > 0 -> "${h}p"
            fallbackCap != StreamQualityCap.AUTO -> fallbackCap.shortLabel
            else -> "Auto"
        }
    }
}

/**
 * Hybrid Zero-Copy Video Surface container:
 * - When AI+ is OFF: mounts a pure hardware SurfaceView (`player.setVideoSurfaceView`) with ZERO
 *   EGL thread, ZERO GLES shader overhead, zero TextureView buffer copy, and full HDR/4K smoothness.
 * - When AI+ is ON: seamlessly switches to an internal OpenGL ES 2.0 TextureView with real-time
 *   8-tap CAS Super-Resolution, filmic pseudo-HDR, cached attribute locations, and synchronous
 *   EGL teardown on surface destruction to prevent native GPU race conditions.
 */
class AiEnhanceVideoView(context: Context) : FrameLayout(context) {

    private var directSurfaceView: SurfaceView? = null
    private var glShaderView: GlAiTextureView? = null

    @Volatile
    private var boundPlayer: ExoPlayer? = null

    @Volatile
    private var currentMode: AiEnhanceMode = AiEnhanceMode.OFF

    @Volatile
    private var currentStrength: Float = 1.0f

    @Volatile
    private var splitCompareEnabled: Boolean = false

    @Volatile
    private var videoW: Int = 1280

    @Volatile
    private var videoH: Int = 720

    init {
        // Default immediately to zero-copy SurfaceView so initial playback uses minimal RAM and GPU
        mountDirectSurfaceView()
    }

    // Bind or re-bind an ExoPlayer instance to whichever surface pipeline is currently active
    fun attachPlayer(player: ExoPlayer?) {
        val alreadyBound = boundPlayer === player && (
            (currentMode == AiEnhanceMode.OFF && directSurfaceView != null) ||
                (currentMode != AiEnhanceMode.OFF && glShaderView != null)
            )
        if (alreadyBound) {
            // Already cleanly attached to this player instance; avoid codec/surface renegotiation jitter
            return
        }
        val previous = boundPlayer
        boundPlayer = player

        fun doAttach() {
            if (previous != null && previous !== player) {
                directSurfaceView?.let { sv -> runCatching { previous.clearVideoSurfaceView(sv) } }
                glShaderView?.detachPlayer(previous)
            }
            if (currentMode == AiEnhanceMode.OFF) {
                val sv = mountDirectSurfaceView()
                if (player != null) {
                    runCatching { player.setVideoSurfaceView(sv) }
                }
            } else {
                val gl = mountGlShaderView()
                gl.attachPlayer(player)
            }
        }

        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
            doAttach()
        } else {
            post { doAttach() }
        }
    }

    // Update decoded video frame dimensions so the CAS shader kernel matches exact pixel spacing
    fun updateVideoDimensions(width: Int, height: Int) {
        if (width > 0 && height > 0) {
            videoW = width
            videoH = height
            glShaderView?.updateVideoDimensions(width, height)
        }
    }

    // Switch between zero-copy SurfaceView (OFF) and live GLSL AI-Enhance pipeline (any active preset)
    fun setEnhanceMode(mode: AiEnhanceMode) {
        if (currentMode == mode) return
        val wasOff = currentMode == AiEnhanceMode.OFF
        val isNowOff = mode == AiEnhanceMode.OFF
        currentMode = mode

        if (wasOff != isNowOff) {
            // Execute synchronously on Main Thread so immediate follow-up attachPlayer() never stacks two video surfaces
            fun applySwitch() {
                if (currentMode == AiEnhanceMode.OFF) {
                    unmountGlShaderView()
                    val sv = mountDirectSurfaceView()
                    boundPlayer?.let { player -> runCatching { player.setVideoSurfaceView(sv) } }
                } else {
                    unmountDirectSurfaceView()
                    val gl = mountGlShaderView()
                    gl.setEnhanceMode(currentMode)
                    gl.setEnhanceStrength(currentStrength)
                    gl.setSplitCompare(splitCompareEnabled)
                    gl.updateVideoDimensions(videoW, videoH)
                    gl.attachPlayer(boundPlayer)
                }
            }
            if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
                applySwitch()
            } else {
                post { applySwitch() }
            }
        } else if (!isNowOff) {
            // Instant <1ms uniform swap inside already-mounted GL shader surface
            glShaderView?.setEnhanceMode(mode)
        }
    }

    // Adjust global shader strength multiplier (Low 0.65f / Balanced 1.0f / High 1.35f)
    fun setEnhanceStrength(strength: Float) {
        val clamped = strength.coerceIn(0.55f, 1.45f)
        if (currentStrength != clamped) {
            currentStrength = clamped
            glShaderView?.setEnhanceStrength(clamped)
        }
    }

    // Toggle real-time 50/50 vertical Split-Screen Before | After comparison on GPU
    fun setSplitCompare(enabled: Boolean) {
        if (splitCompareEnabled != enabled) {
            splitCompareEnabled = enabled
            glShaderView?.setSplitCompare(enabled)
        }
    }

    // Lazily create and attach the zero-copy hardware SurfaceView child (ensures GL view is unmounted first)
    private fun mountDirectSurfaceView(): SurfaceView {
        if (glShaderView != null) unmountGlShaderView()
        directSurfaceView?.let { return it }
        val sv = SurfaceView(context).apply {
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        }
        directSurfaceView = sv
        addView(sv)
        return sv
    }

    // Detach and remove the zero-copy SurfaceView before activating GLES20 TextureView
    private fun unmountDirectSurfaceView() {
        val sv = directSurfaceView ?: return
        directSurfaceView = null
        boundPlayer?.let { player -> runCatching { player.clearVideoSurfaceView(sv) } }
        removeView(sv)
    }

    // Lazily create and attach the GLES20 AI-Enhance TextureView child (ensures SurfaceView is unmounted first)
    private fun mountGlShaderView(): GlAiTextureView {
        if (directSurfaceView != null) unmountDirectSurfaceView()
        glShaderView?.let { return it }
        val gl = GlAiTextureView(context).apply {
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
            setEnhanceMode(currentMode)
            setEnhanceStrength(currentStrength)
            setSplitCompare(splitCompareEnabled)
            updateVideoDimensions(videoW, videoH)
        }
        glShaderView = gl
        addView(gl)
        return gl
    }

    // Cleanly stop GL render thread and remove GL TextureView when returning to AI+ OFF
    private fun unmountGlShaderView() {
        val gl = glShaderView ?: return
        glShaderView = null
        boundPlayer?.let { gl.detachPlayer(it) }
        gl.forceRelease()
        removeView(gl)
    }

    // Release active surface bindings cleanly when detached from the Compose hierarchy
    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        directSurfaceView?.let { sv -> boundPlayer?.let { p -> runCatching { p.clearVideoSurfaceView(sv) } } }
        glShaderView?.forceRelease()
    }
}

/**
 * Internal OpenGL ES 2.0 TextureView mounted ONLY when AI+ enhancement is turned ON.
 * Caches attribute/uniform locations once at shader link time and synchronizes EGL teardown
 * on surface destruction so low-RAM Android TV GPUs never hit dangling SurfaceTexture crashes.
 */
private class GlAiTextureView(context: Context) : TextureView(context), TextureView.SurfaceTextureListener {

    private val renderLock = Any()
    private var renderThread: HandlerThread? = null
    private var renderHandler: Handler? = null
    private val released = AtomicBoolean(false)

    // EGL / GLES20 handles owned strictly by renderThread
    private var egl: EGL10? = null
    private var eglDisplay: EGLDisplay = EGL10.EGL_NO_DISPLAY
    private var eglContext: EGLContext = EGL10.EGL_NO_CONTEXT
    private var eglSurface: EGLSurface = EGL10.EGL_NO_SURFACE
    private var glProgram = 0
    private var oesTextureId = 0

    // Cached attribute and uniform locations (queried once during initGlPipeline, zero per-frame lookups)
    private var aPosLoc = -1
    private var aTexLoc = -1
    private var uTexMatrixLoc = -1
    private var uTexelSizeLoc = -1
    private var uSharpnessLoc = -1
    private var uShadowLiftLoc = -1
    private var uHighlightRollLoc = -1
    private var uVibranceLoc = -1
    private var uClarityLoc = -1
    private var uDenoiseLoc = -1
    private var uBlackDepthLoc = -1
    private var uSkinProtectLoc = -1
    private var uStrengthLoc = -1
    private var uUpscaleFactorLoc = -1
    private var uSplitCompareLoc = -1

    // SurfaceTexture fed by ExoPlayer decoder -> sampled in GLSL shader
    private var videoSurfaceTexture: SurfaceTexture? = null
    private var videoSurface: Surface? = null
    private var fallbackDirectSurface: Surface? = null
    private var fallbackDirectMode = false

    private val texMatrix = FloatArray(16).apply { Matrix.setIdentityM(this, 0) }
    private val quadBuffer: FloatBuffer = ByteBuffer.allocateDirect(QUAD_COORDS.size * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .apply {
            put(QUAD_COORDS)
            position(0)
        }

    @Volatile
    private var boundPlayer: ExoPlayer? = null

    @Volatile
    private var currentMode: AiEnhanceMode = AiEnhanceMode.CINEMA_CLARITY

    @Volatile
    private var currentStrength: Float = 1.0f

    @Volatile
    private var splitCompareEnabled: Boolean = false

    @Volatile
    private var viewportW: Int = 1280

    @Volatile
    private var viewportH: Int = 720

    @Volatile
    private var videoW: Int = 1280

    @Volatile
    private var videoH: Int = 720

    @Volatile
    private var framePending = false

    // Coalesce frame draw tasks so slow Mali GPUs never build a backlog that stalls EGL teardown
    private val frameDrawScheduled = AtomicBoolean(false)

    init {
        isOpaque = true
        surfaceTextureListener = this
    }

    // Bind or re-bind an ExoPlayer instance to this GPU shader surface cleanly
    fun attachPlayer(player: ExoPlayer?) {
        boundPlayer = player
        val targetSurface = videoSurface ?: fallbackDirectSurface
        if (player != null && targetSurface != null && targetSurface.isValid) {
            post {
                if (boundPlayer === player && targetSurface.isValid) {
                    runCatching { player.setVideoSurface(targetSurface) }
                }
            }
        }
    }

    // Detach an ExoPlayer from this GL surface before swapping back to zero-copy SurfaceView
    fun detachPlayer(player: ExoPlayer) {
        val oldSurface = videoSurface ?: fallbackDirectSurface
        if (oldSurface != null) {
            runCatching { player.clearVideoSurface(oldSurface) }
        }
        if (boundPlayer === player) {
            boundPlayer = null
        }
    }

    // Explicitly tear down the GL render thread when unmounting the view
    fun forceRelease() {
        stopRenderer(syncWait = true)
    }

    // Update video dimensions for accurate 8-tap CAS texel spacing
    fun updateVideoDimensions(width: Int, height: Int) {
        if (width > 0 && height > 0) {
            videoW = width
            videoH = height
            requestRedraw()
        }
    }

    // Update GLSL enhancement preset immediately
    fun setEnhanceMode(mode: AiEnhanceMode) {
        if (currentMode != mode) {
            currentMode = mode
            requestRedraw()
        }
    }

    // Adjust global shader strength multiplier
    fun setEnhanceStrength(strength: Float) {
        val clamped = strength.coerceIn(0.55f, 1.45f)
        if (currentStrength != clamped) {
            currentStrength = clamped
            requestRedraw()
        }
    }

    // Toggle 50/50 split-screen comparison
    fun setSplitCompare(enabled: Boolean) {
        if (splitCompareEnabled != enabled) {
            splitCompareEnabled = enabled
            requestRedraw()
        }
    }

    // Trigger an immediate GL redraw when parameters change while video is paused
    private fun requestRedraw() {
        if (!fallbackDirectMode) {
            renderHandler?.post { drawFrame(updateTexImage = false) }
        }
    }

    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
        released.set(false)
        viewportW = width.coerceAtLeast(1)
        viewportH = height.coerceAtLeast(1)
        startRenderer(surface)
    }

    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
        viewportW = width.coerceAtLeast(1)
        viewportH = height.coerceAtLeast(1)
        requestRedraw()
    }

    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit

    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
        // Wait synchronously (bounded to 350ms) so EGL destroys the window surface before Android frees SurfaceTexture
        stopRenderer(syncWait = true)
        return true
    }

    // Spin up dedicated GL render thread and initialize EGL10 + GLES20 + OES SurfaceTexture
    private fun startRenderer(outputSurfaceTexture: SurfaceTexture) {
        stopRenderer(syncWait = true)
        released.set(false)
        frameDrawScheduled.set(false)
        val thread = HandlerThread("NexusAiGlSurface").apply { start() }
        val handler = Handler(thread.looper)
        renderThread = thread
        renderHandler = handler

        handler.post {
            if (released.get()) return@post
            val ok = initGlPipeline(outputSurfaceTexture)
            if (released.get()) {
                releaseGlPipeline()
                return@post
            }
            if (ok) {
                fallbackDirectMode = false
                val vs = videoSurface
                if (vs != null && vs.isValid) {
                    post {
                        if (!released.get() && videoSurface === vs && vs.isValid) {
                            runCatching { boundPlayer?.setVideoSurface(vs) }
                        }
                    }
                }
            } else {
                // Clean up any partial EGL context/surface allocated before failure to prevent GPU leaks
                releaseGlPipeline()
                // Ultra-safe fallback: bind ExoPlayer directly to TextureView's native SurfaceTexture
                fallbackDirectMode = true
                val direct = runCatching { Surface(outputSurfaceTexture) }.getOrNull() ?: return@post
                fallbackDirectSurface = direct
                post {
                    if (!released.get() && fallbackDirectSurface === direct && direct.isValid) {
                        runCatching { boundPlayer?.setVideoSurface(direct) }
                    }
                }
            }
        }
    }

    // Safely release ExoPlayer surface binding, SurfaceTexture, GL program, and EGL context
    private fun stopRenderer(syncWait: Boolean) {
        val thread = renderThread ?: return
        val handler = renderHandler
        renderThread = null
        renderHandler = null
        released.set(true)
        frameDrawScheduled.set(false)

        val player = boundPlayer
        val oldSurface = videoSurface ?: fallbackDirectSurface
        if (player != null && oldSurface != null) {
            runCatching { player.clearVideoSurface(oldSurface) }
        }

        if (handler != null) {
            // Drop any queued drawFrame runnables immediately so EGL teardown runs without waiting on GPU backlog
            handler.removeCallbacksAndMessages(null)
            val latch = if (syncWait) CountDownLatch(1) else null
            val posted = handler.post {
                try {
                    releaseGlPipeline()
                } finally {
                    latch?.countDown()
                    thread.quitSafely()
                }
            }
            if (!posted) {
                latch?.countDown()
                thread.quitSafely()
            } else if (latch != null) {
                runCatching { latch.await(800, TimeUnit.MILLISECONDS) }
            }
        } else {
            thread.quitSafely()
        }
    }

    // Initialize EGL10 context bound to TextureView's SurfaceTexture and compile GLSL cinema shader
    private fun initGlPipeline(outputSurfaceTexture: SurfaceTexture): Boolean {
        return runCatching {
            val eglInst = EGLContext.getEGL() as EGL10
            egl = eglInst
            val display = eglInst.eglGetDisplay(EGL10.EGL_DEFAULT_DISPLAY)
            if (display == EGL10.EGL_NO_DISPLAY) return false
            eglDisplay = display

            val version = IntArray(2)
            if (!eglInst.eglInitialize(display, version)) return false

            val configAttribs = intArrayOf(
                EGL10.EGL_RED_SIZE, 8,
                EGL10.EGL_GREEN_SIZE, 8,
                EGL10.EGL_BLUE_SIZE, 8,
                EGL10.EGL_ALPHA_SIZE, 8,
                EGL10.EGL_RENDERABLE_TYPE, 4, // EGL_OPENGL_ES2_BIT
                EGL10.EGL_NONE
            )
            val configs = arrayOfNulls<EGLConfig>(1)
            val numConfigs = IntArray(1)
            if (!eglInst.eglChooseConfig(display, configAttribs, configs, 1, numConfigs) || numConfigs[0] <= 0) {
                return false
            }
            val config = configs[0] ?: return false

            val ctxAttribs = intArrayOf(0x3098, 2, EGL10.EGL_NONE) // EGL_CONTEXT_CLIENT_VERSION = 2
            val ctx = eglInst.eglCreateContext(display, config, EGL10.EGL_NO_CONTEXT, ctxAttribs)
            if (ctx == null || ctx == EGL10.EGL_NO_CONTEXT) return false
            eglContext = ctx

            val surf = eglInst.eglCreateWindowSurface(display, config, outputSurfaceTexture, null)
            if (surf == null || surf == EGL10.EGL_NO_SURFACE) return false
            eglSurface = surf

            if (!eglInst.eglMakeCurrent(display, surf, surf, ctx)) return false

            val program = buildGlProgram(VERTEX_SHADER, FRAGMENT_SHADER)
            if (program == 0) return false
            glProgram = program

            aPosLoc = GLES20.glGetAttribLocation(program, "aPosition")
            aTexLoc = GLES20.glGetAttribLocation(program, "aTexCoord")
            uTexMatrixLoc = GLES20.glGetUniformLocation(program, "uTexMatrix")
            uTexelSizeLoc = GLES20.glGetUniformLocation(program, "uTexelSize")
            uSharpnessLoc = GLES20.glGetUniformLocation(program, "uSharpness")
            uShadowLiftLoc = GLES20.glGetUniformLocation(program, "uShadowLift")
            uHighlightRollLoc = GLES20.glGetUniformLocation(program, "uHighlightRoll")
            uVibranceLoc = GLES20.glGetUniformLocation(program, "uVibrance")
            uClarityLoc = GLES20.glGetUniformLocation(program, "uClarity")
            uDenoiseLoc = GLES20.glGetUniformLocation(program, "uDenoise")
            uBlackDepthLoc = GLES20.glGetUniformLocation(program, "uBlackDepth")
            uSkinProtectLoc = GLES20.glGetUniformLocation(program, "uSkinProtect")
            uStrengthLoc = GLES20.glGetUniformLocation(program, "uStrength")
            uUpscaleFactorLoc = GLES20.glGetUniformLocation(program, "uUpscaleFactor")
            uSplitCompareLoc = GLES20.glGetUniformLocation(program, "uSplitCompare")

            val texIds = IntArray(1)
            GLES20.glGenTextures(1, texIds, 0)
            oesTextureId = texIds[0]
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTextureId)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)

            val st = SurfaceTexture(oesTextureId).apply {
                setOnFrameAvailableListener({
                    if (!released.get()) {
                        framePending = true
                        // Coalesce rapid frame notifications into a single pending GL draw pass
                        if (frameDrawScheduled.compareAndSet(false, true)) {
                            renderHandler?.post {
                                frameDrawScheduled.set(false)
                                drawFrame(updateTexImage = true)
                            }
                        }
                    }
                }, renderHandler)
            }
            videoSurfaceTexture = st
            videoSurface = Surface(st)
            true
        }.getOrDefault(false)
    }

    // Render one video frame through the Cinema AI-Enhance GLSL fragment shader using cached attribute handles
    private fun drawFrame(updateTexImage: Boolean) {
        if (released.get() || fallbackDirectMode) return
        val eglInst = egl ?: return
        val st = videoSurfaceTexture ?: return
        if (eglDisplay == EGL10.EGL_NO_DISPLAY || eglSurface == EGL10.EGL_NO_SURFACE || glProgram == 0) return

        synchronized(renderLock) {
            runCatching {
                if (updateTexImage && framePending) {
                    st.updateTexImage()
                    st.getTransformMatrix(texMatrix)
                    framePending = false
                }

                GLES20.glViewport(0, 0, viewportW.coerceAtLeast(1), viewportH.coerceAtLeast(1))
                GLES20.glClearColor(0f, 0f, 0f, 1f)
                GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)

                GLES20.glUseProgram(glProgram)

                val posLoc = aPosLoc
                val texLoc = aTexLoc
                if (posLoc < 0 || texLoc < 0) return

                quadBuffer.position(0)
                GLES20.glEnableVertexAttribArray(posLoc)
                GLES20.glVertexAttribPointer(posLoc, 2, GLES20.GL_FLOAT, false, 16, quadBuffer)

                quadBuffer.position(2)
                GLES20.glEnableVertexAttribArray(texLoc)
                GLES20.glVertexAttribPointer(texLoc, 2, GLES20.GL_FLOAT, false, 16, quadBuffer)

                GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
                GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTextureId)

                val mode = currentMode
                val safeW = videoW.coerceIn(320, 3840).toFloat()
                val safeH = videoH.coerceIn(180, 2160).toFloat()
                // Detect upscale ratio when playing 480p/720p video on 1080p/4K TV screens
                val upscaleRatio = (viewportW.toFloat() / safeW).coerceIn(1.0f, 2.2f)
                val adaptiveUpscale = 1.0f + (upscaleRatio - 1.0f) * 0.35f * mode.upscaleBoost

                GLES20.glUniformMatrix4fv(uTexMatrixLoc, 1, false, texMatrix, 0)
                GLES20.glUniform2f(uTexelSizeLoc, 1f / safeW, 1f / safeH)
                GLES20.glUniform1f(uSharpnessLoc, mode.sharpness)
                GLES20.glUniform1f(uShadowLiftLoc, mode.shadowLift)
                GLES20.glUniform1f(uHighlightRollLoc, mode.highlightRoll)
                GLES20.glUniform1f(uVibranceLoc, mode.vibrance)
                GLES20.glUniform1f(uClarityLoc, mode.clarity)
                GLES20.glUniform1f(uDenoiseLoc, mode.denoise)
                GLES20.glUniform1f(uBlackDepthLoc, mode.blackDepth)
                GLES20.glUniform1f(uSkinProtectLoc, mode.skinProtect)
                GLES20.glUniform1f(uStrengthLoc, currentStrength)
                GLES20.glUniform1f(uUpscaleFactorLoc, adaptiveUpscale)
                GLES20.glUniform1f(uSplitCompareLoc, if (splitCompareEnabled) 1.0f else 0.0f)

                GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

                GLES20.glDisableVertexAttribArray(posLoc)
                GLES20.glDisableVertexAttribArray(texLoc)

                eglInst.eglSwapBuffers(eglDisplay, eglSurface)
            }
        }
    }

    // Tear down GL resources & EGL context safely on renderThread (NEVER terminate process-wide EGL_DEFAULT_DISPLAY!)
    private fun releaseGlPipeline() {
        synchronized(renderLock) {
            runCatching {
                videoSurface?.release()
                videoSurface = null
                videoSurfaceTexture?.setOnFrameAvailableListener(null)
                videoSurfaceTexture?.release()
                videoSurfaceTexture = null
                fallbackDirectSurface?.release()
                fallbackDirectSurface = null

                if (oesTextureId != 0) {
                    GLES20.glDeleteTextures(1, intArrayOf(oesTextureId), 0)
                    oesTextureId = 0
                }
                if (glProgram != 0) {
                    GLES20.glDeleteProgram(glProgram)
                    glProgram = 0
                }
                aPosLoc = -1
                aTexLoc = -1
                val eglInst = egl
                if (eglInst != null && eglDisplay != EGL10.EGL_NO_DISPLAY) {
                    eglInst.eglMakeCurrent(eglDisplay, EGL10.EGL_NO_SURFACE, EGL10.EGL_NO_SURFACE, EGL10.EGL_NO_CONTEXT)
                    if (eglSurface != EGL10.EGL_NO_SURFACE) eglInst.eglDestroySurface(eglDisplay, eglSurface)
                    if (eglContext != EGL10.EGL_NO_CONTEXT) eglInst.eglDestroyContext(eglDisplay, eglContext)
                }
                eglSurface = EGL10.EGL_NO_SURFACE
                eglContext = EGL10.EGL_NO_CONTEXT
                eglDisplay = EGL10.EGL_NO_DISPLAY
                egl = null
            }
        }
    }

    // Compile and link vertex + fragment shaders into a GLES20 program
    private fun buildGlProgram(vsSource: String, fsSource: String): Int {
        val vs = compileShader(GLES20.GL_VERTEX_SHADER, vsSource)
        if (vs == 0) return 0
        val fs = compileShader(GLES20.GL_FRAGMENT_SHADER, fsSource)
        if (fs == 0) {
            GLES20.glDeleteShader(vs)
            return 0
        }
        val prog = GLES20.glCreateProgram()
        GLES20.glAttachShader(prog, vs)
        GLES20.glAttachShader(prog, fs)
        GLES20.glLinkProgram(prog)
        val status = IntArray(1)
        GLES20.glGetProgramiv(prog, GLES20.GL_LINK_STATUS, status, 0)
        GLES20.glDeleteShader(vs)
        GLES20.glDeleteShader(fs)
        if (status[0] == 0) {
            GLES20.glDeleteProgram(prog)
            return 0
        }
        return prog
    }

    // Compile a single GLSL vertex or fragment shader stage
    private fun compileShader(type: Int, src: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, src)
        GLES20.glCompileShader(shader)
        val status = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            GLES20.glDeleteShader(shader)
            return 0
        }
        return shader
    }

    companion object {
        // Interleaved NDC position (x, y) + UV texture coords (u, v) for full-viewport quad
        private val QUAD_COORDS = floatArrayOf(
            -1f, -1f, 0f, 0f,
             1f, -1f, 1f, 0f,
            -1f,  1f, 0f, 1f,
             1f,  1f, 1f, 1f
        )

        private const val VERTEX_SHADER = """
            attribute vec4 aPosition;
            attribute vec4 aTexCoord;
            uniform mat4 uTexMatrix;
            varying vec2 vTexCoord;
            varying vec2 vScreenUv;
            void main() {
                gl_Position = aPosition;
                vScreenUv = aTexCoord.xy;
                vTexCoord = (uTexMatrix * aTexCoord).xy;
            }
        """

        // Real-Time On-Device Super-Resolution & Filmic HDR Fragment Shader (zero extra network data):
        // 1) Edge-preserving compression denoise / de-blocking
        // 2) 8-tap AMD FidelityFX CAS-inspired Contrast-Adaptive Super-Resolution with anti-halo clamp
        // 3) Filmic Pseudo-HDR tone mapping + deep black anchor + shadow detail recovery + highlight knee
        // 4) Perceptual smart vibrance with warm skin-tone protection
        // 5) Optional 50/50 GPU Split-Screen Compare
        private const val FRAGMENT_SHADER = """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;

            varying vec2 vTexCoord;
            varying vec2 vScreenUv;
            uniform samplerExternalOES uTexture;
            uniform vec2 uTexelSize;
            uniform float uSharpness;
            uniform float uShadowLift;
            uniform float uHighlightRoll;
            uniform float uVibrance;
            uniform float uClarity;
            uniform float uDenoise;
            uniform float uBlackDepth;
            uniform float uSkinProtect;
            uniform float uStrength;
            uniform float uUpscaleFactor;
            uniform float uSplitCompare;

            float calcLuma(vec3 c) {
                return dot(c, vec3(0.2126, 0.7152, 0.0722));
            }

            void main() {
                vec3 origColor = texture2D(uTexture, vTexCoord).rgb;

                // Split-screen comparison mode: Left half shows raw source, center draws crisp luminous divider
                if (uSplitCompare > 0.5) {
                    float distCenter = abs(vScreenUv.x - 0.5);
                    if (distCenter < 0.0022) {
                        gl_FragColor = vec4(0.32, 0.96, 0.78, 1.0);
                        return;
                    }
                    if (vScreenUv.x < 0.5) {
                        gl_FragColor = vec4(clamp(origColor, 0.0, 1.0), 1.0);
                        return;
                    }
                }

                vec3 color = origColor;
                float isActive = uSharpness + uShadowLift + uVibrance + uClarity + uDenoise;

                if (isActive > 0.001) {
                    // Sample 8-neighborhood (cardinals + diagonals) for CAS super-resolution & de-blocking
                    vec2 dx = vec2(uTexelSize.x, 0.0);
                    vec2 dy = vec2(0.0, uTexelSize.y);

                    vec3 n  = texture2D(uTexture, clamp(vTexCoord - dy, 0.0, 1.0)).rgb;
                    vec3 s  = texture2D(uTexture, clamp(vTexCoord + dy, 0.0, 1.0)).rgb;
                    vec3 e  = texture2D(uTexture, clamp(vTexCoord + dx, 0.0, 1.0)).rgb;
                    vec3 w  = texture2D(uTexture, clamp(vTexCoord - dx, 0.0, 1.0)).rgb;

                    vec3 nw = texture2D(uTexture, clamp(vTexCoord - dx - dy, 0.0, 1.0)).rgb;
                    vec3 ne = texture2D(uTexture, clamp(vTexCoord + dx - dy, 0.0, 1.0)).rgb;
                    vec3 sw = texture2D(uTexture, clamp(vTexCoord - dx + dy, 0.0, 1.0)).rgb;
                    vec3 se = texture2D(uTexture, clamp(vTexCoord + dx + dy, 0.0, 1.0)).rgb;

                    vec3 cardAvg = (n + s + e + w) * 0.25;
                    vec3 diagAvg = (nw + ne + sw + se) * 0.25;
                    vec3 fullBlur = cardAvg * 0.68 + diagAvg * 0.32;

                    // 1. Edge-Preserving Compression Denoise (removes MPEG/IPTV macroblock noise in low-contrast zones)
                    float centerY = calcLuma(color);
                    float blurY = calcLuma(fullBlur);
                    float localDiff = abs(centerY - blurY);
                    float flatMask = 1.0 - smoothstep(0.008, 0.036, localDiff);
                    float denoiseAmt = clamp(uDenoise * uStrength, 0.0, 0.55);
                    color = mix(color, fullBlur, flatMask * denoiseAmt);

                    // 2. 8-Tap Contrast-Adaptive Super-Resolution (CAS) with Upscale Awareness & Anti-Halo Clamp
                    vec3 minCross = min(color, min(min(n, s), min(e, w)));
                    vec3 maxCross = max(color, max(max(n, s), max(e, w)));
                    vec3 minFull = min(minCross, min(min(nw, ne), min(sw, se)));
                    vec3 maxFull = max(maxCross, max(max(nw, ne), max(sw, se)));
                    vec3 minSoft = (minCross + minFull) * 0.5;
                    vec3 maxSoft = (maxCross + maxFull) * 0.5;

                    // Adaptive sharpening weight: boosts subtle micro-edges more than already-clipped edges
                    vec3 amp = clamp(min(minSoft, 1.0 - maxSoft) / max(maxSoft, vec3(0.001)), 0.0, 1.0);
                    float casWeight = sqrt(clamp(calcLuma(amp), 0.0, 1.0));

                    vec3 highFreq = color - fullBlur;
                    float edgeGate = smoothstep(0.009, 0.038, abs(calcLuma(highFreq)));
                    float effSharp = uSharpness * uStrength * uUpscaleFactor * mix(0.65, 1.25, casWeight);
                    color = clamp(color + highFreq * (effSharp * edgeGate), minSoft - 0.038, maxSoft + 0.038);
                    color = clamp(color, 0.0, 1.0);

                    // 3. Filmic Pseudo-HDR Tone Mapping + Deep Black Anchor + Soft Highlight Knee
                    float y = calcLuma(color);
                    float targetY = y;

                    // Shadow detail reveal without lifting letterbox pure black
                    float shadowMask = pow(1.0 - y, 2.2) * smoothstep(0.018, 0.15, y);
                    targetY += uShadowLift * uStrength * shadowMask * 0.54;

                    // Rich cinematic black depth in deep shadows (0.04..0.24)
                    float deepMask = smoothstep(0.015, 0.09, y) * (1.0 - smoothstep(0.12, 0.30, y));
                    targetY -= uBlackDepth * uStrength * deepMask * 0.24;

                    // Local midtone micro-contrast clarity
                    float midBell = 4.0 * y * (1.0 - y);
                    targetY += uClarity * uStrength * (y - 0.44) * midBell * 0.30;

                    // Filmic highlight roll-off above 0.72 (protects bright sky/stadium lights)
                    if (targetY > 0.72) {
                        float excess = targetY - 0.72;
                        targetY = 0.72 + (excess / (1.0 + excess * uHighlightRoll * uStrength * 2.3));
                    }

                    targetY = clamp(targetY, 0.0, 1.0);
                    float gain = targetY / max(y, 0.001);
                    gain = mix(1.0, clamp(gain, 0.78, 1.50), smoothstep(0.012, 0.08, y));
                    color = clamp(color * gain, 0.0, 1.0);

                    // 4. Perceptual Smart Vibrance with Warm Skin-Tone Protection
                    float maxC = max(color.r, max(color.g, color.b));
                    float minC = min(color.r, min(color.g, color.b));
                    float sat = maxC - minC;
                    float skinSignal = smoothstep(0.04, 0.16, color.r - color.g) *
                        smoothstep(0.02, 0.14, color.g - color.b) *
                        smoothstep(0.18, 0.45, color.r);
                    float skinDamp = 1.0 - skinSignal * uSkinProtect * 0.72;
                    float vibWeight = (1.0 - sat) * (1.0 - smoothstep(0.76, 1.0, maxC)) * skinDamp;
                    float newY = calcLuma(color);
                    color = mix(vec3(newY), color, 1.0 + uVibrance * uStrength * vibWeight);
                }

                gl_FragColor = vec4(clamp(color, 0.0, 1.0), 1.0);
            }
        """
    }
}
