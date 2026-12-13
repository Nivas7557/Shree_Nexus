package tv.shree.nexus.ui.components

import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Clean viewport form-factor classification derived from real screen dimensions and TV capability.
 */
enum class NexusWindowClass {
    COMPACT_PHONE,
    WIDE_PHONE,
    TABLET,
    TV_LEANBACK
}

/**
 * Unified Viewport-Dynamic Responsive Metrics (Single Source of Truth via [LocalNexusMetrics]).
 *
 * Every panel width, dialog frame, shelf card, grid column count, pill height, icon size,
 * spacing step, corner radius, and typography tier scales smoothly from the calibrated active
 * viewport across compact phones, wide phones, tablets, and 720p/1080p/2K/4K Android TVs.
 */
@Immutable
data class NexusResponsiveMetrics(
    val viewportWidth: Dp = 1024.dp,
    val viewportHeight: Dp = 576.dp,
    val uiScale: Float = 1f,
    val windowClass: NexusWindowClass = NexusWindowClass.TV_LEANBACK,
    val scaledDensity: Density = Density(1f, 1f)
) {
    val isCompact: Boolean get() = windowClass == NexusWindowClass.COMPACT_PHONE
    val isTv: Boolean get() = windowClass == NexusWindowClass.TV_LEANBACK

    // True viewport percentage helpers with safe lower/upper bounds
    fun pctW(fraction: Float, min: Dp = 0.dp, max: Dp = Dp.Infinity): Dp =
        (viewportWidth * fraction).coerceIn(min, max)

    fun pctH(fraction: Float, min: Dp = 0.dp, max: Dp = Dp.Infinity): Dp =
        (viewportHeight * fraction).coerceIn(min, max)

    /**
     * Deterministic responsive column calculator for LazyVerticalGrid across TV, Tablet, and Phone.
     */
    fun gridColumnsFor(
        availableWidth: Dp,
        targetCardWidth: Dp = 200.dp,
        minCols: Int = 2,
        maxCols: Int = 4
    ): Int {
        val w = availableWidth.value.coerceAtLeast(1f)
        val t = targetCardWidth.value.coerceAtLeast(80f)
        return (w / t).toInt().coerceIn(minCols, maxCols)
    }

    // Dynamic dialog & modal bounds (guaranteed to fit cleanly inside any screen without clipping)
    val dialogWidthCompact: Dp get() = pctW(0.42f, min = 290.dp, max = 430.dp)
    val dialogWidthMedium: Dp get() = pctW(0.54f, min = 330.dp, max = 560.dp)
    val dialogWidthWide: Dp get() = pctW(0.76f, min = 380.dp, max = 780.dp)
    val dialogMaxHeight: Dp get() = pctH(0.86f, min = 300.dp, max = 600.dp)
    val qrBoxSize: Dp get() = pctH(0.38f, min = 156.dp, max = 228.dp)

    // Dynamic side drawers, overlays, and Live TV / Video shelves
    val drawerWidthNarrow: Dp get() = pctW(0.30f, min = 230.dp, max = 330.dp)
    val drawerWidthMedium: Dp get() = pctW(0.34f, min = 250.dp, max = 365.dp)
    val drawerWidthWide: Dp get() = pctW(0.40f, min = 280.dp, max = 430.dp)
    val modalWidth: Dp get() = dialogWidthMedium
    val shelfCardWidth: Dp get() = pctW(0.215f, min = 176.dp, max = 234.dp)
    val liveChannelCardWidth: Dp get() = pctW(0.195f, min = 168.dp, max = 216.dp)
    val liveSidePanelWidth: Dp get() = pctW(0.30f, min = 256.dp, max = 336.dp)

    // Dynamic row heights, pills, buttons, and player controls
    val controlPillHeight: Dp get() = pctH(0.064f, min = 28.dp, max = 38.dp)
    val toolbarBtnHeight: Dp get() = pctH(0.070f, min = 32.dp, max = 42.dp)
    val toolbarIconSize: Dp get() = pctH(0.034f, min = 16.dp, max = 21.dp)
    val tabHeight: Dp get() = pctH(0.060f, min = 28.dp, max = 36.dp)
    val playerControlSize: Dp get() = pctH(0.078f, min = 36.dp, max = 46.dp)
    val miniBarHeight: Dp get() = pctH(0.108f, min = 44.dp, max = 58.dp)
    val rowHeightCompact: Dp get() = pctH(0.072f, min = 32.dp, max = 42.dp)
    val rowHeightStandard: Dp get() = pctH(0.086f, min = 38.dp, max = 50.dp)

    // Unified dynamic spacing & corner radius rhythm
    val padH: Dp get() = pctW(0.018f, min = 10.dp, max = 20.dp)
    val padV: Dp get() = pctH(0.024f, min = 8.dp, max = 16.dp)
    val gapXs: Dp get() = pctH(0.008f, min = 4.dp, max = 6.dp)
    val gapSm: Dp get() = pctH(0.013f, min = 6.dp, max = 9.dp)
    val gapMd: Dp get() = pctH(0.020f, min = 9.dp, max = 14.dp)
    val gapLg: Dp get() = pctH(0.028f, min = 12.dp, max = 18.dp)

    val radiusSm: Dp get() = pctH(0.014f, min = 7.dp, max = 9.dp)
    val radiusMd: Dp get() = pctH(0.021f, min = 10.dp, max = 13.dp)
    val radiusLg: Dp get() = pctH(0.026f, min = 13.dp, max = 16.dp)
    val radiusXl: Dp get() = pctH(0.032f, min = 16.dp, max = 20.dp)

    // Dynamic Browser chrome sizing
    val browserTabHeight: Dp get() = pctH(0.050f, min = 24.dp, max = 30.dp)
    val browserControlHeight: Dp get() = pctH(0.048f, min = 22.dp, max = 28.dp)
    val browserNavBtnHeight: Dp get() = pctH(0.058f, min = 28.dp, max = 34.dp)
    val browserNavIconSize: Dp get() = pctH(0.028f, min = 13.dp, max = 17.dp)
    val browserBarPadV: Dp get() = pctH(0.007f, min = 3.dp, max = 5.dp)
    val browserGap: Dp get() = pctW(0.0055f, min = 4.dp, max = 7.dp)

    // Calibrated viewport-proportional typography scale
    val titleSp: TextUnit get() = (viewportHeight.value * 0.036f).coerceIn(16f, 22f).sp
    val headingSp: TextUnit get() = (viewportHeight.value * 0.027f).coerceIn(13f, 17f).sp
    val bodySp: TextUnit get() = (viewportHeight.value * 0.023f).coerceIn(11f, 14f).sp
    val labelSp: TextUnit get() = (viewportHeight.value * 0.021f).coerceIn(10f, 12.5f).sp
    val captionSp: TextUnit get() = (viewportHeight.value * 0.019f).coerceIn(9.5f, 11.5f).sp
    val microSp: TextUnit get() = (viewportHeight.value * 0.017f).coerceIn(8.5f, 10.5f).sp
}

