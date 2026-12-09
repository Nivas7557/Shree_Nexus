package tv.shree.nexus.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import tv.shree.nexus.model.NexusThemePreset
import tv.shree.nexus.model.ThemeSurfaceStyle
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

// Immutable color & glossy shining-rim glass palette derived dynamically from theme preset + surface style
@Immutable
data class NexusPalette(
    val bgTop: Color,
    val bgMid: Color,
    val bgBottom: Color,
    val solidBg: Color,
    val glow: Color,
    val tertiaryGlow: Color,
    val accent: Color,
    val secondary: Color,
    val isMultiGradient: Boolean = true,
    val glassSurface: Color = Color(0x0AFFFFFF),
    val glassSurfaceElevated: Color = Color(0x14FFFFFF),
    val glassTopHighlight: Color = Color(0x45FFFFFF),
    val glassHairline: Color = Color(0x28FFFFFF),
    val textPrimary: Color = Color(0xFFF4F8F7),
    val textSecondary: Color = Color(0xFFB4C8C3),
    val textMuted: Color = Color(0xFF7A918B),
    val danger: Color = Color(0xFFFF5E6C)
) {
    // Full-screen low-strain backdrop: rich 3-stop diagonal aurora gradient OR clean pure solid obsidian glass
    val rootGradient: Brush
        get() = if (isMultiGradient) {
            Brush.linearGradient(
                colors = listOf(bgTop, bgMid, bgBottom)
            )
        } else {
            Brush.verticalGradient(
                colors = listOf(solidBg, solidBg)
            )
        }

    // Transparent rail backdrop so the left menu floats seamlessly on the aurora canvas (zero dark panel block)
    val railGradient: Brush
        get() = Brush.verticalGradient(
            colors = listOf(Color.Transparent, Color.Transparent)
        )

    // Ultra-sheer glossy fill: transparent when idle, feather-light crystal sheen when selected/focused (no opaque box look)
    fun glossyCardBrush(focused: Boolean, selected: Boolean): Brush = when {
        focused -> Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.16f),
                accent.copy(alpha = 0.22f),
                secondary.copy(alpha = 0.11f)
            )
        )
        selected -> Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.075f),
                accent.copy(alpha = 0.095f),
                Color.Transparent
            )
        )
        else -> Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.035f),
                Color.Transparent
            )
        )
    }

    // Glossy shining glass rim highlight (specular top-left gleam + luminous accent sheen around every button)
    fun glossyBorderBrush(focused: Boolean, selected: Boolean): Brush = when {
        focused -> Brush.linearGradient(
            colors = listOf(
                Color.White,
                accent,
                secondary,
                Color.White.copy(alpha = 0.80f)
            )
        )
        selected -> Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.78f),
                accent.copy(alpha = 0.88f),
                secondary.copy(alpha = 0.62f),
                Color.White.copy(alpha = 0.30f)
            )
        )
        else -> Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.38f),
                accent.copy(alpha = 0.22f),
                Color.White.copy(alpha = 0.09f),
                secondary.copy(alpha = 0.24f)
            )
        )
    }
}

// Convert a persisted NexusThemePreset + ThemeSurfaceStyle into a Compose NexusPalette
fun NexusThemePreset.toPalette(
    surfaceStyle: ThemeSurfaceStyle = ThemeSurfaceStyle.AURORA_GRADIENT
): NexusPalette = NexusPalette(
    bgTop = Color(bgTopHex),
    bgMid = Color(bgMidHex),
    bgBottom = Color(bgBottomHex),
    solidBg = Color(solidBgHex),
    glow = Color(glowHex),
    tertiaryGlow = Color(tertiaryGlowHex),
    accent = Color(accentHex),
    secondary = Color(secondaryHex),
    isMultiGradient = surfaceStyle == ThemeSurfaceStyle.AURORA_GRADIENT
)

/**
 * GPU-accelerated Glossy Shining-Rim Glass Focus Modifier (single unified focus node for TV D-Pad & Touch):
 * - Spring-physics elevation/scale pop on focus.
 * - Live animated sweeping luminous focus border + soft outer halo that runs ONLY while focused (0 idle CPU/GPU cost).
 * - Optional [onLongClick] for TV remote Long-Press OK actions (e.g. instant Live TV Favorites toggle).
 */
