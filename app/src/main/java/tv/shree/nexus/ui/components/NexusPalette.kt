package tv.shree.nexus.ui.components

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import tv.shree.nexus.model.NexusThemePreset
import tv.shree.nexus.model.ThemeSurfaceStyle
import tv.shree.nexus.model.ThemeVibranceMode

/**
 * Immutable runtime color and jewel-tone dark cinema palette resolved from [NexusThemePreset],
 * [ThemeSurfaceStyle], [ThemeVibranceMode], and OLED Pure Black mode.
 * Pre-computes all card/border brushes once so 60fps Android TV grids allocate zero Brush objects
 * per frame while applying crisp 60-30-10 focus contrast.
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
    val danger: Color = Color(0xFFFF5C72),
    val textPrimary: Color = Color(0xFFFFFFFF),
    val textSecondary: Color = Color(0xFFD6DEE8),
    val textMuted: Color = Color(0xFFA0AEBD),
    val glassHairline: Color = Color(0x18FFFFFF),
    val isMultiGradient: Boolean = true,
    val vibranceMultiplier: Float = 1.0f,
    val oledBlackMode: Boolean = false,
    val rootGradient: Brush
) {
    // Rich dark glass surface base (drops cleanly to near-pure OLED black when OLED mode is active)
    val cardSurfaceBase: Color = if (oledBlackMode) {
        lerp(Color(0xFF040406), accent, (0.045f * vibranceMultiplier).coerceAtMost(0.10f))
    } else {
        lerp(
            lerp(Color(0xFF080A0F), solidBg, 0.85f),
            accent,
            (0.055f * vibranceMultiplier).coerceAtMost(0.12f)
        )
    }

    // Vibrant luminous halo colors for unmistakable 10-foot Android TV focus glow rings
    val focusHaloPrimary: Color = lerp(accent, Color.White, 0.22f)
    val focusHaloSecondary: Color = if (isMultiGradient) {
        lerp(secondary, glow, 0.40f)
    } else {
        lerp(glow, accent, 0.50f)
    }

    // 60-30-10 focused card fill: bold jewel-tone gradient pop against quiet dark resting surfaces
    private val focusedCardBrush: Brush by lazy(LazyThreadSafetyMode.NONE) {
        val v = vibranceMultiplier
        if (isMultiGradient) {
            Brush.linearGradient(
                colors = listOf(
                    lerp(cardSurfaceBase, accent, (0.34f * v).coerceIn(0.20f, 0.56f)).copy(alpha = 0.96f),
                    lerp(cardSurfaceBase, secondary, (0.24f * v).coerceIn(0.14f, 0.42f)).copy(alpha = 0.94f),
                    lerp(bgBottom, glow, (0.20f * v).coerceIn(0.10f, 0.34f)).copy(alpha = 0.97f)
                )
            )
        } else {
            Brush.verticalGradient(
                colors = listOf(
                    lerp(cardSurfaceBase, accent, (0.30f * v).coerceIn(0.18f, 0.50f)).copy(alpha = 0.96f),
                    lerp(cardSurfaceBase, glow, (0.16f * v).coerceIn(0.08f, 0.30f)).copy(alpha = 0.97f)
                )
            )
        }
    }

    // Selected card fill: clean translucent jewel wash separating active items/channels effortlessly
    private val selectedCardBrush: Brush by lazy(LazyThreadSafetyMode.NONE) {
        val v = vibranceMultiplier
        if (isMultiGradient) {
            Brush.linearGradient(
                colors = listOf(
                    lerp(cardSurfaceBase, accent, (0.20f * v).coerceIn(0.12f, 0.34f)).copy(alpha = 0.78f),
                    lerp(cardSurfaceBase, secondary, (0.12f * v).coerceIn(0.06f, 0.24f)).copy(alpha = 0.72f),
                    lerp(bgBottom, cardSurfaceBase, 0.72f).copy(alpha = 0.78f)
                )
            )
        } else {
            Brush.verticalGradient(
                colors = listOf(
                    lerp(cardSurfaceBase, accent, (0.18f * v).coerceIn(0.10f, 0.30f)).copy(alpha = 0.78f),
                    cardSurfaceBase.copy(alpha = 0.80f)
                )
            )
        }
    }

    // Quiet resting dark glass surface so ONLY focused/selected items burst with jewel color
    private val idleCardBrush: Brush by lazy(LazyThreadSafetyMode.NONE) {
        val topAlpha = if (oledBlackMode) 0.34f else 0.42f
        val botAlpha = if (oledBlackMode) 0.46f else 0.54f
        val frostedTop = lerp(cardSurfaceBase, Color.White, 0.045f)
        val deepFloor = if (oledBlackMode) Color(0xFF030304) else lerp(bgBottom, Color(0xFF050608), 0.40f)
        Brush.verticalGradient(
            colors = listOf(
                frostedTop.copy(alpha = topAlpha),
                deepFloor.copy(alpha = botAlpha)
            )
        )
    }

    // Crisp specular jewel-tone focus rim engineered for instant legibility from 10 feet away
    private val focusedBorderBrush: Brush by lazy(LazyThreadSafetyMode.NONE) {
        val v = vibranceMultiplier
        Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = (0.82f * v).coerceIn(0.58f, 0.96f)),
                lerp(Color.White, accent, 0.45f).copy(alpha = (0.90f * v).coerceIn(0.65f, 1.0f)),
                focusHaloSecondary.copy(alpha = (0.72f * v).coerceIn(0.48f, 0.94f)),
                accent.copy(alpha = (0.85f * v).coerceIn(0.60f, 1.0f))
            )
        )
    }

    private val selectedBorderBrush: Brush by lazy(LazyThreadSafetyMode.NONE) {
        Brush.verticalGradient(
            colors = listOf(
                accent.copy(alpha = 0.24f),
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

    fun glossyCardBrush(focused: Boolean, selected: Boolean): Brush = when {
        focused -> focusedCardBrush
        selected -> selectedCardBrush
        else -> idleCardBrush
    }

    fun glossyBorderBrush(focused: Boolean, selected: Boolean): Brush = when {
        focused -> focusedBorderBrush
        selected -> selectedBorderBrush
        else -> idleBorderBrush
    }
}

// Resolve preset + surface style + vibrance mode + OLED pure black mode into a crisp vibrant NexusPalette
fun NexusThemePreset.toPalette(
    surfaceStyle: ThemeSurfaceStyle = ThemeSurfaceStyle.AURORA_GRADIENT,
    vibranceMode: ThemeVibranceMode = ThemeVibranceMode.BALANCED,
    oledBlackMode: Boolean = false
): NexusPalette {
    val rawTop = Color(bgTopHex)
    val rawMid = Color(bgMidHex)
    val rawBottom = Color(bgBottomHex)
    val rawSolid = Color(solidBgHex)
    val glow = Color(glowHex)
    val tertiaryGlow = Color(tertiaryGlowHex)
    val accent = Color(accentHex)
    val secondary = Color(secondaryHex)
    val isMulti = surfaceStyle == ThemeSurfaceStyle.AURORA_GRADIENT
    val v = vibranceMode.multiplier

    // True OLED Pure Black zeroes out the base canvas so jewel accents float dramatically with zero gray haze
    val deepTop = if (oledBlackMode) Color.Black else rawTop
    val deepMid = if (oledBlackMode) Color.Black else rawMid
    val deepBottom = if (oledBlackMode) Color.Black else rawBottom
    val deepSolid = if (oledBlackMode) Color.Black else rawSolid

    val rootGradient = when {
        oledBlackMode -> Brush.verticalGradient(colors = listOf(Color.Black, Color.Black))
        isMulti -> Brush.verticalGradient(colors = listOf(deepTop, deepMid, deepBottom))
        else -> Brush.verticalGradient(
            colors = listOf(deepSolid, lerp(deepSolid, Color.Black, 0.45f))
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
        vibranceMultiplier = v,
        oledBlackMode = oledBlackMode,
        rootGradient = rootGradient
    )
}
