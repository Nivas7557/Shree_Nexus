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
        lerp(Color(0xFF080C10), solidBg, 0.72f),
        accent,
        0.045f
    )

    // Lazy-cached luminous focused card fill (high-contrast gradient wash so D-Pad focus pops immediately while keeping typography crisp)
    private val focusedCardBrush: Brush by lazy(LazyThreadSafetyMode.NONE) {
        if (isMultiGradient) {
            Brush.linearGradient(
                colors = listOf(
                    lerp(cardSurfaceBase, accent, 0.44f).copy(alpha = 0.96f),
                    lerp(cardSurfaceBase, secondary, 0.30f).copy(alpha = 0.94f),
                    lerp(cardSurfaceBase, accent, 0.24f).copy(alpha = 0.97f)
                )
            )
        } else {
            Brush.verticalGradient(
                colors = listOf(
                    lerp(cardSurfaceBase, accent, 0.38f).copy(alpha = 0.96f),
                    lerp(cardSurfaceBase, accent, 0.22f).copy(alpha = 0.97f)
                )
            )
        }
    }

    // Lazy-cached selected card fill (calm ambient tint separating active tabs/choices cleanly without loud focus brightness)
    private val selectedCardBrush: Brush by lazy(LazyThreadSafetyMode.NONE) {
        if (isMultiGradient) {
            Brush.linearGradient(
                colors = listOf(
                    lerp(cardSurfaceBase, accent, 0.18f).copy(alpha = 0.86f),
                    lerp(cardSurfaceBase, secondary, 0.10f).copy(alpha = 0.86f)
                )
            )
        } else {
            Brush.verticalGradient(
                colors = listOf(
                    lerp(cardSurfaceBase, accent, 0.15f).copy(alpha = 0.88f),
                    cardSurfaceBase.copy(alpha = 0.92f)
                )
            )
        }
    }

    // Lazy-cached theme-tinted translucent glass fill for resting borderless cards
    private val idleCardBrush: Brush by lazy(LazyThreadSafetyMode.NONE) {
        val deepFloor = lerp(bgBottom, Color(0xFF040709), 0.45f)
        if (isMultiGradient) {
            Brush.verticalGradient(
                colors = listOf(
                    cardSurfaceBase.copy(alpha = 0.72f),
                    deepFloor.copy(alpha = 0.78f)
                )
            )
        } else {
            Brush.verticalGradient(
                colors = listOf(
                    cardSurfaceBase.copy(alpha = 0.86f),
                    deepFloor.copy(alpha = 0.92f)
                )
            )
        }
    }

    // Lazy-cached specular focus rim (subtle neutral whisper when selected, clean glow edge when focused)
    private val focusedBorderBrush: Brush by lazy(LazyThreadSafetyMode.NONE) {
        Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.68f),
                lerp(Color.White, accent, 0.58f).copy(alpha = 0.48f),
                secondary.copy(alpha = 0.40f)
            )
        )
    }

    private val selectedBorderBrush: Brush by lazy(LazyThreadSafetyMode.NONE) {
        Brush.verticalGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.08f),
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
    val deepTop = lerp(Color(0xFF04070B), rawTop, 0.86f)
    val deepMid = lerp(Color(0xFF05080D), rawMid, 0.80f)
    val deepBottom = lerp(Color(0xFF020406), rawBottom, 0.76f)
    val deepSolid = lerp(Color(0xFF05080B), rawSolid, 0.84f)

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
