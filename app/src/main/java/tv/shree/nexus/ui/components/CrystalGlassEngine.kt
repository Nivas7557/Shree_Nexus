package tv.shree.nexus.ui.components

import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.graphicsLayer
import tv.shree.nexus.engine.DeviceRamTier
import tv.shree.nexus.model.CrystalQualityMode
import kotlin.math.hypot

/**
 * Resolved per-device crystal glass rendering quality provided at app root.
 */
val LocalCrystalQualityMode = compositionLocalOf { CrystalQualityMode.BALANCED }

// Pre-allocated unit gradients for zero-allocation 60fps rendering on low-RAM ARMv7a TVs
private val CRYSTAL_SMOKED_FLOOR_BRUSH = Brush.verticalGradient(
    0.15f to Color.Transparent,
    0.55f to Color(0x3803070A),
    1.0f to Color(0x52020608)
)

private val CRYSTAL_LEAN_SHEEN_UNIT_BRUSH = Brush.verticalGradient(
    0.0f to Color.White,
    0.60f to Color.White.copy(alpha = 0.30f),
    1.0f to Color.Transparent
)

private val CRYSTAL_LEAN_LENS_GLAZE_UNIT_BRUSH = Brush.verticalGradient(
    0.0f to Color.White,
    0.60f to Color.White.copy(alpha = 0.25f),
    1.0f to Color.Transparent
)

// Thread-local reusable clip Path to prevent per-frame Path object allocations during draw passes
private val CRYSTAL_REUSABLE_CLIP_PATH: ThreadLocal<Path> = object : ThreadLocal<Path>() {
    override fun initialValue(): Path = Path()
}

/**
 * Resolves [CrystalQualityMode.AUTO] against physical device RAM tier so 1 GB TV boxes
 * default cleanly to [CrystalQualityMode.LITE] while retaining manual overrides.
 */
fun resolveCrystalQuality(mode: CrystalQualityMode, ramTier: DeviceRamTier): CrystalQualityMode =
    when (mode) {
        CrystalQualityMode.AUTO -> when (ramTier) {
            DeviceRamTier.ULTRA_LEAN_1GB -> CrystalQualityMode.LITE
            DeviceRamTier.CONSTRAINED_2GB -> CrystalQualityMode.BALANCED
            DeviceRamTier.STANDARD -> CrystalQualityMode.VIVID
        }
        else -> mode
    }

/**
 * Coordinates touch-originating liquid-crystal glossy ripple waves and tactile press
 * compression with zero per-frame work when surfaces are resting at idle.
 */
@Stable
class CrystalTouchRippleState(
    private val scope: CoroutineScope
) {
    var pressOrigin by mutableStateOf(Offset.Unspecified)
        private set

    val rippleProgress = Animatable(0f)
    val rippleAlpha = Animatable(0f)
    val pressProgress = Animatable(0f)

    private var rippleJob: Job? = null
    private var pressJob: Job? = null

    fun onPressDown(origin: Offset?) {
        pressOrigin = origin ?: Offset.Unspecified
        pressJob?.cancel()
        pressJob = scope.launch {
            pressProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 90, easing = FastOutSlowInEasing)
            )
        }
        rippleJob?.cancel()
        rippleJob = scope.launch {
            rippleProgress.snapTo(0.04f)
            rippleAlpha.snapTo(1f)
            launch {
                rippleProgress.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = 520, easing = FastOutSlowInEasing)
                )
            }
            rippleAlpha.animateTo(
                targetValue = 0f,
                animationSpec = tween(durationMillis = 520, easing = FastOutSlowInEasing)
            )
        }
    }

    fun onPressRelease() {
        pressJob?.cancel()
        pressJob = scope.launch {
            pressProgress.animateTo(
                targetValue = 0f,
                animationSpec = spring(
                    dampingRatio = 0.65f,
                    stiffness = Spring.StiffnessMediumLow
                )
            )
        }
    }
}

