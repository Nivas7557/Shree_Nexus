package tv.shree.nexus.ui.components

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import tv.shree.nexus.model.NexusThemePreset
import tv.shree.nexus.model.ThemeSurfaceStyle

/**
 * Immutable runtime color and cinema obsidian glass palette resolved from [NexusThemePreset]
 * and [ThemeSurfaceStyle]. Pre-computes all card/border brushes once so 60fps Android TV
 * grids allocate zero Brush objects per frame while delivering crisp dark-cinema contrast.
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
    val danger: Color = Color(0xFFE07A82),
    val textPrimary: Color = Color(0xFFF2F4F2),
    val textSecondary: Color = Color(0xC2C9D3CE),
    val textMuted: Color = Color(0x8A93A09B),
    val glassHairline: Color = Color(0x10FFFFFF),
    val isMultiGradient: Boolean = true,
    val rootGradient: Brush
) {
    // Calm tinted organic surface base blended gently from theme solidBg + subtle accent warmth
    val cardSurfaceBase: Color = lerp(
        lerp(Color(0xFF0D1113), solidBg, 0.80f),
        accent,
        0.045f
    )

    // Softened halo colors for restrained, restful Android TV focus glow rings
    val focusHaloPrimary: Color = lerp(accent, Color.White, 0.18f)
    val focusHaloSecondary: Color = if (isMultiGradient) lerp(secondary, glow, 0.35f) else lerp(glow, accent, 0.45f)

    // Lazy-cached calm focused card fill (gentle matte sheen clearly visible from 10ft without neon glare)
    private val focusedCardBrush: Brush by lazy(LazyThreadSafetyMode.NONE) {
        if (isMultiGradient) {
            Brush.linearGradient(
                colors = listOf(
                    lerp(cardSurfaceBase, accent, 0.28f).copy(alpha = 0.94f),
                    lerp(cardSurfaceBase, secondary, 0.18f).copy(alpha = 0.92f),
                    lerp(bgBottom, accent, 0.14f).copy(alpha = 0.96f)
                )
            )
        } else {
            Brush.verticalGradient(
                colors = listOf(
                    lerp(cardSurfaceBase, accent, 0.24f).copy(alpha = 0.94f),
                    lerp(cardSurfaceBase, accent, 0.12f).copy(alpha = 0.96f)
                )
            )
        }
    }

    // Lazy-cached selected card fill (subtle tonal tint separating active items/channels calmly)
    private val selectedCardBrush: Brush by lazy(LazyThreadSafetyMode.NONE) {
        if (isMultiGradient) {
            Brush.linearGradient(
                colors = listOf(
                    lerp(cardSurfaceBase, accent, 0.18f).copy(alpha = 0.72f),
                    lerp(cardSurfaceBase, secondary, 0.11f).copy(alpha = 0.66f),
                    lerp(bgBottom, cardSurfaceBase, 0.70f).copy(alpha = 0.74f)
                )
            )
        } else {
            Brush.verticalGradient(
                colors = listOf(
                    lerp(cardSurfaceBase, accent, 0.15f).copy(alpha = 0.74f),
                    cardSurfaceBase.copy(alpha = 0.78f)
                )
            )
        }
    }

    // Lazy-cached open matte-organic wash for resting surfaces so background light flows naturally
    private val idleCardBrush: Brush by lazy(LazyThreadSafetyMode.NONE) {
        val frostedTop = lerp(cardSurfaceBase, Color.White, 0.045f)
        val tintMid = if (isMultiGradient) lerp(cardSurfaceBase, glow, 0.055f) else cardSurfaceBase
        val deepFloor = lerp(bgBottom, Color(0xFF070A0B), 0.35f)
        if (isMultiGradient) {
            Brush.linearGradient(
                colors = listOf(
                    frostedTop.copy(alpha = 0.42f),
                    tintMid.copy(alpha = 0.46f),
                    deepFloor.copy(alpha = 0.52f)
                )
            )
        } else {
            Brush.verticalGradient(
                colors = listOf(
                    frostedTop.copy(alpha = 0.48f),
                    deepFloor.copy(alpha = 0.56f)
                )
            )
        }
    }

    // Lazy-cached soft pearlescent focus ring highlighting active focus calmly without harsh white neon
    private val focusedBorderBrush: Brush by lazy(LazyThreadSafetyMode.NONE) {
        Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.56f),
                lerp(Color.White, accent, 0.58f).copy(alpha = 0.68f),
                focusHaloSecondary.copy(alpha = 0.48f),
                accent.copy(alpha = 0.60f)
            )
        )
    }

    private val selectedBorderBrush: Brush by lazy(LazyThreadSafetyMode.NONE) {
        Brush.verticalGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.10f),
                Color.Transparent
            )
        )
    }

    private val idleBorderBrush: Brush by lazy(LazyThreadSafetyMode.NONE) {
        Brush.verticalGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.06f),
                Color.Transparent
            )
        )
    }

    // Resolve cached organic card background brush for focused, selected, or resting state
    fun glossyCardBrush(focused: Boolean, selected: Boolean): Brush = when {
        focused -> focusedCardBrush
        selected -> selectedCardBrush
        else -> idleCardBrush
    }

    // Resolve cached subtle border brush highlighting active TV focus cleanly
    fun glossyBorderBrush(focused: Boolean, selected: Boolean): Brush = when {
        focused -> focusedBorderBrush
        selected -> selectedBorderBrush
        else -> idleBorderBrush
    }
}

// Resolve a NexusThemePreset and ThemeSurfaceStyle into a serene, low-glare NexusPalette
fun NexusThemePreset.toPalette(
    surfaceStyle: ThemeSurfaceStyle = ThemeSurfaceStyle.AURORA_GRADIENT
): NexusPalette {
    val rawTop = Color(bgTopHex)
    val rawMid = Color(bgMidHex)
    val rawBottom = Color(bgBottomHex)
    val rawSolid = Color(solidBgHex)
    // Preserve calm organic earth/sky undertones anchored on a restful matte dark base
    val deepTop = lerp(Color(0xFF0A0D0E), rawTop, 0.94f)
    val deepMid = lerp(Color(0xFF090C0E), rawMid, 0.92f)
    val deepBottom = lerp(Color(0xFF060809), rawBottom, 0.90f)
    val deepSolid = lerp(Color(0xFF090C0D), rawSolid, 0.94f)

    val glow = Color(glowHex)
    val tertiaryGlow = Color(tertiaryGlowHex)
    val accent = Color(accentHex)
    val secondary = Color(secondaryHex)
    val isMulti = surfaceStyle == ThemeSurfaceStyle.AURORA_GRADIENT

    val rootGradient = if (isMulti) {
        Brush.verticalGradient(
            colors = listOf(deepTop, deepMid, deepBottom)
        )
    } else {
        Brush.verticalGradient(
            colors = listOf(deepSolid, lerp(deepSolid, Color(0xFF07090A), 0.35f))
        )
    }

    return NexusPalette(
        bgTop = deepTop,
        bgMid = deepMid,
        bgBottom = deepBottom,
        solidBg = deepSolid,
        glow = glow,
        tertiaryGlow = tertiaryGlow,
        accent = accent,
        secondary = secondary,
        isMultiGradient = isMulti,
        rootGradient = rootGradient
    )
}
