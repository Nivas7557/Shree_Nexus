package tv.shree.nexus.ui.components

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import tv.shree.nexus.model.NexusThemePreset
import tv.shree.nexus.model.ThemeSurfaceStyle
import tv.shree.nexus.model.ThemeVibranceMode

/**
 * Immutable runtime color and liquid-crystal dark cinema palette resolved from [NexusThemePreset],
 * [ThemeSurfaceStyle], [ThemeVibranceMode], and OLED Pure Black mode.
 * Pre-computes all smoked-crystal card fills, diagonal Fresnel specular rim borders, and glass
 * glazes once so 60fps Android TV grids allocate zero Brush objects per frame while preserving
 * crystal-clear text legibility across every screen.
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
    val textSecondary: Color = Color(0xFFF1F6FB),
    val textMuted: Color = Color(0xFFCBD7E3),
    val glassHairline: Color = Color(0x46FFFFFF),
    val isMultiGradient: Boolean = true,
    val vibranceMultiplier: Float = 1.0f,
    val oledBlackMode: Boolean = false,
    val rootGradient: Brush
) {
    // Rich smoked-crystal glass base (dark enough behind white text for effortless 10-foot legibility)
    val cardSurfaceBase: Color = if (oledBlackMode) {
        lerp(Color(0xFF06080A), accent, (0.055f * vibranceMultiplier).coerceAtMost(0.11f))
    } else {
        lerp(
            lerp(Color(0xFF080D11), solidBg, 0.84f),
            accent,
            (0.065f * vibranceMultiplier).coerceAtMost(0.14f)
        )
    }

    // High-luminance readable accent tint for labels over dark frosted glass
    val accentReadable: Color = lerp(accent, Color.White, 0.14f)

    // Vibrant luminous halo colors for unmistakable 10-foot Android TV focus glow rings
    val focusHaloPrimary: Color = lerp(accent, Color.White, 0.28f)
    val focusHaloSecondary: Color = if (isMultiGradient) {
        lerp(secondary, glow, 0.42f)
    } else {
        lerp(glow, accent, 0.50f)
    }

    // 60-30-10 focused crystal prism card fill: glossy specular jewel top + contrast-safe dark floor
    private val focusedCardBrush: Brush by lazy(LazyThreadSafetyMode.NONE) {
        val v = vibranceMultiplier
        if (isMultiGradient) {
            Brush.linearGradient(
                colors = listOf(
                    lerp(lerp(cardSurfaceBase, Color.White, 0.14f), accent, (0.36f * v).coerceIn(0.22f, 0.56f)).copy(alpha = 0.94f),
                    lerp(cardSurfaceBase, secondary, (0.22f * v).coerceIn(0.12f, 0.38f)).copy(alpha = 0.90f),
                    lerp(bgBottom, glow, (0.18f * v).coerceIn(0.08f, 0.30f)).copy(alpha = 0.96f)
                )
            )
        } else {
            Brush.verticalGradient(
                colors = listOf(
                    lerp(lerp(cardSurfaceBase, Color.White, 0.12f), accent, (0.32f * v).coerceIn(0.20f, 0.50f)).copy(alpha = 0.95f),
                    lerp(cardSurfaceBase, glow, (0.16f * v).coerceIn(0.08f, 0.28f)).copy(alpha = 0.96f)
                )
            )
        }
    }

    // Selected crystal card fill: glowing translucent frosted tint with clean dark floor for white/accent text
    private val selectedCardBrush: Brush by lazy(LazyThreadSafetyMode.NONE) {
        val v = vibranceMultiplier
        val frostLift = lerp(cardSurfaceBase, Color.White, 0.09f)
        if (isMultiGradient) {
            Brush.linearGradient(
                colors = listOf(
                    lerp(frostLift, accent, (0.22f * v).coerceIn(0.14f, 0.36f)).copy(alpha = 0.80f),
                    lerp(cardSurfaceBase, secondary, (0.13f * v).coerceIn(0.07f, 0.24f)).copy(alpha = 0.76f),
                    lerp(bgBottom, cardSurfaceBase, 0.72f).copy(alpha = 0.86f)
                )
            )
        } else {
            Brush.verticalGradient(
                colors = listOf(
                    lerp(frostLift, accent, (0.20f * v).coerceIn(0.12f, 0.32f)).copy(alpha = 0.82f),
                    cardSurfaceBase.copy(alpha = 0.88f)
                )
            )
        }
    }

    // Frosted smoked-crystal resting surface: diagonal top light frost + high-contrast optical depth for white text
    private val idleCardBrush: Brush by lazy(LazyThreadSafetyMode.NONE) {
        val topAlpha = if (oledBlackMode) 0.54f else 0.62f
        val midAlpha = if (oledBlackMode) 0.48f else 0.54f
        val botAlpha = if (oledBlackMode) 0.68f else 0.72f
        val frostedTop = lerp(cardSurfaceBase, Color.White, if (oledBlackMode) 0.08f else 0.12f)
        val midTint = lerp(cardSurfaceBase, secondary, if (isMultiGradient) 0.07f else 0.03f)
        val deepFloor = if (oledBlackMode) Color(0xFF040507) else lerp(bgBottom, Color(0xFF05080B), 0.34f)
        Brush.linearGradient(
            colors = listOf(
                frostedTop.copy(alpha = topAlpha),
                midTint.copy(alpha = midAlpha),
                deepFloor.copy(alpha = botAlpha)
            )
        )
    }

    // Elevated frosted crystal pane brush for Settings cards, telemetry pills, and glass side rails
    val crystalPanelBrush: Brush by lazy(LazyThreadSafetyMode.NONE) {
        val topAlpha = if (oledBlackMode) 0.46f else 0.56f
        val midAlpha = if (oledBlackMode) 0.38f else 0.46f
        val botAlpha = if (oledBlackMode) 0.58f else 0.64f
        val frostHighlight = lerp(cardSurfaceBase, Color.White, if (oledBlackMode) 0.07f else 0.11f)
        val midQuartz = lerp(cardSurfaceBase, glow, if (isMultiGradient) 0.06f else 0.03f)
        val deepFloor = if (oledBlackMode) Color(0xFF030406) else lerp(bgBottom, cardSurfaceBase, 0.60f)
        Brush.linearGradient(
            colors = listOf(
                frostHighlight.copy(alpha = topAlpha),
                midQuartz.copy(alpha = midAlpha),
                deepFloor.copy(alpha = botAlpha)
            )
        )
    }

    // Diagonal Fresnel liquid-crystal focus border: crisp corner highlights + luminous accent band
    private val focusedBorderBrush: Brush by lazy(LazyThreadSafetyMode.NONE) {
        val v = vibranceMultiplier
        Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = (0.92f * v).coerceIn(0.75f, 1.0f)),
                lerp(Color.White, accent, 0.38f).copy(alpha = (0.68f * v).coerceIn(0.50f, 0.92f)),
                focusHaloSecondary.copy(alpha = (0.58f * v).coerceIn(0.42f, 0.85f)),
                lerp(Color.White, secondary, 0.35f).copy(alpha = (0.72f * v).coerceIn(0.52f, 0.95f)),
                Color.White.copy(alpha = (0.86f * v).coerceIn(0.68f, 0.98f))
            )
        )
    }

    // Selected crystal rim: distinct jewel corner glint separating active channels/tiles effortlessly
    private val selectedBorderBrush: Brush by lazy(LazyThreadSafetyMode.NONE) {
        val v = vibranceMultiplier
        Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = (0.64f * v).coerceIn(0.46f, 0.82f)),
                accent.copy(alpha = (0.48f * v).coerceIn(0.32f, 0.72f)),
                secondary.copy(alpha = (0.24f * v).coerceIn(0.16f, 0.42f)),
                accent.copy(alpha = (0.42f * v).coerceIn(0.28f, 0.64f)),
                Color.White.copy(alpha = (0.52f * v).coerceIn(0.36f, 0.72f))
            )
        )
    }

    // Resting Fresnel crystal rim: signature white-mist top-left & bottom-right glass refraction edge
    private val idleBorderBrush: Brush by lazy(LazyThreadSafetyMode.NONE) {
        val damp = if (oledBlackMode) 0.72f else 1.0f
        Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.44f * damp),
                lerp(Color.White, secondary, 0.28f).copy(alpha = 0.16f * damp),
                accent.copy(alpha = 0.08f * damp),
                lerp(Color.White, accent, 0.24f).copy(alpha = 0.18f * damp),
                Color.White.copy(alpha = 0.36f * damp)
            )
        )
    }

    // Soft subtle crystal rim for large structural containers & dialogs
    val crystalPanelBorderBrush: Brush by lazy(LazyThreadSafetyMode.NONE) {
        val damp = if (oledBlackMode) 0.76f else 1.0f
        Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.38f * damp),
                Color.White.copy(alpha = 0.12f * damp),
                accent.copy(alpha = 0.14f * damp),
                Color.White.copy(alpha = 0.10f * damp),
                Color.White.copy(alpha = 0.30f * damp)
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
