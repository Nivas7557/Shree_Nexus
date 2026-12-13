package tv.shree.nexus.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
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
import androidx.compose.ui.zIndex
import tv.shree.nexus.model.NexusThemePreset
import tv.shree.nexus.model.ThemeSurfaceStyle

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
    val rootGradient: Brush
        get() = if (isMultiGradient) {
            Brush.linearGradient(colors = listOf(bgTop, bgMid, bgBottom))
        } else {
            Brush.verticalGradient(colors = listOf(solidBg, solidBg))
        }

    val railGradient: Brush
        get() = Brush.verticalGradient(colors = listOf(Color.Transparent, Color.Transparent))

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

    fun glossyBorderBrush(focused: Boolean, selected: Boolean): Brush = when {
        focused -> Brush.linearGradient(
            colors = listOf(
                Color.White,
                accent,
                secondary,
                Color.White.copy(alpha = 0.85f)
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
 * Ultra-Light, Butter-Smooth 60fps Glass Focus Modifier driven from [LocalNexusTokens]:
 * - Zero heavy `while(true)` infinite coroutine loops (eliminates D-Pad fast-scroll stutter!).
 * - Instant luminous focus halo + crisp specular gradient rim + gentle spring GPU scale.
 * - Single unified focus + click + long-click target for Android TV D-Pad & Touch.
 */
fun Modifier.tvGlassFocusable(
    palette: NexusPalette,
    isSelected: Boolean = false,
    cornerRadius: Dp = 14.dp,
    borderlessWhenIdle: Boolean = false,
    scaleOnFocus: Float? = null,
    onFocusStateChanged: ((Boolean) -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit
): Modifier = composed {
    val tokens = LocalNexusTokens.current
    var isFocused by remember { mutableStateOf(false) }
    // Zero-crop focus physics: idle rests cleanly inset (e.g. 0.93f) and expands smoothly to 1.0f on focus!
    val focusedScale = (scaleOnFocus ?: tokens.focusScaleCard).coerceAtMost(1.0f)
    val idleScale = if (scaleOnFocus != null && scaleOnFocus < 1.02f) {
        (tokens.idleScaleCard + 0.03f).coerceAtMost(0.97f)
    } else {
        tokens.idleScaleCard
    }
    val scale by animateFloatAsState(
        targetValue = if (isFocused) focusedScale else idleScale,
        animationSpec = spring(dampingRatio = 0.74f, stiffness = 600f),
        label = "tvGlassScale"
    )

    val shape = RoundedCornerShape(cornerRadius)
    val showIdleBorder = isSelected || !borderlessWhenIdle
    val focusedBrush = remember(palette.accent, palette.secondary) {
        palette.glossyBorderBrush(focused = true, selected = false)
    }

    val baseModifier = this
        .zIndex(if (isFocused) 6f else 0f)
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
            cameraDistance = 12f * density
        }
        .drawWithContent {
            drawContent()

            if (isFocused) {
                val haloPx = tokens.focusHaloWidth.toPx()
                val haloInset = haloPx * 0.5f
                val crHalo = (cornerRadius.toPx() - haloInset).coerceAtLeast(0f)
                drawRoundRect(
                    color = palette.accent.copy(alpha = 0.28f),
                    topLeft = Offset(haloInset, haloInset),
                    size = Size(
                        (size.width - haloPx).coerceAtLeast(1f),
                        (size.height - haloPx).coerceAtLeast(1f)
                    ),
                    cornerRadius = CornerRadius(crHalo, crHalo),
                    style = Stroke(width = haloPx)
                )

                val strokePx = tokens.focusBorderWidth.toPx()
                val inset = strokePx * 0.5f
                val cr = (cornerRadius.toPx() - inset).coerceAtLeast(0f)
                drawRoundRect(
                    brush = focusedBrush,
                    topLeft = Offset(inset, inset),
                    size = Size(
                        (size.width - strokePx).coerceAtLeast(1f),
                        (size.height - strokePx).coerceAtLeast(1f)
                    ),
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
            width = if (isSelected) tokens.selectedBorderWidth else tokens.idleBorderWidth,
            brush = palette.glossyBorderBrush(focused = false, selected = isSelected),
            shape = shape
        )
    } else {
        baseModifier
    }

    bordered.tvInteractive(
        onFocusChanged = { focused ->
            isFocused = focused
            onFocusStateChanged?.invoke(focused)
        },
        onLongClick = onLongClick,
        onClick = onClick
    )
}

/**
 * Ultra-Light circular focus modifier for Cinema Player & Modal controls (zero infinite loops).
 */
fun Modifier.cinemaCircleFocusable(
    accentColor: Color,
    isActive: Boolean = false,
    onFocusStateChanged: ((Boolean) -> Unit)? = null,
    onClick: () -> Unit
): Modifier = composed {
    val tokens = LocalNexusTokens.current
    var isFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (isFocused) tokens.focusScaleCircle else tokens.idleScaleCircle,
        animationSpec = spring(dampingRatio = 0.74f, stiffness = 600f),
        label = "cinemaCircleScale"
    )

    val shape = RoundedCornerShape(50)
    val focusRingBrush = remember(accentColor) {
        Brush.linearGradient(listOf(Color.White, accentColor, Color.White.copy(alpha = 0.85f), accentColor))
    }

    this
        .zIndex(if (isFocused) 6f else 0f)
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
            cameraDistance = 12f * density
        }
        .drawWithContent {
            drawContent()
            if (isFocused) {
                val r = minOf(size.width, size.height) * 0.5f
                val haloPx = tokens.focusHaloWidth.toPx()
                drawCircle(
                    color = accentColor.copy(alpha = 0.30f),
                    radius = (r - haloPx * 0.5f).coerceAtLeast(1f),
                    style = Stroke(width = haloPx)
                )
                drawCircle(
                    brush = focusRingBrush,
                    radius = (r - 1.dp.toPx()).coerceAtLeast(1f),
                    style = Stroke(width = tokens.focusBorderWidth.toPx())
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
                    width = if (isActive) tokens.selectedBorderWidth else tokens.idleBorderWidth,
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
        .tvInteractive(
            onFocusChanged = { focused ->
                isFocused = focused
                onFocusStateChanged?.invoke(focused)
            },
            onClick = onClick
        )
}