val LocalNexusMetrics = compositionLocalOf { NexusResponsiveMetrics() }

/**
 * Re-applies the calibrated app-wide [LocalDensity] inside Compose [Dialog] windows,
 * which otherwise reset to raw system density and cause visual scale mismatches.
 */
@Composable
fun NexusResponsiveDialogHost(
    content: @Composable () -> Unit
) {
    val metrics = LocalNexusMetrics.current
    CompositionLocalProvider(LocalDensity provides metrics.scaledDensity) {
        content()
    }
}

/**
 * Root calibrated responsive scaler:
 * - Normalizes 720p/1080p/2K/4K Google TV densities cleanly toward a crisp 1024x576dp 10-foot
 *   reference (strictly capped at 0.84x..1.12x — NEVER inflating TV cards/pills by +38%!).
 * - Scales phones & tablets cleanly within 0.78x..1.10x so nothing clips or overflows.
 * - Exposes calibrated [LocalDensity] and [LocalNexusMetrics] to all screens and dialogs.
 */
@Composable
fun ProvideNexusResponsiveScale(
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val baseDensity = LocalDensity.current
    val isHardwareTv = remember(context) {
        val uiMode = context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
        val isTvUi = uiMode?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION
        val hasLeanback = context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
        isTvUi || hasLeanback
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        // Ignore tiny 1-24dp transient IME/system-bar shifts so root LocalDensity never thrashes
        val rawW = maxWidth.value.coerceAtLeast(320f)
        val rawH = maxHeight.value.coerceAtLeast(240f)
        val stableDims = remember { floatArrayOf(rawW, rawH) }
        val effectiveW: Float
        val effectiveH: Float
        if (kotlin.math.abs(rawW - stableDims[0]) >= 24f || kotlin.math.abs(rawH - stableDims[1]) >= 24f) {
            stableDims[0] = rawW
            stableDims[1] = rawH
            effectiveW = rawW
            effectiveH = rawH
        } else {
            effectiveW = stableDims[0]
            effectiveH = stableDims[1]
        }

        val windowClass = remember(effectiveW, effectiveH, isHardwareTv) {
            when {
                isHardwareTv -> NexusWindowClass.TV_LEANBACK
                effectiveW < 640f || effectiveH < 400f -> NexusWindowClass.COMPACT_PHONE
                effectiveH < 480f -> NexusWindowClass.WIDE_PHONE
                else -> NexusWindowClass.TABLET
            }
        }

        val uiScale = remember(effectiveW, effectiveH, windowClass) {
            when (windowClass) {
                // Calibrated 10-foot TV normalization: crisp 1024x576 reference, tight cap prevents bloat on 2K TVs
                NexusWindowClass.TV_LEANBACK ->
                    minOf(effectiveW / 1024f, effectiveH / 576f).coerceIn(0.84f, 1.12f)
                NexusWindowClass.TABLET ->
                    minOf(effectiveW / 1040f, effectiveH / 620f).coerceIn(0.86f, 1.10f)
                NexusWindowClass.WIDE_PHONE ->
                    minOf(effectiveW / 960f, effectiveH / 460f).coerceIn(0.80f, 1.02f)
                NexusWindowClass.COMPACT_PHONE ->
                    minOf(effectiveW / 860f, effectiveH / 440f).coerceIn(0.76f, 0.96f)
            }
        }

        val scaledDensity = remember(baseDensity, uiScale) {
            Density(
                density = baseDensity.density * uiScale,
                fontScale = baseDensity.fontScale.coerceIn(0.85f, 1.15f)
            )
        }

        val metrics = remember(effectiveW, effectiveH, uiScale, windowClass, scaledDensity) {
            NexusResponsiveMetrics(
                viewportWidth = (effectiveW / uiScale).dp,
                viewportHeight = (effectiveH / uiScale).dp,
                uiScale = uiScale,
                windowClass = windowClass,
                scaledDensity = scaledDensity
            )
        }

        CompositionLocalProvider(
            LocalDensity provides scaledDensity,
            LocalNexusMetrics provides metrics
        ) {
            content()
        }
    }
}
