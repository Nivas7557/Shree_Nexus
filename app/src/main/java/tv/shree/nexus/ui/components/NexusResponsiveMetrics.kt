package tv.shree.nexus.ui.components

import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.view.WindowManager
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import tv.shree.nexus.engine.TvRemoteBridge
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat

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
    val canonicalWidth: Dp = viewportWidth,
    val canonicalHeight: Dp = viewportHeight,
    val uiScale: Float = 1f,
    val userScaleFactor: Float = 1f,
    val windowClass: NexusWindowClass = NexusWindowClass.TV_LEANBACK,
    val scaledDensity: Density = Density(1f, 1f)
) {
    val isCompact: Boolean get() = windowClass == NexusWindowClass.COMPACT_PHONE
    val isTv: Boolean get() = windowClass == NexusWindowClass.TV_LEANBACK

    // Available-space percentage helpers (used to ensure grids/dialogs always fit the current scaled viewport)
    fun pctW(fraction: Float, min: Dp = 0.dp, max: Dp = Dp.Infinity): Dp =
        (viewportWidth * fraction).coerceIn(min, max)

    fun pctH(fraction: Float, min: Dp = 0.dp, max: Dp = Dp.Infinity): Dp =
        (viewportHeight * fraction).coerceIn(min, max)

    // Canonical hardware-normalized percentage helpers so LocalDensity scales UI & fonts uniformly by userScaleFactor
    fun canonicalPctW(fraction: Float, min: Dp = 0.dp, max: Dp = Dp.Infinity): Dp =
        (canonicalWidth * fraction).coerceIn(min, max)

    fun canonicalPctH(fraction: Float, min: Dp = 0.dp, max: Dp = Dp.Infinity): Dp =
        (canonicalHeight * fraction).coerceIn(min, max)

    /**
     * Deterministic responsive column calculator for LazyVerticalGrid across TV, Tablet, and Phone.
     * Uses actual scaled [availableWidth] so increasing display scale smoothly shows fewer, larger cards.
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

    // Dynamic dialog & modal bounds: sized from canonical proportions, clamped strictly inside current scaled viewport
    val dialogWidthCompact: Dp
        get() = canonicalPctW(0.42f, min = 280.dp, max = 420.dp)
            .coerceAtMost((viewportWidth - 24.dp).coerceAtLeast(240.dp))
    val dialogWidthMedium: Dp
        get() = canonicalPctW(0.54f, min = 320.dp, max = 560.dp)
            .coerceAtMost((viewportWidth - 24.dp).coerceAtLeast(260.dp))
    val dialogWidthWide: Dp
        get() = canonicalPctW(0.76f, min = 360.dp, max = 780.dp)
            .coerceAtMost((viewportWidth - 24.dp).coerceAtLeast(280.dp))
    val dialogMaxHeight: Dp
        get() = canonicalPctH(0.86f, min = 280.dp, max = 600.dp)
            .coerceAtMost((viewportHeight - 20.dp).coerceAtLeast(220.dp))
    val qrBoxSize: Dp
        get() = canonicalPctH(0.38f, min = 148.dp, max = 224.dp)
            .coerceAtMost((viewportHeight * 0.44f).coerceAtLeast(132.dp))

    // Dynamic side drawers, overlays, and Live TV / Video shelves (strictly bounded inside safe viewport)
    val drawerWidthNarrow: Dp
        get() = canonicalPctW(0.30f, min = 220.dp, max = 330.dp)
            .coerceAtMost((viewportWidth - 24.dp).coerceAtLeast(200.dp))
    val drawerWidthMedium: Dp
        get() = canonicalPctW(0.34f, min = 240.dp, max = 360.dp)
            .coerceAtMost((viewportWidth - 24.dp).coerceAtLeast(220.dp))
    val drawerWidthWide: Dp
        get() = canonicalPctW(0.39f, min = 268.dp, max = 420.dp)
            .coerceAtMost((viewportWidth - 24.dp).coerceAtLeast(240.dp))
    val modalWidth: Dp get() = dialogWidthMedium
    val shelfCardWidth: Dp
        get() = canonicalPctW(0.215f, min = 176.dp, max = 234.dp)
            .coerceAtMost((viewportWidth * 0.72f).coerceAtLeast(160.dp))
    val liveChannelCardWidth: Dp
        get() = canonicalPctW(0.195f, min = 168.dp, max = 216.dp)
            .coerceAtMost((viewportWidth * 0.70f).coerceAtLeast(150.dp))
    val liveSidePanelWidth: Dp
        get() = canonicalPctW(0.30f, min = 248.dp, max = 336.dp)
            .coerceAtMost((viewportWidth - 24.dp).coerceAtLeast(220.dp))

    // Dynamic row heights, pills, buttons, and player controls (derived from canonical viewport so LocalDensity scales them cleanly)
    val controlPillHeight: Dp get() = canonicalPctH(0.064f, min = 28.dp, max = 38.dp)
    val toolbarBtnHeight: Dp get() = canonicalPctH(0.070f, min = 32.dp, max = 42.dp)
    val toolbarIconSize: Dp get() = canonicalPctH(0.034f, min = 16.dp, max = 21.dp)
    val tabHeight: Dp get() = canonicalPctH(0.060f, min = 28.dp, max = 36.dp)
    val playerControlSize: Dp get() = canonicalPctH(0.078f, min = 36.dp, max = 46.dp)
    val miniBarHeight: Dp get() = canonicalPctH(0.108f, min = 44.dp, max = 58.dp)
    val rowHeightCompact: Dp get() = canonicalPctH(0.072f, min = 32.dp, max = 42.dp)
    val rowHeightStandard: Dp get() = canonicalPctH(0.086f, min = 38.dp, max = 50.dp)

    // Unified dynamic spacing & corner radius rhythm
    val padH: Dp get() = canonicalPctW(0.018f, min = 10.dp, max = 20.dp)
    val padV: Dp get() = canonicalPctH(0.024f, min = 8.dp, max = 16.dp)
    val gapXs: Dp get() = canonicalPctH(0.008f, min = 4.dp, max = 6.dp)
    val gapSm: Dp get() = canonicalPctH(0.013f, min = 6.dp, max = 9.dp)
    val gapMd: Dp get() = canonicalPctH(0.020f, min = 9.dp, max = 14.dp)
    val gapLg: Dp get() = canonicalPctH(0.028f, min = 12.dp, max = 18.dp)

    val radiusSm: Dp get() = canonicalPctH(0.014f, min = 7.dp, max = 9.dp)
    val radiusMd: Dp get() = canonicalPctH(0.021f, min = 10.dp, max = 13.dp)
    val radiusLg: Dp get() = canonicalPctH(0.026f, min = 13.dp, max = 16.dp)
    val radiusXl: Dp get() = canonicalPctH(0.032f, min = 16.dp, max = 20.dp)
    // Pill corner radius shared across floating capsules, omniboxes, and status badges
    val radiusPill: Dp get() = canonicalPctH(0.5f, min = 96.dp, max = 999.dp)

    // Dynamic Browser chrome & workspace sizing (zero hardcoded dp/sp values)
    val browserTabHeight: Dp get() = canonicalPctH(0.050f, min = 24.dp, max = 30.dp)
    val browserControlHeight: Dp get() = canonicalPctH(0.048f, min = 22.dp, max = 28.dp)
    val browserNavBtnHeight: Dp get() = canonicalPctH(0.058f, min = 28.dp, max = 34.dp)
    val browserNavIconSize: Dp get() = canonicalPctH(0.028f, min = 13.dp, max = 17.dp)
    val browserBarPadV: Dp get() = canonicalPctH(0.007f, min = 3.dp, max = 5.dp)
    val browserGap: Dp get() = canonicalPctW(0.0055f, min = 4.dp, max = 7.dp)
    val browserTabMinWidth: Dp get() = canonicalPctW(0.14f, min = 104.dp, max = 165.dp)
    val browserTabMaxWidth: Dp get() = canonicalPctW(0.28f, min = 175.dp, max = 280.dp)
    val browserWorkspaceMaxWidth: Dp get() = pctW(0.92f, min = 320.dp, max = 1080.dp)
    val browserEmptyStateHeight: Dp get() = canonicalPctH(0.24f, min = 120.dp, max = 168.dp)
    val browserTileTargetWidth: Dp get() = canonicalPctW(0.20f, min = 160.dp, max = 220.dp)

    // Unified dynamic font & dimension scalers derived strictly from canonical viewport (LocalDensity multiplies uniformly by userScaleFactor)
    fun scaledSp(baseSp: Float, min: Float = 8f, max: Float = 36f): TextUnit =
        (baseSp * (canonicalHeight.value / 576f).coerceIn(0.82f, 1.24f)).coerceIn(min, max).sp

    fun scaledDp(baseDp: Float, min: Float = 1f, max: Float = 960f): Dp =
        (baseDp * minOf(canonicalWidth.value / 1024f, canonicalHeight.value / 576f).coerceIn(0.80f, 1.22f))
            .coerceIn(min, max)
            .dp

    // Viewport-proportional icon, status dot, badge, hairline & dialog padding scale
    val iconXs: Dp get() = canonicalPctH(0.021f, min = 11.dp, max = 14.dp)
    val iconSm: Dp get() = canonicalPctH(0.026f, min = 13.dp, max = 16.dp)
    val iconMd: Dp get() = canonicalPctH(0.032f, min = 16.dp, max = 20.dp)
    val iconLg: Dp get() = canonicalPctH(0.048f, min = 24.dp, max = 30.dp)
    val statusDotSize: Dp get() = canonicalPctH(0.011f, min = 5.5.dp, max = 7.5.dp)
    val badgeSquareSize: Dp get() = canonicalPctH(0.060f, min = 30.dp, max = 38.dp)
    val qrInlineTriggerSize: Dp get() = canonicalPctH(0.046f, min = 24.dp, max = 32.dp)
    val hairlineWidth: Dp get() = canonicalPctH(0.0014f, min = 0.75.dp, max = 1.1.dp)
    val progressBarHeight: Dp get() = canonicalPctH(0.004f, min = 2.dp, max = 3.dp)
    val dialogInnerPad: Dp get() = canonicalPctW(0.016f, min = 12.dp, max = 20.dp)

    // Calibrated canonical typography scale (LocalDensity.density multiplies all sp cleanly by 0.70x..1.30x)
    val heroTitleSp: TextUnit get() = (canonicalHeight.value * 0.042f).coerceIn(18f, 26f).sp
    val titleSp: TextUnit get() = (canonicalHeight.value * 0.036f).coerceIn(16f, 22f).sp
    val headingSp: TextUnit get() = (canonicalHeight.value * 0.027f).coerceIn(13f, 17f).sp
    val bodySp: TextUnit get() = (canonicalHeight.value * 0.023f).coerceIn(11f, 14f).sp
    val labelSp: TextUnit get() = (canonicalHeight.value * 0.021f).coerceIn(10f, 12.5f).sp
    val captionSp: TextUnit get() = (canonicalHeight.value * 0.019f).coerceIn(9.5f, 11.5f).sp
    val microSp: TextUnit get() = (canonicalHeight.value * 0.017f).coerceIn(8.5f, 10.5f).sp
}

val LocalNexusMetrics = compositionLocalOf { NexusResponsiveMetrics() }

/**
 * Shared edge-to-edge DialogProperties preventing Android's default cutout shift & right-edge clipping.
 */
val NexusDialogProperties = DialogProperties(
    usePlatformDefaultWidth = false,
    decorFitsSystemWindows = false
)

/**
 * Keeps side panels and modals strictly inside visible system bars & landscape camera cutouts.
 */
fun Modifier.nexusDialogSafePadding(): Modifier = this.safeDrawingPadding()

/**
 * Re-applies calibrated [LocalDensity], forces edge-to-edge full-viewport Dialog bounds across
 * punch-hole/landscape phones and Android TVs, and preserves canonical font/token scale while
 * clamping safe-area [viewportWidth]/[viewportHeight] so no drawer or modal overflows screen edges.
 */
@Composable
fun NexusResponsiveDialogHost(
    content: @Composable () -> Unit
) {
    val parentMetrics = LocalNexusMetrics.current
    val context = LocalContext.current
    val hostView = LocalView.current
    val inputModeManager = LocalInputModeManager.current
    val dialogWindow = (hostView.parent as? DialogWindowProvider)?.window

    // Register open modal root with TvRemoteBridge and enable immediate remote D-pad focus on Dialog windows.
    DisposableEffect(hostView) {
        val rootView = hostView.rootView
        hostView.isFocusable = true
        hostView.isFocusableInTouchMode = true
        rootView.isFocusable = true
        rootView.isFocusableInTouchMode = true
        TvRemoteBridge.registerDialogWindowRoot(rootView)
        onDispose {
            TvRemoteBridge.unregisterDialogWindowRoot(rootView)
        }
    }

    // Configure dialog window flags, cutout mode, full-viewport layout, and Keyboard mode for TV remotes.
    LaunchedEffect(dialogWindow, inputModeManager) {
        dialogWindow?.let { win ->
            WindowCompat.setDecorFitsSystemWindows(win, false)
            val attrs = win.attributes
            var attrsChanged = false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                if (attrs.layoutInDisplayCutoutMode != WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES) {
                    attrs.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                    attrsChanged = true
                }
            }
            if (attrsChanged) {
                win.attributes = attrs
            }
            win.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
            win.setDimAmount(0f)
        }
        val uiMode = context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
        val isTvDevice = uiMode?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION ||
            context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
        if (isTvDevice || inputModeManager.inputMode == InputMode.Keyboard) {
            inputModeManager.requestInputMode(InputMode.Keyboard)
        }
    }

    CompositionLocalProvider(LocalDensity provides parentMetrics.scaledDensity) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val layoutDir = LocalLayoutDirection.current
            val safeInsets = WindowInsets.safeDrawing.asPaddingValues()
            val safeW = (maxWidth - safeInsets.calculateLeftPadding(layoutDir) - safeInsets.calculateRightPadding(layoutDir))
                .coerceAtLeast(260.dp)
            val safeH = (maxHeight - safeInsets.calculateTopPadding() - safeInsets.calculateBottomPadding())
                .coerceAtLeast(200.dp)
            val dialogMetrics = remember(parentMetrics, safeW, safeH) {
                // Update safe bounds while preserving canonicalWidth/canonicalHeight so fonts & controls scale identically inside dialogs
                parentMetrics.copy(
                    viewportWidth = safeW,
                    viewportHeight = safeH
                )
            }
            CompositionLocalProvider(LocalNexusMetrics provides dialogMetrics) {
                content()
            }
        }
    }
}

