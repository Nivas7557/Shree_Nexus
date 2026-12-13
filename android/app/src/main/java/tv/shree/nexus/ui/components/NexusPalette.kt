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
    val textSecondary: Color = Color(0xB8DDEAE5),
    val textMuted: Color = Color(0x80B7CCC4),
    val glassHairline: Color = Color(0x2EFFFFFF),
    val isMultiGradient: Boolean = true,
    val rootGradient: Brush
) {
    /**
     * Glossy frosted glass card background brush tuned for TV 10-foot legibility.
     */
    fun glossyCardBrush(focused: Boolean, selected: Boolean): Brush {
        return when {
            focused -> {
                if (isMultiGradient) {
                    Brush.linearGradient(
                        colors = listOf(
                            accent.copy(alpha = 0.28f),
                            secondary.copy(alpha = 0.16f),
                            bgMid.copy(alpha = 0.88f)
                        )
                    )
                } else {
                    Brush.verticalGradient(
                        colors = listOf(
                            accent.copy(alpha = 0.22f),
                            solidBg.copy(alpha = 0.94f)
                        )
                    )
                }
            }
            selected -> {
                if (isMultiGradient) {
                    Brush.linearGradient(
                        colors = listOf(
                            accent.copy(alpha = 0.18f),
                            bgTop.copy(alpha = 0.78f),
                            bgMid.copy(alpha = 0.82f)
                        )
                    )
                } else {
                    Brush.verticalGradient(
                        colors = listOf(
                            accent.copy(alpha = 0.15f),
                            solidBg.copy(alpha = 0.92f)
                        )
                    )
                }
            }
            else -> {
                if (isMultiGradient) {
                    Brush.linearGradient(
                        colors = listOf(
                            Color.White.copy(alpha = 0.08f),
                            bgTop.copy(alpha = 0.56f),
                            bgBottom.copy(alpha = 0.72f)
                        )
                    )
                } else {
                    Brush.verticalGradient(
                        colors = listOf(
                            Color.White.copy(alpha = 0.055f),
                            solidBg.copy(alpha = 0.88f)
                        )
                    )
                }
            }
        }
    }

    /**
     * Specular glass border brush highlighting focused and active TV elements.
     */
    fun glossyBorderBrush(focused: Boolean, selected: Boolean): Brush {
        return when {
            focused -> Brush.linearGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.92f),
                    accent,
                    secondary.copy(alpha = 0.88f)
                )
            )
            selected -> Brush.linearGradient(
                colors = listOf(
                    accent.copy(alpha = 0.80f),
                    secondary.copy(alpha = 0.45f)
                )
            )
            else -> Brush.linearGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.20f),
                    glassHairline,
                    Color.White.copy(alpha = 0.06f)
                )
            )
        }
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
