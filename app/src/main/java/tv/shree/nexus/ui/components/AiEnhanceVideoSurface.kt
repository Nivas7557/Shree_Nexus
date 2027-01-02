package tv.shree.nexus.ui.components

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.os.Looper
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import tv.shree.nexus.model.AiEnhanceMode
import tv.shree.nexus.model.StreamQualityCap
import java.util.Locale
import kotlin.math.abs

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

// Resolve AI Auto dynamically based on the active video stream's vertical resolution
fun resolveAdaptiveAiEnhanceMode(mode: AiEnhanceMode, videoHeight: Int): AiEnhanceMode {
    if (mode != AiEnhanceMode.AI_AUTO) return mode
    return when {
        videoHeight in 1..699 -> AiEnhanceMode.CRISP_4K
        videoHeight in 700..1040 -> AiEnhanceMode.VIVID_OLED
        else -> AiEnhanceMode.CINEMA_HDR
    }
}

/**
 * Software-safe Video Surface Host (zero OpenGL ES / EGL / GPU shader pipeline):
 * - Uses a direct [SurfaceView] backed by [SurfaceHolder.Callback] so ExoPlayer cleanly
 *   binds and re-binds across fullscreen <-> preview transitions without blank screens.
 * - Uses a sibling software-layer ([View.LAYER_TYPE_SOFTWARE]) Canvas overlay for optional
 *   enhancement grading (warmth, shadow lift, contrast vignette, split compare) with zero
 *   EGL contexts, zero shader threads, and zero GPU driver crashes on low-RAM TVs.
 */
class AiEnhanceVideoView @JvmOverloads constructor(
    context: Context,
    initialMode: AiEnhanceMode = AiEnhanceMode.OFF
) : FrameLayout(context) {

    private val surfaceView: SurfaceView = SurfaceView(context).apply {
        layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
    }

    private val overlayView: SoftwareEnhanceOverlayView = SoftwareEnhanceOverlayView(context).apply {
        layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
    }

    @Volatile
    private var boundPlayer: ExoPlayer? = null

    @Volatile
    private var isSurfaceReady: Boolean = false

    @Volatile
    private var isBoundToCurrentSurface: Boolean = false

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

    // Kept for API compatibility; software rendering never triggers a GL failure fallback.
    @Volatile
    var onGlFallbackToDirect: (() -> Unit)? = null

    private val surfaceCallback = object : SurfaceHolder.Callback {
        override fun surfaceCreated(holder: SurfaceHolder) {
            isSurfaceReady = true
            isBoundToCurrentSurface = false
            bindPlayerToSurface(boundPlayer)
        }

        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            isSurfaceReady = holder.surface?.isValid == true
            if (isSurfaceReady && !isBoundToCurrentSurface) {
                bindPlayerToSurface(boundPlayer)
            }
        }

        override fun surfaceDestroyed(holder: SurfaceHolder) {
            isSurfaceReady = false
            isBoundToCurrentSurface = false
            boundPlayer?.let { p -> runCatching { p.clearVideoSurfaceView(surfaceView) } }
        }
    }

    init {
        surfaceView.holder.addCallback(surfaceCallback)
        addView(surfaceView)
        addView(overlayView)
        applyOverlayState()
    }

    fun attachPlayer(player: ExoPlayer?) {
        val previous = boundPlayer
        val samePlayerAlreadyBound = previous === player &&
            isBoundToCurrentSurface &&
            (player == null || (isSurfaceReady && surfaceView.holder.surface?.isValid == true))
        if (samePlayerAlreadyBound) return

        boundPlayer = player

        fun doAttach() {
            if (previous != null && previous !== player) {
                runCatching { previous.clearVideoSurfaceView(surfaceView) }
                isBoundToCurrentSurface = false
            }
            bindPlayerToSurface(player)
        }

        runOnMain { doAttach() }
    }

    fun updateVideoDimensions(width: Int, height: Int) {
        if (width > 0 && height > 0) {
            videoW = width
            videoH = height
            if (currentMode == AiEnhanceMode.AI_AUTO) {
                applyOverlayState()
            }
        }
    }

    fun setEnhanceMode(mode: AiEnhanceMode) {
        if (currentMode == mode) return
        currentMode = mode
        applyOverlayState()
    }

    fun setEnhanceStrength(strength: Float) {
        val clamped = strength.coerceIn(0.55f, 1.25f)
        if (currentStrength != clamped) {
            currentStrength = clamped
            applyOverlayState()
        }
    }

    fun setSplitCompare(enabled: Boolean) {
        if (splitCompareEnabled != enabled) {
            splitCompareEnabled = enabled
            applyOverlayState()
        }
    }

    private fun bindPlayerToSurface(player: ExoPlayer?) {
        if (player == null) {
            isBoundToCurrentSurface = false
            return
        }
        val surfaceValid = runCatching { surfaceView.holder.surface?.isValid == true }.getOrDefault(false)
        if (surfaceValid) {
            isSurfaceReady = true
        }
        runCatching {
            player.setVideoSurfaceView(surfaceView)
            isBoundToCurrentSurface = true
        }.onFailure {
            isBoundToCurrentSurface = false
        }
    }

    private fun applyOverlayState() {
        val resolvedMode = resolveAdaptiveAiEnhanceMode(currentMode, videoH)
        val strength = currentStrength
        val split = splitCompareEnabled
        runOnMain {
            overlayView.updateGrade(resolvedMode, strength, split)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        // Re-bind whenever the view returns to a window so ExoPlayer never stays cleared after layout switches
        isBoundToCurrentSurface = false
        val player = boundPlayer ?: return
        runOnMain {
            if (boundPlayer === player) {
                bindPlayerToSurface(player)
            }
        }
    }

    override fun onDetachedFromWindow() {
        isBoundToCurrentSurface = false
        boundPlayer?.let { p -> runCatching { p.clearVideoSurfaceView(surfaceView) } }
        super.onDetachedFromWindow()
    }

    private inline fun runOnMain(crossinline block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            post { block() }
        }
    }
}

