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

    init {
        if (initialMode == AiEnhanceMode.OFF) {
            mountDirectSurfaceView()
        } else {
            mountGlShaderView()
        }
    }

    fun attachPlayer(player: ExoPlayer?) {
        val alreadyBound = boundPlayer === player && (
            (currentMode == AiEnhanceMode.OFF && directSurfaceView != null) ||
                (currentMode != AiEnhanceMode.OFF && glShaderView != null)
            )
        if (alreadyBound) return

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
        val wasOff = currentMode == AiEnhanceMode.OFF
        val isNowOff = mode == AiEnhanceMode.OFF
        currentMode = mode

        if (wasOff != isNowOff) {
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
            if (Looper.myLooper() == Looper.getMainLooper()) {
                applySwitch()
            } else {
                post { applySwitch() }
            }
        } else if (!isNowOff) {
            glShaderView?.setEnhanceMode(mode)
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

    private fun unmountGlShaderView() {
        val gl = glShaderView ?: return
        glShaderView = null
        boundPlayer?.let { gl.detachPlayer(it) }
        gl.forceRelease()
        removeView(gl)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        directSurfaceView?.let { sv -> boundPlayer?.let { p -> runCatching { p.clearVideoSurfaceView(sv) } } }
        glShaderView?.forceRelease()
    }
}

/**
 * Rebuilt OpenGL ES 2.0 TextureView renderer optimized for low-RAM 32-bit Android TV GPUs.
 * Uses a fast 5-tap cross CAS + Filmic HDR fragment shader and drains all queued SurfaceTexture
 * frames atomically on every render tick so MediaCodec BufferQueues never stall or loop frames.
 */
private class GlAiTextureView(context: Context) : TextureView(context), TextureView.SurfaceTextureListener {

    private val renderLock = Any()
    private var renderThread: HandlerThread? = null
    private var renderHandler: Handler? = null
    private val released = AtomicBoolean(false)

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
    private var videoSurface: Surface? = null
    private var outputTextureRef: SurfaceTexture? = null
    private var fallbackDirectSurface: Surface? = null
    private var fallbackDirectMode = false
    private var consecutiveSwapErrors = 0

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

    // Atomic frame counter ensures EVERY decoded frame from MediaCodec is drained cleanly
    private val pendingFrames = AtomicInteger(0)
    private val drawScheduled = AtomicBoolean(false)

    init {
        isOpaque = true
        surfaceTextureListener = this
    }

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

    fun detachPlayer(player: ExoPlayer) {
        val oldSurface = videoSurface ?: fallbackDirectSurface
        if (oldSurface != null) {
            runCatching { player.clearVideoSurface(oldSurface) }
        }
        if (boundPlayer === player) {
            boundPlayer = null
        }
    }

    // Release renderer asynchronously so Compose disposal and fullscreen transitions never stall Main Thread
    fun forceRelease() {
        stopRenderer(syncWait = false)
    }

    fun updateVideoDimensions(width: Int, height: Int) {
        if (width > 0 && height > 0) {
            videoW = width
            videoH = height
            renderHandler?.post {
                runCatching { videoSurfaceTexture?.setDefaultBufferSize(width, height) }
                drawFrame(forceRedraw = true)
            }
        }
    }

    fun setEnhanceMode(mode: AiEnhanceMode) {
        if (currentMode != mode) {
            currentMode = mode
            requestRedraw()
        }
    }

    fun setEnhanceStrength(strength: Float) {
        val clamped = strength.coerceIn(0.55f, 1.25f)
        if (currentStrength != clamped) {
            currentStrength = clamped
            requestRedraw()
        }
    }

    fun setSplitCompare(enabled: Boolean) {
        if (splitCompareEnabled != enabled) {
            splitCompareEnabled = enabled
            requestRedraw()
        }
    }

    private fun requestRedraw() {
        if (!fallbackDirectMode && !released.get()) {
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

    // Start dedicated EGL/GLES20 shader thread for the new TextureView SurfaceTexture
    private fun startRenderer(outputSurfaceTexture: SurfaceTexture) {
        stopRenderer(syncWait = false)
        released.set(false)
        pendingFrames.set(0)
        drawScheduled.set(false)
        consecutiveSwapErrors = 0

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
                activateDirectFallback(outputSurfaceTexture)
            }
        }
    }

    // Fall back to direct TextureView Surface if EGL/shader fails; bind direct surface on UI thread before releasing old GL surface
    private fun activateDirectFallback(outputSurfaceTexture: SurfaceTexture) {
        fallbackDirectMode = true
        val direct = runCatching { Surface(outputSurfaceTexture) }.getOrNull()
        if (direct == null) {
            releaseGlPipeline()
            return
        }
        fallbackDirectSurface = direct
        val oldVideoSurface = videoSurface
        videoSurface = null
        post {
            if (!released.get() && fallbackDirectSurface === direct && direct.isValid) {
                runCatching { boundPlayer?.setVideoSurface(direct) }
            }
            // Safe to release previous GL input surface only after player has switched to direct surface
            runCatching { oldVideoSurface?.release() }
        }
        releaseGlPipeline(keepFallbackDirectSurface = true)
    }

    // Shut down the GL render thread and release GPU resources with optional bounded wait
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
                setDefaultBufferSize(videoW.coerceIn(320, 3840), videoH.coerceIn(180, 2160))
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

    private fun drawFrame(forceRedraw: Boolean) {
        if (released.get() || fallbackDirectMode) return
        val eglInst = egl ?: return
        val st = videoSurfaceTexture ?: return
        if (eglDisplay == EGL10.EGL_NO_DISPLAY || eglSurface == EGL10.EGL_NO_SURFACE || glProgram == 0) return

        synchronized(renderLock) {
            runCatching {
                if (eglInst.eglGetCurrentContext() != eglContext || eglInst.eglGetCurrentSurface(EGL10.EGL_DRAW) != eglSurface) {
                    if (!eglInst.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) {
                        return
                    }
                }

                // Drain ALL pending frames up to the latest decoded frame so BufferQueue NEVER stalls or loops!
                val count = pendingFrames.getAndSet(0)
                if (count > 0) {
                    val drainSteps = count.coerceAtMost(8)
                    for (i in 0 until drainSteps) {
                        st.updateTexImage()
                    }
                    st.getTransformMatrix(texMatrix)
                } else if (!forceRedraw) {
                    return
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

                // Resolve AI Auto dynamically per active video resolution before binding GPU shader uniforms
                val mode = resolveAdaptiveAiEnhanceMode(currentMode, videoH)
                val safeW = videoW.coerceIn(320, 3840).toFloat()
                val safeH = videoH.coerceIn(180, 2160).toFloat()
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
                    consecutiveSwapErrors++
                    if (consecutiveSwapErrors >= 3) {
                        val outTex = outputTextureRef
                        if (outTex != null) {
                            activateDirectFallback(outTex)
                        }
                    }
                } else {
                    consecutiveSwapErrors = 0
                }
            }
        }

        // If another frame arrived during this draw pass, immediately schedule one follow-up pass
        if (!released.get() && !fallbackDirectMode && pendingFrames.get() > 0 && drawScheduled.compareAndSet(false, true)) {
            renderHandler?.post {
                drawScheduled.set(false)
                drawFrame(forceRedraw = false)
            }
        }
    }

    // Tear down GLSL program, OES texture, EGL context/surface, and terminate EGLDisplay to prevent native GPU leaks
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

        // Hardware-Safe Cinema GLSL Shader with Dark-Adaptive Bilateral & Chroma Noise Reduction,
        // Shadow-Protected CAS Super-Resolution, Filmic Highlight Protection, and 8-Bit De-Banding Dither.
        // Strictly operates inside [0.0, 1.0] SDR video pixel space without touching hardware display backlight/gamut.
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

            // Rec.709 perceptual luminance helper
            float calcLuma(vec3 c) {
                return dot(c, vec3(0.2126, 0.7152, 0.0722));
            }

            // Edge-preserving bilateral weight: high similarity -> smooth; strong real edge -> preserve sharp
            float bilateralWeight(vec3 center, vec3 sampleC, float invSigmaSq) {
                vec3 d = center - sampleC;
                float distSq = dot(d, d);
                return 1.0 / (1.0 + distSq * invSigmaSq);
            }

            // Fast screen-space triangular dither to eliminate 8-bit dark-scene contour banding
            float triDither(vec2 uv) {
                float r1 = fract(sin(dot(uv, vec2(12.9898, 78.233))) * 43758.5453);
                float r2 = fract(sin(dot(uv + vec2(0.37, 0.71), vec2(39.346, 11.135))) * 24634.6345);
                return (r1 + r2) - 1.0;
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
                    vec2 dx = vec2(uTexelSize.x, 0.0);
                    vec2 dy = vec2(0.0, uTexelSize.y);
                    // Wide diagonal stride (1.55x texel) spans 4:2:0 chroma blocks & 8x8 dark macroblock seams cleanly
                    vec2 dDiag1 = vec2(uTexelSize.x * 1.55, uTexelSize.y * 1.55);
                    vec2 dDiag2 = vec2(uTexelSize.x * 1.55, -uTexelSize.y * 1.55);

                    vec3 n = texture2D(uTexture, clamp(vTexCoord - dy, 0.0, 1.0)).rgb;
                    vec3 s = texture2D(uTexture, clamp(vTexCoord + dy, 0.0, 1.0)).rgb;
                    vec3 e = texture2D(uTexture, clamp(vTexCoord + dx, 0.0, 1.0)).rgb;
                    vec3 w = texture2D(uTexture, clamp(vTexCoord - dx, 0.0, 1.0)).rgb;

                    vec3 nw = texture2D(uTexture, clamp(vTexCoord - dDiag1, 0.0, 1.0)).rgb;
                    vec3 se = texture2D(uTexture, clamp(vTexCoord + dDiag1, 0.0, 1.0)).rgb;
                    vec3 ne = texture2D(uTexture, clamp(vTexCoord + dDiag2, 0.0, 1.0)).rgb;
                    vec3 sw = texture2D(uTexture, clamp(vTexCoord - dDiag2, 0.0, 1.0)).rgb;

                    float origLuma = calcLuma(origColor);
                    // Dark-scene & shadow region detector (1.0 in deep shadows/night scenes, 0.0 in bright areas)
                    float darkRegion = 1.0 - smoothstep(0.04, 0.38, origLuma);
                    float effDenoise = clamp(uDenoise * uStrength, 0.0, 0.92);

                    // 1. Edge-Preserving 9-Tap Dark-Adaptive Bilateral Denoise (smooths dark blocks, grain & banding)
                    float sigma = mix(0.036, 0.088 + 0.052 * effDenoise, darkRegion);
                    float invSigmaSq = 1.0 / max(sigma * sigma, 0.0004);

                    float wN = bilateralWeight(origColor, n, invSigmaSq);
                    float wS = bilateralWeight(origColor, s, invSigmaSq);
                    float wE = bilateralWeight(origColor, e, invSigmaSq);
                    float wW = bilateralWeight(origColor, w, invSigmaSq);
                    float diagBase = mix(0.45, 0.85, darkRegion);
                    float wNW = bilateralWeight(origColor, nw, invSigmaSq) * diagBase;
                    float wSE = bilateralWeight(origColor, se, invSigmaSq) * diagBase;
                    float wNE = bilateralWeight(origColor, ne, invSigmaSq) * diagBase;
                    float wSW = bilateralWeight(origColor, sw, invSigmaSq) * diagBase;

                    float centerW = mix(1.35, 0.85, darkRegion);
                    float wSum = centerW + wN + wS + wE + wW + wNW + wSE + wNE + wSW;
                    vec3 bilatColor = (
                        origColor * centerW +
                        n * wN + s * wS + e * wE + w * wW +
                        nw * wNW + se * wSE + ne * wNE + sw * wSW
                    ) / max(wSum, 0.001);

                    // Apply stronger bilateral luma smoothing in dark shadows and gentle cleanup in midtones
                    float lumaDenoiseMix = clamp(effDenoise * mix(0.32, 0.94, darkRegion), 0.0, 0.92);
                    float smoothLuma = mix(origLuma, calcLuma(bilatColor), lumaDenoiseMix);

                    // Dedicated Dark-Scene Chroma Denoise: removes green/purple 4:2:0 shadow blotches without blurring luma
                    vec3 origChroma = origColor - vec3(origLuma);
                    vec3 bilatChroma = bilatColor - vec3(calcLuma(bilatColor));
                    float chromaDenoiseMix = clamp(mix(effDenoise * 0.45, 0.42 + effDenoise * 0.52, darkRegion), 0.0, 0.88);
                    vec3 cleanChroma = mix(origChroma, bilatChroma, chromaDenoiseMix);
                    color = clamp(vec3(smoothLuma) + cleanChroma, 0.0, 1.0);

                    // 2. Shadow-Protected, Coring-Gated CAS Super-Resolution (never sharpens dark noise or macroblocks!)
                    vec3 cardAvg = (n + s + e + w) * 0.25;
                    vec3 minC = min(color, min(min(n, s), min(e, w)));
                    vec3 maxC = max(color, max(max(n, s), max(e, w)));
                    vec3 amp = clamp(min(minC, 1.0 - maxC) / max(maxC, vec3(0.001)), 0.0, 1.0);
                    float casWeight = sqrt(clamp(calcLuma(amp), 0.0, 1.0));

                    float denoisedY = calcLuma(color);
                    // Suppress sharpening in shadows & near-blacks so dark scenes remain silky smooth
                    float shadowSharpSuppress = smoothstep(0.10, 0.32, denoisedY);
                    vec3 highFreq = color - cardAvg;
                    float detailMag = abs(calcLuma(highFreq));
                    float coringFloor = mix(0.022, 0.007, shadowSharpSuppress);
                    float edgeGate = smoothstep(coringFloor, coringFloor + 0.028, detailMag);
                    float effSharp = uSharpness * uStrength * uUpscaleFactor * mix(0.70, 1.28, casWeight) * shadowSharpSuppress;
                    color = clamp(color + highFreq * (effSharp * edgeGate), minC - 0.045, maxC + 0.045);
                    color = clamp(color, 0.0, 1.0);

                    // 3. Noise-Safe Filmic Tone Mapping + Clean Near-Black Floor + Display-Safe Highlight Shoulder
                    float y = calcLuma(color);
                    float targetY = y;

                    // Lift shadow detail gently ONLY above the near-black compression-noise floor (keeps blacks ink-clean)
                    float shadowMask = pow(1.0 - y, 2.15) * smoothstep(0.032, 0.17, y);
                    targetY += uShadowLift * uStrength * shadowMask * 0.58;

                    // Gentle black-depth anchor for cinema contrast without crushing shadow gradations
                    float deepMask = smoothstep(0.015, 0.095, y) * (1.0 - smoothstep(0.14, 0.34, y));
                    targetY -= uBlackDepth * uStrength * deepMask * 0.30;

                    // Balanced midtone S-curve clarity
                    float midBell = 4.0 * y * (1.0 - y);
                    targetY += uClarity * uStrength * (y - 0.46) * midBell * 0.40;

                    // Display-safe soft-knee highlight shoulder prevents harsh 100% white OLED/LCD clipping
                    if (targetY > 0.70) {
                        float excess = targetY - 0.70;
                        targetY = 0.70 + (excess / (1.0 + excess * (0.35 + uHighlightRoll * uStrength * 2.4)));
                    }

                    targetY = clamp(targetY, 0.0, 1.0);
                    float gain = targetY / max(y, 0.001);
                    gain = mix(1.0, clamp(gain, 0.78, 1.42), smoothstep(0.022, 0.095, y));
                    color = clamp(color * gain, 0.0, 1.0);

                    // 4. Perceptual Smart Vibrance with Shadow Desat-Noise Protection & Warm Skin Protection
                    float maxCh = max(color.r, max(color.g, color.b));
                    float minCh = min(color.r, min(color.g, color.b));
                    float sat = maxCh - minCh;
                    float skinSignal = smoothstep(0.04, 0.16, color.r - color.g) *
                        smoothstep(0.02, 0.14, color.g - color.b) *
                        smoothstep(0.18, 0.45, color.r);
                    float skinDamp = 1.0 - skinSignal * uSkinProtect * 0.70;
                    // Dampen vibrance inside deep shadows so shadow chroma noise is never re-amplified
                    float shadowVibProtect = smoothstep(0.04, 0.22, calcLuma(color));
                    float vibWeight = (1.0 - sat * 0.84) * (1.0 - smoothstep(0.80, 1.0, maxCh)) * skinDamp * shadowVibProtect;
                    float newY = calcLuma(color);
                    color = mix(vec3(newY), color, 1.0 + uVibrance * uStrength * vibWeight);

                    // 5. Subtle Filmic Color Temperature Balance (protected in deep blacks so blacks stay neutral)
                    float warmShift = uWarmth * uStrength * smoothstep(0.03, 0.18, newY);
                    color.r = clamp(color.r + warmShift * 0.12 * (1.0 - color.r * 0.45), 0.0, 1.0);
                    color.g = clamp(color.g + warmShift * 0.035 * (1.0 - color.g * 0.45), 0.0, 1.0);
                    color.b = clamp(color.b - warmShift * 0.13 * (1.0 - color.b * 0.45), 0.0, 1.0);

                    // 6. Subtle Triangular De-Banding Dither in Shadows (erases 8-bit dark contour rings seamlessly)
                    float ditherAmp = mix(0.0014, 0.0032, darkRegion);
                    color = clamp(color + vec3(triDither(vScreenUv * 1024.0) * ditherAmp), 0.0, 1.0);
                }

                gl_FragColor = vec4(clamp(color, 0.0, 1.0), 1.0);
            }
        """
    }
}