@Composable
fun rememberCrystalTouchRippleState(): CrystalTouchRippleState {
    val scope = rememberCoroutineScope()
    return remember(scope) { CrystalTouchRippleState(scope) }
}

/**
 * Renders multi-layer internal crystal refraction (caustic prism band, dynamic specular sweep,
 * dual corner star-glints, top studio glaze, bottom internal bounce, and inset bevel ring)
 * directly inside [DrawScope] with crisp contrast protection for foreground text.
 */
fun DrawScope.drawMultiLayerCrystalRefraction(
    palette: NexusPalette,
    cornerRadiusPx: Float,
    focusProgress: Float,
    isHighlighted: Boolean,
    isSelected: Boolean,
    pressProgress: Float,
    rippleOrigin: Offset,
    rippleProgress: Float,
    rippleAlpha: Float,
    isCircle: Boolean = false,
    qualityMode: CrystalQualityMode = CrystalQualityMode.BALANCED
) {
    val w = size.width
    val h = size.height
    if (w <= 1f || h <= 1f) return

    val v = palette.vibranceMultiplier
    val damp = if (palette.oledBlackMode) 0.72f else 1.0f
    val cr = if (isCircle) minOf(w, h) * 0.5f else cornerRadiusPx
    val hasActiveRipple = rippleAlpha > 0.01f && rippleProgress > 0.01f
    // Use zero-allocation lean crystal pass for LITE and BALANCED modes to lock 60fps on TV GPUs
    val useLeanPath = qualityMode != CrystalQualityMode.VIVID

    if (useLeanPath) {
        // Draw smoked-quartz optical depth floor using pre-allocated gradient brush
        drawRoundRect(
            brush = CRYSTAL_SMOKED_FLOOR_BRUSH,
            topLeft = Offset.Zero,
            size = Size(w, h),
            cornerRadius = CornerRadius(cr, cr)
        )
        // Add lightweight focus tint glow without allocating any Brush object
        if (focusProgress > 0.01f) {
            drawRoundRect(
                color = palette.accent,
                topLeft = Offset.Zero,
                size = Size(w, h),
                cornerRadius = CornerRadius(cr, cr),
                alpha = (0.12f * focusProgress * v).coerceAtMost(0.22f)
            )
        }
        // Draw upper studio crystal catchlight glaze with static unit brush
        val leanSheenAlpha = when {
            isHighlighted -> (0.30f * v).coerceAtMost(0.40f)
            isSelected -> 0.19f * damp
            else -> 0.13f * damp
        }
        val leanSheenH = (h * 0.38f).coerceIn(10.dp.toPx(), 30.dp.toPx())
        drawRoundRect(
            brush = CRYSTAL_LEAN_SHEEN_UNIT_BRUSH,
            topLeft = Offset.Zero,
            size = Size(w, leanSheenH),
            cornerRadius = CornerRadius(cr, cr),
            alpha = leanSheenAlpha
        )
        // Draw crisp inset crystal bevel border
        val insetPx = 1.5.dp.toPx()
        if (w > insetPx * 4f && h > insetPx * 4f) {
            val innerCr = (cr - insetPx).coerceAtLeast(2f)
            val bevelAlpha = if (isHighlighted) 0.38f else if (isSelected) 0.25f else 0.17f * damp
            drawRoundRect(
                color = Color.White.copy(alpha = bevelAlpha * 0.72f),
                topLeft = Offset(insetPx, insetPx),
                size = Size(w - insetPx * 2f, h - insetPx * 2f),
                cornerRadius = CornerRadius(innerCr, innerCr),
                style = Stroke(width = 0.65.dp.toPx())
            )
        }
        // Render touch/OK ripple ring using thread-local reusable clip Path (zero Path allocation)
        if (hasActiveRipple) {
            val rippleClip = CRYSTAL_REUSABLE_CLIP_PATH.get()!!.apply {
                rewind()
                addRoundRect(RoundRect(0f, 0f, w, h, CornerRadius(cr, cr)))
            }
            clipPath(rippleClip) {
                val origin = if (rippleOrigin == Offset.Unspecified) Offset(w * 0.5f, h * 0.5f)
                else Offset(rippleOrigin.x.coerceIn(0f, w), rippleOrigin.y.coerceIn(0f, h))
                val maxR = maxOf(
                    hypot(origin.x, origin.y),
                    hypot(w - origin.x, origin.y),
                    hypot(origin.x, h - origin.y),
                    hypot(w - origin.x, h - origin.y)
                ).coerceAtLeast(16f)
                val curR = maxR * rippleProgress
                val a = rippleAlpha.coerceIn(0f, 1f)
                drawCircle(
                    color = Color.White.copy(alpha = 0.32f * a),
                    radius = curR,
                    center = origin,
                    style = Stroke(width = 3.2.dp.toPx())
                )
            }
        }
        return
    }

    // Reuse thread-local Path for full VIVID crystal clip boundary
    val clipShapePath = CRYSTAL_REUSABLE_CLIP_PATH.get()!!.apply {
        rewind()
        addRoundRect(
            RoundRect(
                left = 0f,
                top = 0f,
                right = w,
                bottom = h,
                cornerRadius = CornerRadius(cr, cr)
            )
        )
    }

    clipPath(clipShapePath) {
        // 1. Multi-layer internal prismatic caustic refraction (counter-diagonal optical dispersion)
        val causticIntensity = when {
            isHighlighted -> (0.16f * v).coerceAtMost(0.24f)
            isSelected -> 0.11f * damp
            else -> 0.065f * damp
        } + (pressProgress * 0.06f)

        drawRect(
            brush = Brush.linearGradient(
                colors = listOf(
                    Color.Transparent,
                    palette.secondary.copy(alpha = causticIntensity * 0.65f),
                    Color.White.copy(alpha = causticIntensity * 0.55f),
                    palette.accent.copy(alpha = causticIntensity * 0.75f),
                    Color.Transparent
                ),
                start = Offset(w * 0.85f, 0f),
                end = Offset(w * 0.15f, h)
            )
        )

        // 2. High-contrast smoked-quartz optical floor behind text using pre-allocated brush
        drawRoundRect(
            brush = CRYSTAL_SMOKED_FLOOR_BRUSH,
            topLeft = Offset.Zero,
            size = Size(w, h),
            cornerRadius = CornerRadius(cr, cr)
        )

        // 3. Upper curved studio crystal glaze using pre-allocated unit brush
        val sheenAlpha = when {
            isHighlighted -> (0.34f * v).coerceAtMost(0.44f)
            isSelected -> 0.20f * damp
            else -> 0.14f * damp
        } + (pressProgress * 0.08f)
        val sheenH = (h * 0.40f).coerceIn(10.dp.toPx(), 34.dp.toPx())
        drawRoundRect(
            brush = CRYSTAL_LEAN_SHEEN_UNIT_BRUSH,
            topLeft = Offset.Zero,
            size = Size(w, sheenH),
            cornerRadius = CornerRadius(cr, cr),
            alpha = sheenAlpha.coerceIn(0f, 1f)
        )

        // 4. Dynamic specular light sweep across crystal face (reacts dynamically to focus & touch)
        val dynamicSweep = (focusProgress * 0.72f + pressProgress * 0.28f).coerceIn(0f, 1f)
        if (dynamicSweep > 0.01f) {
            val sweepStartX = -w * 0.35f + (w * 1.35f * dynamicSweep)
            val sweepBandW = (w * 0.52f).coerceAtLeast(36.dp.toPx())
            drawRect(
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color.Transparent,
                        Color.White.copy(alpha = 0.08f * dynamicSweep),
                        Color.White.copy(alpha = (0.22f * v * dynamicSweep).coerceAtMost(0.32f)),
                        palette.secondary.copy(alpha = 0.12f * dynamicSweep),
                        Color.Transparent
                    ),
                    start = Offset(sweepStartX - sweepBandW * 0.5f, 0f),
                    end = Offset(sweepStartX + sweepBandW * 0.5f, h)
                )
            )
        }

        // 5. Dual corner crystal star-glints (only on VIVID or active focused/selected surfaces)
        if (qualityMode == CrystalQualityMode.VIVID || isHighlighted || isSelected) {
            val cornerGlintAlpha = when {
                isHighlighted -> (0.28f * v).coerceAtMost(0.40f)
                isSelected -> 0.18f * damp
                else -> 0.11f * damp
            }
            val glintRadius = minOf(w, h).coerceAtMost(120.dp.toPx()) * 0.42f
            if (glintRadius > 4f) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color.White.copy(alpha = cornerGlintAlpha),
                            palette.secondary.copy(alpha = cornerGlintAlpha * 0.35f),
                            Color.Transparent
                        ),
                        center = Offset(cr * 0.35f, cr * 0.35f),
                        radius = glintRadius
                    ),
                    radius = glintRadius,
                    center = Offset(cr * 0.35f, cr * 0.35f)
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color.White.copy(alpha = cornerGlintAlpha * 0.78f),
                            palette.accent.copy(alpha = cornerGlintAlpha * 0.30f),
                            Color.Transparent
                        ),
                        center = Offset(w - cr * 0.35f, h - cr * 0.35f),
                        radius = glintRadius * 0.85f
                    ),
                    radius = glintRadius * 0.85f,
                    center = Offset(w - cr * 0.35f, h - cr * 0.35f)
                )
            }
        }

        // 6. Bottom edge internal light bounce
        val bottomH = (h * 0.20f).coerceIn(6.dp.toPx(), 18.dp.toPx())
        val bottomAlpha = when {
            isHighlighted -> 0.17f
            isSelected -> 0.11f
            else -> 0.065f * damp
        }
        drawRoundRect(
            brush = Brush.verticalGradient(
                colors = listOf(Color.Transparent, Color.White.copy(alpha = bottomAlpha)),
                startY = h - bottomH,
                endY = h
            ),
            topLeft = Offset(0f, h - bottomH),
            size = Size(w, bottomH),
            cornerRadius = CornerRadius(cr, cr)
        )

        // 7. Touch-reactive Liquid-Crystal glossy ripple wave expanding from exact tap/OK origin
        if (rippleAlpha > 0.01f && rippleProgress > 0.01f) {
            val origin = if (rippleOrigin == Offset.Unspecified) {
                Offset(w * 0.5f, h * 0.5f)
            } else {
                Offset(rippleOrigin.x.coerceIn(0f, w), rippleOrigin.y.coerceIn(0f, h))
            }
            val maxRadius = maxOf(
                hypot(origin.x, origin.y),
                hypot(w - origin.x, origin.y),
                hypot(origin.x, h - origin.y),
                hypot(w - origin.x, h - origin.y)
            ).coerceAtLeast(16f)

            val currentRadius = maxRadius * rippleProgress
            val waveAlpha = rippleAlpha.coerceIn(0f, 1f)

            // Luminous inner crystal flash
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color.White.copy(alpha = 0.24f * waveAlpha),
                        palette.accent.copy(alpha = 0.20f * waveAlpha),
                        palette.secondary.copy(alpha = 0.08f * waveAlpha),
                        Color.Transparent
                    ),
                    center = origin,
                    radius = currentRadius.coerceAtLeast(1f)
                ),
                radius = currentRadius,
                center = origin
            )

            // Primary glossy specular wavefront ring
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color.Transparent,
                        Color.White.copy(alpha = 0.52f * waveAlpha),
                        palette.secondary.copy(alpha = 0.36f * waveAlpha),
                        Color.Transparent
                    ),
                    center = origin,
                    radius = currentRadius.coerceAtLeast(2f)
                ),
                radius = currentRadius,
                center = origin,
                style = Stroke(width = 4.2.dp.toPx())
            )

            // Secondary trailing liquid harmonic ring
            val innerRing = currentRadius * 0.66f
            if (innerRing > 4f) {
                drawCircle(
                    color = Color.White.copy(alpha = 0.26f * waveAlpha),
                    radius = innerRing,
                    center = origin,
                    style = Stroke(width = 1.6.dp.toPx())
                )
            }
        }

        // 8. Razor-thin inset dual-bevel crystal refraction edge (gives genuine physical glass thickness)
        val insetPx = 1.6.dp.toPx()
        if (w > insetPx * 4f && h > insetPx * 4f) {
            val innerCr = (cr - insetPx).coerceAtLeast(2f)
            val innerBevelAlpha = when {
                isHighlighted -> 0.42f
                isSelected -> 0.28f
                else -> 0.20f * damp
            }
            drawRoundRect(
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color.White.copy(alpha = innerBevelAlpha),
                        Color.Transparent,
                        palette.secondary.copy(alpha = innerBevelAlpha * 0.55f),
                        Color.White.copy(alpha = innerBevelAlpha * 0.72f)
                    )
                ),
                topLeft = Offset(insetPx, insetPx),
                size = Size(w - insetPx * 2f, h - insetPx * 2f),
                cornerRadius = CornerRadius(innerCr, innerCr),
                style = Stroke(width = 0.7.dp.toPx())
            )
        }
    }
}