fun Modifier.tvGlassFocusable(
    palette: NexusPalette,
    isSelected: Boolean = false,
    cornerRadius: Dp = 14.dp,
    borderlessWhenIdle: Boolean = false,
    scaleOnFocus: Float = 1.038f,
    onFocusStateChanged: ((Boolean) -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit
): Modifier = composed {
    var isFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (isFocused) scaleOnFocus else 1f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 420f),
        label = "tvGlassSpringScale"
    )

    // Focus-only border shimmer loop: starts smoothly on focus, stops immediately on blur (zero idle cost!)
    val shimmerPhase = remember { Animatable(0f) }
    LaunchedEffect(isFocused) {
        if (isFocused) {
            shimmerPhase.snapTo(0f)
            while (true) {
                shimmerPhase.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = 2400, easing = LinearEasing)
                )
                shimmerPhase.snapTo(0f)
            }
        } else {
            shimmerPhase.snapTo(0f)
        }
    }

    val shape = RoundedCornerShape(cornerRadius)
    val showIdleBorder = isSelected || !borderlessWhenIdle

    val baseModifier = this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .drawWithContent {
            // Subtle luminous outer focus halo behind the card when focused via TV D-Pad
            if (isFocused) {
                val cr = CornerRadius(cornerRadius.toPx(), cornerRadius.toPx())
                drawRoundRect(
                    color = palette.accent.copy(alpha = 0.24f),
                    topLeft = Offset(-2.5.dp.toPx(), -2.5.dp.toPx()),
                    size = Size(size.width + 5.dp.toPx(), size.height + 5.dp.toPx()),
                    cornerRadius = CornerRadius(cr.x + 2.dp.toPx(), cr.y + 2.dp.toPx()),
                    style = Stroke(width = 4.dp.toPx())
                )
            }

            drawContent()

            // Animated rotating specular focus rim drawn crisply on top ONLY while focused
            if (isFocused) {
                val angleRad = shimmerPhase.value * 2.0 * PI
                val dx = cos(angleRad).toFloat()
                val dy = sin(angleRad).toFloat()
                val cx = size.width * 0.5f
                val cy = size.height * 0.5f
                val radius = maxOf(size.width, size.height) * 0.72f
                val animatedBrush = Brush.linearGradient(
                    colors = listOf(
                        Color.White,
                        palette.accent,
                        palette.secondary,
                        Color.White.copy(alpha = 0.85f),
                        palette.accent
                    ),
                    start = Offset(cx - dx * radius, cy - dy * radius),
                    end = Offset(cx + dx * radius, cy + dy * radius)
                )
                val strokePx = 2.1.dp.toPx()
                val inset = strokePx * 0.5f
                val cr = (cornerRadius.toPx() - inset).coerceAtLeast(0f)
                drawRoundRect(
                    brush = animatedBrush,
                    topLeft = Offset(inset, inset),
                    size = Size(size.width - strokePx, size.height - strokePx),
                    cornerRadius = CornerRadius(cr, cr),
                    style = Stroke(width = strokePx)
                )
            }
        }
        .clip(shape)
        .background(
            brush = if (borderlessWhenIdle && !isFocused && !isSelected) {
                Brush.verticalGradient(listOf(Color.Transparent, Color.Transparent))
            } else {
                palette.glossyCardBrush(isFocused, isSelected)
            },
            shape = shape
        )

    val bordered = if (!isFocused && showIdleBorder) {
        baseModifier.border(
            width = if (isSelected) 1.2.dp else 0.85.dp,
            brush = palette.glossyBorderBrush(focused = false, selected = isSelected),
            shape = shape
        )
    } else {
        baseModifier
    }

    bordered.tvSingleFocusClickable(
        onFocusChanged = { focused ->
            isFocused = focused
            onFocusStateChanged?.invoke(focused)
        },
        onLongClick = onLongClick,
        onClick = onClick
    )
}

/**
 * GPU-accelerated circular shining-rim focus modifier used for Cinema Video & Live TV Player controls:
 * - Spring pop scale on D-Pad focus.
 * - Animated rotating luminous border ring + subtle glow active ONLY while focused.
 */
fun Modifier.cinemaCircleFocusable(
    accentColor: Color,
    isActive: Boolean = false,
    onFocusStateChanged: ((Boolean) -> Unit)? = null,
    onClick: () -> Unit
): Modifier = composed {
    var isFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (isFocused) 1.15f else 1f,
        animationSpec = spring(dampingRatio = 0.68f, stiffness = 440f),
        label = "cinemaCircleSpringScale"
    )

    val ringPhase = remember { Animatable(0f) }
    LaunchedEffect(isFocused) {
        if (isFocused) {
            ringPhase.snapTo(0f)
            while (true) {
                ringPhase.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = 2000, easing = LinearEasing)
                )
                ringPhase.snapTo(0f)
            }
        } else {
            ringPhase.snapTo(0f)
        }
    }

    val shape = RoundedCornerShape(50)
    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .drawWithContent {
            if (isFocused) {
                drawCircle(
                    color = accentColor.copy(alpha = 0.28f),
                    radius = (minOf(size.width, size.height) * 0.5f) + 2.5.dp.toPx(),
                    style = Stroke(width = 4.dp.toPx())
                )
            }
            drawContent()
            if (isFocused) {
                val angleRad = ringPhase.value * 2.0 * PI
                val dx = cos(angleRad).toFloat()
                val dy = sin(angleRad).toFloat()
                val cx = size.width * 0.5f
                val cy = size.height * 0.5f
                val r = minOf(size.width, size.height) * 0.5f
                val sweepBrush = Brush.linearGradient(
                    colors = listOf(Color.White, accentColor, Color.White.copy(alpha = 0.85f), accentColor),
                    start = Offset(cx - dx * r, cy - dy * r),
                    end = Offset(cx + dx * r, cy + dy * r)
                )
                drawCircle(
                    brush = sweepBrush,
                    radius = (r - 1.1.dp.toPx()).coerceAtLeast(1f),
                    style = Stroke(width = 2.2.dp.toPx())
                )
            }
        }
        .clip(shape)
        .background(
            color = when {
                isFocused -> accentColor.copy(alpha = 0.30f)
                isActive -> accentColor.copy(alpha = 0.16f)
                else -> Color(0x42000000)
            },
            shape = shape
        )
        .then(
            if (!isFocused) {
                Modifier.border(
                    width = if (isActive) 1.25.dp else 0.95.dp,
                    brush = Brush.linearGradient(
                        colors = if (isActive) {
                            listOf(Color.White.copy(alpha = 0.85f), accentColor, Color.White.copy(alpha = 0.55f))
                        } else {
                            listOf(Color.White.copy(alpha = 0.45f), Color.White.copy(alpha = 0.14f), Color.White.copy(alpha = 0.32f))
                        }
                    ),
                    shape = shape
                )
            } else {
                Modifier
            }
        )
        .tvSingleFocusClickable(
            onFocusChanged = { focused ->
                isFocused = focused
                onFocusStateChanged?.invoke(focused)
            },
            onClick = onClick
        )
}
