package tv.shree.nexus.ui.components

import android.content.Context
import android.graphics.SurfaceTexture
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.Matrix
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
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
import java.util.concurrent.atomic.AtomicInteger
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

// Resolve AI Auto dynamically based on the active video stream's vertical resolution so SD/HD/FHD each get the ideal GPU shader
fun resolveAdaptiveAiEnhanceMode(mode: AiEnhanceMode, videoHeight: Int): AiEnhanceMode {
    if (mode != AiEnhanceMode.AI_AUTO) return mode
    return when {
        videoHeight in 1..699 -> AiEnhanceMode.CRISP_4K
        videoHeight in 700..1040 -> AiEnhanceMode.VIVID_OLED
        else -> AiEnhanceMode.CINEMA_HDR
    }
}

/**
 * Rebuilt Hybrid Zero-Copy & Low-Latency GPU Video Surface:
 * - Accepts [initialMode] at construction so ExoPlayer binds ONCE directly to the target surface
 *   without mounting a temporary SurfaceView and swapping mid-decode.
 * - When AI+ is OFF: pure hardware zero-copy `SurfaceView`.
 * - When AI+ is ON: rebuilt 5-tap FidelityFX CAS + Filmic HDR OpenGL ES 2.0 renderer designed
 *   for 32-bit Android TV Mali/PowerVR GPUs:
 *     * Atomic `pendingFrames` full-drain loop guarantees `SurfaceTexture.updateTexImage()`
 *       ALWAYS drains every queued MediaCodec frame so BufferQueue never holds stale buffers
 *       or loops old frames while audio plays forward.
 *     * Explicit `eglMakeCurrent` guard + `setDefaultBufferSize` sync + automatic direct-surface
 *       fallback if EGL swap fails.
 */