/**
 * Circular liquid-crystal lens refraction & touch-originating glossy ripple renderer
 * for player OSD transport buttons and circular glass controls.
 */
fun DrawScope.drawCircleCrystalRefraction(
    accentColor: Color,
    focusProgress: Float,
    isHighlighted: Boolean,
    isActive: Boolean,
    pressProgress: Float,
    rippleOrigin: Offset,
    rippleProgress: Float,
    rippleAlpha: Float,
    qualityMode: CrystalQualityMode = CrystalQualityMode.BALANCED
) {
    val w = size.width
    val h = size.height
    if (w <= 1f || h <= 1f) return
    val cr = minOf(w, h) * 0.5f
    val hasActiveRipple = rippleAlpha > 0.01f && rippleProgress > 0.01f
    // Use zero-allocation lean crystal orb pass for LITE and BALANCED modes
    val useLeanPath = qualityMode != CrystalQualityMode.VIVID

    if (useLeanPath) {
        // Draw subtle accent illumination when focused/active without allocating brushes
        if (focusProgress > 0.01f) {
            drawCircle(
                color = accentColor,
                radius = cr,
                alpha = (0.14f * focusProgress).coerceAtMost(0.24f)
            )
        }
        // Draw upper studio lens glaze with pre-allocated unit gradient brush
        val glazeAlpha = if (isHighlighted) 0.28f else if (isActive) 0.17f else 0.12f
        drawRoundRect(
            brush = CRYSTAL_LEAN_LENS_GLAZE_UNIT_BRUSH,
            topLeft = Offset.Zero,
            size = Size(w, h * 0.48f),
            cornerRadius = CornerRadius(cr, cr),
            alpha = glazeAlpha
        )
        // Draw circular inset rim bevel
        val inset = 1.5.dp.toPx()
        if (w > inset * 4f) {
            val innerR = (cr - inset).coerceAtLeast(2f)
            drawRoundRect(
                color = Color.White.copy(alpha = if (isHighlighted) 0.40f else 0.18f),
                topLeft = Offset(inset, inset),
                size = Size(w - inset * 2f, h - inset * 2f),
                cornerRadius = CornerRadius(innerR, innerR),
                style = Stroke(width = 0.65.dp.toPx())
            )
        }
        // Draw press ripple ring inside circle bounds
        if (hasActiveRipple) {
            val origin = if (rippleOrigin == Offset.Unspecified) Offset(w * 0.5f, h * 0.5f)
            else Offset(rippleOrigin.x.coerceIn(0f, w), rippleOrigin.y.coerceIn(0f, h))
            val curR = (minOf(w, h) * 0.5f) * rippleProgress
            drawCircle(
                color = Color.White.copy(alpha = 0.42f * rippleAlpha.coerceIn(0f, 1f)),
                radius = curR,
                center = origin,
                style = Stroke(width = 2.4.dp.toPx())
            )
        }
        return
    }

    // Reuse thread-local Path for full VIVID circular lens clipping
    val clipCircle = CRYSTAL_REUSABLE_CLIP_PATH.get()!!.apply {
        rewind()
        addRoundRect(RoundRect(0f, 0f, w, h, CornerRadius(cr, cr)))
    }
    clipPath(clipCircle) {
        // 1. Diagonal prismatic caustic inside the crystal lens orb
        val causticAlpha = when {
            isHighlighted -> 0.24f
            isActive -> 0.14f
            else -> 0.085f
        } + (pressProgress * 0.07f)
        drawRect(
            brush = Brush.linearGradient(
                colors = listOf(
                    Color.Transparent,
                    Color.White.copy(alpha = causticAlpha * 0.65f),
                    accentColor.copy(alpha = causticAlpha),
                    Color.Transparent
                ),
                start = Offset(w * 0.85f, 0f),
                end = Offset(w * 0.15f, h)
            )
        )

        // 2. Upper lens studio glaze
        val glazeAlpha = when {
            isHighlighted -> 0.32f
            isActive -> 0.18f
            else -> 0.13f
        } + (pressProgress * 0.08f)
        drawRoundRect(
            brush = Brush.verticalGradient(
                colors = listOf(
                    Color.White.copy(alpha = glazeAlpha),
                    Color.White.copy(alpha = glazeAlpha * 0.28f),
                    Color.Transparent
                ),
                startY = 0f,
                endY = h * 0.50f
            ),
            topLeft = Offset.Zero,
            size = Size(w, h * 0.50f),
            cornerRadius = CornerRadius(cr, cr)
        )

        // 3. Dynamic specular sweep driven by focus/press
        val sweep = (focusProgress * 0.72f + pressProgress * 0.28f).coerceIn(0f, 1f)
        if (sweep > 0.01f) {
            val sx = -w * 0.3f + (w * 1.3f * sweep)
            val bw = (w * 0.55f).coerceAtLeast(18.dp.toPx())
            drawRect(
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color.Transparent,
                        Color.White.copy(alpha = 0.26f * sweep),
                        accentColor.copy(alpha = 0.16f * sweep),
                        Color.Transparent
                    ),
                    start = Offset(sx - bw * 0.5f, 0f),
                    end = Offset(sx + bw * 0.5f, h)
                )
            )
        }

        // 4. Touch/OK liquid-crystal glossy ripple wave
        if (rippleAlpha > 0.01f && rippleProgress > 0.01f) {
            val origin = if (rippleOrigin == Offset.Unspecified) {
                Offset(w * 0.5f, h * 0.5f)
            } else {
                Offset(rippleOrigin.x.coerceIn(0f, w), rippleOrigin.y.coerceIn(0f, h))
            }
            val maxR = maxOf(
                hypot(origin.x, origin.y),
                hypot(w - origin.x, origin.y),
                hypot(origin.x, h - origin.y),
                hypot(w - origin.x, h - origin.y)
            ).coerceAtLeast(12f)
            val curR = maxR * rippleProgress
            val a = rippleAlpha.coerceIn(0f, 1f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color.White.copy(alpha = 0.30f * a),
                        accentColor.copy(alpha = 0.24f * a),
                        Color.Transparent
                    ),
                    center = origin,
                    radius = curR.coerceAtLeast(1f)
                ),
                radius = curR,
                center = origin
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.54f * a),
                radius = curR,
                center = origin,
                style = Stroke(width = 3.dp.toPx())
            )
        }

        // 5. Inset optical bevel ring
        val inset = 1.5.dp.toPx()
        if (w > inset * 4f) {
            val innerR = (cr - inset).coerceAtLeast(2f)
            val bevelAlpha = if (isHighlighted) 0.46f else if (isActive) 0.30f else 0.20f
            drawRoundRect(
                brush = Brush.linearGradient(
                    listOf(
                        Color.White.copy(alpha = bevelAlpha),
                        Color.Transparent,
                        accentColor.copy(alpha = bevelAlpha * 0.55f),
                        Color.White.copy(alpha = bevelAlpha * 0.7f)
                    )
                ),
                topLeft = Offset(inset, inset),
                size = Size(w - inset * 2f, h - inset * 2f),
                cornerRadius = CornerRadius(innerR, innerR),
                style = Stroke(width = 0.65.dp.toPx())
            )
        }
    }
}