/**
 * Root calibrated responsive scaler:
 * - Normalizes 720p/1080p/2K/4K Google TV densities cleanly toward a crisp 1024x576dp reference.
 * - Applies global [userScaleFactor] (0.70x..1.30x in 0.05 steps) directly to [LocalDensity.density]
 *   without double-multiplying fontScale, scaling EVERY dp & sp element (sidebar, cards, dialogs, fonts)
 *   uniformly while clamping available viewport bounds to prevent overflow.
 */
@Composable
fun ProvideNexusResponsiveScale(
    userScaleFactor: Float = 1.0f,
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
    val clampedUserFactor = tv.shree.nexus.model.quantizeDisplayScale(userScaleFactor)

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

        val baseUiScale = remember(effectiveW, effectiveH, windowClass) {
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
        val uiScale = baseUiScale * clampedUserFactor

        val scaledDensity = remember(baseDensity, uiScale) {
            // Do NOT multiply fontScale by clampedUserFactor because density already scales both dp and sp linearly
            Density(
                density = baseDensity.density * uiScale,
                fontScale = baseDensity.fontScale.coerceIn(0.85f, 1.30f)
            )
        }

        val metrics = remember(effectiveW, effectiveH, baseUiScale, uiScale, clampedUserFactor, windowClass, scaledDensity) {
            NexusResponsiveMetrics(
                viewportWidth = (effectiveW / uiScale).dp,
                viewportHeight = (effectiveH / uiScale).dp,
                canonicalWidth = (effectiveW / baseUiScale).dp,
                canonicalHeight = (effectiveH / baseUiScale).dp,
                uiScale = uiScale,
                userScaleFactor = clampedUserFactor,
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
