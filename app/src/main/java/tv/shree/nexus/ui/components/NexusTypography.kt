package tv.shree.nexus.ui.components

import androidx.compose.material3.Typography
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

// Build Material 3 Typography backed by bundled local fonts so every Text() inherits crisp TV-grade styling automatically.
val NexusMaterialTypography: Typography = Typography().let { base ->
    base.copy(
        displayLarge = base.displayLarge.copy(fontFamily = NexusDisplayFont),
        displayMedium = base.displayMedium.copy(fontFamily = NexusDisplayFont),
        displaySmall = base.displaySmall.copy(fontFamily = NexusDisplayFont),
        headlineLarge = base.headlineLarge.copy(fontFamily = NexusDisplayFont),
        headlineMedium = base.headlineMedium.copy(fontFamily = NexusDisplayFont),
        headlineSmall = base.headlineSmall.copy(fontFamily = NexusDisplayFont),
        titleLarge = base.titleLarge.copy(fontFamily = NexusDisplayFont),
        titleMedium = base.titleMedium.copy(fontFamily = NexusDisplayFont),
        titleSmall = base.titleSmall.copy(fontFamily = NexusBodyFont),
        bodyLarge = base.bodyLarge.copy(fontFamily = NexusBodyFont),
        bodyMedium = base.bodyMedium.copy(fontFamily = NexusBodyFont),
        bodySmall = base.bodySmall.copy(fontFamily = NexusBodyFont),
        labelLarge = base.labelLarge.copy(fontFamily = NexusBodyFont),
        labelMedium = base.labelMedium.copy(fontFamily = NexusBodyFont),
        labelSmall = base.labelSmall.copy(fontFamily = NexusBodyFont)
    )
}

// Provide default TextStyle for CompositionLocalProvider(LocalTextStyle) across ShreeNexus root containers.
val NexusDefaultTextStyle: TextStyle = TextStyle(fontFamily = NexusBodyFont)
