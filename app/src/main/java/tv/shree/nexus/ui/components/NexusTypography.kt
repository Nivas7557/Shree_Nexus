package tv.shree.nexus.ui.components

import androidx.compose.material3.Typography
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import tv.shree.nexus.R

/**
 * Bundled Google Font families for ShreeNexus 10-foot TV & Mobile typography:
 * - [NexusDisplayFont] (Outfit): geometric luxury display typeface for hero titles, channel names, and section headers.
 * - [NexusBodyFont] (Plus Jakarta Sans): crisp, high-legibility UI & body font tuned for couch viewing distance.
 * - [NexusMonoFont] (JetBrains Mono): tabular monospace font for latency ms, clock timecodes, build numbers, and storage stats.
 */
val NexusDisplayFont: FontFamily = FontFamily(
    Font(R.font.outfit, FontWeight.Normal),
    Font(R.font.outfit, FontWeight.Medium),
    Font(R.font.outfit, FontWeight.SemiBold),
    Font(R.font.outfit, FontWeight.Bold),
    Font(R.font.outfit, FontWeight.ExtraBold)
)

val NexusBodyFont: FontFamily = FontFamily(
    Font(R.font.plus_jakarta_sans, FontWeight.Normal),
    Font(R.font.plus_jakarta_sans, FontWeight.Medium),
    Font(R.font.plus_jakarta_sans, FontWeight.SemiBold),
    Font(R.font.plus_jakarta_sans, FontWeight.Bold),
    Font(R.font.plus_jakarta_sans, FontWeight.ExtraBold)
)

val NexusMonoFont: FontFamily = FontFamily(
    Font(R.font.jetbrains_mono, FontWeight.Normal),
    Font(R.font.jetbrains_mono, FontWeight.Medium),
    Font(R.font.jetbrains_mono, FontWeight.SemiBold),
    Font(R.font.jetbrains_mono, FontWeight.Bold)
)

// Subtle outer contrast halo ensuring razor-sharp legibility over complex liquid-crystal specular highlights
val NexusTextOuterGlow: Shadow = Shadow(
    color = Color(0xB802070A),
    offset = Offset(0f, 0.8f),
    blurRadius = 5.5f
)

// Soft luminous white/ice outer aura for hero display headings on smoked crystal panels
fun crystalHeadingShadow(accent: Color = Color.White): Shadow = Shadow(
    color = Color(0xD6010508),
    offset = Offset(0f, 1.2f),
    blurRadius = 7.5f
)

// Build Material 3 Typography backed by bundled local fonts + crisp outer-glow legibility halo.
val NexusMaterialTypography: Typography = Typography().let { base ->
    base.copy(
        displayLarge = base.displayLarge.copy(fontFamily = NexusDisplayFont, shadow = NexusTextOuterGlow),
        displayMedium = base.displayMedium.copy(fontFamily = NexusDisplayFont, shadow = NexusTextOuterGlow),
        displaySmall = base.displaySmall.copy(fontFamily = NexusDisplayFont, shadow = NexusTextOuterGlow),
        headlineLarge = base.headlineLarge.copy(fontFamily = NexusDisplayFont, shadow = NexusTextOuterGlow),
        headlineMedium = base.headlineMedium.copy(fontFamily = NexusDisplayFont, shadow = NexusTextOuterGlow),
        headlineSmall = base.headlineSmall.copy(fontFamily = NexusDisplayFont, shadow = NexusTextOuterGlow),
        titleLarge = base.titleLarge.copy(fontFamily = NexusDisplayFont, shadow = NexusTextOuterGlow),
        titleMedium = base.titleMedium.copy(fontFamily = NexusDisplayFont, shadow = NexusTextOuterGlow),
        titleSmall = base.titleSmall.copy(fontFamily = NexusBodyFont, shadow = NexusTextOuterGlow),
        bodyLarge = base.bodyLarge.copy(fontFamily = NexusBodyFont, shadow = NexusTextOuterGlow),
        bodyMedium = base.bodyMedium.copy(fontFamily = NexusBodyFont, shadow = NexusTextOuterGlow),
        bodySmall = base.bodySmall.copy(fontFamily = NexusBodyFont, shadow = NexusTextOuterGlow),
        labelLarge = base.labelLarge.copy(fontFamily = NexusBodyFont, shadow = NexusTextOuterGlow),
        labelMedium = base.labelMedium.copy(fontFamily = NexusBodyFont, shadow = NexusTextOuterGlow),
        labelSmall = base.labelSmall.copy(fontFamily = NexusBodyFont, shadow = NexusTextOuterGlow)
    )
}

// Provide default TextStyle for CompositionLocalProvider(LocalTextStyle) across ShreeNexus root containers.
val NexusDefaultTextStyle: TextStyle = TextStyle(
    fontFamily = NexusBodyFont,
    shadow = NexusTextOuterGlow
)