/**
 * Pure software-rendered Canvas grading overlay (zero OpenGL / EGL / GPU shader usage).
 * Uses [View.LAYER_TYPE_SOFTWARE] to render subtle contrast, warmth, and shadow lift tints
 * on top of the video surface without disturbing MediaCodec or SurfaceView presentation.
 */
private class SoftwareEnhanceOverlayView(context: Context) : View(context) {

    private var mode: AiEnhanceMode = AiEnhanceMode.OFF
    private var strength: Float = 1.0f
    private var splitCompare: Boolean = false

    private val tintPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shadowLiftPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val vignettePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(220, 255, 255, 255)
        strokeWidth = (2f * context.resources.displayMetrics.density).coerceAtLeast(2f)
    }

    private var cachedW = 0
    private var cachedH = 0
    private var cachedMode: AiEnhanceMode = AiEnhanceMode.OFF
    private var cachedStrength: Float = -1f

    init {
        setWillNotDraw(false)
        isFocusable = false
        isFocusableInTouchMode = false
        isClickable = false
        setLayerType(LAYER_TYPE_SOFTWARE, null)
    }

    fun updateGrade(newMode: AiEnhanceMode, newStrength: Float, newSplitCompare: Boolean) {
        if (mode == newMode && abs(strength - newStrength) < 0.001f && splitCompare == newSplitCompare) {
            return
        }
        mode = newMode
        strength = newStrength.coerceIn(0.55f, 1.25f)
        splitCompare = newSplitCompare
        visibility = if (mode == AiEnhanceMode.OFF) GONE else VISIBLE
        cachedW = 0
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val activeMode = mode
        if (activeMode == AiEnhanceMode.OFF) return

        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 1f || h <= 1f) return

        ensureShaders(w, h, activeMode, strength)

        val saveCount = canvas.save()
        if (splitCompare) {
            canvas.clipRect(w * 0.5f, 0f, w, h)
        }

        if (tintPaint.alpha > 0) {
            canvas.drawRect(0f, 0f, w, h, tintPaint)
        }
        if (shadowLiftPaint.shader != null && activeMode.shadowLift > 0.05f) {
            canvas.drawRect(0f, 0f, w, h, shadowLiftPaint)
        }
        if (vignettePaint.shader != null && activeMode.blackDepth > 0.05f) {
            canvas.drawRect(0f, 0f, w, h, vignettePaint)
        }

        canvas.restoreToCount(saveCount)

        if (splitCompare) {
            val midX = w * 0.5f
            canvas.drawLine(midX, 0f, midX, h, dividerPaint)
        }
    }

    private fun ensureShaders(w: Float, h: Float, activeMode: AiEnhanceMode, s: Float) {
        if (cachedW == width && cachedH == height && cachedMode == activeMode && abs(cachedStrength - s) < 0.001f) {
            return
        }
        cachedW = width
        cachedH = height
        cachedMode = activeMode
        cachedStrength = s

        // Subtle software warmth/coolness wash matching each preset's color character
        when {
            activeMode == AiEnhanceMode.CINEMA_HDR -> {
                tintPaint.color = Color.argb((14f * s).toInt().coerceIn(0, 32), 255, 198, 138)
            }
            activeMode == AiEnhanceMode.VIVID_OLED -> {
                tintPaint.color = Color.argb((12f * s).toInt().coerceIn(0, 28), 115, 190, 255)
            }
            activeMode == AiEnhanceMode.CRISP_4K -> {
                tintPaint.color = Color.argb((10f * s).toInt().coerceIn(0, 24), 220, 238, 255)
            }
            activeMode == AiEnhanceMode.NIGHT_CLARITY -> {
                tintPaint.color = Color.argb((22f * s).toInt().coerceIn(0, 40), 255, 224, 180)
            }
            else -> {
                tintPaint.color = Color.TRANSPARENT
            }
        }

        // Gentle software shadow-lift veil (brightens very dark regions softly without GPU shaders)
        val liftAlpha = (activeMode.shadowLift * 36f * s).toInt().coerceIn(0, 36)
        shadowLiftPaint.shader = if (liftAlpha > 0) {
            LinearGradient(
                0f, 0f, 0f, h,
                Color.argb(liftAlpha / 2, 235, 235, 240),
                Color.argb(liftAlpha, 210, 215, 225),
                Shader.TileMode.CLAMP
            )
        } else {
            null
        }

        // Soft optical vignette for perceived black depth on Cinema/Vivid presets
        val edgeAlpha = (activeMode.blackDepth * 95f * s).toInt().coerceIn(0, 65)
        vignettePaint.shader = if (edgeAlpha > 0) {
            RadialGradient(
                w * 0.5f, h * 0.5f, maxOf(w, h) * 0.72f,
                intArrayOf(Color.TRANSPARENT, Color.TRANSPARENT, Color.argb(edgeAlpha, 0, 0, 0)),
                floatArrayOf(0f, 0.58f, 1f),
                Shader.TileMode.CLAMP
            )
        } else {
            null
        }
    }
}
