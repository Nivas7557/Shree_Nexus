package tv.shree.nexus.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import tv.shree.nexus.model.NexusThemePreset
import tv.shree.nexus.model.ThemeSurfaceStyle

// Immutable color & glossy gradient palette derived dynamically from theme preset + surface style (Solid vs Multi-Gradient)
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
    val glassSurface: Color = Color(0x14FFFFFF),
    val glassSurfaceElevated: Color = Color(0x22FFFFFF),
    val glassTopHighlight: Color = Color(0x30FFFFFF),
    val glassHairline: Color = Color(0x1EFFFFFF),
    val textPrimary: Color = Color(0xFFF4F8F7),
    val textSecondary: Color = Color(0xFFA8BDB8),
    val textMuted: Color = Color(0xFF6E847F),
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

    // Left navigation rail vertical glass backdrop synchronized with active surface mode
    val railGradient: Brush
        get() = if (isMultiGradient) {
            Brush.verticalGradient(
                colors = listOf(
                    bgTop.copy(alpha = 0.94f),
                    bgMid.copy(alpha = 0.96f),
                    bgBottom.copy(alpha = 0.98f)
                )
            )
        } else {
            Brush.verticalGradient(
                colors = listOf(
                    solidBg.copy(alpha = 0.98f),
                    solidBg.copy(alpha = 0.98f)
                )
            )
        }

    // Compute translucent glossy surface brush based on D-Pad focus, selection state, and surface mode
    fun glossyCardBrush(focused: Boolean, selected: Boolean): Brush = when {
        focused -> if (isMultiGradient) {
            Brush.linearGradient(
                colors = listOf(
                    accent.copy(alpha = 0.26f),
                    secondary.copy(alpha = 0.14f)
                )
            )
        } else {
            Brush.verticalGradient(
                colors = listOf(
                    accent.copy(alpha = 0.22f),
                    accent.copy(alpha = 0.12f)
                )
            )
        }
        selected -> if (isMultiGradient) {
            Brush.linearGradient(
                colors = listOf(
                    accent.copy(alpha = 0.19f),
                    secondary.copy(alpha = 0.08f)
                )
            )
        } else {
            Brush.verticalGradient(
                colors = listOf(
                    accent.copy(alpha = 0.16f),
                    Color(0x0DFFFFFF)
                )
            )
        }
        else -> Brush.verticalGradient(
            colors = listOf(
                Color(0x16FFFFFF),
                Color(0x09FFFFFF)
            )
        )
    }

    // Compute subtle luminous top-to-bottom border highlight based on focus and selection state
    fun glossyBorderBrush(focused: Boolean, selected: Boolean): Brush = when {
        focused -> if (isMultiGradient) {
            Brush.linearGradient(
                colors = listOf(accent, secondary.copy(alpha = 0.72f))
            )
        } else {
            Brush.verticalGradient(
                colors = listOf(accent, accent.copy(alpha = 0.55f))
            )
        }
        selected -> Brush.verticalGradient(
            colors = listOf(accent.copy(alpha = 0.55f), Color(0x18FFFFFF))
        )
        else -> Brush.verticalGradient(
            colors = listOf(Color(0x28FFFFFF), Color(0x08FFFFFF))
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

// GPU-accelerated Glossy Glass TV Focus Modifier (uses graphicsLayer to avoid layout recomposition jank)
fun Modifier.tvGlassFocusable(
    palette: NexusPalette,
    isSelected: Boolean = false,
    cornerRadius: Dp = 14.dp,
    borderlessWhenIdle: Boolean = false,
    scaleOnFocus: Float = 1.025f,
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
            width = if (isFocused) 1.5.dp else 0.75.dp,
            brush = palette.glossyBorderBrush(isFocused, isSelected),
            shape = shape
        )
    } else {
        baseModifier
    }

    bordered
        .onFocusChanged { state ->
            isFocused = state.isFocused
            onFocusStateChanged?.invoke(state.isFocused)
        }
        .focusable()
        .clickable { onClick() }
}

// GPU-accelerated circular translucent glass focus modifier used for Cinema Video Player controls
fun Modifier.cinemaCircleFocusable(
    accentColor: Color,
    isActive: Boolean = false,
    onClick: () -> Unit
): Modifier = composed {
    var isFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (isFocused) 1.12f else 1f,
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
                isFocused -> accentColor.copy(alpha = 0.34f)
                isActive -> accentColor.copy(alpha = 0.24f)
                else -> Color(0x66000000)
            },
            shape = shape
        )
        .border(
            width = if (isFocused) 1.8.dp else 0.8.dp,
            color = if (isFocused) accentColor else Color(0x38FFFFFF),
            shape = shape
        )
        .onFocusChanged { isFocused = it.isFocused }
        .focusable()
        .clickable { onClick() }
}
