package tv.shree.nexus.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Unified Design & Focus Tokens synchronized directly with [LocalNexusMetrics].
 * Guarantees every screen, sidebar, focus halo, modal radius, and QR box obeys the same
 * viewport-calibrated responsive scale across TVs, tablets, and mobile devices.
 */
@Immutable
data class NexusDesignTokens(
    // Unified corner radius scale
    val radiusSm: Dp = 8.dp,
    val radiusMd: Dp = 11.dp,
    val radiusLg: Dp = 14.dp,
    val radiusXl: Dp = 18.dp,
    val radiusPill: Dp = 999.dp,

    // Unified layout spacing rhythm
    val spaceXs: Dp = 4.dp,
    val spaceSm: Dp = 8.dp,
    val spaceMd: Dp = 12.dp,
    val spaceLg: Dp = 16.dp,

    // TV Overscan safe padding (viewport-proportional)
    val overscanHorizontal: Dp = 20.dp,
    val overscanVertical: Dp = 12.dp,

    // Sidebar rail reference dimensions
    val sidebarCollapsedWidth: Dp = 66.dp,
    val sidebarItemHeight: Dp = 42.dp,

    // Pixel-sharp 1.0f idle scale with subtle, calm GPU lift on focus (zero jarring pop or downscale blur)
    val idleScaleCard: Float = 1.0f,
    val focusScaleCard: Float = 1.032f,
    val idleScaleCircle: Float = 1.0f,
    val focusScaleCircle: Float = 1.06f,
    val focusBorderWidth: Dp = 1.15.dp,
    val focusHaloWidth: Dp = 2.0.dp,
    val selectedBorderWidth: Dp = 0.75.dp,
    val idleBorderWidth: Dp = 0.75.dp,

    // Smooth, uniform motion timings (ms)
    val animFastMs: Int = 150,
    val animStandardMs: Int = 200,
    val animFadeMs: Int = 180,

    // Dynamic scannable QR card dimensions for TV remote phone-input dialogs
    val qrDisplaySize: Dp = 224.dp,
    val qrQuietZonePadding: Dp = 16.dp
)

val LocalNexusTokens = compositionLocalOf { NexusDesignTokens() }

@Composable
fun ProvideNexusDesignTokens(
    isLeanbackMode: Boolean = false,
    content: @Composable () -> Unit
) {
    val metrics = LocalNexusMetrics.current
    val tokens = remember(isLeanbackMode, metrics.canonicalWidth, metrics.canonicalHeight) {
        NexusDesignTokens(
            radiusSm = metrics.radiusSm,
            radiusMd = metrics.radiusMd,
            radiusLg = metrics.radiusLg,
            radiusXl = metrics.radiusXl,
            radiusPill = metrics.canonicalPctH(0.5f, min = 96.dp, max = 999.dp),
            spaceXs = metrics.gapXs,
            spaceSm = metrics.gapSm,
            spaceMd = metrics.gapMd,
            spaceLg = metrics.gapLg,
            overscanHorizontal = if (isLeanbackMode) metrics.canonicalPctW(0.020f, 16.dp, 24.dp) else 0.dp,
            overscanVertical = if (isLeanbackMode) metrics.canonicalPctH(0.020f, 10.dp, 14.dp) else 0.dp,
            sidebarCollapsedWidth = metrics.canonicalPctW(0.064f, 60.dp, 72.dp),
            sidebarItemHeight = metrics.canonicalPctH(0.074f, 38.dp, 46.dp),
            idleScaleCard = 1.0f,
            focusScaleCard = if (isLeanbackMode) 1.032f else 1.028f,
            idleScaleCircle = 1.0f,
            focusScaleCircle = if (isLeanbackMode) 1.07f else 1.06f,
            focusBorderWidth = metrics.scaledDp(if (isLeanbackMode) 1.25f else 1.05f, min = 0.9f, max = 1.6f),
            focusHaloWidth = metrics.scaledDp(if (isLeanbackMode) 2.2f else 1.8f, min = 1.5f, max = 2.8f),
            selectedBorderWidth = metrics.hairlineWidth,
            idleBorderWidth = metrics.hairlineWidth,
            qrDisplaySize = metrics.qrBoxSize,
            qrQuietZonePadding = metrics.canonicalPctH(0.028f, 14.dp, 20.dp)
        )
    }
    CompositionLocalProvider(LocalNexusTokens provides tokens, content = content)
}
