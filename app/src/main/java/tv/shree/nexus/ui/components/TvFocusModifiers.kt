package tv.shree.nexus.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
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
                Color.White.copy(alpha = 0.14f),
                accent.copy(alpha = 0.20f),
                secondary.copy(alpha = 0.09f)
            )
        )
        selected -> Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.07f),
                accent.copy(alpha = 0.09f),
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
                Color.White.copy(alpha = 0.78f)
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

// GPU-accelerated Glossy Shining-Rim Glass Focus Modifier (single unified focus node for TV D-Pad & Touch)
fun Modifier.tvGlassFocusable(
    palette: NexusPalette,
    isSelected: Boolean = false,
    cornerRadius: Dp = 14.dp,
    borderlessWhenIdle: Boolean = false,
    scaleOnFocus: Float = 1.035f,
    onFocusStateChanged: ((Boolean) -> Unit)? = null,
    onClick: () -> Unit
): Modifier = composed {
    var isFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (isFocused) scaleOnFocus else 1f,
        animationSpec = tween(durationMillis = 120, easing = FastOutSlowInEasing),
        label = "tvGlassScale"
    )
    val shape = RoundedCornerShape(cornerRadius)
    val showBorder = isFocused || isSelected || !borderlessWhenIdle

    val baseModifier = this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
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

    val bordered = if (showBorder) {
        baseModifier.border(
            width = when {
                isFocused -> 2.dp
                isSelected -> 1.15.dp
                else -> 0.85.dp
            },
            brush = palette.glossyBorderBrush(isFocused, isSelected),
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
        onClick = onClick
    )
}

// GPU-accelerated circular shining-rim focus modifier used for Cinema Video Player controls (single focus node)
fun Modifier.cinemaCircleFocusable(
    accentColor: Color,
    isActive: Boolean = false,
    onClick: () -> Unit
): Modifier = composed {
    var isFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (isFocused) 1.14f else 1f,
        animationSpec = tween(durationMillis = 110, easing = FastOutSlowInEasing),
        label = "cinemaCircleScale"
    )
    val shape = RoundedCornerShape(50)
    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .clip(shape)
        .background(
            color = when {
                isFocused -> accentColor.copy(alpha = 0.28f)
                isActive -> accentColor.copy(alpha = 0.14f)
                else -> Color(0x38000000)
            },
            shape = shape
        )
        .border(
            width = if (isFocused) 2.dp else 0.95.dp,
            brush = Brush.linearGradient(
                colors = if (isFocused || isActive) {
                    listOf(Color.White, accentColor, Color.White.copy(alpha = 0.65f))
                } else {
                    listOf(Color.White.copy(alpha = 0.45f), Color.White.copy(alpha = 0.14f), Color.White.copy(alpha = 0.32f))
                }
            ),
            shape = shape
        )
        .tvSingleFocusClickable(
            onFocusChanged = { isFocused = it },
            onClick = onClick
        )
}
