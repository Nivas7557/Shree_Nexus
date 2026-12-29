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
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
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
 * - When AI+ is OFF: pure hardware zero-copy `SurfaceView` (native HWComposer overlay & color space).
 * - Preserves & cleanly rebinds ExoPlayer surface across `movableContentOf` Preview <-> Fullscreen
 *   reparenting in `onAttachedToWindow()` so fullscreen transitions never go audio-only/black.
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
    private var surfaceClearedOnDetach: Boolean = false

    // Optional callback notified if EGL/GL processing fails and auto-falls back to direct SurfaceView
    @Volatile
    var onGlFallbackToDirect: (() -> Unit)? = null

    private val deferredGlReleaseRunnable = Runnable {
        if (!isAttachedToWindow) {
            glShaderView?.forceRelease()
        }
    }

    init {
        if (initialMode == AiEnhanceMode.OFF) {
            mountDirectSurfaceView()
        } else {
            mountGlShaderView()
        }
    }

    fun attachPlayer(player: ExoPlayer?) {
        val alreadyBoundAndActive = boundPlayer === player && !surfaceClearedOnDetach && (
            (currentMode == AiEnhanceMode.OFF && directSurfaceView != null) ||
                (currentMode != AiEnhanceMode.OFF && glShaderView != null && !glShaderView!!.isReleased())
            )
        if (alreadyBoundAndActive) return

        val previous = boundPlayer
        boundPlayer = player

        fun doAttach() {
            if (previous != null && previous !== player) {
                directSurfaceView?.let { sv -> runCatching { previous.clearVideoSurfaceView(sv) } }
                glShaderView?.detachPlayer(previous)
            }
            surfaceClearedOnDetach = false
            if (currentMode == AiEnhanceMode.OFF) {
                val sv = mountDirectSurfaceView()
                if (player != null) {
                    runCatching { player.setVideoSurfaceView(sv) }
                }
            } else {
                val gl = mountGlShaderView()
                gl.ensureActiveIfTextureReady()
                gl.attachPlayer(player)
            }
        }

        if (Looper.myLooper() == Looper.getMainLooper()) {
            doAttach()
        } else {
            post { doAttach() }
        }
    }

    fun rebindActiveSurfaceIfNeeded() {
        val player = boundPlayer ?: return
        if (Looper.myLooper() != Looper.getMainLooper()) {
            post { rebindActiveSurfaceIfNeeded() }
            return
        }
        surfaceClearedOnDetach = false
        if (currentMode == AiEnhanceMode.OFF) {
            val sv = mountDirectSurfaceView()
            runCatching { player.setVideoSurfaceView(sv) }
        } else {
            val gl = mountGlShaderView()
            gl.ensureActiveIfTextureReady()
            gl.attachPlayer(player)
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
                surfaceClearedOnDetach = false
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

    // Mounts the GLSL SurfaceTexture view and downgrades automatically to direct SurfaceView if EGL fails
    private fun mountGlShaderView(): GlAiTextureView {
        if (directSurfaceView != null) unmountDirectSurfaceView()
        glShaderView?.let { return it }
        val gl = GlAiTextureView(context).apply {
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
            setEnhanceMode(currentMode)
            setEnhanceStrength(currentStrength)
            setSplitCompare(splitCompareEnabled)
            updateVideoDimensions(videoW, videoH)
            onPipelineFailure = {
                post {
                    if (currentMode != AiEnhanceMode.OFF) {
                        // Fall back cleanly to zero-copy direct SurfaceView if GPU shader pipeline fails
                        currentMode = AiEnhanceMode.OFF
                        unmountGlShaderView()
                        val sv = mountDirectSurfaceView()
                        boundPlayer?.let { player -> runCatching { player.setVideoSurfaceView(sv) } }
                        onGlFallbackToDirect?.invoke()
                    }
                }
            }
        }
        glShaderView = gl
        addView(gl)
        return gl
    }

    private fun unmountGlShaderView() {
        removeCallbacks(deferredGlReleaseRunnable)
        val gl = glShaderView ?: return
        glShaderView = null
        boundPlayer?.let { gl.detachPlayer(it) }
        gl.forceRelease()
        removeView(gl)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        removeCallbacks(deferredGlReleaseRunnable)
        if (surfaceClearedOnDetach && boundPlayer != null) {
            // Rebind asynchronously on current frame so SurfaceView holder & TextureView are ready
            post {
                if (isAttachedToWindow && boundPlayer != null) {
                    rebindActiveSurfaceIfNeeded()
                }
            }
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        surfaceClearedOnDetach = true
        directSurfaceView?.let { sv -> boundPlayer?.let { p -> runCatching { p.clearVideoSurfaceView(sv) } } }
        glShaderView?.let { gl ->
            boundPlayer?.let { p -> gl.detachPlayer(p) }
            // Defer EGL teardown briefly so transient movableContentOf reparenting reuses or revives cleanly,
            // while true unmounts still release GPU memory immediately on the next message pass.
            removeCallbacks(deferredGlReleaseRunnable)
            post(deferredGlReleaseRunnable)
        }
    }
}

/**
 * Rebuilt OpenGL ES 2.0 TextureView renderer optimized for Android TV GPUs.
 * - Uses coalesced renderHandler frame pacing + eglSwapInterval(1) (never stalls on non-UI Choreographer threads).
 * - Uses opaque RGB888 EGL config (falls back to RGBA8888) and highp shader precision to avoid chroma tints.
 */
private class GlAiTextureView(context: Context) : TextureView(context), TextureView.SurfaceTextureListener {

    private class GlPipelineHandles {
        var egl: EGL10? = null
        var eglDisplay: EGLDisplay = EGL10.EGL_NO_DISPLAY
        var eglContext: EGLContext = EGL10.EGL_NO_CONTEXT
        var eglSurface: EGLSurface = EGL10.EGL_NO_SURFACE
        var glProgram: Int = 0
        var oesTextureId: Int = 0

        var aPosLoc: Int = -1
        var aTexLoc: Int = -1
        var uTexMatrixLoc: Int = -1
        var uTexelSizeLoc: Int = -1
        var uSharpnessLoc: Int = -1
        var uShadowLiftLoc: Int = -1
        var uHighlightRollLoc: Int = -1
        var uVibranceLoc: Int = -1
        var uClarityLoc: Int = -1
        var uDenoiseLoc: Int = -1
        var uBlackDepthLoc: Int = -1
        var uSkinProtectLoc: Int = -1
        var uStrengthLoc: Int = -1
        var uUpscaleFactorLoc: Int = -1
        var uSplitCompareLoc: Int = -1
        var uWarmthLoc: Int = -1

        var videoSurfaceTexture: SurfaceTexture? = null
        var videoSurface: Surface? = null
        var fallbackDirectSurface: Surface? = null
        var destroyOutputTextureOnRelease: SurfaceTexture? = null
    }

    private val renderLock = Any()
    private var renderThread: HandlerThread? = null
    private var renderHandler: Handler? = null
    private val released = AtomicBoolean(false)
    private val glPipelineActive = AtomicBoolean(false)
    private val pendingFrames = AtomicInteger(0)
    private val drawScheduled = AtomicBoolean(false)
    private val pipelineEpoch = AtomicLong(0L)
    private val activeHandles = AtomicReference<GlPipelineHandles?>(null)
    private val pendingDestroySurfaceTexture = AtomicReference<SurfaceTexture?>(null)

    private var outputTextureRef: SurfaceTexture? = null
    @Volatile
    private var fallbackDirectSurface: Surface? = null
    @Volatile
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
    private var currentMode: AiEnhanceMode = AiEnhanceMode.OFF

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

    // Invoked on GL pipeline/swap failure so parent switches safely to direct SurfaceView
    @Volatile
    var onPipelineFailure: (() -> Unit)? = null

    private val isConstrainedTv: Boolean
    private val maxSafeTexWidth: Int
    private val maxSafeTexHeight: Int

    init {
        isOpaque = true
        surfaceTextureListener = this
        val am = context.applicationContext.getSystemService(Context.ACTIVITY_SERVICE) as? android.app.ActivityManager
        isConstrainedTv = am?.isLowRamDevice == true || (am?.memoryClass ?: 192) <= 256
        maxSafeTexWidth = if (isConstrainedTv) 1280 else 1920
        maxSafeTexHeight = if (isConstrainedTv) 720 else 1080
    }

    fun isReleased(): Boolean = released.get()

    fun ensureActiveIfTextureReady() {
        val st = surfaceTexture ?: outputTextureRef
        if (released.get() && isAvailable && st != null) {
            viewportW = width.coerceAtLeast(1)
            viewportH = height.coerceAtLeast(1)
            startRenderer(st)
        }
    }

    /** Attach ExoPlayer to the active GL input Surface on the UI thread when ready. */
    fun attachPlayer(player: ExoPlayer?) {
        boundPlayer = player
        val targetSurface = activeHandles.get()?.videoSurface ?: fallbackDirectSurface
        if (player != null && targetSurface != null && targetSurface.isValid) {
            post {
                val liveTarget = activeHandles.get()?.videoSurface ?: fallbackDirectSurface
                if (!released.get() && boundPlayer === player && liveTarget === targetSurface && targetSurface.isValid) {
                    runCatching { player.setVideoSurface(targetSurface) }
                }
            }
        }
    }

    /** Detach ExoPlayer cleanly from this renderer's input Surface without erasing boundPlayer reference across reparenting. */
    fun detachPlayer(player: ExoPlayer, clearBinding: Boolean = false) {
        val oldSurface = activeHandles.get()?.videoSurface ?: fallbackDirectSurface
        if (oldSurface != null) {
            runCatching { player.clearVideoSurface(oldSurface) }
        }
        if (clearBinding && boundPlayer === player) {
            boundPlayer = null
        }
    }

    /** Release renderer asynchronously so Compose disposal and fullscreen transitions never stall Main Thread. */
    fun forceRelease() {
        stopRendererAsync()
    }

    /** Synchronize video dimensions with the GL thread while clamping to a RAM/GPU-safe TV ceiling. */
    fun updateVideoDimensions(width: Int, height: Int) {
        if (width > 0 && height > 0) {
            val cappedW = width.coerceIn(320, maxSafeTexWidth)
            val cappedH = height.coerceIn(180, maxSafeTexHeight)
            videoW = cappedW
            videoH = cappedH
            renderHandler?.post {
                val handles = activeHandles.get() ?: return@post
                runCatching { handles.videoSurfaceTexture?.setDefaultBufferSize(cappedW, cappedH) }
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

    private fun scheduleRenderDraw() {
        if (released.get() || fallbackDirectMode) return
        if (drawScheduled.compareAndSet(false, true)) {
            val posted = renderHandler?.post {
                drawScheduled.set(false)
                drawFrame(forceRedraw = false)
            } ?: false
            if (!posted) {
                drawScheduled.set(false)
            }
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

    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
        outputTextureRef = null
        val stoppedHandles = stopRendererAsync(surface)
        if (stoppedHandles == null && !glPipelineActive.get()) {
            pendingDestroySurfaceTexture.getAndSet(null)
            return true
        }
        return false
    }

    /** Start dedicated EGL/GLES20 shader thread for the new TextureView SurfaceTexture. */
    private fun startRenderer(outputSurfaceTexture: SurfaceTexture) {
        stopRendererAsync()
        pendingDestroySurfaceTexture.getAndSet(null)?.let { stale ->
            if (stale !== outputSurfaceTexture) {
                runCatching { stale.release() }
            }
        }
        val myEpoch = pipelineEpoch.incrementAndGet()
        released.set(false)
        fallbackDirectMode = false
        pendingFrames.set(0)
        drawScheduled.set(false)
        consecutiveSwapErrors = 0

        val thread = HandlerThread("NexusAiGlSurface").apply { start() }
        val handler = Handler(thread.looper)
        renderThread = thread
        renderHandler = handler

        handler.post {
            if (released.get() || myEpoch != pipelineEpoch.get()) return@post
            val handles = GlPipelineHandles()
            val ok = initGlPipeline(handles, outputSurfaceTexture, handler, myEpoch)
            if (released.get() || myEpoch != pipelineEpoch.get()) {
                releaseGlPipeline(handles, keepFallbackDirectSurface = false)
                return@post
            }
            if (ok) {
                activeHandles.set(handles)
                glPipelineActive.set(true)
                fallbackDirectMode = false
                val vs = handles.videoSurface
                if (vs != null && vs.isValid) {
                    post {
                        if (!released.get() && myEpoch == pipelineEpoch.get() && activeHandles.get() === handles && vs.isValid) {
                            runCatching { boundPlayer?.setVideoSurface(vs) }
                        }
                    }
                }
            } else {
                releaseGlPipeline(handles, keepFallbackDirectSurface = true)
                activateDirectFallback(outputSurfaceTexture, myEpoch)
            }
        }
    }

    /** Fall back to direct TextureView Surface if EGL/shader fails and notify parent to drop GL pass cleanly. */
    private fun activateDirectFallback(outputSurfaceTexture: SurfaceTexture, expectedEpoch: Long = pipelineEpoch.get()) {
        if (released.get() || expectedEpoch != pipelineEpoch.get()) return
        fallbackDirectMode = true
        val direct = runCatching { Surface(outputSurfaceTexture) }.getOrNull() ?: return
        val oldHandles = activeHandles.getAndSet(null)
        val oldFallback = fallbackDirectSurface
        fallbackDirectSurface = direct
        post {
            if (!released.get() && expectedEpoch == pipelineEpoch.get() && fallbackDirectSurface === direct && direct.isValid) {
                runCatching { boundPlayer?.setVideoSurface(direct) }
            }
            if (oldFallback !== direct) {
                runCatching { oldFallback?.release() }
            }
            onPipelineFailure?.invoke()
        }
        if (oldHandles != null) {
            releaseGlPipeline(oldHandles, keepFallbackDirectSurface = true)
        }
    }

    /** Shut down the GL render thread and release its isolated handles cleanly without touching newer pipelines. */
    private fun stopRendererAsync(surfaceToDestroy: SurfaceTexture? = null): GlPipelineHandles? {
        pipelineEpoch.incrementAndGet()
        released.set(true)
        pendingFrames.set(0)
        drawScheduled.set(false)

        val handles = activeHandles.getAndSet(null)
        if (surfaceToDestroy != null) {
            if (handles != null) {
                handles.destroyOutputTextureOnRelease = surfaceToDestroy
            } else if (glPipelineActive.get()) {
                pendingDestroySurfaceTexture.set(surfaceToDestroy)
            }
        }

        val player = boundPlayer
        val oldSurface = handles?.videoSurface ?: fallbackDirectSurface
        if (player != null && oldSurface != null) {
            runCatching { player.clearVideoSurface(oldSurface) }
        }
        val oldFallback = fallbackDirectSurface
        fallbackDirectSurface = null
        if (oldFallback != null) {
            runCatching { oldFallback.release() }
        }

        val thread = renderThread
        val handler = renderHandler
        renderThread = null
        renderHandler = null

        if (thread != null && handler != null) {
            handler.removeCallbacksAndMessages(null)
            val posted = handler.post {
                try {
                    if (handles != null) {
                        releaseGlPipeline(handles)
                    } else {
                        pendingDestroySurfaceTexture.getAndSet(null)?.let { runCatching { it.release() } }
                        glPipelineActive.set(false)
                    }
                } finally {
                    thread.quitSafely()
                }
            }
            if (!posted) {
                if (handles != null) {
                    releaseGlPipeline(handles)
                }
                glPipelineActive.set(false)
                pendingDestroySurfaceTexture.getAndSet(null)?.let { runCatching { it.release() } }
                thread.quitSafely()
            }
        } else {
            if (handles != null) {
                releaseGlPipeline(handles)
            }
            glPipelineActive.set(false)
            pendingDestroySurfaceTexture.getAndSet(null)?.let { runCatching { it.release() } }
        }
        return handles
    }

    /** Initialize EGL display, GLES 2.0 context, fast TV-optimized shader program, and OES SurfaceTexture. */
    private fun initGlPipeline(
        handles: GlPipelineHandles,
        outputSurfaceTexture: SurfaceTexture,
        threadHandler: Handler,
        expectedEpoch: Long
    ): Boolean {
        return runCatching {
            val eglInst = EGLContext.getEGL() as EGL10
            handles.egl = eglInst
            val display = eglInst.eglGetDisplay(EGL10.EGL_DEFAULT_DISPLAY)
            if (display == EGL10.EGL_NO_DISPLAY) return false
            handles.eglDisplay = display

            val version = IntArray(2)
            if (!eglInst.eglInitialize(display, version)) return false

            val configs = arrayOfNulls<EGLConfig>(1)
            val numConfigs = IntArray(1)
            val rgbOpaqueAttribs = intArrayOf(
                EGL10.EGL_RED_SIZE, 8,
                EGL10.EGL_GREEN_SIZE, 8,
                EGL10.EGL_BLUE_SIZE, 8,
                EGL10.EGL_ALPHA_SIZE, 0,
                EGL10.EGL_RENDERABLE_TYPE, 4,
                EGL10.EGL_NONE
            )
            var chose = eglInst.eglChooseConfig(display, rgbOpaqueAttribs, configs, 1, numConfigs) && numConfigs[0] > 0
            if (!chose) {
                val rgbaFallbackAttribs = intArrayOf(
                    EGL10.EGL_RED_SIZE, 8,
                    EGL10.EGL_GREEN_SIZE, 8,
                    EGL10.EGL_BLUE_SIZE, 8,
                    EGL10.EGL_ALPHA_SIZE, 8,
                    EGL10.EGL_RENDERABLE_TYPE, 4,
                    EGL10.EGL_NONE
                )
                chose = eglInst.eglChooseConfig(display, rgbaFallbackAttribs, configs, 1, numConfigs) && numConfigs[0] > 0
            }
            if (!chose) return false
            val config = configs[0] ?: return false

            val ctxAttribs = intArrayOf(0x3098, 2, EGL10.EGL_NONE)
            val ctx = eglInst.eglCreateContext(display, config, EGL10.EGL_NO_CONTEXT, ctxAttribs)
            if (ctx == null || ctx == EGL10.EGL_NO_CONTEXT) return false
            handles.eglContext = ctx

            val surf = eglInst.eglCreateWindowSurface(display, config, outputSurfaceTexture, null)
            if (surf == null || surf == EGL10.EGL_NO_SURFACE) return false
            handles.eglSurface = surf

            if (!eglInst.eglMakeCurrent(display, surf, surf, ctx)) return false
            runCatching {
                val swapIntervalMethod = eglInst.javaClass.getMethod("eglSwapInterval", EGLDisplay::class.java, Int::class.javaPrimitiveType)
                swapIntervalMethod.invoke(eglInst, display, 1)
            }

            GLES20.glDisable(GLES20.GL_DEPTH_TEST)
            GLES20.glDisable(GLES20.GL_CULL_FACE)
            GLES20.glDisable(GLES20.GL_BLEND)
            GLES20.glDisable(GLES20.GL_DITHER)

            val program = buildGlProgram(VERTEX_SHADER, FRAGMENT_SHADER)
            if (program == 0) return false
            handles.glProgram = program

            handles.aPosLoc = GLES20.glGetAttribLocation(program, "aPosition")
            handles.aTexLoc = GLES20.glGetAttribLocation(program, "aTexCoord")
            handles.uTexMatrixLoc = GLES20.glGetUniformLocation(program, "uTexMatrix")
            handles.uTexelSizeLoc = GLES20.glGetUniformLocation(program, "uTexelSize")
            handles.uSharpnessLoc = GLES20.glGetUniformLocation(program, "uSharpness")
            handles.uShadowLiftLoc = GLES20.glGetUniformLocation(program, "uShadowLift")
            handles.uHighlightRollLoc = GLES20.glGetUniformLocation(program, "uHighlightRoll")
            handles.uVibranceLoc = GLES20.glGetUniformLocation(program, "uVibrance")
            handles.uClarityLoc = GLES20.glGetUniformLocation(program, "uClarity")
            handles.uDenoiseLoc = GLES20.glGetUniformLocation(program, "uDenoise")
            handles.uBlackDepthLoc = GLES20.glGetUniformLocation(program, "uBlackDepth")
            handles.uSkinProtectLoc = GLES20.glGetUniformLocation(program, "uSkinProtect")
            handles.uStrengthLoc = GLES20.glGetUniformLocation(program, "uStrength")
            handles.uUpscaleFactorLoc = GLES20.glGetUniformLocation(program, "uUpscaleFactor")
            handles.uSplitCompareLoc = GLES20.glGetUniformLocation(program, "uSplitCompare")
            handles.uWarmthLoc = GLES20.glGetUniformLocation(program, "uWarmth")

            val texIds = IntArray(1)
            GLES20.glGenTextures(1, texIds, 0)
            handles.oesTextureId = texIds[0]
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, handles.oesTextureId)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)

            val st = SurfaceTexture(handles.oesTextureId).apply {
                setDefaultBufferSize(
                    videoW.coerceIn(320, maxSafeTexWidth),
                    videoH.coerceIn(180, maxSafeTexHeight)
                )
                setOnFrameAvailableListener({
                    if (!released.get() && expectedEpoch == pipelineEpoch.get()) {
                        pendingFrames.incrementAndGet()
                        scheduleRenderDraw()
                    }
                }, threadHandler)
            }
            handles.videoSurfaceTexture = st
            handles.videoSurface = Surface(st)
            true
        }.getOrDefault(false)
    }

    /** Drain pending decoded frames cleanly and execute a single fast 5-tap GPU enhancement draw pass. */
    private fun drawFrame(forceRedraw: Boolean) {
        if (released.get() || fallbackDirectMode) return
        val handles = activeHandles.get() ?: return
        val eglInst = handles.egl ?: return
        val st = handles.videoSurfaceTexture ?: return
        if (handles.eglDisplay == EGL10.EGL_NO_DISPLAY || handles.eglSurface == EGL10.EGL_NO_SURFACE || handles.glProgram == 0) return

        synchronized(renderLock) {
            if (activeHandles.get() !== handles || released.get()) return
            runCatching {
                if (eglInst.eglGetCurrentContext() != handles.eglContext || eglInst.eglGetCurrentSurface(EGL10.EGL_DRAW) != handles.eglSurface) {
                    if (!eglInst.eglMakeCurrent(handles.eglDisplay, handles.eglSurface, handles.eglSurface, handles.eglContext)) {
                        return
                    }
                }

                // Drain queued frames up to latest decoded image so BufferQueue never backlogs or stutters
                val count = pendingFrames.getAndSet(0)
                if (count > 0) {
                    val maxSteps = if (isConstrainedTv) 4 else 8
                    val drainSteps = count.coerceAtMost(maxSteps)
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
                GLES20.glUseProgram(handles.glProgram)

                val posLoc = handles.aPosLoc
                val texLoc = handles.aTexLoc
                if (posLoc < 0 || texLoc < 0) return

                quadBuffer.position(0)
                GLES20.glEnableVertexAttribArray(posLoc)
                GLES20.glVertexAttribPointer(posLoc, 2, GLES20.GL_FLOAT, false, 16, quadBuffer)

                quadBuffer.position(2)
                GLES20.glEnableVertexAttribArray(texLoc)
                GLES20.glVertexAttribPointer(texLoc, 2, GLES20.GL_FLOAT, false, 16, quadBuffer)

                GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
                GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, handles.oesTextureId)

                val mode = resolveAdaptiveAiEnhanceMode(currentMode, videoH)
                val safeW = videoW.coerceIn(320, maxSafeTexWidth).toFloat()
                val safeH = videoH.coerceIn(180, maxSafeTexHeight).toFloat()
                val upscaleRatio = (viewportW.toFloat() / safeW).coerceIn(1.0f, 2.2f)
                val adaptiveUpscale = 1.0f + (upscaleRatio - 1.0f) * 0.42f * mode.upscaleBoost

                GLES20.glUniformMatrix4fv(handles.uTexMatrixLoc, 1, false, texMatrix, 0)
                GLES20.glUniform2f(handles.uTexelSizeLoc, 1f / safeW, 1f / safeH)
                GLES20.glUniform1f(handles.uSharpnessLoc, mode.sharpness)
                GLES20.glUniform1f(handles.uShadowLiftLoc, mode.shadowLift)
                GLES20.glUniform1f(handles.uHighlightRollLoc, mode.highlightRoll)
                GLES20.glUniform1f(handles.uVibranceLoc, mode.vibrance)
                GLES20.glUniform1f(handles.uClarityLoc, mode.clarity)
                GLES20.glUniform1f(handles.uDenoiseLoc, mode.denoise)
                GLES20.glUniform1f(handles.uBlackDepthLoc, mode.blackDepth)
                GLES20.glUniform1f(handles.uSkinProtectLoc, mode.skinProtect)
                GLES20.glUniform1f(handles.uStrengthLoc, currentStrength)
                GLES20.glUniform1f(handles.uUpscaleFactorLoc, adaptiveUpscale)
                GLES20.glUniform1f(handles.uSplitCompareLoc, if (splitCompareEnabled) 1.0f else 0.0f)
                GLES20.glUniform1f(handles.uWarmthLoc, mode.warmth)

                GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

                GLES20.glDisableVertexAttribArray(posLoc)
                GLES20.glDisableVertexAttribArray(texLoc)

                val swapped = eglInst.eglSwapBuffers(handles.eglDisplay, handles.eglSurface)
                if (!swapped) {
                    consecutiveSwapErrors++
                    // Downgrade immediately after 2 failed swaps so unsupported GPUs stop stuttering
                    if (consecutiveSwapErrors >= 2) {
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

        // Schedule follow-up draw pass if another decoded frame arrived during swap
        if (!released.get() && !fallbackDirectMode && pendingFrames.get() > 0) {
            scheduleRenderDraw()
        }
    }

    /** Tear down GLSL program, OES texture, EGL context/surface, and terminate EGLDisplay cleanly for the specified handles only. */
    private fun releaseGlPipeline(handles: GlPipelineHandles, keepFallbackDirectSurface: Boolean = false) {
        synchronized(renderLock) {
            try {
                runCatching {
                    handles.videoSurface?.release()
                    handles.videoSurface = null
                    handles.videoSurfaceTexture?.setOnFrameAvailableListener(null)
                    handles.videoSurfaceTexture?.release()
                    handles.videoSurfaceTexture = null
                    if (!keepFallbackDirectSurface) {
                        handles.fallbackDirectSurface?.release()
                        handles.fallbackDirectSurface = null
                    }

                    if (handles.oesTextureId != 0) {
                        GLES20.glDeleteTextures(1, intArrayOf(handles.oesTextureId), 0)
                        handles.oesTextureId = 0
                    }
                    if (handles.glProgram != 0) {
                        GLES20.glDeleteProgram(handles.glProgram)
                        handles.glProgram = 0
                    }
                    handles.aPosLoc = -1
                    handles.aTexLoc = -1
                    val eglInst = handles.egl
                    if (eglInst != null && handles.eglDisplay != EGL10.EGL_NO_DISPLAY) {
                        eglInst.eglMakeCurrent(handles.eglDisplay, EGL10.EGL_NO_SURFACE, EGL10.EGL_NO_SURFACE, EGL10.EGL_NO_CONTEXT)
                        if (handles.eglSurface != EGL10.EGL_NO_SURFACE) eglInst.eglDestroySurface(handles.eglDisplay, handles.eglSurface)
                        if (handles.eglContext != EGL10.EGL_NO_CONTEXT) eglInst.eglDestroyContext(handles.eglDisplay, handles.eglContext)
                        eglInst.eglTerminate(handles.eglDisplay)
                    }
                    handles.eglSurface = EGL10.EGL_NO_SURFACE
                    handles.eglContext = EGL10.EGL_NO_CONTEXT
                    handles.eglDisplay = EGL10.EGL_NO_DISPLAY
                    handles.egl = null
                }
            } finally {
                if (activeHandles.get() == null) {
                    glPipelineActive.set(false)
                }
                handles.destroyOutputTextureOnRelease?.let { st ->
                    handles.destroyOutputTextureOnRelease = null
                    runCatching { st.release() }
                }
                pendingDestroySurfaceTexture.getAndSet(null)?.let { st ->
                    runCatching { st.release() }
                }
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

        // Ultra-Fast 5-Tap TV-Safe GLSL Shader with highp math guard to prevent half-float tint artifacts
        private const val FRAGMENT_SHADER = """
            #extension GL_OES_EGL_image_external : require
            #ifdef GL_FRAGMENT_PRECISION_HIGH
            precision highp float;
            #else
            precision mediump float;
            #endif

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
                    vec2 dx = vec2(uTexelSize.x, 0.0);
                    vec2 dy = vec2(0.0, uTexelSize.y);
                    vec3 n = texture2D(uTexture, clamp(vTexCoord - dy, 0.0, 1.0)).rgb;
                    vec3 s = texture2D(uTexture, clamp(vTexCoord + dy, 0.0, 1.0)).rgb;
                    vec3 e = texture2D(uTexture, clamp(vTexCoord + dx, 0.0, 1.0)).rgb;
                    vec3 w = texture2D(uTexture, clamp(vTexCoord - dx, 0.0, 1.0)).rgb;

                    vec3 cardAvg = (n + s + e + w) * 0.25;
                    float origLuma = calcLuma(origColor);
                    float darkRegion = 1.0 - smoothstep(0.05, 0.36, origLuma);

                    vec3 diff = origColor - cardAvg;
                    float edgeSq = dot(diff, diff);
                    float edgeHold = 1.0 / (1.0 + edgeSq * 36.0);
                    float denoiseMix = clamp(uDenoise * uStrength * mix(0.18, 0.62, darkRegion) * edgeHold, 0.0, 0.68);
                    color = mix(origColor, cardAvg, denoiseMix);

                    vec3 minC = min(color, min(min(n, s), min(e, w)));
                    vec3 maxC = max(color, max(max(n, s), max(e, w)));
                    float shadowSharpSuppress = smoothstep(0.10, 0.32, origLuma);
                    vec3 highFreq = color - cardAvg;
                    float detailMag = abs(calcLuma(highFreq));
                    float edgeGate = smoothstep(0.010, 0.036, detailMag);
                    float effSharp = uSharpness * uStrength * uUpscaleFactor * shadowSharpSuppress * edgeGate;
                    color = clamp(color + highFreq * effSharp, minC - 0.04, maxC + 0.04);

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
