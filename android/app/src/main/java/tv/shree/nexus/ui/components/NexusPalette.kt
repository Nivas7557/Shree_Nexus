package tv.shree.nexus.ui.components

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import tv.shree.nexus.model.NexusThemePreset
import tv.shree.nexus.model.ThemeSurfaceStyle

/**
 * Immutable runtime color and glass-surface palette resolved from [NexusThemePreset]
 * and [ThemeSurfaceStyle]. Pre-computes gradients so Compose frames stay allocation-light.
 */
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
    val danger: Color = Color(0xFFFF5E7E),
    val textPrimary: Color = Color(0xFFF3F8F6),
    val textSecondary: Color = Color(0xC2DDEAE5),
    val textMuted: Color = Color(0x88B7CCC4),
    val glassHairline: Color = Color(0x28FFFFFF),
    val isMultiGradient: Boolean = true,
    val rootGradient: Brush
) {
    // Lazy-cached card background brushes eliminating per-frame Brush allocations across 60fps TV grids
    private val focusedCardBrush: Brush by lazy(LazyThreadSafetyMode.NONE) {
        if (isMultiGradient) {
            Brush.verticalGradient(
                colors = listOf(
                    accent.copy(alpha = 0.28f),
                    secondary.copy(alpha = 0.14f),
                    bgTop.copy(alpha = 0.86f)
                )
            )
        } else {
            Brush.verticalGradient(
                colors = listOf(
                    accent.copy(alpha = 0.24f),
                    solidBg.copy(alpha = 0.94f)
                )
            )
        }
    }

    private val selectedCardBrush: Brush by lazy(LazyThreadSafetyMode.NONE) {
        if (isMultiGradient) {
            Brush.verticalGradient(
                colors = listOf(
                    accent.copy(alpha = 0.20f),
                    bgTop.copy(alpha = 0.74f),
                    bgMid.copy(alpha = 0.82f)
                )
            )
        } else {
            Brush.verticalGradient(
                colors = listOf(
                    accent.copy(alpha = 0.16f),
                    solidBg.copy(alpha = 0.92f)
                )
            )
        }
    }

    private val idleCardBrush: Brush by lazy(LazyThreadSafetyMode.NONE) {
        if (isMultiGradient) {
            Brush.verticalGradient(
                colors = listOf(
                    bgTop.copy(alpha = 0.62f),
                    bgMid.copy(alpha = 0.56f),
                    bgBottom.copy(alpha = 0.76f)
                )
            )
        } else {
            Brush.verticalGradient(
                colors = listOf(
                    solidBg.copy(alpha = 0.86f),
                    solidBg.copy(alpha = 0.94f)
                )
            )
        }
    }

    // Lazy-cached specular border brushes for focused, selected, and resting TV surfaces
    private val focusedBorderBrush: Brush by lazy(LazyThreadSafetyMode.NONE) {
        Brush.linearGradient(
            colors = listOf(
                accent,
                Color.White.copy(alpha = 0.92f),
                secondary.copy(alpha = 0.90f)
            )
        )
    }

    private val selectedBorderBrush: Brush by lazy(LazyThreadSafetyMode.NONE) {
        Brush.linearGradient(
            colors = listOf(
                accent.copy(alpha = 0.82f),
                secondary.copy(alpha = 0.48f)
            )
        )
    }

    private val idleBorderBrush: Brush by lazy(LazyThreadSafetyMode.NONE) {
        Brush.verticalGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.16f),
                glassHairline,
                Color.White.copy(alpha = 0.06f)
            )
        )
    }

    /**
     * Crisp frosted liquid-glass card background brush tuned for 10-foot TV clarity
     * without washed-out whitish fog corners.
     */
    fun glossyCardBrush(focused: Boolean, selected: Boolean): Brush = when {
        focused -> focusedCardBrush
        selected -> selectedCardBrush
        else -> idleCardBrush
    }

    /**
     * Specular glass border brush highlighting focused and active TV elements.
     */
    fun glossyBorderBrush(focused: Boolean, selected: Boolean): Brush = when {
        focused -> focusedBorderBrush
        selected -> selectedBorderBrush
        else -> idleBorderBrush
    }
}

/**
 * Resolves a [NexusThemePreset] and [ThemeSurfaceStyle] into a ready-to-render [NexusPalette].
 */
fun NexusThemePreset.toPalette(
    surfaceStyle: ThemeSurfaceStyle = ThemeSurfaceStyle.AURORA_GRADIENT
): NexusPalette {
    val bgTop = Color(bgTopHex)
    val bgMid = Color(bgMidHex)
    val bgBottom = Color(bgBottomHex)
    val solidBg = Color(solidBgHex)
    val glow = Color(glowHex)
    val tertiaryGlow = Color(tertiaryGlowHex)
    val accent = Color(accentHex)
    val secondary = Color(secondaryHex)
    val isMulti = surfaceStyle == ThemeSurfaceStyle.AURORA_GRADIENT

    val rootGradient = if (isMulti) {
        Brush.verticalGradient(
            colors = listOf(bgTop, bgMid, bgBottom)
        )
    } else {
        Brush.verticalGradient(
            colors = listOf(solidBg, solidBg)
        )
    }

    return NexusPalette(
        bgTop = bgTop,
        bgMid = bgMid,
        bgBottom = bgBottom,
        solidBg = solidBg,
        glow = glow,
        tertiaryGlow = tertiaryGlow,
        accent = accent,
        secondary = secondary,
        isMultiGradient = isMulti,
        rootGradient = rootGradient
    )
}