class AiEnhanceVideoView @JvmOverloads constructor(
    context: Context,
    initialMode: AiEnhanceMode = AiEnhanceMode.OFF
) : FrameLayout(context) {

    private var directSurfaceView: SurfaceView? = null
    private var glShaderView: GlAiTextureView? = null

    @Volatile
    private var boundPlayer: ExoPlayer? = null

    @Volatile
    private var currentMode: AiEnhanceMode = initialMode

    @Volatile
    private var currentStrength: Float = 1.0f

    @Volatile
    private var splitCompareEnabled: Boolean = false

    @Volatile
    private var videoW: Int = 1280

    @Volatile
    private var videoH: Int = 720

    @Volatile
    private var glFallbackForcedOff: Boolean = false

    private fun shouldUseDirectSurface(): Boolean =
        currentMode == AiEnhanceMode.OFF || glFallbackForcedOff

    init {
        if (shouldUseDirectSurface()) {
            mountDirectSurfaceView()
        } else {
            mountGlShaderView()
        }
    }

    fun attachPlayer(player: ExoPlayer?) {
        val useDirect = shouldUseDirectSurface()
        val alreadyBound = boundPlayer === player && (
            (useDirect && directSurfaceView != null) ||
                (!useDirect && glShaderView != null)
            )
        if (alreadyBound) return

        val previous = boundPlayer
        boundPlayer = player

        fun doAttach() {
            if (previous != null && previous !== player) {
                directSurfaceView?.let { sv -> runCatching { previous.clearVideoSurfaceView(sv) } }
                glShaderView?.detachPlayer(previous)
            }
            if (shouldUseDirectSurface()) {
                val sv = mountDirectSurfaceView()
                if (player != null) {
                    runCatching { player.setVideoSurfaceView(sv) }
                }
            } else {
                val gl = mountGlShaderView()
                gl.attachPlayer(player)
            }
        }

        if (Looper.myLooper() == Looper.getMainLooper()) {
            doAttach()
        } else {
            post { doAttach() }
        }
    }

    fun updateVideoDimensions(width: Int, height: Int) {
        if (width > 0 && height > 0) {
            videoW = width
            videoH = height
            glShaderView?.updateVideoDimensions(width, height)
        }
    }

    fun setEnhanceMode(mode: AiEnhanceMode) {
        if (currentMode == mode) return
        val wasDirect = shouldUseDirectSurface()
        currentMode = mode
        glFallbackForcedOff = false
        val isNowDirect = shouldUseDirectSurface()

        if (wasDirect != isNowDirect) {
            fun applySwitch() {
                if (shouldUseDirectSurface()) {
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
            if (Looper.myLooper() == Looper.getMainLooper()) {
                applySwitch()
            } else {
                post { applySwitch() }
            }
        } else if (!isNowDirect) {
            glShaderView?.setEnhanceMode(mode)
        }
    }

    // Switch seamlessly to zero-copy hardware SurfaceView when OpenGL/TextureView stalls or fails on low-RAM TVs
    private fun fallbackToHardwareSurfaceView() {
        if (glFallbackForcedOff) return
        glFallbackForcedOff = true
        val applyFallback = {
            if (glShaderView != null) {
                unmountGlShaderView(syncRelease = true)
            }
            val sv = mountDirectSurfaceView()
            boundPlayer?.let { player -> runCatching { player.setVideoSurfaceView(sv) } }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            applyFallback()
        } else {
            post { applyFallback() }
        }
    }

    fun setEnhanceStrength(strength: Float) {
        val clamped = strength.coerceIn(0.55f, 1.25f)
        if (currentStrength != clamped) {
            currentStrength = clamped
            glShaderView?.setEnhanceStrength(clamped)
        }
    }

    fun setSplitCompare(enabled: Boolean) {
        if (splitCompareEnabled != enabled) {
            splitCompareEnabled = enabled
            glShaderView?.setSplitCompare(enabled)
        }
    }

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

    private fun unmountDirectSurfaceView() {
        val sv = directSurfaceView ?: return
        directSurfaceView = null
        boundPlayer?.let { player -> runCatching { player.clearVideoSurfaceView(sv) } }
        removeView(sv)
    }

    private fun mountGlShaderView(): GlAiTextureView {
        if (directSurfaceView != null) unmountDirectSurfaceView()
        glShaderView?.let { return it }
        val gl = GlAiTextureView(context, onFatalFallback = ::fallbackToHardwareSurfaceView).apply {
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

    private fun unmountGlShaderView(syncRelease: Boolean = false) {
        val gl = glShaderView ?: return
        glShaderView = null
        boundPlayer?.let { gl.detachPlayer(it) }
        gl.forceRelease(syncWait = syncRelease)
        removeView(gl)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        directSurfaceView?.let { sv -> boundPlayer?.let { p -> runCatching { p.clearVideoSurfaceView(sv) } } }
        glShaderView?.let { gl ->
            boundPlayer?.let { gl.detachPlayer(it) }
            gl.forceRelease(syncWait = false)
        }
    }
}

/**
 * Rebuilt OpenGL ES 2.0 TextureView renderer optimized for low-RAM 32-bit Android TV GPUs.
 * Uses a fast 5-tap cross CAS + Filmic HDR fragment shader and drains all queued SurfaceTexture
 * frames atomically on every render tick so MediaCodec BufferQueues never stall or loop frames.
 */
private class GlAiTextureView(
    context: Context,
    private val onFatalFallback: () -> Unit
) : TextureView(context), TextureView.SurfaceTextureListener {

    private val renderLock = Any()
    private var renderThread: HandlerThread? = null
    private var renderHandler: Handler? = null
    private val released = AtomicBoolean(false)
    private val pendingFrames = AtomicInteger(0)
    private val drawScheduled = AtomicBoolean(false)

    private var egl: EGL10? = null
    private var eglDisplay: EGLDisplay = EGL10.EGL_NO_DISPLAY
    private var eglContext: EGLContext = EGL10.EGL_NO_CONTEXT
    private var eglSurface: EGLSurface = EGL10.EGL_NO_SURFACE
    private var glProgram = 0
    private var oesTextureId = 0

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
    private var uWarmthLoc = -1

    private var videoSurfaceTexture: SurfaceTexture? = null
    @Volatile
    private var videoSurface: Surface? = null
    private var outputTextureRef: SurfaceTexture? = null
    @Volatile
    private var fallbackDirectSurface: Surface? = null
    @Volatile
    private var fallbackDirectMode = false
    private val hasReceivedFrame = AtomicBoolean(false)
    private var consecutiveRenderErrors = 0
    private var lastBufferW = 0
    private var lastBufferH = 0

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
    private var currentMode: AiEnhanceMode = AiEnhanceMode.AI_AUTO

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

    // Detect low-RAM / constrained TV hardware once at view creation so OES FBO buffers stay fast and cool
    private val maxSafeTexWidth: Int
    private val maxSafeTexHeight: Int

    init {
        isOpaque = true
        surfaceTextureListener = this
        val am = context.applicationContext.getSystemService(Context.ACTIVITY_SERVICE) as? android.app.ActivityManager
        val isConstrainedTv = am?.isLowRamDevice == true || (am?.memoryClass ?: 192) <= 256
        // Capping internal shader texture buffers avoids 4K EGLImage thrashing and RAM stalls on Android TV boxes
        maxSafeTexWidth = if (isConstrainedTv) 1280 else 1920
        maxSafeTexHeight = if (isConstrainedTv) 720 else 1080
    }

    /** Attach ExoPlayer to the active GL input Surface on the UI thread when ready. */
    fun attachPlayer(player: ExoPlayer?) {
        boundPlayer = player
        val targetSurface = videoSurface ?: fallbackDirectSurface
        if (player != null && targetSurface != null && targetSurface.isValid) {
            post {
                if (!released.get() && boundPlayer === player && targetSurface.isValid) {
                    runCatching { player.setVideoSurface(targetSurface) }
                }
            }
        }
    }

    /** Detach ExoPlayer cleanly from this renderer's input Surface. */
    fun detachPlayer(player: ExoPlayer) {
        val oldSurface = videoSurface ?: fallbackDirectSurface
        if (oldSurface != null) {
            runCatching { player.clearVideoSurface(oldSurface) }
        }
        if (boundPlayer === player) {
            boundPlayer = null
        }
    }

    /** Release renderer cleanly (bounded sync wait used when handing over directly to SurfaceView). */
    fun forceRelease(syncWait: Boolean = false) {
        stopRenderer(syncWait = syncWait, maxWaitMs = 90L)
    }

    /** Synchronize video dimensions with the GL thread while preserving aspect ratio within a safe TV ceiling. */
    fun updateVideoDimensions(width: Int, height: Int) {
        if (width > 0 && height > 0) {
            val scale = minOf(
                maxSafeTexWidth.toFloat() / width.toFloat(),
                maxSafeTexHeight.toFloat() / height.toFloat(),
                1f
            )
            val cappedW = (width * scale).toInt().coerceIn(320, maxSafeTexWidth)
            val cappedH = (height * scale).toInt().coerceIn(180, maxSafeTexHeight)
            videoW = cappedW
            videoH = cappedH
            if (cappedW != lastBufferW || cappedH != lastBufferH) {
                lastBufferW = cappedW
                lastBufferH = cappedH
                renderHandler?.post {
                    runCatching { videoSurfaceTexture?.setDefaultBufferSize(cappedW, cappedH) }
                    if (hasReceivedFrame.get()) {
                        drawFrame(forceRedraw = true)
                    }
                }
            }
        }
    }

    /** Switch active AI video shader preset without rebuilding the Surface or decoder. */
    fun setEnhanceMode(mode: AiEnhanceMode) {
        if (currentMode != mode) {
            currentMode = mode
            requestRedraw()
        }
    }

    /** Adjust GPU enhancement intensity dynamically between 55% and 125%. */
    fun setEnhanceStrength(strength: Float) {
        val clamped = strength.coerceIn(0.55f, 1.25f)
        if (currentStrength != clamped) {
            currentStrength = clamped
            requestRedraw()
        }
    }

    /** Toggle 50/50 Before | After split-screen shader comparison. */
    fun setSplitCompare(enabled: Boolean) {
        if (splitCompareEnabled != enabled) {
            splitCompareEnabled = enabled
            requestRedraw()
        }
    }

    private fun requestRedraw() {
        if (!fallbackDirectMode && !released.get() && hasReceivedFrame.get()) {
            renderHandler?.post { drawFrame(forceRedraw = true) }
        }
    }

    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
        released.set(false)
        outputTextureRef = surface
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

    // Android TextureView requires GL surface detach before returning true; cap wait tightly to prevent ANR jank
    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
        stopRenderer(syncWait = true, maxWaitMs = 90L)
        outputTextureRef = null
        return true
    }

    /** Start dedicated EGL/GLES20 shader thread for the new TextureView SurfaceTexture. */
    private fun startRenderer(outputSurfaceTexture: SurfaceTexture) {
        stopRenderer(syncWait = true, maxWaitMs = 90L)
        released.set(false)
        pendingFrames.set(0)
        drawScheduled.set(false)
        hasReceivedFrame.set(false)
        consecutiveRenderErrors = 0
        lastBufferW = videoW
        lastBufferH = videoH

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
                triggerHardwareFallback(outputSurfaceTexture)
            }
        }
    }

    /** Promote playback directly back to zero-copy hardware SurfaceView when EGL/SurfaceTexture fails. */
    private fun triggerHardwareFallback(outputSurfaceTexture: SurfaceTexture) {
        if (fallbackDirectMode) return
        fallbackDirectMode = true
        released.set(true)
        pendingFrames.set(0)
        drawScheduled.set(false)
        releaseGlPipeline()
        // Notify parent AiEnhanceVideoView to replace TextureView with zero-copy hardware SurfaceView
        post {
            onFatalFallback()
        }
        // Keep outputTextureRef untouched; TextureView destroys it cleanly upon removal
        outputTextureRef = outputSurfaceTexture
    }

    /** Shut down the GL render thread and release GPU resources cleanly with optional bounded wait. */
    private fun stopRenderer(syncWait: Boolean, maxWaitMs: Long = 90L) {
        val thread = renderThread ?: return
        val handler = renderHandler
        renderThread = null
        renderHandler = null
        released.set(true)
        pendingFrames.set(0)
        drawScheduled.set(false)

        val player = boundPlayer
        val oldSurface = videoSurface ?: fallbackDirectSurface
        if (player != null && oldSurface != null) {
            runCatching { player.clearVideoSurface(oldSurface) }
        }

        if (handler != null) {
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
                runCatching { latch.await(maxWaitMs.coerceAtLeast(16L), TimeUnit.MILLISECONDS) }
            }
        } else {
            thread.quitSafely()
        }
    }

    /** Initialize EGL display, GLES 2.0 context, fast TV-optimized shader program, and OES SurfaceTexture. */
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
                EGL10.EGL_RENDERABLE_TYPE, 4,
                EGL10.EGL_NONE
            )
            val configs = arrayOfNulls<EGLConfig>(1)
            val numConfigs = IntArray(1)
            if (!eglInst.eglChooseConfig(display, configAttribs, configs, 1, numConfigs) || numConfigs[0] <= 0) {
                return false
            }
            val config = configs[0] ?: return false

            val ctxAttribs = intArrayOf(0x3098, 2, EGL10.EGL_NONE)
            val ctx = eglInst.eglCreateContext(display, config, EGL10.EGL_NO_CONTEXT, ctxAttribs)
            if (ctx == null || ctx == EGL10.EGL_NO_CONTEXT) return false
            eglContext = ctx

            val surf = eglInst.eglCreateWindowSurface(display, config, outputSurfaceTexture, null)
            if (surf == null || surf == EGL10.EGL_NO_SURFACE) return false
            eglSurface = surf

            if (!eglInst.eglMakeCurrent(display, surf, surf, ctx)) return false

            // Disable unnecessary per-fragment fixed-function state checks for full-rate TV GPU throughput
            GLES20.glDisable(GLES20.GL_DEPTH_TEST)
            GLES20.glDisable(GLES20.GL_CULL_FACE)
            GLES20.glDisable(GLES20.GL_BLEND)
            GLES20.glDisable(GLES20.GL_DITHER)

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
            uWarmthLoc = GLES20.glGetUniformLocation(program, "uWarmth")

            val texIds = IntArray(1)
            GLES20.glGenTextures(1, texIds, 0)
            oesTextureId = texIds[0]
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTextureId)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)

            val st = SurfaceTexture(oesTextureId).apply {
                setDefaultBufferSize(
                    videoW.coerceIn(320, maxSafeTexWidth),
                    videoH.coerceIn(180, maxSafeTexHeight)
                )
                setOnFrameAvailableListener({
                    if (!released.get()) {
                        pendingFrames.incrementAndGet()
                        if (drawScheduled.compareAndSet(false, true)) {
                            renderHandler?.post {
                                drawScheduled.set(false)
                                drawFrame(forceRedraw = false)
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

    /** Drain every pending decoded frame without silently dropping BufferQueue counts and fall back cleanly on repeated GL errors. */
    private fun drawFrame(forceRedraw: Boolean) {
        if (released.get() || fallbackDirectMode) return
        val eglInst = egl ?: return
        val st = videoSurfaceTexture ?: return
        if (eglDisplay == EGL10.EGL_NO_DISPLAY || eglSurface == EGL10.EGL_NO_SURFACE || glProgram == 0) return

        var shouldFallback = false
        var outTexForFallback: SurfaceTexture? = null

        synchronized(renderLock) {
            val result = runCatching {
                if (eglInst.eglGetCurrentContext() != eglContext || eglInst.eglGetCurrentSurface(EGL10.EGL_DRAW) != eglSurface) {
                    if (!eglInst.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) {
                        consecutiveRenderErrors++
                        if (consecutiveRenderErrors >= 3) {
                            shouldFallback = true
                            outTexForFallback = outputTextureRef
                        }
                        return@runCatching
                    }
                }

                // Drain queued frames safely; if >12 accumulated during a GC stall, return the remainder so BufferQueue never deadlocks
                val count = pendingFrames.getAndSet(0)
                if (count > 0) {
                    val drainSteps = count.coerceAtMost(12)
                    for (i in 0 until drainSteps) {
                        st.updateTexImage()
                    }
                    if (count > drainSteps) {
                        pendingFrames.addAndGet(count - drainSteps)
                    }
                    st.getTransformMatrix(texMatrix)
                    hasReceivedFrame.set(true)
                } else if (!forceRedraw || !hasReceivedFrame.get()) {
                    return@runCatching
                }

                GLES20.glViewport(0, 0, viewportW.coerceAtLeast(1), viewportH.coerceAtLeast(1))
                GLES20.glUseProgram(glProgram)

                val posLoc = aPosLoc
                val texLoc = aTexLoc
                if (posLoc < 0 || texLoc < 0) return@runCatching

                quadBuffer.position(0)
                GLES20.glEnableVertexAttribArray(posLoc)
                GLES20.glVertexAttribPointer(posLoc, 2, GLES20.GL_FLOAT, false, 16, quadBuffer)

                quadBuffer.position(2)
                GLES20.glEnableVertexAttribArray(texLoc)
                GLES20.glVertexAttribPointer(texLoc, 2, GLES20.GL_FLOAT, false, 16, quadBuffer)

                GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
                GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTextureId)

                val mode = resolveAdaptiveAiEnhanceMode(currentMode, videoH)
                val safeW = videoW.coerceIn(320, maxSafeTexWidth).toFloat()
                val safeH = videoH.coerceIn(180, maxSafeTexHeight).toFloat()
                val upscaleRatio = (viewportW.toFloat() / safeW).coerceIn(1.0f, 2.2f)
                val adaptiveUpscale = 1.0f + (upscaleRatio - 1.0f) * 0.42f * mode.upscaleBoost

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
                GLES20.glUniform1f(uWarmthLoc, mode.warmth)

                GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

                GLES20.glDisableVertexAttribArray(posLoc)
                GLES20.glDisableVertexAttribArray(texLoc)

                val swapped = eglInst.eglSwapBuffers(eglDisplay, eglSurface)
                if (!swapped) {
                    consecutiveRenderErrors++
                    if (consecutiveRenderErrors >= 3) {
                        shouldFallback = true
                        outTexForFallback = outputTextureRef
                    }
                } else {
                    consecutiveRenderErrors = 0
                }
            }
            if (result.isFailure) {
                consecutiveRenderErrors++
                if (consecutiveRenderErrors >= 3) {
                    shouldFallback = true
                    outTexForFallback = outputTextureRef
                }
            }
        }

        if (shouldFallback && outTexForFallback != null) {
            triggerHardwareFallback(outTexForFallback!!)
            return
        }

        // Schedule follow-up draw pass immediately if more frames arrived or remained to drain
        if (!released.get() && !fallbackDirectMode && pendingFrames.get() > 0 && drawScheduled.compareAndSet(false, true)) {
            renderHandler?.post {
                drawScheduled.set(false)
                drawFrame(forceRedraw = false)
            }
        }
    }

    /** Tear down GLSL program, OES texture, EGL context/surface, and terminate EGLDisplay cleanly. */
    private fun releaseGlPipeline(keepFallbackDirectSurface: Boolean = false) {
        synchronized(renderLock) {
            runCatching {
                videoSurface?.release()
                videoSurface = null
                videoSurfaceTexture?.setOnFrameAvailableListener(null)
                videoSurfaceTexture?.release()
                videoSurfaceTexture = null
                if (!keepFallbackDirectSurface) {
                    fallbackDirectSurface?.release()
                    fallbackDirectSurface = null
                }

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
                    eglInst.eglTerminate(eglDisplay)
                }
                eglSurface = EGL10.EGL_NO_SURFACE
                eglContext = EGL10.EGL_NO_CONTEXT
                eglDisplay = EGL10.EGL_NO_DISPLAY
                egl = null
            }
        }
    }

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

        // Ultra-Fast 5-Tap TV-Safe GLSL Shader:
        // Eliminates 9-tap diagonal OES fetches, per-pixel pow()/sin() calls, and fragment stalls so Mali/PowerVR
        // Android TV GPUs maintain smooth 60fps playback with low RAM & zero frame jitter.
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
            uniform float uWarmth;

            // Rec.709 fast luma helper
            float calcLuma(vec3 c) {
                return dot(c, vec3(0.2126, 0.7152, 0.0722));
            }

            void main() {
                vec3 origColor = texture2D(uTexture, vTexCoord).rgb;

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
                float isActive = uSharpness + uShadowLift + uVibrance + uClarity + uDenoise + abs(uWarmth);

                if (isActive > 0.001) {
                    // Single 5-tap cardinal cross read (saves ~45% GPU texture bandwidth vs 9-tap)
                    vec2 dx = vec2(uTexelSize.x, 0.0);
                    vec2 dy = vec2(0.0, uTexelSize.y);
                    vec3 n = texture2D(uTexture, clamp(vTexCoord - dy, 0.0, 1.0)).rgb;
                    vec3 s = texture2D(uTexture, clamp(vTexCoord + dy, 0.0, 1.0)).rgb;
                    vec3 e = texture2D(uTexture, clamp(vTexCoord + dx, 0.0, 1.0)).rgb;
                    vec3 w = texture2D(uTexture, clamp(vTexCoord - dx, 0.0, 1.0)).rgb;

                    vec3 cardAvg = (n + s + e + w) * 0.25;
                    float origLuma = calcLuma(origColor);
                    float darkRegion = 1.0 - smoothstep(0.05, 0.36, origLuma);

                    // 1. Fast edge-aware shadow/chroma denoise (no heavy exp/division loops)
                    vec3 diff = origColor - cardAvg;
                    float edgeSq = dot(diff, diff);
                    float edgeHold = 1.0 / (1.0 + edgeSq * 36.0);
                    float denoiseMix = clamp(uDenoise * uStrength * mix(0.18, 0.62, darkRegion) * edgeHold, 0.0, 0.68);
                    color = mix(origColor, cardAvg, denoiseMix);

                    // 2. Shadow-protected fast CAS Super-Resolution
                    vec3 minC = min(color, min(min(n, s), min(e, w)));
                    vec3 maxC = max(color, max(max(n, s), max(e, w)));
                    float shadowSharpSuppress = smoothstep(0.10, 0.32, origLuma);
                    vec3 highFreq = color - cardAvg;
                    float detailMag = abs(calcLuma(highFreq));
                    float edgeGate = smoothstep(0.010, 0.036, detailMag);
                    float effSharp = uSharpness * uStrength * uUpscaleFactor * shadowSharpSuppress * edgeGate;
                    color = clamp(color + highFreq * effSharp, minC - 0.04, maxC + 0.04);

                    // 3. Fast quadratic Filmic Tone Mapping (no expensive pow() instruction)
                    float y = calcLuma(color);
                    float oneMinusY = clamp(1.0 - y, 0.0, 1.0);
                    float targetY = y;
                    float shadowMask = oneMinusY * oneMinusY * smoothstep(0.03, 0.17, y);
                    targetY += uShadowLift * uStrength * shadowMask * 0.54;

                    float deepMask = smoothstep(0.015, 0.095, y) * (1.0 - smoothstep(0.14, 0.34, y));
                    targetY -= uBlackDepth * uStrength * deepMask * 0.28;

                    float midBell = 4.0 * y * oneMinusY;
                    targetY += uClarity * uStrength * (y - 0.46) * midBell * 0.38;

                    if (targetY > 0.72) {
                        float excess = targetY - 0.72;
                        targetY = 0.72 + (excess / (1.0 + excess * (0.35 + uHighlightRoll * uStrength * 2.2)));
                    }

                    targetY = clamp(targetY, 0.0, 1.0);
                    float gain = targetY / max(y, 0.002);
                    gain = mix(1.0, clamp(gain, 0.80, 1.38), smoothstep(0.025, 0.095, y));
                    color = clamp(color * gain, 0.0, 1.0);

                    // 4. Smart Vibrance with Skin Tone & Deep-Black protection
                    float maxCh = max(color.r, max(color.g, color.b));
                    float minCh = min(color.r, min(color.g, color.b));
                    float sat = maxCh - minCh;
                    float skinSignal = smoothstep(0.04, 0.16, color.r - color.g) *
                        smoothstep(0.02, 0.14, color.g - color.b) *
                        smoothstep(0.18, 0.45, color.r);
                    float skinDamp = 1.0 - skinSignal * uSkinProtect * 0.68;
                    float vibWeight = (1.0 - sat * 0.82) * (1.0 - smoothstep(0.80, 1.0, maxCh)) * skinDamp * smoothstep(0.04, 0.20, targetY);
                    float newY = calcLuma(color);
                    color = mix(vec3(newY), color, 1.0 + uVibrance * uStrength * vibWeight);

                    // 5. Subtle Color Temperature Balance
                    float warmShift = uWarmth * uStrength * smoothstep(0.03, 0.18, newY);
                    color.r = clamp(color.r + warmShift * 0.11 * (1.0 - color.r * 0.45), 0.0, 1.0);
                    color.g = clamp(color.g + warmShift * 0.03 * (1.0 - color.g * 0.45), 0.0, 1.0);
                    color.b = clamp(color.b - warmShift * 0.12 * (1.0 - color.b * 0.45), 0.0, 1.0);
                }

                gl_FragColor = vec4(clamp(color, 0.0, 1.0), 1.0);
            }
        """
    }
}
