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
    // Deep cinema surface base blended from obsidian black + theme solidBg so cards separate cleanly from backdrop
    val cardSurfaceBase: Color = lerp(Color(0xFF0A0F12), solidBg, 0.38f)

    // Lazy-cached luminous focused card fill (vibrant high-contrast gradient wash so D-Pad focus pops immediately while keeping inner white & accent text crisp)
    private val focusedCardBrush: Brush by lazy(LazyThreadSafetyMode.NONE) {
        if (isMultiGradient) {
            Brush.linearGradient(
                colors = listOf(
                    lerp(cardSurfaceBase, accent, 0.42f).copy(alpha = 0.96f),
                    lerp(cardSurfaceBase, secondary, 0.30f).copy(alpha = 0.94f),
                    lerp(cardSurfaceBase, accent, 0.22f).copy(alpha = 0.97f)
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

    // Lazy-cached selected card fill (calm subtle tint WITHOUT loud focus brightness so active tabs never look like the D-Pad cursor)
    private val selectedCardBrush: Brush by lazy(LazyThreadSafetyMode.NONE) {
        if (isMultiGradient) {
            Brush.linearGradient(
                colors = listOf(
                    lerp(cardSurfaceBase, accent, 0.13f).copy(alpha = 0.86f),
                    cardSurfaceBase.copy(alpha = 0.88f)
                )
            )
        } else {
            Brush.verticalGradient(
                colors = listOf(
                    lerp(cardSurfaceBase, accent, 0.11f).copy(alpha = 0.88f),
                    cardSurfaceBase.copy(alpha = 0.92f)
                )
            )
        }
    }

    // Lazy-cached dark obsidian resting card fill so thumbnails and white typography pop on TV screens
    private val idleCardBrush: Brush by lazy(LazyThreadSafetyMode.NONE) {
        if (isMultiGradient) {
            Brush.verticalGradient(
                colors = listOf(
                    cardSurfaceBase.copy(alpha = 0.78f),
                    Color(0xFF070B0D).copy(alpha = 0.84f)
                )
            )
        } else {
            Brush.verticalGradient(
                colors = listOf(
                    cardSurfaceBase.copy(alpha = 0.88f),
                    Color(0xFF06090B).copy(alpha = 0.93f)
                )
            )
        }
    }

    // Lazy-cached specular border brushes:
    // - Focused: delicate luminous glass edge (no heavy wireframe ring)
    // - Selected (unfocused): neutral whisper hairline so active options never look like the D-Pad cursor
    private val focusedBorderBrush: Brush by lazy(LazyThreadSafetyMode.NONE) {
        Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.62f),
                lerp(Color.White, accent, 0.55f).copy(alpha = 0.42f),
                secondary.copy(alpha = 0.36f)
            )
        )
    }

    private val selectedBorderBrush: Brush by lazy(LazyThreadSafetyMode.NONE) {
        Brush.verticalGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.11f),
                Color.White.copy(alpha = 0.04f)
            )
        )
    }

    private val idleBorderBrush: Brush by lazy(LazyThreadSafetyMode.NONE) {
        Brush.verticalGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.10f),
                Color.White.copy(alpha = 0.04f)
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

// Resolve a NexusThemePreset and ThemeSurfaceStyle into a cinema-contrast NexusPalette
fun NexusThemePreset.toPalette(
    surfaceStyle: ThemeSurfaceStyle = ThemeSurfaceStyle.AURORA_GRADIENT
): NexusPalette {
    val rawTop = Color(bgTopHex)
    val rawMid = Color(bgMidHex)
    val rawBottom = Color(bgBottomHex)
    val rawSolid = Color(solidBgHex)
    // Deepen backdrop into luxury obsidian-cinema tone so TV gamma never washes screens into flat glare
    val deepTop = lerp(Color(0xFF05080A), rawTop, 0.68f)
    val deepMid = lerp(Color(0xFF060A0D), rawMid, 0.56f)
    val deepBottom = lerp(Color(0xFF030507), rawBottom, 0.52f)
    val deepSolid = lerp(Color(0xFF05080A), rawSolid, 0.62f)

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
            colors = listOf(deepSolid, Color(0xFF040608))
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
