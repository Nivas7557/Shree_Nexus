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
    val danger: Color = Color(0xFFFF5E7E),
    val textPrimary: Color = Color(0xFFF6FAF8),
    val textSecondary: Color = Color(0xCCDAE6E2),
    val textMuted: Color = Color(0x8EA8BDB6),
    val glassHairline: Color = Color(0x22FFFFFF),
    val isMultiGradient: Boolean = true,
    val rootGradient: Brush
) {
    // Tinted cinema glass base blended strongly from theme solidBg + subtle accent warmth so cards inherit active theme mood
    val cardSurfaceBase: Color = lerp(
        lerp(Color(0xFF0A1016), solidBg, 0.74f),
        accent,
        0.06f
    )

    // Pre-cached halo colors for zero-allocation dual-tone Android TV focus glow rings
    val focusHaloPrimary: Color = lerp(accent, Color.White, 0.24f)
    val focusHaloSecondary: Color = if (isMultiGradient) secondary else lerp(glow, accent, 0.50f)

    // Lazy-cached luminous focused card fill (sculpted diagonal glass sheen so TV focus pops cleanly from 10ft away)
    private val focusedCardBrush: Brush by lazy(LazyThreadSafetyMode.NONE) {
        if (isMultiGradient) {
            Brush.linearGradient(
                colors = listOf(
                    lerp(cardSurfaceBase, accent, 0.52f).copy(alpha = 0.96f),
                    lerp(cardSurfaceBase, secondary, 0.36f).copy(alpha = 0.94f),
                    lerp(bgBottom, accent, 0.26f).copy(alpha = 0.98f)
                )
            )
        } else {
            Brush.verticalGradient(
                colors = listOf(
                    lerp(cardSurfaceBase, accent, 0.44f).copy(alpha = 0.96f),
                    lerp(cardSurfaceBase, accent, 0.24f).copy(alpha = 0.98f)
                )
            )
        }
    }

    // Lazy-cached selected card fill (diagonal crystal wash separating active items/channels smoothly)
    private val selectedCardBrush: Brush by lazy(LazyThreadSafetyMode.NONE) {
        if (isMultiGradient) {
            Brush.linearGradient(
                colors = listOf(
                    lerp(cardSurfaceBase, accent, 0.26f).copy(alpha = 0.84f),
                    lerp(cardSurfaceBase, secondary, 0.16f).copy(alpha = 0.80f),
                    lerp(bgBottom, cardSurfaceBase, 0.65f).copy(alpha = 0.86f)
                )
            )
        } else {
            Brush.verticalGradient(
                colors = listOf(
                    lerp(cardSurfaceBase, accent, 0.20f).copy(alpha = 0.86f),
                    cardSurfaceBase.copy(alpha = 0.90f)
                )
            )
        }
    }

    // Lazy-cached translucent smoked-glass fill for resting cards so aurora light refracts cleanly in Gradient Aura mode
    private val idleCardBrush: Brush by lazy(LazyThreadSafetyMode.NONE) {
        val frostedTop = lerp(cardSurfaceBase, Color.White, 0.06f)
        val tintMid = if (isMultiGradient) lerp(cardSurfaceBase, glow, 0.08f) else cardSurfaceBase
        val deepFloor = lerp(bgBottom, Color(0xFF04070B), 0.48f)
        if (isMultiGradient) {
            Brush.linearGradient(
                colors = listOf(
                    frostedTop.copy(alpha = 0.58f),
                    tintMid.copy(alpha = 0.60f),
                    deepFloor.copy(alpha = 0.70f)
                )
            )
        } else {
            Brush.verticalGradient(
                colors = listOf(
                    frostedTop.copy(alpha = 0.78f),
                    deepFloor.copy(alpha = 0.88f)
                )
            )
        }
    }

    // Lazy-cached jewel-like prismatic focus ring highlighting top-left specular catch and dual-accent shimmer
    private val focusedBorderBrush: Brush by lazy(LazyThreadSafetyMode.NONE) {
        Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.88f),
                lerp(Color.White, accent, 0.46f).copy(alpha = 0.76f),
                focusHaloSecondary.copy(alpha = 0.62f),
                accent.copy(alpha = 0.74f)
            )
        )
    }

    private val selectedBorderBrush: Brush by lazy(LazyThreadSafetyMode.NONE) {
        Brush.verticalGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.16f),
                Color.Transparent
            )
        )
    }

    private val idleBorderBrush: Brush by lazy(LazyThreadSafetyMode.NONE) {
        Brush.verticalGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.10f),
                Color.Transparent
            )
        )
    }

    // Resolve cached cinema glass card background brush for focused, selected, or resting state
    fun glossyCardBrush(focused: Boolean, selected: Boolean): Brush = when {
        focused -> focusedCardBrush
        selected -> selectedCardBrush
        else -> idleCardBrush
    }

    // Resolve cached specular border brush highlighting active TV focus cleanly
    fun glossyBorderBrush(focused: Boolean, selected: Boolean): Brush = when {
        focused -> focusedBorderBrush
        selected -> selectedBorderBrush
        else -> idleBorderBrush
    }
}

// Resolve a NexusThemePreset and ThemeSurfaceStyle into a rich cinema-contrast NexusPalette
fun NexusThemePreset.toPalette(
    surfaceStyle: ThemeSurfaceStyle = ThemeSurfaceStyle.AURORA_GRADIENT
): NexusPalette {
    val rawTop = Color(bgTopHex)
    val rawMid = Color(bgMidHex)
    val rawBottom = Color(bgBottomHex)
    val rawSolid = Color(solidBgHex)
    // Preserve deep chromatic theme identity while anchoring OLED black floor depth
    val deepTop = lerp(Color(0xFF04070C), rawTop, 0.90f)
    val deepMid = lerp(Color(0xFF05080E), rawMid, 0.85f)
    val deepBottom = lerp(Color(0xFF020407), rawBottom, 0.80f)
    val deepSolid = lerp(Color(0xFF05080C), rawSolid, 0.86f)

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
            colors = listOf(deepSolid, lerp(deepSolid, Color(0xFF030508), 0.55f))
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