/**
 * High-contrast translucent smoked-crystal glass plate placed behind foreground text containers so
 * titles, captions, and HUD labels remain crystal-clear over aurora artwork without GPU blur stalls.
 */
@Composable
fun CrystalFrostedTextPlate(
    palette: NexusPalette,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = LocalNexusTokens.current.radiusLg,
    blurRadius: Dp = 0.dp,
    content: @Composable BoxScope.() -> Unit
) {
    val shape = remember(cornerRadius) { RoundedCornerShape(cornerRadius) }
    val qualityMode = LocalCrystalQualityMode.current
    val plateAlpha = when {
        palette.oledBlackMode -> 0.86f
        qualityMode == CrystalQualityMode.LITE -> 0.82f
        else -> 0.78f
    }
    val bottomAlpha = when {
        palette.oledBlackMode -> 0.90f
        qualityMode == CrystalQualityMode.LITE -> 0.87f
        else -> 0.84f
    }
    val sheenAlpha = if (palette.oledBlackMode) 0.08f else 0.13f
    Box(modifier = modifier.clip(shape)) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(
                    Brush.linearGradient(
                        listOf(
                            palette.cardSurfaceBase.copy(alpha = plateAlpha),
                            palette.bgBottom.copy(alpha = bottomAlpha)
                        )
                    )
                )
                .drawWithCache {
                    val cr = cornerRadius.toPx()
                    val sheenH = (size.height * 0.26f).coerceIn(10.dp.toPx(), 32.dp.toPx())
                    val sheenBrush = Brush.verticalGradient(
                        colors = listOf(Color.White.copy(alpha = sheenAlpha), Color.Transparent),
                        startY = 0f,
                        endY = sheenH
                    )
                    onDrawBehind {
                        drawRoundRect(
                            brush = sheenBrush,
                            topLeft = Offset.Zero,
                            size = Size(size.width, sheenH),
                            cornerRadius = CornerRadius(cr, cr)
                        )
                    }
                }
        )
        Box(
            modifier = Modifier
                .matchParentSize()
                .border(0.85.dp, palette.crystalPanelBorderBrush, shape)
        )
        content()
    }
}

/**
 * Crisp bottom-anchored dark contrast scrim for card thumbnails and artwork so overlaid text
 * and badges stay 100% readable without adding GPU blur passes.
 */
@Composable
fun CrystalCardTextScrim(
    modifier: Modifier = Modifier,
    strength: Float = 0.86f
) {
    val topDark = Color(0x020508).copy(alpha = (0.14f * strength).coerceIn(0f, 0.35f))
    val midDark = Color(0x03070A).copy(alpha = (0.54f * strength).coerceIn(0f, 0.80f))
    val bottomDark = Color(0x020508).copy(alpha = (0.90f * strength).coerceIn(0f, 0.96f))
    Box(
        modifier = modifier.background(
            Brush.verticalGradient(listOf(Color.Transparent, topDark, midDark, bottomDark))
        )
    )
}

/**
 * Zero-GPU spotlight helper gently dimming unfocused sibling tiles during focus traversal.
 */
fun Modifier.crystalSpotlightDim(dimmed: Boolean): Modifier =
    if (!dimmed) this else this.graphicsLayer { alpha = 0.78f }
