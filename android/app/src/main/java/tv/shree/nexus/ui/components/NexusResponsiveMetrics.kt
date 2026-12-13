package tv.shree.nexus.ui.components

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Viewport-percentage responsive metrics exposed app-wide via [LocalNexusMetrics].
 * Every panel width, drawer width, row height, spacing, and typography token is derived dynamically
 * from the active screen dimensions (phone, tablet, or 720p/1080p/4K Android TV).
 */
@Immutable
data class NexusResponsiveMetrics(
    val viewportWidth: Dp = 920.dp,
    val viewportHeight: Dp = 480.dp,
    val uiScale: Float = 1f
) {
    // True percentage helpers relative to the active screen width and height
    fun pctW(fraction: Float, min: Dp = 0.dp, max: Dp = Dp.Infinity): Dp =
        (viewportWidth * fraction).coerceIn(min, max)

    fun pctH(fraction: Float, min: Dp = 0.dp, max: Dp = Dp.Infinity): Dp =
        (viewportHeight * fraction).coerceIn(min, max)

    // Percentage-scaled floating drawers, modals, overlays, and bars
    val drawerWidthNarrow: Dp get() = pctW(0.32f, min = 230.dp, max = 340.dp)
    val drawerWidthMedium: Dp get() = pctW(0.36f, min = 260.dp, max = 380.dp)
    val drawerWidthWide: Dp get() = pctW(0.42f, min = 290.dp, max = 450.dp)
    val modalWidth: Dp get() = pctW(0.48f, min = 310.dp, max = 520.dp)

    // Percentage-scaled row heights, control pills, browser bars, and player controls
    val controlPillHeight: Dp get() = pctH(0.072f, min = 30.dp, max = 40.dp)
    val toolbarBtnHeight: Dp get() = pctH(0.080f, min = 34.dp, max = 44.dp)
    val toolbarIconSize: Dp get() = pctH(0.039f, min = 17.dp, max = 23.dp)
    val tabHeight: Dp get() = pctH(0.068f, min = 30.dp, max = 38.dp)
    val playerControlSize: Dp get() = pctH(0.088f, min = 38.dp, max = 50.dp)
    val miniBarHeight: Dp get() = pctH(0.122f, min = 48.dp, max = 64.dp)
    val rowHeightCompact: Dp get() = pctH(0.082f, min = 34.dp, max = 46.dp)
    val rowHeightStandard: Dp get() = pctH(0.098f, min = 40.dp, max = 54.dp)
    val padH: Dp get() = pctW(0.022f, min = 10.dp, max = 24.dp)
    val padV: Dp get() = pctH(0.032f, min = 10.dp, max = 20.dp)
    val gapSm: Dp get() = pctH(0.015f, min = 5.dp, max = 10.dp)
    val gapMd: Dp get() = pctH(0.024f, min = 8.dp, max = 16.dp)

    // Viewport-percentage Browser chrome sizing (auto-scales smoothly across wide phones, tablets, and 720p/1080p/4K TVs)
    val browserTabHeight: Dp get() = pctH(0.056f, min = 24.dp, max = 32.dp)
    val browserControlHeight: Dp get() = pctH(0.052f, min = 22.dp, max = 30.dp)
    val browserNavBtnHeight: Dp get() = pctH(0.064f, min = 28.dp, max = 36.dp)
    val browserNavIconSize: Dp get() = pctH(0.031f, min = 13.dp, max = 18.dp)
    val browserBarPadV: Dp get() = pctH(0.008f, min = 3.dp, max = 6.dp)
    val browserGap: Dp get() = pctW(0.006f, min = 4.dp, max = 7.dp)

    // Percentage-derived typography scale (proportional to screen height)
    val titleSp: TextUnit get() = (viewportHeight.value * 0.044f).coerceIn(17f, 24f).sp
    val headingSp: TextUnit get() = (viewportHeight.value * 0.031f).coerceIn(13f, 18f).sp
    val bodySp: TextUnit get() = (viewportHeight.value * 0.0265f).coerceIn(11f, 15f).sp
    val labelSp: TextUnit get() = (viewportHeight.value * 0.024f).coerceIn(10f, 13.5f).sp
    val captionSp: TextUnit get() = (viewportHeight.value * 0.0215f).coerceIn(9.5f, 12.5f).sp
    val microSp: TextUnit get() = (viewportHeight.value * 0.0195f).coerceIn(8.5f, 11f).sp
}

val LocalNexusMetrics = compositionLocalOf { NexusResponsiveMetrics() }

/**
 * Root viewport-proportional scaler: measures the real screen bounds and provides BOTH
 * a proportionally scaled [LocalDensity] (automatically scaling every .dp/.sp across all screens & overlays)
 * and explicit screen-percentage [LocalNexusMetrics] for panels, drawers, rows, and typography.
 */
@Composable
fun ProvideNexusResponsiveScale(
    content: @Composable () -> Unit
) {
    val baseDensity = LocalDensity.current

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        // Stabilize viewport dimensions so transient 1-24dp system bar or IME inset shifts never trigger root LocalDensity storms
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

        val uiScale = remember(effectiveW, effectiveH) {
            minOf(effectiveW / 920f, effectiveH / 480f).coerceIn(0.76f, 1.38f)
        }

        val scaledDensity = remember(baseDensity, uiScale) {
            Density(
                density = baseDensity.density * uiScale,
                fontScale = baseDensity.fontScale
            )
        }

        val metrics = remember(effectiveW, effectiveH, uiScale) {
            NexusResponsiveMetrics(
                viewportWidth = (effectiveW / uiScale).dp,
                viewportHeight = (effectiveH / uiScale).dp,
                uiScale = uiScale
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
