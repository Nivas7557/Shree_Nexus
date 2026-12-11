package tv.shree.nexus.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Pure Reference-Based Single Source of Truth for ShreeNexus UI & Focus Tokens.
 * Updating any radius, spacing, focus scale, glow stroke, sidebar width, or motion timing here
 * propagates automatically across every screen (Live TV, Video Player, File Manager, Browser, Settings).
 */
@Immutable
data class NexusDesignTokens(
    // Unified corner radius scale
    val radiusSm: Dp = 8.dp,
    val radiusMd: Dp = 12.dp,
    val radiusLg: Dp = 15.dp,
    val radiusXl: Dp = 18.dp,

    // Unified layout spacing rhythm
    val spaceXs: Dp = 4.dp,
    val spaceSm: Dp = 8.dp,
    val spaceMd: Dp = 12.dp,
    val spaceLg: Dp = 18.dp,

    // TV Overscan safe padding
    val overscanHorizontal: Dp = 24.dp,
    val overscanVertical: Dp = 14.dp,

    // Sidebar rail reference dimensions (never unmounts/rebuilds items on collapse/expand)
    val sidebarCollapsedWidth: Dp = 68.dp,
    val sidebarItemHeight: Dp = 44.dp,

    // Zero-crop GPU focus zoom tokens: idle tiles rest subtly inset (0.93f) and expand smoothly to 1.0f on focus (+7.5% pop, 0px clipping!)
    val idleScaleCard: Float = 0.93f,
    val focusScaleCard: Float = 1.0f,
    val idleScaleCircle: Float = 0.90f,
    val focusScaleCircle: Float = 1.0f,
    val focusBorderWidth: Dp = 2.dp,
    val focusHaloWidth: Dp = 3.dp,
    val selectedBorderWidth: Dp = 1.15.dp,
    val idleBorderWidth: Dp = 0.8.dp,

    // Crisp, uniform motion timings (ms)
    val animFastMs: Int = 140,
    val animStandardMs: Int = 180,
    val animFadeMs: Int = 160,

    // Large 5-foot scannable QR card dimensions for TV remote phone-input dialogs
    val qrDisplaySize: Dp = 276.dp,
    val qrQuietZonePadding: Dp = 18.dp
)

val LocalNexusTokens = compositionLocalOf { NexusDesignTokens() }

@Composable
fun ProvideNexusDesignTokens(
    isLeanbackMode: Boolean = false,
    content: @Composable () -> Unit
) {
    val tokens = remember(isLeanbackMode) {
        if (isLeanbackMode) {
            NexusDesignTokens(
                idleScaleCard = 0.92f,
                focusScaleCard = 1.0f,
                idleScaleCircle = 0.89f,
                focusScaleCircle = 1.0f,
                focusBorderWidth = 2.2.dp,
                focusHaloWidth = 3.2.dp,
                qrDisplaySize = 296.dp,
                qrQuietZonePadding = 20.dp
            )
        } else {
            NexusDesignTokens()
        }
    }
    CompositionLocalProvider(LocalNexusTokens provides tokens, content = content)
}
