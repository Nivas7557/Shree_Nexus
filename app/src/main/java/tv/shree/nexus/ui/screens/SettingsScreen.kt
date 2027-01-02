package tv.shree.nexus.ui.screens

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import tv.shree.nexus.BuildConfig
import tv.shree.nexus.data.NexusStore
import tv.shree.nexus.engine.AppUpdateUiState
import tv.shree.nexus.engine.AppUpdaterEngine
import tv.shree.nexus.engine.BackgroundSyncEngine
import tv.shree.nexus.engine.BrowserVpnManager
import tv.shree.nexus.engine.CrashLogger
import tv.shree.nexus.engine.SmartTubeBridge
import tv.shree.nexus.engine.StorageHygieneEngine
import tv.shree.nexus.engine.StorageUsageSnapshot
import tv.shree.nexus.engine.SystemMemorySnapshot
import tv.shree.nexus.engine.TelegramStreamProxy
import tv.shree.nexus.engine.YourTubePluginLoader
import tv.shree.nexus.model.AiEnhanceMode
import tv.shree.nexus.model.AppUiStyleMode
import tv.shree.nexus.model.AudioEnhanceMode
import tv.shree.nexus.model.BrowserNavMode
import tv.shree.nexus.model.BrowserVpnMode
import tv.shree.nexus.model.DISPLAY_SCALE_STEP
import tv.shree.nexus.model.DisplayScalePreset
import tv.shree.nexus.model.LiveTvUiMode
import tv.shree.nexus.model.MAX_DISPLAY_SCALE
import tv.shree.nexus.model.MIN_DISPLAY_SCALE
import tv.shree.nexus.model.quantizeDisplayScale
import tv.shree.nexus.model.NexusSettingsState
import tv.shree.nexus.model.NexusThemePreset
import tv.shree.nexus.model.SearchEnginePreset
import tv.shree.nexus.model.SmartTubeChannel
import tv.shree.nexus.model.StreamQualityCap
import tv.shree.nexus.model.ThemeSurfaceStyle
import tv.shree.nexus.model.ThemeVibranceMode
import tv.shree.nexus.model.TvUiMode
import tv.shree.nexus.model.UiIconStyle
import tv.shree.nexus.model.YourTubeMode
import tv.shree.nexus.ui.components.NexusDisplayFont
import tv.shree.nexus.ui.components.NexusMonoFont
import tv.shree.nexus.ui.components.CinemaCommandBar
import tv.shree.nexus.ui.components.CrashLogViewerDialog
import tv.shree.nexus.ui.components.LiveTvUiModePreviewThumbnail
import tv.shree.nexus.ui.components.LocalAppUiStyle
import tv.shree.nexus.ui.components.LocalNexusMetrics
import tv.shree.nexus.ui.components.LocalNexusTokens
import tv.shree.nexus.ui.components.NexusDialogProperties
import tv.shree.nexus.ui.components.NexusPalette
import tv.shree.nexus.ui.components.NexusResponsiveDialogHost
import tv.shree.nexus.ui.components.NexusWindowClass
import tv.shree.nexus.ui.components.PluginRepositoryListSection
import tv.shree.nexus.ui.components.SharedShreeVpnDialog
import tv.shree.nexus.ui.components.TvDpadDirection
import tv.shree.nexus.ui.components.TvGlassTextField
import tv.shree.nexus.ui.components.TvModalFocusAnchor
import tv.shree.nexus.ui.components.VectorIcon
import tv.shree.nexus.ui.components.cinemaCircleFocusable
import tv.shree.nexus.ui.components.nexusDialogSafePadding
import tv.shree.nexus.ui.components.rememberTvDpadLayer
import tv.shree.nexus.ui.components.tvDpadPaneLayer
import tv.shree.nexus.ui.components.tvDpadScrollContainer
import tv.shree.nexus.ui.components.tvDpadWorkspaceLayer
import tv.shree.nexus.ui.components.tvFocusMemory
import tv.shree.nexus.ui.components.tvGlassFocusable
import tv.shree.nexus.ui.components.tvInteractive
import tv.shree.nexus.ui.components.tvModalSurface
import tv.shree.nexus.ui.components.tvScrimDismiss
import tv.shree.nexus.ui.components.tvSkipFocus

private const val OFFICIAL_PLUGIN_REPO_INTERNAL = "Nivas7557/Shree_Media_Plugins"

private enum class SettingsCategory(
    val title: String,
    val description: String,
    val iconKey: String
) {
    APPEARANCE(
        title = "Appearance",
        description = "Glossy surface style, color palette, UI icons & Live TV layout",
        iconKey = "SETTINGS"
    ),
    TV_CONTROLS(
        title = "TV & Navigation",
        description = "Android TV Leanback UI, D-Pad navigation & sidebar width",
        iconKey = "LIVE_TV"
    ),
    REMOTE_PIP(
        title = "Remote & PiP",
        description = "Customize Live TV / Media3 D-Pad keys, Android PiP & Mini Pop-Up",
        iconKey = "REMOTE"
    ),
    VIDEO_AI(
        title = "Video & AI+",
        description = "Cinema player, GPU GLSL AI+ enhance & default stream quality",
        iconKey = "VIDEO"
    ),
    YOURTUBE(
        title = "YourTube",
        description = "SmartTube Hybrid mode or in-app dynamic .dex video engine",
        iconKey = "YOUTUBE"
    ),
    BROWSER_SHIELD(
        title = "Browser & Shield",
        description = "ShreeSurf search, tab cap, cursor, ShreeShield & cache hygiene",
        iconKey = "BROWSER"
    ),
    SHREE_VPN(
        title = "ShreeVPN",
        description = "Optional proxy tunnel (OFF by default), countries & WebRTC guard",
        iconKey = "VPN"
    ),
    BETA_LABS(
        title = "Beta Labs",
        description = "Optional cloud transcoder relay (OFF by default)",
        iconKey = "SPARKLE"
    ),
    UPDATES_SYNC(
        title = "Updates & Sync",
        description = "GitHub Releases APK updater & AdBlock / IPTV auto-sync",
        iconKey = "REFRESH"
    ),
    DIAGNOSTICS(
        title = "Diagnostics",
        description = "Offline crash reports, OS exit logger & Wi-Fi QR transfer",
        iconKey = "INFO"
    )
}

// Unified 2-column Settings workspace with smooth open-canvas crossfade (no boxed right frame)
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    settings: NexusSettingsState,
    palette: NexusPalette,
    store: NexusStore,
    isScreenActive: Boolean = true,
    activeDownloadUrls: Set<String> = emptySet(),
    onClearBrowserCacheNow: () -> Unit = {},
    onUpdateSettings: (NexusSettingsState) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val metrics = LocalNexusMetrics.current
    val tokens = LocalNexusTokens.current

    var selectedCategory by remember { mutableStateOf(SettingsCategory.APPEARANCE) }
    var storageSnapshot by remember { mutableStateOf<StorageUsageSnapshot?>(null) }
    var systemMemory by remember { mutableStateOf<SystemMemorySnapshot?>(null) }
    var isCleaningCache by remember { mutableStateOf(false) }
    var crashLogCount by remember { mutableIntStateOf(0) }
    var showCrashLogsDialog by remember { mutableStateOf(false) }
    var showResetDefaultsDialog by remember { mutableStateOf(false) }
    var showVpnDialog by remember { mutableStateOf(false) }
    val activeVpnNode by BrowserVpnManager.activeNodeFlow.collectAsStateWithLifecycle()
    val vpnStatusText by BrowserVpnManager.statusTextFlow.collectAsStateWithLifecycle()
    val isPingingVpn by BrowserVpnManager.isPingingFlow.collectAsStateWithLifecycle()
    val isSystemVpnActive by BrowserVpnManager.isSystemVpnFlow.collectAsStateWithLifecycle()
    var lastApkCheckMs by remember { mutableLongStateOf(store.getLastApkCheckAtMs()) }
    val appUpdateState by AppUpdaterEngine.state.collectAsStateWithLifecycle()
    val contentSyncState by BackgroundSyncEngine.syncState.collectAsStateWithLifecycle()
    val ytPluginStatus by YourTubePluginLoader.status.collectAsStateWithLifecycle()
    var smartTubeInfo by remember { mutableStateOf(SmartTubeBridge.detectInstalled(context, settings.smartTubeChannel)) }

    LaunchedEffect(isScreenActive, settings.smartTubeChannel, settings.youtubeModeId) {
        if (isScreenActive) {
            storageSnapshot = StorageHygieneEngine.inspectStorageUsage(context)
            systemMemory = StorageHygieneEngine.inspectSystemMemory(context)
            crashLogCount = CrashLogger.listLogs(context).size
            lastApkCheckMs = store.getLastApkCheckAtMs()
            BackgroundSyncEngine.refreshSnapshotFromStore(store)
            smartTubeInfo = SmartTubeBridge.detectInstalled(context, settings.smartTubeChannel)
            YourTubePluginLoader.refreshLocalStatus(context, store)
        }
    }

    // Dynamic compact threshold & 2-pane rail sizing derived from active NexusWindowClass
    val isCompactDetail = metrics.isCompact || metrics.windowClass == NexusWindowClass.WIDE_PHONE
    val railLayer = rememberTvDpadLayer("settings_rail")
    val detailLayer = rememberTvDpadLayer("settings_detail")
    val railScrollState = rememberScrollState()
    // Track right-pane focus & per-category requesters so pressing Back or Left at (0,0) returns cleanly to the category rail
    var isRightDetailFocused by remember { mutableStateOf(false) }
    var focusedCategory by remember { mutableStateOf<SettingsCategory?>(null) }
    val categoryFocusRequesters = remember {
        SettingsCategory.entries.associateWith { FocusRequester() }
    }

    // Smooth Google TV style focus-dwell auto-switch (85ms debounce prevents rapid D-Pad flicks from thrashing layouts)
    LaunchedEffect(focusedCategory) {
        val target = focusedCategory ?: return@LaunchedEffect
        if (target != selectedCategory) {
            delay(85L)
            selectedCategory = target
        }
    }

    BackHandler(enabled = isScreenActive && isRightDetailFocused && !showCrashLogsDialog && !showResetDefaultsDialog && !showVpnDialog) {
        runCatching { categoryFocusRequesters[selectedCategory]?.requestFocus() }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .tvFocusMemory()
            .padding(horizontal = metrics.padH, vertical = metrics.padV),
        verticalArrangement = Arrangement.spacedBy(metrics.gapMd)
    ) {
        // Unified Cinema Command Bar Header + Active Category Identity + Reset Defaults & Build Pill
        CinemaCommandBar(palette = palette) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(metrics.gapSm),
                modifier = Modifier.weight(1f)
            ) {
                // Luminous circular category medallion + Outfit command bar heading
                Box(
                    modifier = Modifier
                        .size(metrics.badgeSquareSize)
                        .clip(CircleShape)
                        .background(
                            Brush.radialGradient(
                                listOf(
                                    palette.accent.copy(alpha = 0.26f),
                                    palette.secondary.copy(alpha = 0.10f)
                                )
                            )
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    VectorIcon(selectedCategory.iconKey, palette.accent, Modifier.size(metrics.iconMd))
                }
                Column(verticalArrangement = Arrangement.spacedBy(metrics.gapXs * 0.25f)) {
                    Text(
                        text = "Settings  •  ${selectedCategory.title}",
                        color = palette.textPrimary,
                        fontFamily = NexusDisplayFont,
                        fontSize = metrics.titleSp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = selectedCategory.description,
                        color = palette.textSecondary,
                        fontSize = metrics.labelSp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
            ) {
                Row(
                    modifier = Modifier
                        .testTag("reset_compiled_defaults_button")
                        .minimumInteractiveComponentSize()
                        .settingsInteractiveSurface(
                            palette = palette,
                            isSelected = false,
                            cornerRadius = tokens.radiusPill,
                            idleFill = Color(0x16FFFFFF)
                        ) {
                            showResetDefaultsDialog = true
                        }
                        .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(metrics.gapXs)
                ) {
                    VectorIcon("REFRESH", palette.accent, Modifier.size(metrics.iconXs))
                    Text(
                        text = "Reset Defaults",
                        color = palette.textPrimary,
                        fontSize = metrics.captionSp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
                Text(
                    text = "v${BuildConfig.VERSION_NAME}  •  #${BuildConfig.VERSION_CODE}",
                    color = palette.accent,
                    fontFamily = NexusMonoFont,
                    fontSize = metrics.captionSp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    modifier = Modifier
                        .clip(RoundedCornerShape(tokens.radiusPill))
                        .background(palette.accent.copy(alpha = 0.14f))
                        .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm)
                )
            }
        }

        // Structural Settings Navigation:
        // - TOP_DOCK: Horizontal underline category tabs across top + full-width unboxed ledger
        // - OPEN_CANVAS: Frameless text index left rail + unboxed hairline ledger
        // - CINEMA_CLASSIC: Classic dark glass rounded rail + structured card containers
        val activeUiStyle = LocalAppUiStyle.current
        val isTopCategoryMode = activeUiStyle == AppUiStyleMode.TOP_DOCK
        val isOpenSettingsMode = activeUiStyle != AppUiStyleMode.CINEMA_CLASSIC
        val railWidth = metrics.pctW(0.24f, metrics.scaledDp(176f), metrics.scaledDp(242f))

        SettingsAdaptiveContainer(
            isTopMode = isTopCategoryMode,
            showOpenDivider = isOpenSettingsMode,
            palette = palette,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            topCategoryBar = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .tvDpadWorkspaceLayer(
                                layerId = "settings_rail",
                                externalLayer = railLayer,
                                isScreenActive = isScreenActive && !showCrashLogsDialog && !showResetDefaultsDialog,
                                entryEnabled = !showCrashLogsDialog && !showResetDefaultsDialog,
                                wrapRightToNextRow = false,
                                onEnterOverride = {
                                    runCatching {
                                        categoryFocusRequesters[selectedCategory]?.requestFocus()
                                        true
                                    }.getOrDefault(false)
                                },
                                onEdgeOverflow = { dir ->
                                    if (dir == TvDpadDirection.DOWN) {
                                        focusedCategory?.let { selectedCategory = it }
                                        detailLayer.focusFirstItem()
                                        true
                                    } else {
                                        false
                                    }
                                }
                            )
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = metrics.gapXs),
                        horizontalArrangement = Arrangement.spacedBy(metrics.gapLg),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SettingsCategory.entries.forEach { category ->
                            val isSelected = selectedCategory == category
                            var isItemFocused by remember { mutableStateOf(false) }
                            val lineW by animateDpAsState(
                                targetValue = when {
                                    isItemFocused -> metrics.scaledDp(34f, 26f, 44f)
                                    isSelected -> metrics.scaledDp(22f, 16f, 30f)
                                    else -> 0.dp
                                },
                                animationSpec = spring(dampingRatio = 1.0f, stiffness = 400f),
                                label = "settingsTopCatLine"
                            )
                            Column(
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .focusRequester(categoryFocusRequesters.getValue(category))
                                    .tvInteractive(
                                        onFocusStateChanged = { focused ->
                                            isItemFocused = focused
                                            if (focused) focusedCategory = category
                                        },
                                        onClick = {
                                            selectedCategory = category
                                            detailLayer.focusFirstItem()
                                        }
                                    )
                                    .padding(vertical = metrics.gapSm),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(metrics.gapXs)
                            ) {
                                Text(
                                    text = category.title,
                                    color = when {
                                        isItemFocused -> Color.White
                                        isSelected -> palette.accent
                                        else -> palette.textSecondary.copy(alpha = 0.85f)
                                    },
                                    fontFamily = NexusDisplayFont,
                                    fontSize = metrics.bodySp,
                                    fontWeight = if (isItemFocused || isSelected) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1,
                                    softWrap = false
                                )
                                Box(
                                    modifier = Modifier
                                        .width(lineW)
                                        .height(metrics.scaledDp(2.5f, 2f, 3.5f))
                                        .clip(CircleShape)
                                        .background(if (isItemFocused) Color.White else palette.accent)
                                )
                            }
                        }
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(metrics.hairlineWidth)
                            .background(
                                Brush.horizontalGradient(
                                    listOf(palette.accent.copy(alpha = 0.30f), Color.White.copy(alpha = 0.12f), Color.Transparent)
                                )
                            )
                    )
                }
            },
            leftCategoryRail = {
                Column(
                    modifier = Modifier
                        .width(railWidth)
                        .fillMaxHeight()
                        .then(
                            if (!isOpenSettingsMode) {
                                Modifier
                                    .clip(RoundedCornerShape(metrics.radiusXl))
                                    .background(
                                        Brush.verticalGradient(
                                            listOf(
                                                palette.cardSurfaceBase.copy(alpha = 0.42f),
                                                palette.solidBg.copy(alpha = 0.26f)
                                            )
                                        )
                                    )
                                    .border(tokens.idleBorderWidth, palette.glassHairline, RoundedCornerShape(metrics.radiusXl))
                            } else {
                                Modifier
                            }
                        )
                        .tvDpadWorkspaceLayer(
                            layerId = "settings_rail",
                            externalLayer = railLayer,
                            isScreenActive = isScreenActive && !showCrashLogsDialog && !showResetDefaultsDialog,
                            entryEnabled = !showCrashLogsDialog && !showResetDefaultsDialog,
                            wrapRightToNextRow = false,
                            onEnterOverride = {
                                runCatching {
                                    categoryFocusRequesters[selectedCategory]?.requestFocus()
                                    true
                                }.getOrDefault(false)
                            },
                            onEdgeOverflow = { dir ->
                                if (dir == TvDpadDirection.RIGHT) {
                                    focusedCategory?.let { selectedCategory = it }
                                    detailLayer.focusFirstItem()
                                    true
                                } else {
                                    false
                                }
                            }
                        )
                        .tvDpadScrollContainer(railScrollState, isVertical = true)
                        .verticalScroll(railScrollState)
                        .padding(if (isOpenSettingsMode) 0.dp else metrics.gapSm),
                    verticalArrangement = Arrangement.spacedBy(metrics.gapXs)
                ) {
                    SettingsCategory.entries.forEach { category ->
                        val isSelected = selectedCategory == category
                        val badgeText = when (category) {
                            SettingsCategory.APPEARANCE -> settings.appUiStyleMode.label.substringBefore(" ")
                            SettingsCategory.TV_CONTROLS -> settings.tvUiMode.label.substringBefore(" ")
                            SettingsCategory.REMOTE_PIP -> if (settings.videoMiniPopupEnabled) "PiP + Mini" else if (settings.pipAutoEnterOnHome) "PiP Auto" else "Keys"
                            SettingsCategory.VIDEO_AI -> settings.effectiveAiEnhanceMode.shortLabel
                            SettingsCategory.YOURTUBE -> if (settings.yourTubeMode == YourTubeMode.SMARTTUBE_HYBRID) "Hybrid" else ".dex"
                            SettingsCategory.BROWSER_SHIELD -> if (settings.shieldEnabled) "ON" else "OFF"
                            SettingsCategory.SHREE_VPN -> when {
                                settings.browserVpnEnabled -> "ON"
                                isSystemVpnActive -> "SYS"
                                else -> "OFF"
                            }
                            SettingsCategory.BETA_LABS -> if (settings.transcoderEnabled) "Active" else "Off"
                            SettingsCategory.UPDATES_SYNC -> if (settings.joinBetaUpdates) "Beta" else "Stable"
                            SettingsCategory.DIAGNOSTICS -> if (crashLogCount > 0) "$crashLogCount" else "Clean"
                        }

                        var isItemFocused by remember { mutableStateOf(false) }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(categoryFocusRequesters.getValue(category))
                                .settingsInteractiveSurface(
                                    palette = palette,
                                    isSelected = isSelected,
                                    cornerRadius = metrics.radiusLg,
                                    idleFill = Color(0x0DFFFFFF),
                                    slideOnFocusDp = metrics.gapXs * 0.7f,
                                    onFocusStateChanged = { focused ->
                                        isItemFocused = focused
                                        if (focused) focusedCategory = category
                                    }
                                ) {
                                    selectedCategory = category
                                    detailLayer.focusFirstItem()
                                }
                                .padding(horizontal = metrics.gapSm, vertical = metrics.gapSm),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(metrics.scaledDp(3f, min = 2.5f, max = 4f))
                                    .height(if (isItemFocused) metrics.iconMd * 1.15f else if (isSelected) metrics.iconMd else metrics.iconXs)
                                    .clip(CircleShape)
                                    .background(if (isItemFocused) Color.White else if (isSelected) palette.accent else Color.Transparent)
                            )
                            if (!isOpenSettingsMode) {
                                Box(
                                    modifier = Modifier
                                        .size(metrics.scaledDp(30f, min = 26f, max = 36f))
                                        .clip(CircleShape)
                                        .background(
                                            if (isItemFocused) palette.accent.copy(alpha = 0.28f)
                                            else if (isSelected) palette.accent.copy(alpha = 0.16f)
                                            else Color(0x14FFFFFF)
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    VectorIcon(
                                        type = category.iconKey,
                                        tint = if (isItemFocused) Color.White else if (isSelected) palette.accent else palette.textSecondary,
                                        modifier = Modifier.size(metrics.iconSm)
                                    )
                                }
                            }
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(metrics.gapXs * 0.25f)
                            ) {
                                Text(
                                    text = category.title,
                                    color = if (isItemFocused) Color.White else if (isSelected) palette.accent else palette.textPrimary,
                                    fontFamily = NexusDisplayFont,
                                    fontSize = metrics.bodySp,
                                    fontWeight = if (isItemFocused || isSelected) FontWeight.Bold else FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = badgeText,
                                    color = if (isItemFocused) Color.White.copy(alpha = 0.90f) else if (isSelected) palette.accent.copy(alpha = 0.88f) else palette.textMuted,
                                    fontFamily = NexusMonoFont,
                                    fontSize = metrics.captionSp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        ) { detailMod ->
            Box(
                modifier = detailMod
                    .tvDpadPaneLayer(
                        layer = detailLayer,
                        isActive = isScreenActive && !showCrashLogsDialog && !showResetDefaultsDialog,
                        exitLeftToSidebar = false,
                        onEdgeOverflow = { dir ->
                            if (dir == TvDpadDirection.LEFT && !isTopCategoryMode) {
                                runCatching { categoryFocusRequesters[selectedCategory]?.requestFocus() }
                                true
                            } else if (dir == TvDpadDirection.UP && isTopCategoryMode) {
                                runCatching { categoryFocusRequesters[selectedCategory]?.requestFocus() }
                                true
                            } else {
                                false
                            }
                        }
                    )
                    .onFocusChanged { isRightDetailFocused = it.hasFocus }
            ) {
            Crossfade(
                targetState = selectedCategory,
                animationSpec = tween(durationMillis = 175),
                label = "settings_category_crossfade"
            ) { activeCategory ->
                val detailScrollState = rememberScrollState()
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .tvDpadScrollContainer(detailScrollState, isVertical = true)
                        .verticalScroll(detailScrollState)
                        .padding(end = metrics.gapXs, bottom = metrics.padV),
                    verticalArrangement = Arrangement.spacedBy(metrics.gapMd)
                ) {
                    when (activeCategory) {
                        SettingsCategory.APPEARANCE -> {
                            // 0. Global UI Layout Mode (Open Canvas / Pill Glass / Cinema Classic)
                            SettingsGlassCard(palette = palette, highlighted = true) {
                                SettingsSubLabel("UI LAYOUT MODE", palette)
                                val uiModeCols = if (metrics.isCompact) 1 else 3
                                AppUiStyleMode.entries.chunked(uiModeCols).forEach { rowModes ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(metrics.gapMd)
                                    ) {
                                        rowModes.forEach { mode ->
                                            val isSelected = settings.appUiStyleMode == mode
                                            Column(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .testTag("app_ui_style_${mode.id}")
                                                    .settingsInteractiveSurface(
                                                        palette = palette,
                                                        isSelected = isSelected,
                                                        cornerRadius = metrics.radiusMd,
                                                        idleFill = Color(0x14FFFFFF)
                                                    ) {
                                                        onUpdateSettings(settings.copy(appUiStyleModeId = mode.id))
                                                    }
                                                    .padding(horizontal = metrics.gapMd, vertical = metrics.gapMd),
                                                verticalArrangement = Arrangement.spacedBy(metrics.gapSm)
                                            ) {
                                                // Structural layout wireframe showing Top Bar Stage vs Editorial Rail vs Classic Cards
                                                Column(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .height(metrics.scaledDp(36f, 30f, 44f))
                                                        .padding(vertical = 2.dp),
                                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                                ) {
                                                    when (mode) {
                                                        AppUiStyleMode.TOP_DOCK -> {
                                                            // Full-width top navigation bar
                                                            Row(
                                                                modifier = Modifier.fillMaxWidth(),
                                                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                                                verticalAlignment = Alignment.CenterVertically
                                                            ) {
                                                                Box(
                                                                    modifier = Modifier
                                                                        .width(metrics.scaledDp(18f))
                                                                        .height(metrics.scaledDp(4.5f))
                                                                        .clip(CircleShape)
                                                                        .background(palette.accent)
                                                                )
                                                                repeat(3) {
                                                                    Box(
                                                                        modifier = Modifier
                                                                            .weight(1f)
                                                                            .height(metrics.scaledDp(3f))
                                                                            .clip(CircleShape)
                                                                            .background(Color.White.copy(alpha = 0.28f))
                                                                    )
                                                                }
                                                            }
                                                            Box(
                                                                modifier = Modifier
                                                                    .fillMaxWidth()
                                                                    .height(1.dp)
                                                                    .background(palette.accent.copy(alpha = 0.50f))
                                                            )
                                                            // Full-width open borderless content lines
                                                            Row(
                                                                modifier = Modifier
                                                                    .fillMaxWidth()
                                                                    .weight(1f),
                                                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                                                verticalAlignment = Alignment.CenterVertically
                                                            ) {
                                                                repeat(3) {
                                                                    Box(
                                                                        modifier = Modifier
                                                                            .weight(1f)
                                                                            .fillMaxHeight()
                                                                            .clip(RoundedCornerShape(3.dp))
                                                                            .background(palette.accent.copy(alpha = 0.16f))
                                                                    )
                                                                }
                                                            }
                                                        }
                                                        AppUiStyleMode.OPEN_CANVAS -> {
                                                            // Frameless left rail + horizontal hairline ledger
                                                            Row(
                                                                modifier = Modifier.fillMaxSize(),
                                                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                                                            ) {
                                                                Column(
                                                                    modifier = Modifier.width(metrics.scaledDp(16f)).fillMaxHeight(),
                                                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                                                ) {
                                                                    Box(Modifier.fillMaxWidth().height(3.dp).clip(CircleShape).background(palette.accent))
                                                                    Box(Modifier.fillMaxWidth(0.75f).height(2.5.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.28f)))
                                                                    Box(Modifier.fillMaxWidth(0.85f).height(2.5.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.20f)))
                                                                }
                                                                Box(Modifier.width(1.dp).fillMaxHeight().background(palette.accent.copy(alpha = 0.40f)))
                                                                Column(
                                                                    modifier = Modifier.weight(1f).fillMaxHeight(),
                                                                    verticalArrangement = Arrangement.SpaceEvenly
                                                                ) {
                                                                    repeat(3) {
                                                                        Box(
                                                                            modifier = Modifier
                                                                                .fillMaxWidth()
                                                                                .height(1.dp)
                                                                                .background(Color.White.copy(alpha = 0.28f))
                                                                        )
                                                                    }
                                                                }
                                                            }
                                                        }
                                                        AppUiStyleMode.CINEMA_CLASSIC -> {
                                                            // Left rail + classic bordered glass cards
                                                            Row(
                                                                modifier = Modifier.fillMaxSize(),
                                                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                                                            ) {
                                                                Box(
                                                                    modifier = Modifier
                                                                        .width(metrics.scaledDp(16f))
                                                                        .fillMaxHeight()
                                                                        .clip(RoundedCornerShape(4.dp))
                                                                        .background(palette.cardSurfaceBase.copy(alpha = 0.90f))
                                                                        .border(1.dp, palette.glassHairline, RoundedCornerShape(4.dp))
                                                                )
                                                                Row(
                                                                    modifier = Modifier.weight(1f).fillMaxHeight(),
                                                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                                                ) {
                                                                    repeat(2) { idx ->
                                                                        Box(
                                                                            modifier = Modifier
                                                                                .weight(1f)
                                                                                .fillMaxHeight()
                                                                                .clip(RoundedCornerShape(4.dp))
                                                                                .background(palette.cardSurfaceBase.copy(alpha = 0.85f))
                                                                                .border(
                                                                                    1.dp,
                                                                                    if (idx == 0) palette.accent.copy(alpha = 0.65f) else palette.glassHairline,
                                                                                    RoundedCornerShape(4.dp)
                                                                                )
                                                                        )
                                                                    }
                                                                }
                                                            }
                                                        }
                                                    }
                                                }
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Text(
                                                        text = mode.label,
                                                        color = if (isSelected) palette.accent else palette.textPrimary,
                                                        fontSize = metrics.headingSp,
                                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    ActiveSelectionDot(isSelected = isSelected, accent = palette.accent)
                                                }
                                                Text(
                                                    text = mode.subtitle,
                                                    color = palette.textMuted,
                                                    fontSize = metrics.captionSp,
                                                    lineHeight = metrics.scaledSp(13.5f),
                                                    maxLines = 3
                                                )
                                            }
                                        }
                                        repeat(uiModeCols - rowModes.size) {
                                            Spacer(Modifier.weight(1f))
                                        }
                                    }
                                }
                            }

                            // 1. Theme Surface Style (Gradient Aura vs Pure Solid Glass)
                            SettingsGlassCard(palette = palette) {
                                SettingsSubLabel("THEME", palette)
                                val surfaceCols = if (metrics.isCompact) 1 else 2
                                ThemeSurfaceStyle.entries.chunked(surfaceCols).forEach { rowStyles ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(metrics.gapMd)
                                    ) {
                                        rowStyles.forEach { style ->
                                            val isSelected = settings.surfaceStyle == style
                                            val isAurora = style == ThemeSurfaceStyle.AURORA_GRADIENT
                                            Row(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .testTag("theme_surface_style_${style.id}")
                                                    .settingsInteractiveSurface(
                                                        palette = palette,
                                                        isSelected = isSelected,
                                                        cornerRadius = metrics.radiusLg,
                                                        idleFill = Color(0x15FFFFFF)
                                                    ) { onUpdateSettings(settings.copy(themeSurfaceStyleId = style.id)) }
                                                    .padding(horizontal = metrics.gapMd, vertical = metrics.gapMd),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(metrics.gapMd)
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(width = metrics.scaledDp(42f), height = metrics.scaledDp(34f))
                                                        .clip(RoundedCornerShape(metrics.radiusMd))
                                                        .background(
                                                            if (isAurora) {
                                                                Brush.linearGradient(
                                                                    listOf(
                                                                        Color(settings.theme.bgTopHex),
                                                                        Color(settings.theme.glowHex),
                                                                        Color(settings.theme.tertiaryGlowHex),
                                                                        Color(settings.theme.secondaryHex)
                                                                    )
                                                                )
                                                            } else {
                                                                Brush.linearGradient(
                                                                    listOf(
                                                                        Color(settings.theme.solidBgHex),
                                                                        Color(settings.theme.solidBgHex)
                                                                    )
                                                                )
                                                            }
                                                        ),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    if (!isAurora) {
                                                        Box(
                                                            modifier = Modifier
                                                                .size(metrics.iconXs)
                                                                .clip(CircleShape)
                                                                .background(Color(settings.theme.accentHex))
                                                        )
                                                    }
                                                }
                                                Column(
                                                    modifier = Modifier.weight(1f),
                                                    verticalArrangement = Arrangement.spacedBy(metrics.gapXs * 0.45f)
                                                ) {
                                                    Text(
                                                        text = style.label,
                                                        color = if (isSelected) palette.accent else palette.textPrimary,
                                                        fontSize = metrics.headingSp,
                                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    Text(
                                                        text = style.subtitle,
                                                        color = palette.textMuted,
                                                        fontSize = metrics.labelSp,
                                                        lineHeight = metrics.scaledSp(14.5f),
                                                        maxLines = 3
                                                    )
                                                }
                                                ActiveSelectionDot(isSelected = isSelected, accent = palette.accent)
                                            }
                                        }
                                    }
                                }
                            }

                            // 2. Color Theme Swatch Gallery (Wider 3-col TV / 2-col Phone grid with borderless luminous swatches)
                            SettingsGlassCard(palette = palette) {
                                SettingsSubLabel("COLOR THEME", palette)
                                val showAuroraSwatch = settings.surfaceStyle == ThemeSurfaceStyle.AURORA_GRADIENT
                                val themeCols = if (metrics.windowClass == NexusWindowClass.TV_LEANBACK) 3 else 2
                                Column(verticalArrangement = Arrangement.spacedBy(metrics.gapSm)) {
                                    NexusThemePreset.entries.chunked(themeCols).forEach { rowPresets ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
                                        ) {
                                            rowPresets.forEach { preset ->
                                                val isSelected = settings.themePresetId == preset.id
                                                Row(
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .testTag("theme_preset_${preset.id}")
                                                        .settingsInteractiveSurface(
                                                            palette = palette,
                                                            isSelected = isSelected,
                                                            cornerRadius = metrics.radiusLg,
                                                            idleFill = Color(0x14FFFFFF)
                                                        ) { onUpdateSettings(settings.copy(themePresetId = preset.id)) }
                                                        .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
                                                ) {
                                                    Box(
                                                        modifier = Modifier
                                                            .size(width = metrics.scaledDp(28f), height = metrics.scaledDp(22f))
                                                            .clip(CircleShape)
                                                            .background(
                                                                if (showAuroraSwatch) {
                                                                    Brush.linearGradient(
                                                                        listOf(
                                                                            Color(preset.glowHex),
                                                                            Color(preset.tertiaryGlowHex),
                                                                            Color(preset.accentHex)
                                                                        )
                                                                    )
                                                                } else {
                                                                    Brush.linearGradient(
                                                                        listOf(
                                                                            Color(preset.solidBgHex),
                                                                            Color(preset.solidBgHex)
                                                                        )
                                                                    )
                                                                }
                                                            ),
                                                        contentAlignment = Alignment.Center
                                                    ) {
                                                        if (!showAuroraSwatch) {
                                                            Box(
                                                                modifier = Modifier
                                                                    .size(metrics.statusDotSize)
                                                                    .clip(CircleShape)
                                                                    .background(Color(preset.accentHex))
                                                            )
                                                        }
                                                    }
                                                    Text(
                                                        text = preset.label,
                                                        color = if (isSelected) palette.accent else palette.textPrimary,
                                                        fontSize = metrics.labelSp,
                                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                                        lineHeight = metrics.scaledSp(14f),
                                                        maxLines = 2,
                                                        overflow = TextOverflow.Ellipsis,
                                                        modifier = Modifier.weight(1f)
                                                    )
                                                    if (isSelected) {
                                                        ActiveSelectionDot(isSelected = true, accent = Color(preset.accentHex))
                                                    }
                                                }
                                            }
                                            repeat(themeCols - rowPresets.size) {
                                                Spacer(Modifier.weight(1f))
                                            }
                                        }
                                    }
                                }
                            }

                            // 2b. Vibrance Intensity, True OLED Pure Black & Dynamic Ambient Focus Glow
                            SettingsGlassCard(palette = palette) {
                                SettingsSubLabel("VIBRANCE & DISPLAY", palette)
                                val vibCols = if (metrics.isCompact) 1 else 3
                                ThemeVibranceMode.entries.chunked(vibCols).forEach { rowModes ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
                                    ) {
                                        rowModes.forEach { mode ->
                                            val isSelected = settings.vibranceMode == mode
                                            Column(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .testTag("theme_vibrance_${mode.id}")
                                                    .settingsInteractiveSurface(
                                                        palette = palette,
                                                        isSelected = isSelected,
                                                        cornerRadius = metrics.radiusLg,
                                                        idleFill = Color(0x14FFFFFF)
                                                    ) {
                                                        onUpdateSettings(settings.copy(themeVibranceModeId = mode.id))
                                                    }
                                                    .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm),
                                                verticalArrangement = Arrangement.spacedBy(metrics.gapXs * 0.45f)
                                            ) {
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Text(
                                                        text = mode.label,
                                                        color = if (isSelected) palette.accent else palette.textPrimary,
                                                        fontSize = metrics.bodySp,
                                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    ActiveSelectionDot(isSelected = isSelected, accent = palette.accent)
                                                }
                                                Text(
                                                    text = mode.subtitle,
                                                    color = palette.textMuted,
                                                    fontSize = metrics.captionSp,
                                                    lineHeight = metrics.scaledSp(13.5f),
                                                    maxLines = 2
                                                )
                                            }
                                        }
                                        repeat(vibCols - rowModes.size) {
                                            Spacer(Modifier.weight(1f))
                                        }
                                    }
                                }
                                GlassToggleRow(
                                    label = "OLED Pure Black Mode",
                                    subtitle = "True #000000 canvas so jewel accents & focused items pop dramatically on OLED/AMOLED TVs",
                                    checked = settings.oledBlackMode,
                                    palette = palette
                                ) { enabled ->
                                    onUpdateSettings(settings.copy(oledBlackMode = enabled))
                                }
                                GlassToggleRow(
                                    label = "Dynamic Ambient Glow",
                                    subtitle = "Subtly tint the backdrop with the color of whichever Live TV channel or video card is focused",
                                    checked = settings.dynamicAmbientTint,
                                    palette = palette
                                ) { enabled ->
                                    onUpdateSettings(settings.copy(dynamicAmbientTint = enabled))
                                }
                            }

                            // 3. UI Icon Style Interactive Tiles (Full untruncated subtitles)
                            SettingsGlassCard(palette = palette) {
                                SettingsSubLabel("UI ICON STYLE", palette)
                                val iconCols = if (isCompactDetail) 2 else 3
                                UiIconStyle.entries.chunked(iconCols).forEach { chunk ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
                                    ) {
                                        chunk.forEach { iconStyle ->
                                            val isSelected = settings.uiIconStyle == iconStyle
                                            Column(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .testTag("ui_icon_style_${iconStyle.id}")
                                                    .settingsInteractiveSurface(
                                                        palette = palette,
                                                        isSelected = isSelected,
                                                        cornerRadius = metrics.radiusLg,
                                                        idleFill = Color(0x14FFFFFF)
                                                    ) { onUpdateSettings(settings.copy(uiIconStyleId = iconStyle.id)) }
                                                    .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm),
                                                verticalArrangement = Arrangement.spacedBy(metrics.gapSm)
                                            ) {
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(metrics.gapXs)
                                                    ) {
                                                        val previewTint = if (isSelected) palette.accent else palette.textSecondary
                                                        VectorIcon("LIVE_TV", previewTint, Modifier.size(metrics.iconSm), overrideStyle = iconStyle)
                                                        VectorIcon("VIDEO", previewTint, Modifier.size(metrics.iconSm), overrideStyle = iconStyle)
                                                        VectorIcon("BROWSER", previewTint, Modifier.size(metrics.iconSm), overrideStyle = iconStyle)
                                                        VectorIcon("SEARCH", palette.textSecondary, Modifier.size(metrics.iconXs), overrideStyle = iconStyle)
                                                    }
                                                    ActiveSelectionDot(isSelected = isSelected, accent = palette.accent)
                                                }
                                                Text(
                                                    text = iconStyle.label,
                                                    color = if (isSelected) palette.accent else palette.textPrimary,
                                                    fontSize = metrics.bodySp,
                                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = iconStyle.subtitle,
                                                    color = palette.textMuted,
                                                    fontSize = metrics.captionSp,
                                                    lineHeight = metrics.scaledSp(13.5f),
                                                    maxLines = 3
                                                )
                                            }
                                        }
                                        repeat(iconCols - chunk.size) {
                                            Spacer(Modifier.weight(1f))
                                        }
                                    }
                                }
                            }

                            // 4. Live TV Layout Interactive Preview Cards
                            SettingsGlassCard(palette = palette) {
                                SettingsSubLabel("LIVE TV UI", palette)
                                val liveUiCols = if (isCompactDetail) 2 else 4
                                Column(verticalArrangement = Arrangement.spacedBy(metrics.gapSm)) {
                                    LiveTvUiMode.entries.chunked(liveUiCols).forEach { chunk ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
                                        ) {
                                            chunk.forEach { liveMode ->
                                                val isSelected = settings.liveTvUiMode == liveMode
                                                Column(
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .testTag("livetv_ui_mode_${liveMode.id}")
                                                        .settingsInteractiveSurface(
                                                            palette = palette,
                                                            isSelected = isSelected,
                                                            cornerRadius = metrics.radiusLg,
                                                            idleFill = Color(0x14FFFFFF)
                                                        ) { onUpdateSettings(settings.copy(liveTvUiModeId = liveMode.id)) }
                                                        .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm),
                                                    verticalArrangement = Arrangement.spacedBy(metrics.gapSm)
                                                ) {
                                                    LiveTvUiModePreviewThumbnail(
                                                        mode = liveMode,
                                                        palette = palette,
                                                        isSelected = isSelected
                                                    )
                                                    Row(
                                                        modifier = Modifier.fillMaxWidth(),
                                                        horizontalArrangement = Arrangement.SpaceBetween,
                                                        verticalAlignment = Alignment.CenterVertically
                                                    ) {
                                                        Text(
                                                            text = liveMode.label,
                                                            color = if (isSelected) palette.accent else palette.textPrimary,
                                                            fontSize = metrics.bodySp,
                                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                            modifier = Modifier.weight(1f)
                                                        )
                                                        ActiveSelectionDot(isSelected = isSelected, accent = palette.accent)
                                                    }
                                                    Text(
                                                        text = liveMode.subtitle,
                                                        color = palette.textMuted,
                                                        fontSize = metrics.captionSp,
                                                        lineHeight = metrics.scaledSp(13.5f),
                                                        maxLines = 3
                                                    )
                                                }
                                            }
                                            repeat(liveUiCols - chunk.size) {
                                                Spacer(Modifier.weight(1f))
                                            }
                                        }
                                    }
                                }
                            }

                            // 5. Global UI Display Scaling (0.8x, 1x, 1.2x presets + 0.70x..1.30x fine slider in 0.05 steps)
                            SettingsSubLabel("DISPLAY SCALING (ENTIRE APP & FONTS)", palette)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
                            ) {
                                DisplayScalePreset.entries.forEach { preset ->
                                    val isSelected = settings.displayScalePreset == preset
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("display_scale_preset_${preset.id}")
                                            .settingsInteractiveSurface(
                                                palette = palette,
                                                isSelected = isSelected,
                                                cornerRadius = metrics.radiusLg,
                                                idleFill = Color(0x14FFFFFF)
                                            ) {
                                                // Apply named preset factor directly or switch to persisted custom factor
                                                val targetScale = if (preset == DisplayScalePreset.CUSTOM) {
                                                    quantizeDisplayScale(settings.customDisplayScale)
                                                } else {
                                                    preset.factor
                                                }
                                                onUpdateSettings(
                                                    settings.copy(
                                                        displayScalePresetId = preset.id,
                                                        customDisplayScale = targetScale
                                                    )
                                                )
                                            }
                                            .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm),
                                        verticalArrangement = Arrangement.spacedBy(metrics.gapXs)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = preset.label,
                                                color = if (isSelected) palette.accent else palette.textPrimary,
                                                fontSize = metrics.bodySp,
                                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                                                maxLines = 1
                                            )
                                            ActiveSelectionDot(isSelected = isSelected, accent = palette.accent)
                                        }
                                        Text(
                                            text = when (preset) {
                                                DisplayScalePreset.SMALL -> "Compact • Fits more"
                                                DisplayScalePreset.NORMAL -> "Balanced default"
                                                DisplayScalePreset.LARGE -> "Bigger UI & fonts"
                                                DisplayScalePreset.CUSTOM -> String.format(
                                                    java.util.Locale.US,
                                                    "Slider: %.2fx",
                                                    settings.effectiveDisplayScale
                                                )
                                            },
                                            color = palette.textMuted,
                                            fontSize = metrics.microSp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }

                            // Continuous 0.70x..1.30x Slider (0.05 steps) + TV D-Pad steppers affecting entire app UI & typography
                            run {
                                val activeScale = quantizeDisplayScale(settings.effectiveDisplayScale)
                                var sliderDraftScale by remember(activeScale) { mutableFloatStateOf(activeScale) }

                                // Commit quantized scale and keep preset chip synced automatically
                                fun commitDisplayScale(rawValue: Float) {
                                    val snapped = quantizeDisplayScale(rawValue)
                                    sliderDraftScale = snapped
                                    val matchedPreset = DisplayScalePreset.matchingPresetFor(snapped)
                                    onUpdateSettings(
                                        settings.copy(
                                            displayScalePresetId = matchedPreset.id,
                                            customDisplayScale = snapped
                                        )
                                    )
                                }

                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(metrics.radiusLg))
                                        .background(palette.cardSurfaceBase.copy(alpha = 0.48f))
                                        .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm),
                                    verticalArrangement = Arrangement.spacedBy(metrics.gapSm)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "Global Display & Font Scale",
                                                color = palette.textPrimary,
                                                fontSize = metrics.bodySp,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            Text(
                                                text = "Scales every screen, sidebar, icon & font uniformly (0.70x – 1.30x)",
                                                color = palette.textMuted,
                                                fontSize = metrics.microSp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(tokens.radiusPill))
                                                    .background(palette.accent.copy(alpha = 0.18f))
                                                    .padding(horizontal = metrics.gapMd, vertical = metrics.gapXs)
                                            ) {
                                                Text(
                                                    text = String.format(
                                                        java.util.Locale.US,
                                                        "%.2fx (%d%%)",
                                                        sliderDraftScale,
                                                        kotlin.math.round(sliderDraftScale * 100f).toInt()
                                                    ),
                                                    color = palette.accent,
                                                    fontSize = metrics.labelSp,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            }
                                            if (kotlin.math.abs(activeScale - 1.0f) > 0.01f) {
                                                Box(
                                                    modifier = Modifier
                                                        .testTag("display_scale_reset_button")
                                                        .minimumInteractiveComponentSize()
                                                        .tvGlassFocusable(
                                                            palette = palette,
                                                            isSelected = false,
                                                            cornerRadius = metrics.radiusSm
                                                        ) {
                                                            commitDisplayScale(1.0f)
                                                        }
                                                        .padding(horizontal = metrics.gapSm, vertical = metrics.gapXs),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Text(
                                                        text = "Reset 1x",
                                                        color = palette.textPrimary,
                                                        fontSize = metrics.captionSp,
                                                        fontWeight = FontWeight.SemiBold
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
                                    ) {
                                        // TV D-Pad & Touch -0.05x Stepper
                                        Box(
                                            modifier = Modifier
                                                .testTag("display_scale_decrement")
                                                .minimumInteractiveComponentSize()
                                                .tvGlassFocusable(
                                                    palette = palette,
                                                    isSelected = false,
                                                    cornerRadius = metrics.radiusMd
                                                ) {
                                                    commitDisplayScale(activeScale - DISPLAY_SCALE_STEP)
                                                }
                                                .padding(horizontal = metrics.gapMd, vertical = metrics.gapXs),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = "−0.05",
                                                color = if (activeScale > MIN_DISPLAY_SCALE + 0.01f) palette.textPrimary else palette.textMuted,
                                                fontSize = metrics.labelSp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }

                                        // Discrete 0.70x..1.30x slider with 11 interior steps = exact 0.05x intervals
                                        Slider(
                                            value = sliderDraftScale,
                                            onValueChange = { raw ->
                                                sliderDraftScale = quantizeDisplayScale(raw)
                                            },
                                            onValueChangeFinished = {
                                                commitDisplayScale(sliderDraftScale)
                                            },
                                            valueRange = MIN_DISPLAY_SCALE..MAX_DISPLAY_SCALE,
                                            steps = 11,
                                            colors = SliderDefaults.colors(
                                                thumbColor = palette.accent,
                                                activeTrackColor = palette.accent,
                                                inactiveTrackColor = Color.White.copy(alpha = 0.18f),
                                                activeTickColor = Color.White.copy(alpha = 0.65f),
                                                inactiveTickColor = Color.White.copy(alpha = 0.30f)
                                            ),
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag("display_scale_slider")
                                                .onKeyEvent { keyEvent ->
                                                    if (keyEvent.type == KeyEventType.KeyDown) {
                                                        when (keyEvent.key) {
                                                            Key.DirectionLeft -> {
                                                                commitDisplayScale(activeScale - DISPLAY_SCALE_STEP)
                                                                true
                                                            }
                                                            Key.DirectionRight -> {
                                                                commitDisplayScale(activeScale + DISPLAY_SCALE_STEP)
                                                                true
                                                            }
                                                            else -> false
                                                        }
                                                    } else {
                                                        false
                                                    }
                                                }
                                        )

                                        // TV D-Pad & Touch +0.05x Stepper
                                        Box(
                                            modifier = Modifier
                                                .testTag("display_scale_increment")
                                                .minimumInteractiveComponentSize()
                                                .tvGlassFocusable(
                                                    palette = palette,
                                                    isSelected = false,
                                                    cornerRadius = metrics.radiusMd
                                                ) {
                                                    commitDisplayScale(activeScale + DISPLAY_SCALE_STEP)
                                                }
                                                .padding(horizontal = metrics.gapMd, vertical = metrics.gapXs),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = "+0.05",
                                                color = if (activeScale < MAX_DISPLAY_SCALE - 0.01f) palette.textPrimary else palette.textMuted,
                                                fontSize = metrics.labelSp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = "0.70x",
                                            color = palette.textMuted,
                                            fontSize = metrics.microSp
                                        )
                                        Text(
                                            text = "1.00x (Default)",
                                            color = palette.textSecondary,
                                            fontSize = metrics.microSp,
                                            fontWeight = FontWeight.Medium
                                        )
                                        Text(
                                            text = "1.30x",
                                            color = palette.textMuted,
                                            fontSize = metrics.microSp
                                        )
                                    }
                                }
                            }
                        }

                        SettingsCategory.TV_CONTROLS -> {
                            SettingsGlassCard(palette = palette) {
                                SettingsSubLabel("LEANBACK INTERFACE MODE", palette)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
                                ) {
                                    TvUiMode.entries.forEach { mode ->
                                        val isSelected = settings.tvUiMode == mode
                                        Column(
                                            modifier = Modifier
                                                .weight(1f)
                                                .settingsInteractiveSurface(
                                                    palette = palette,
                                                    isSelected = isSelected,
                                                    cornerRadius = metrics.radiusLg,
                                                    idleFill = Color(0x14FFFFFF)
                                                ) {
                                                    onUpdateSettings(settings.copy(tvUiModeId = mode.id))
                                                }
                                                .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm),
                                            verticalArrangement = Arrangement.spacedBy(metrics.gapXs)
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = mode.label,
                                                    color = if (isSelected) palette.accent else palette.textPrimary,
                                                    fontSize = metrics.bodySp,
                                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                ActiveSelectionDot(isSelected = isSelected, accent = palette.accent)
                                            }
                                            Text(
                                                text = mode.subtitle,
                                                color = palette.textMuted,
                                                fontSize = metrics.captionSp,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }

                                Column(verticalArrangement = Arrangement.spacedBy(metrics.gapSm)) {
                                    GlassToggleRow(
                                        label = "Auto-Collapse Leanback Navigation Rail",
                                        subtitle = "OFF by default (keeps sidebar expanded); turn ON to shrink sidebar into an icon rail during D-Pad browsing",
                                        checked = settings.leanbackAutoCollapseRail,
                                        palette = palette
                                    ) { onUpdateSettings(settings.copy(leanbackAutoCollapseRail = it)) }
                                    GlassToggleRow(
                                        label = "TV Overscan Safe Margin",
                                        subtitle = "Adds living-room TV bezel protection padding around edges",
                                        checked = settings.leanbackOverscanSafeArea,
                                        palette = palette
                                    ) { onUpdateSettings(settings.copy(leanbackOverscanSafeArea = it)) }
                                    GlassToggleRow(
                                        label = "Show D-Pad Remote Shortcut Hints",
                                        subtitle = "Displays subtle TV remote legend bar at bottom-right in Leanback mode",
                                        checked = settings.leanbackShowRemoteHints,
                                        palette = palette
                                    ) { onUpdateSettings(settings.copy(leanbackShowRemoteHints = it)) }
                                    GlassToggleRow(
                                        label = "Animated Sidebar Signature Shimmer",
                                        subtitle = "OFF by default for zero idle GPU load on TV boxes; turn ON for continuous logo sheen",
                                        checked = settings.sidebarAnimateLogo,
                                        palette = palette
                                    ) { onUpdateSettings(settings.copy(sidebarAnimateLogo = it)) }
                                }
                            }

                            SettingsGlassCard(palette = palette) {
                                SettingsSubLabel("SIDEBAR WIDTH RATIO", palette)
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(metrics.gapSm),
                                    verticalArrangement = Arrangement.spacedBy(metrics.gapSm)
                                ) {
                                    listOf(
                                        0.18f to "18 : 82 (Wide)",
                                        0.21f to "21 : 79 (Balanced)",
                                        0.25f to "25 : 75 (Classic)",
                                        0.30f to "30 : 70 (Large)"
                                    ).forEach { (ratio, label) ->
                                        val selected = kotlin.math.abs(settings.sidebarRatio - ratio) < 0.015f
                                        GlassOptionPill(label, selected, palette) {
                                            onUpdateSettings(settings.copy(sidebarRatio = ratio))
                                        }
                                    }
                                }
                            }
                        }

                        SettingsCategory.VIDEO_AI -> {
                            SettingsGlassCard(palette = palette) {
                                SettingsSubLabel("AI+ GPU ENHANCEMENT PRESET", palette)
                                val aiCols = if (isCompactDetail) 2 else AiEnhanceMode.entries.size.coerceAtMost(4)
                                Column(verticalArrangement = Arrangement.spacedBy(metrics.gapSm)) {
                                    AiEnhanceMode.entries.chunked(aiCols).forEach { chunk ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
                                        ) {
                                            chunk.forEach { mode ->
                                                val active = settings.effectiveAiEnhanceMode == mode
                                                Column(
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .settingsInteractiveSurface(
                                                            palette = palette,
                                                            isSelected = active,
                                                            cornerRadius = metrics.radiusMd,
                                                            idleFill = Color(0x14FFFFFF)
                                                        ) {
                                                            onUpdateSettings(
                                                                settings.copy(
                                                                    aiEnhanceEnabled = mode != AiEnhanceMode.OFF,
                                                                    aiEnhanceModeId = mode.id
                                                                )
                                                            )
                                                        }
                                                        .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm),
                                                    verticalArrangement = Arrangement.spacedBy(metrics.gapXs)
                                                ) {
                                                    Row(
                                                        modifier = Modifier.fillMaxWidth(),
                                                        horizontalArrangement = Arrangement.SpaceBetween,
                                                        verticalAlignment = Alignment.CenterVertically
                                                    ) {
                                                        Text(
                                                            text = mode.shortLabel,
                                                            color = if (active) palette.accent else palette.textPrimary,
                                                            fontSize = metrics.bodySp,
                                                            fontWeight = FontWeight.Bold,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                            modifier = Modifier.weight(1f)
                                                        )
                                                        ActiveSelectionDot(isSelected = active, accent = palette.accent)
                                                    }
                                                    Text(
                                                        text = mode.subtitle,
                                                        color = palette.textMuted,
                                                        fontSize = metrics.captionSp,
                                                        maxLines = 3,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                            }
                                            repeat(aiCols - chunk.size) {
                                                Spacer(Modifier.weight(1f))
                                            }
                                        }
                                    }
                                }

                                SettingsSubLabel("AUDIO AI+ DSP PRESET (SPEAKER-SAFE)", palette)
                                val audioCols = if (isCompactDetail) 2 else 3
                                Column(verticalArrangement = Arrangement.spacedBy(metrics.gapSm)) {
                                    AudioEnhanceMode.entries.chunked(audioCols).forEach { chunk ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
                                        ) {
                                            chunk.forEach { audioMode ->
                                                val active = settings.audioEnhanceMode == audioMode
                                                Column(
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .settingsInteractiveSurface(
                                                            palette = palette,
                                                            isSelected = active,
                                                            cornerRadius = metrics.radiusMd,
                                                            idleFill = Color(0x14FFFFFF)
                                                        ) {
                                                            onUpdateSettings(
                                                                settings.copy(
                                                                    audioEnhanceModeId = audioMode.id,
                                                                    dialogueBoostEnabled = audioMode == AudioEnhanceMode.VOICE_CLARITY
                                                                )
                                                            )
                                                        }
                                                        .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm),
                                                    verticalArrangement = Arrangement.spacedBy(metrics.gapXs)
                                                ) {
                                                    Row(
                                                        modifier = Modifier.fillMaxWidth(),
                                                        horizontalArrangement = Arrangement.SpaceBetween,
                                                        verticalAlignment = Alignment.CenterVertically
                                                    ) {
                                                        Text(
                                                            text = audioMode.label,
                                                            color = if (active) palette.accent else palette.textPrimary,
                                                            fontSize = metrics.bodySp,
                                                            fontWeight = FontWeight.Bold,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                            modifier = Modifier.weight(1f)
                                                        )
                                                        ActiveSelectionDot(isSelected = active, accent = palette.accent)
                                                    }
                                                    Text(
                                                        text = audioMode.subtitle,
                                                        color = palette.textMuted,
                                                        fontSize = metrics.captionSp,
                                                        maxLines = 3,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                            }
                                            repeat(audioCols - chunk.size) {
                                                Spacer(Modifier.weight(1f))
                                            }
                                        }
                                    }
                                }
                            }

                            SettingsGlassCard(palette = palette) {
                                SettingsSubLabel("DEFAULT STREAM QUALITY CAP", palette)
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(metrics.gapSm),
                                    verticalArrangement = Arrangement.spacedBy(metrics.gapSm)
                                ) {
                                    StreamQualityCap.entries.forEach { cap ->
                                        GlassOptionPill(cap.shortLabel, settings.streamQualityCap == cap, palette) {
                                            onUpdateSettings(settings.copy(streamQualityCapId = cap.id))
                                        }
                                    }
                                }

                                GlassToggleRow(
                                    label = "Broadcast Volume Normalization (-16 dBFS)",
                                    subtitle = "Evens out quiet dialogue vs loud ads & commercials across Live TV and movies",
                                    checked = settings.audioLoudnessNormEnabled,
                                    palette = palette
                                ) { onUpdateSettings(settings.copy(audioLoudnessNormEnabled = it)) }

                                GlassToggleRow(
                                    label = "Hide Left Banner in Fullscreen Cinema Mode",
                                    subtitle = "Automatically expands video to 100% full TV screen",
                                    checked = settings.autoHideSidebarInFullscreen,
                                    palette = palette
                                ) { onUpdateSettings(settings.copy(autoHideSidebarInFullscreen = it)) }
                            }

                            SettingsGlassCard(palette = palette) {
                                SettingsSubLabel("LIVE TV STREAM CHECK & AUTO-RETRY", palette)
                                Text(
                                    text = "Customize how long Live TV waits on loading/stalled channels before retrying or showing recovery options.",
                                    color = palette.textMuted,
                                    fontSize = metrics.captionSp
                                )

                                Text(
                                    text = "STREAM LOAD CHECK TIMEOUT",
                                    color = palette.textSecondary,
                                    fontSize = metrics.captionSp,
                                    fontWeight = FontWeight.Bold
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(metrics.gapSm),
                                    verticalArrangement = Arrangement.spacedBy(metrics.gapSm)
                                ) {
                                    listOf(
                                        6 to "6s (Fast Zap)",
                                        10 to "10s (Balanced)",
                                        15 to "15s (Slow Net)",
                                        25 to "25s (Patient)"
                                    ).forEach { (sec, label) ->
                                        GlassOptionPill(label, settings.liveTvLoadTimeoutSec == sec, palette) {
                                            onUpdateSettings(settings.copy(liveTvLoadTimeoutSec = sec))
                                        }
                                    }
                                }

                                Text(
                                    text = "MAX AUTO-RETRIES ON DROP OR TIMEOUT",
                                    color = palette.textSecondary,
                                    fontSize = metrics.captionSp,
                                    fontWeight = FontWeight.Bold
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(metrics.gapSm),
                                    verticalArrangement = Arrangement.spacedBy(metrics.gapSm)
                                ) {
                                    listOf(
                                        0 to "0 (Manual)",
                                        1 to "1 Retry",
                                        2 to "2 Retries",
                                        3 to "3 Retries",
                                        5 to "5 Retries"
                                    ).forEach { (count, label) ->
                                        GlassOptionPill(label, settings.liveTvMaxAutoRetries == count, palette) {
                                            onUpdateSettings(settings.copy(liveTvMaxAutoRetries = count))
                                        }
                                    }
                                }

                                Text(
                                    text = "WAIT DELAY BETWEEN AUTO-RETRIES",
                                    color = palette.textSecondary,
                                    fontSize = metrics.captionSp,
                                    fontWeight = FontWeight.Bold
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(metrics.gapSm),
                                    verticalArrangement = Arrangement.spacedBy(metrics.gapSm)
                                ) {
                                    listOf(
                                        1 to "1s (Instant)",
                                        2 to "2s (Balanced)",
                                        4 to "4s (Calm)"
                                    ).forEach { (sec, label) ->
                                        GlassOptionPill(label, settings.liveTvAutoRetryDelaySec == sec, palette) {
                                            onUpdateSettings(settings.copy(liveTvAutoRetryDelaySec = sec))
                                        }
                                    }
                                }

                                GlassToggleRow(
                                    label = "Auto-Skip Offline Channels on Zap",
                                    subtitle = "Jumps past channels flagged offline when pressing CH+ / CH- or recovering streams",
                                    checked = settings.liveTvAutoSkipDead,
                                    palette = palette
                                ) { onUpdateSettings(settings.copy(liveTvAutoSkipDead = it)) }
                            }
                        }

                        SettingsCategory.YOURTUBE -> {
                            SettingsGlassCard(palette = palette) {
                                SettingsSubLabel("YOURTUBE PLAYBACK ENGINE", palette)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
                                ) {
                                    YourTubeMode.entries.forEach { mode ->
                                        val isSelected = settings.yourTubeMode == mode
                                        Column(
                                            modifier = Modifier
                                                .weight(1f)
                                                .settingsInteractiveSurface(
                                                    palette = palette,
                                                    isSelected = isSelected,
                                                    cornerRadius = metrics.radiusLg,
                                                    idleFill = Color(0x14FFFFFF)
                                                ) {
                                                    onUpdateSettings(settings.copy(youtubeModeId = mode.id))
                                                }
                                                .padding(horizontal = metrics.gapMd, vertical = metrics.gapMd),
                                            verticalArrangement = Arrangement.spacedBy(metrics.gapXs)
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = mode.label,
                                                    color = if (isSelected) palette.accent else palette.textPrimary,
                                                    fontSize = metrics.bodySp,
                                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f).padding(end = metrics.gapSm)
                                                )
                                                Text(
                                                    text = if (mode == YourTubeMode.SMARTTUBE_HYBRID) "0 MB RAM" else "~15 MB ACTIVE",
                                                    color = Color.Black,
                                                    fontSize = metrics.microSp,
                                                    fontWeight = FontWeight.ExtraBold,
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(metrics.radiusSm * 0.65f))
                                                        .background(if (isSelected) palette.accent else Color(0x88FFFFFF))
                                                        .padding(horizontal = metrics.gapSm, vertical = metrics.gapXs * 0.5f)
                                                )
                                            }
                                            Text(
                                                text = mode.subtitle,
                                                color = palette.textMuted,
                                                fontSize = metrics.captionSp,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }

                                if (settings.yourTubeMode == YourTubeMode.SMARTTUBE_HYBRID) {
                                    SettingsSubLabel("SMARTTUBE RELEASE CHANNEL", palette)
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(metrics.gapSm),
                                        verticalArrangement = Arrangement.spacedBy(metrics.gapSm)
                                    ) {
                                        SmartTubeChannel.entries.forEach { ch ->
                                            GlassOptionPill(ch.label, settings.smartTubeChannel == ch, palette) {
                                                onUpdateSettings(settings.copy(smartTubeChannelId = ch.id))
                                            }
                                        }
                                    }
                                    Text(
                                        text = if (smartTubeInfo.installed) {
                                            "Detected SmartTube v${smartTubeInfo.versionName.ifBlank { "?" }}"
                                        } else {
                                            "SmartTube not installed yet (install directly from the YourTube tab)"
                                        },
                                        color = if (smartTubeInfo.installed) palette.accent else palette.textMuted,
                                        fontSize = metrics.labelSp,
                                        fontWeight = FontWeight.Medium
                                    )
                                } else {
                                    // Enhanced Plugin Repository List UI with smooth TV D-Pad scale & elevation animations
                                    PluginRepositoryListSection(
                                        activeRepo = settings.mediaPluginRepo,
                                        savedRepos = settings.savedPluginRepos,
                                        pluginStatus = ytPluginStatus,
                                        palette = palette,
                                        onSelectRepo = { repoSlug ->
                                            val merged = (settings.savedPluginRepos + repoSlug).distinct()
                                            onUpdateSettings(
                                                settings.copy(
                                                    mediaPluginRepo = repoSlug,
                                                    savedPluginRepos = merged
                                                )
                                            )
                                            val shownLabel = if (repoSlug.equals(OFFICIAL_PLUGIN_REPO_INTERNAL, ignoreCase = true)) {
                                                "Default Source"
                                            } else {
                                                repoSlug
                                            }
                                            Toast.makeText(context, "Active plugin source: $shownLabel", Toast.LENGTH_SHORT).show()
                                        },
                                        onAddRepo = { newRepoSlug ->
                                            val merged = (settings.savedPluginRepos + newRepoSlug).distinct()
                                            onUpdateSettings(
                                                settings.copy(
                                                    mediaPluginRepo = newRepoSlug,
                                                    savedPluginRepos = merged
                                                )
                                            )
                                            val shownLabel = if (newRepoSlug.equals(OFFICIAL_PLUGIN_REPO_INTERNAL, ignoreCase = true)) {
                                                "Default Source"
                                            } else {
                                                newRepoSlug
                                            }
                                            Toast.makeText(context, "Added & selected $shownLabel", Toast.LENGTH_SHORT).show()
                                        },
                                        onRemoveRepo = { removeSlug ->
                                            val remaining = settings.savedPluginRepos
                                                .filterNot { it.equals(removeSlug, ignoreCase = true) }
                                                .ifEmpty { listOf(OFFICIAL_PLUGIN_REPO_INTERNAL) }
                                            val nextActive = if (settings.mediaPluginRepo.equals(removeSlug, ignoreCase = true)) {
                                                remaining.first()
                                            } else {
                                                settings.mediaPluginRepo
                                            }
                                            onUpdateSettings(
                                                settings.copy(
                                                    mediaPluginRepo = nextActive,
                                                    savedPluginRepos = remaining
                                                )
                                            )
                                            Toast.makeText(context, "Removed custom repo", Toast.LENGTH_SHORT).show()
                                        },
                                        onSyncActiveRepo = {
                                            if (!ytPluginStatus.isSyncing) {
                                                scope.launch {
                                                    val res = YourTubePluginLoader.ensurePluginSynced(
                                                        context = context,
                                                        store = store,
                                                        repoSlugRaw = settings.mediaPluginRepo,
                                                        force = true
                                                    )
                                                    Toast.makeText(
                                                        context,
                                                        if (res.isSuccess) "Media extension .dex ready!" else (res.exceptionOrNull()?.message ?: "Extension sync failed"),
                                                        Toast.LENGTH_SHORT
                                                    ).show()
                                                }
                                            }
                                        }
                                    )
                                }
                            }
                        }

                        SettingsCategory.BROWSER_SHIELD -> {
                            SettingsGlassCard(palette = palette) {
                                SettingsSubLabel("SEARCH ENGINE", palette)
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(metrics.gapSm),
                                    verticalArrangement = Arrangement.spacedBy(metrics.gapSm)
                                ) {
                                    SearchEnginePreset.entries.forEach { engine ->
                                        GlassOptionPill(engine.label, settings.searchEngineId == engine.id, palette) {
                                            onUpdateSettings(settings.copy(searchEngineId = engine.id))
                                        }
                                    }
                                }

                                SettingsSubLabel("BROWSER AGENT & TAB CAP", palette)
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(metrics.gapSm),
                                    verticalArrangement = Arrangement.spacedBy(metrics.gapSm)
                                ) {
                                    GlassOptionPill("Desktop Agent", settings.desktopUserAgent, palette) {
                                        onUpdateSettings(settings.copy(desktopUserAgent = true))
                                    }
                                    GlassOptionPill("Mobile Agent", !settings.desktopUserAgent, palette) {
                                        onUpdateSettings(settings.copy(desktopUserAgent = false))
                                    }
                                    listOf(
                                        1 to "1 Tab (Ultra Light)",
                                        2 to "2 Tabs",
                                        3 to "3 Tabs (Max)"
                                    ).forEach { (limit, label) ->
                                        GlassOptionPill(label, settings.browserMaxTabs.coerceIn(1, 3) == limit, palette) {
                                            onUpdateSettings(settings.copy(browserMaxTabs = limit))
                                        }
                                    }
                                }

                                SettingsSubLabel("CURSOR SPEED", palette)
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(metrics.gapSm),
                                    verticalArrangement = Arrangement.spacedBy(metrics.gapSm)
                                ) {
                                    GlassOptionPill("Gentle", settings.cursorSpeed <= 15f, palette) {
                                        onUpdateSettings(settings.copy(cursorSpeed = 14f))
                                    }
                                    GlassOptionPill("Balanced", settings.cursorSpeed in 16f..21f, palette) {
                                        onUpdateSettings(settings.copy(cursorSpeed = 18f))
                                    }
                                    GlassOptionPill("Fast", settings.cursorSpeed >= 22f, palette) {
                                        onUpdateSettings(settings.copy(cursorSpeed = 26f))
                                    }
                                }

                                SettingsSubLabel("REMOTE NAVIGATION MODE", palette)
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(metrics.gapSm),
                                    verticalArrangement = Arrangement.spacedBy(metrics.gapSm)
                                ) {
                                    // Allow switching between Auto (Cursor on Webpages / D-Pad on Chrome) and pure D-Pad Only
                                    BrowserNavMode.entries.forEach { navMode ->
                                        GlassOptionPill(
                                            label = navMode.label,
                                            isSelected = settings.browserNavMode == navMode,
                                            palette = palette
                                        ) {
                                            onUpdateSettings(
                                                settings.copy(
                                                    browserNavModeId = navMode.id,
                                                    virtualCursorEnabled = navMode == BrowserNavMode.AUTO_CURSOR
                                                )
                                            )
                                        }
                                    }
                                }

                                Column(verticalArrangement = Arrangement.spacedBy(metrics.gapSm)) {
                                    GlassToggleRow(
                                        label = "Auto-Clean Unwanted Cache (Keeps Logins Safe)",
                                        subtitle = "Automatically wipes WebView HTTP/GPU cache, Telegram temp files & orphan data while keeping cookies & Telegram logged in",
                                        checked = settings.browserAutoCleanCache,
                                        palette = palette
                                    ) { onUpdateSettings(settings.copy(browserAutoCleanCache = it)) }

                                    GlassToggleRow(
                                        label = "Pause Background Tabs to Save RAM & CPU",
                                        subtitle = "Freezes hidden browser tabs and JS timers while watching Live TV or Movies",
                                        checked = settings.browserPauseInactiveTabs,
                                        palette = palette
                                    ) { onUpdateSettings(settings.copy(browserPauseInactiveTabs = it)) }

                                    GlassToggleRow(
                                        label = "ShreeShield Ad & Tracker Protection",
                                        subtitle = "Blocks ad networks and trackers with cached O(1) filter list",
                                        checked = settings.shieldEnabled,
                                        palette = palette
                                    ) { onUpdateSettings(settings.copy(shieldEnabled = it)) }

                                    GlassToggleRow(
                                        label = "Block Spam Popups & Redirect Tabs",
                                        subtitle = "Prevents streaming sites from hijacking focus with popup windows",
                                        checked = settings.popupBlockEnabled,
                                        palette = palette
                                    ) { onUpdateSettings(settings.copy(popupBlockEnabled = it)) }

                                    GlassToggleRow(
                                        label = "TV Remote Virtual Mouse Cursor",
                                        subtitle = "Auto-enables virtual pointer when entering webpages; turn OFF for pure D-Pad surfing",
                                        checked = settings.browserNavMode == BrowserNavMode.AUTO_CURSOR && settings.virtualCursorEnabled,
                                        palette = palette
                                    ) { cursorOn ->
                                        onUpdateSettings(
                                            settings.copy(
                                                virtualCursorEnabled = cursorOn,
                                                browserNavModeId = if (cursorOn) BrowserNavMode.AUTO_CURSOR.id else BrowserNavMode.DPAD_ONLY.id
                                            )
                                        )
                                    }
                                }
                            }

                            // Live Storage Hygiene Monitor (Elevated glass card)
                            SettingsGlassCard(palette = palette) {
                                Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(
                                            modifier = Modifier.weight(1f).padding(end = metrics.gapSm),
                                            verticalArrangement = Arrangement.spacedBy(metrics.gapXs * 0.5f)
                                        ) {
                                            Text(
                                                text = "STORAGE HYGIENE & CACHE MONITOR",
                                                color = palette.accent,
                                                fontSize = metrics.labelSp,
                                                fontWeight = FontWeight.Bold,
                                                letterSpacing = metrics.scaledSp(0.7f, min = 0.4f, max = 1.1f)
                                            )
                                            Text(
                                                text = "Removes temporary browser/Telegram caches only — logins, cookies & offline videos stay safe",
                                                color = palette.textMuted,
                                                fontSize = metrics.captionSp
                                            )
                                        }
                                        GlassOptionPill(
                                            label = if (isCleaningCache) "Cleaning..." else "Clean Cache Now",
                                            isSelected = !isCleaningCache,
                                            palette = palette
                                        ) {
                                            if (!isCleaningCache) {
                                                isCleaningCache = true
                                                onClearBrowserCacheNow()
                                                scope.launch {
                                                    TelegramStreamProxy.cleanupIdleCache(context, activeDownloadUrls)
                                                    val protectedTg = TelegramStreamProxy.getProtectedCacheFilePaths(activeDownloadUrls)
                                                    val result = StorageHygieneEngine.runSafeAutoHygiene(
                                                        context = context,
                                                        store = store,
                                                        clearWebViewDiskCache = true,
                                                        activeDownloadUrls = activeDownloadUrls,
                                                        activeTelegramFiles = protectedTg
                                                    )
                                                    storageSnapshot = StorageHygieneEngine.inspectStorageUsage(context)
                                                    systemMemory = StorageHygieneEngine.inspectSystemMemory(context)
                                                    isCleaningCache = false
                                                    val msg = if (result.bytesFreed > 0L) {
                                                        "Cleaned ${StorageHygieneEngine.formatBytes(result.bytesFreed)} (${result.filesRemoved} files) • Logins kept safe"
                                                    } else {
                                                        "Already clean! Zero unwanted cache found"
                                                    }
                                                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                                }
                                            }
                                        }
                                    }

                                    val memSnap = systemMemory
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
                                    ) {
                                        SystemResourceMeterTile(
                                            title = "INTERNAL STORAGE",
                                            primaryText = memSnap?.takeIf { it.internalTotalBytes > 0L }?.let {
                                                "${StorageHygieneEngine.formatBytes(it.internalUsedBytes)} / ${StorageHygieneEngine.formatBytes(it.internalTotalBytes)}"
                                            } ?: "...",
                                            trailingText = memSnap?.takeIf { it.internalTotalBytes > 0L }?.let {
                                                "${StorageHygieneEngine.formatBytes(it.internalFreeBytes)} free"
                                            } ?: "",
                                            progress = memSnap?.internalUsedRatio ?: 0f,
                                            barColor = palette.accent,
                                            palette = palette,
                                            modifier = Modifier.weight(1f)
                                        )
                                        SystemResourceMeterTile(
                                            title = "DEVICE RAM",
                                            primaryText = memSnap?.takeIf { it.totalRamBytes > 0L }?.let {
                                                "${StorageHygieneEngine.formatBytes(it.usedRamBytes)} / ${StorageHygieneEngine.formatBytes(it.totalRamBytes)}"
                                            } ?: "...",
                                            trailingText = memSnap?.takeIf { it.totalRamBytes > 0L }?.let {
                                                "${StorageHygieneEngine.formatBytes(it.availableRamBytes)} free"
                                            } ?: "",
                                            progress = memSnap?.ramUsedRatio ?: 0f,
                                            barColor = if ((memSnap?.ramUsedRatio ?: 0f) > 0.85f) palette.danger else palette.secondary,
                                            palette = palette,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }

                                    val snap = storageSnapshot
                                    val statEntries = listOf(
                                        "Browser Cache" to (snap?.let { StorageHygieneEngine.formatBytes(it.webViewCacheBytes) } ?: "..."),
                                        "Telegram Temp" to (snap?.let { StorageHygieneEngine.formatBytes(it.telegramTempBytes) } ?: "..."),
                                        "IPTV Cache" to (snap?.let { StorageHygieneEngine.formatBytes(it.iptvCacheBytes) } ?: "..."),
                                        "Offline Videos" to (snap?.let { StorageHygieneEngine.formatBytes(it.downloadsBytes) } ?: "...")
                                    )
                                    val statCols = if (isCompactDetail) 2 else 4
                                    Column(verticalArrangement = Arrangement.spacedBy(metrics.gapSm)) {
                                        statEntries.chunked(statCols).forEach { rowStats ->
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
                                            ) {
                                                rowStats.forEach { (label, value) ->
                                                    StorageStatTile(
                                                        label = label,
                                                        value = value,
                                                        palette = palette,
                                                        modifier = Modifier.weight(1f)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                        }

                        SettingsCategory.SHREE_VPN -> {
                            SettingsGlassCard(palette = palette) {
                                val vpnSummary = when {
                                    isSystemVpnActive && !settings.browserVpnEnabled -> "Device System VPN active"
                                    settings.browserVpnEnabled && activeVpnNode != null -> {
                                        val n = activeVpnNode!!
                                        "Active: ${n.flag} ${n.countryName} (${n.pingMs}ms)"
                                    }
                                    settings.browserVpnEnabled -> vpnStatusText.ifBlank { "${settings.browserVpnMode.label} active" }
                                    else -> "Direct connection (OFF by default — fastest streaming)"
                                }

                                GlassToggleRow(
                                    label = "Enable ShreeVPN Proxy Tunnel",
                                    subtitle = vpnSummary,
                                    checked = settings.browserVpnEnabled,
                                    palette = palette
                                ) { enabled ->
                                    val updated = settings.copy(browserVpnEnabled = enabled)
                                    onUpdateSettings(updated)
                                    if (!enabled) {
                                        BrowserVpnManager.syncWebViewProxy(enabled = false, mode = updated.browserVpnMode)
                                        Toast.makeText(context, "ShreeVPN OFF (Direct connection)", Toast.LENGTH_SHORT).show()
                                    } else if (updated.browserVpnMode == BrowserVpnMode.AUTO_COUNTRY) {
                                        BrowserVpnManager.refreshNodesAndConnect(
                                            context = context,
                                            settings = updated,
                                            autoConnectIfEnabled = true
                                        )
                                    } else {
                                        BrowserVpnManager.syncTunnelFromSettings(context, updated)
                                    }
                                }

                                SettingsSubLabel("ROUTING MODE", palette)
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(metrics.gapSm),
                                    verticalArrangement = Arrangement.spacedBy(metrics.gapSm)
                                ) {
                                    BrowserVpnMode.entries.forEach { mode ->
                                        GlassOptionPill(
                                            label = mode.label,
                                            isSelected = settings.browserVpnMode == mode,
                                            palette = palette
                                        ) {
                                            val updated = settings.copy(browserVpnModeId = mode.id)
                                            onUpdateSettings(updated)
                                            if (updated.browserVpnEnabled) {
                                                BrowserVpnManager.syncTunnelFromSettings(context, updated)
                                            }
                                        }
                                    }
                                }

                                if (settings.browserVpnMode == BrowserVpnMode.AUTO_COUNTRY) {
                                    SettingsSubLabel("PREFERRED REGION", palette)
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(metrics.gapSm),
                                        verticalArrangement = Arrangement.spacedBy(metrics.gapSm)
                                    ) {
                                        GlassOptionPill(
                                            label = "Auto (Fastest)",
                                            isSelected = settings.browserVpnCountryCode.equals("AUTO", ignoreCase = true),
                                            palette = palette
                                        ) {
                                            val updated = settings.copy(browserVpnCountryCode = "AUTO")
                                            onUpdateSettings(updated)
                                            if (updated.browserVpnEnabled) {
                                                BrowserVpnManager.refreshNodesAndConnect(context, updated, autoConnectIfEnabled = true)
                                            }
                                        }
                                        BrowserVpnManager.supportedCountries.forEach { spec ->
                                            GlassOptionPill(
                                                label = "${spec.flag} ${spec.code}",
                                                isSelected = settings.browserVpnCountryCode.equals(spec.code, ignoreCase = true),
                                                palette = palette
                                            ) {
                                                val updated = settings.copy(browserVpnCountryCode = spec.code)
                                                onUpdateSettings(updated)
                                                if (updated.browserVpnEnabled) {
                                                    BrowserVpnManager.refreshNodesAndConnect(context, updated, autoConnectIfEnabled = true)
                                                }
                                            }
                                        }
                                    }
                                }

                                Column(verticalArrangement = Arrangement.spacedBy(metrics.gapSm)) {
                                    GlassToggleRow(
                                        label = "WebRTC Leak Guard",
                                        subtitle = "Prevents webpages from revealing your local IP while ShreeVPN is enabled",
                                        checked = settings.browserVpnBlockWebRtc,
                                        palette = palette
                                    ) { onUpdateSettings(settings.copy(browserVpnBlockWebRtc = it)) }

                                    GlassToggleRow(
                                        label = "Auto-Enable VPN for Bookmarks",
                                        subtitle = "Automatically turns ShreeVPN ON when opening any bookmark (OFF keeps direct speed)",
                                        checked = settings.browserVpnAutoBookmarks,
                                        palette = palette
                                    ) { onUpdateSettings(settings.copy(browserVpnAutoBookmarks = it)) }

                                    GlassToggleRow(
                                        label = "Auto-Ping Relays on Open",
                                        subtitle = "Measures live ping automatically when opening the full VPN panel",
                                        checked = settings.browserVpnAutoPingOnOpen,
                                        palette = palette
                                    ) { onUpdateSettings(settings.copy(browserVpnAutoPingOnOpen = it)) }
                                }

                                SettingsSubLabel("ACTIONS & ADVANCED", palette)
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(metrics.gapSm),
                                    verticalArrangement = Arrangement.spacedBy(metrics.gapSm)
                                ) {
                                    GlassOptionPill(
                                        label = "Open Full VPN Panel",
                                        isSelected = true,
                                        palette = palette,
                                        modifier = Modifier.testTag("settings_open_vpn_panel_btn")
                                    ) {
                                        showVpnDialog = true
                                    }
                                    GlassOptionPill(
                                        label = if (isPingingVpn) "Pinging Relays..." else "Refresh Relays",
                                        isSelected = false,
                                        palette = palette
                                    ) {
                                        BrowserVpnManager.refreshNodesAndConnect(
                                            context = context,
                                            settings = settings,
                                            autoConnectIfEnabled = settings.browserVpnEnabled
                                        )
                                        Toast.makeText(context, "Probing live relays...", Toast.LENGTH_SHORT).show()
                                    }
                                    if (settings.browserVpnEnabled) {
                                        GlassOptionPill(
                                            label = "Go Direct (Turn OFF)",
                                            isSelected = false,
                                            palette = palette
                                        ) {
                                            val updated = settings.copy(browserVpnEnabled = false)
                                            onUpdateSettings(updated)
                                            BrowserVpnManager.syncWebViewProxy(enabled = false, mode = updated.browserVpnMode)
                                            Toast.makeText(context, "ShreeVPN disabled — using direct internet", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                    GlassOptionPill(
                                        label = "Device VPN Settings",
                                        isSelected = false,
                                        palette = palette
                                    ) {
                                        BrowserVpnManager.openSystemVpnSettings(context)
                                    }
                                }
                            }
                        }

                        SettingsCategory.BETA_LABS -> {
                            SettingsGlassCard(palette = palette) {
                                Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(metrics.gapSm),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = "LIVE CLOUD TRANSCODER RELAY",
                                                color = if (settings.transcoderEnabled) palette.accent else palette.textSecondary,
                                                fontSize = metrics.labelSp,
                                                fontWeight = FontWeight.Bold,
                                                letterSpacing = metrics.scaledSp(0.7f, min = 0.4f, max = 1.1f)
                                            )
                                            Text(
                                                text = if (settings.transcoderEnabled) "ACTIVE" else "OFF",
                                                color = if (settings.transcoderEnabled) Color.Black else palette.textMuted,
                                                fontSize = metrics.microSp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(metrics.radiusSm * 0.7f))
                                                    .background(if (settings.transcoderEnabled) palette.accent else Color(0x33FFFFFF))
                                                    .padding(horizontal = metrics.gapSm, vertical = metrics.gapXs * 0.5f)
                                            )
                                        }
                                        Text(
                                            text = "HF Space / VPS Compatible",
                                            color = palette.textMuted,
                                            fontSize = metrics.captionSp
                                        )
                                    }

                                    GlassToggleRow(
                                        label = "Enable Custom Quality Cloud Transcoder",
                                        subtitle = if (settings.transcoderEnabled) {
                                            "When Quality is set to 1080p/720p/540p/480p/360p, streams route via your personal relay server"
                                        } else {
                                            "OFF by default — zero impact on normal streaming, Live TV, or downloads"
                                        },
                                        checked = settings.transcoderEnabled,
                                        palette = palette
                                    ) { enabled ->
                                        onUpdateSettings(settings.copy(transcoderEnabled = enabled))
                                    }

                                    AnimatedVisibility(visible = settings.transcoderEnabled) {
                                        var showToken by remember { mutableStateOf(false) }
                                        Column(verticalArrangement = Arrangement.spacedBy(metrics.gapSm)) {
                                            Column(verticalArrangement = Arrangement.spacedBy(metrics.gapXs)) {
                                                Text(
                                                    text = "Personal Transcoder Server URL (Hugging Face Private Space or Oracle VPS)",
                                                    color = palette.textSecondary,
                                                    fontSize = metrics.labelSp,
                                                    fontWeight = FontWeight.Medium
                                                )
                                                TvGlassTextField(
                                                    value = settings.transcoderServerUrl,
                                                    onValueChange = { raw ->
                                                        onUpdateSettings(settings.copy(transcoderServerUrl = raw.trim()))
                                                    },
                                                    placeholder = "https://your-name-shree-transcoder.hf.space",
                                                    palette = palette,
                                                    fontSize = metrics.bodySp,
                                                    cornerRadius = metrics.radiusMd,
                                                    backgroundColor = Color(0x55000000),
                                                    modifier = Modifier.fillMaxWidth()
                                                )
                                            }

                                            Column(verticalArrangement = Arrangement.spacedBy(metrics.gapXs)) {
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Text(
                                                        text = "Private Access / HF Token (Optional)",
                                                        color = palette.textSecondary,
                                                        fontSize = metrics.labelSp,
                                                        fontWeight = FontWeight.Medium
                                                    )
                                                    GlassOptionPill(if (showToken) "Hide" else "Show", showToken, palette) {
                                                        showToken = !showToken
                                                    }
                                                }
                                                TvGlassTextField(
                                                    value = settings.transcoderAccessToken,
                                                    onValueChange = { raw ->
                                                        onUpdateSettings(settings.copy(transcoderAccessToken = raw.trim()))
                                                    },
                                                    placeholder = "hf_xxxxxxxxxxxx or custom ACCESS_TOKEN (leave blank if open)",
                                                    palette = palette,
                                                    fontSize = metrics.bodySp,
                                                    cornerRadius = metrics.radiusMd,
                                                    backgroundColor = Color(0x55000000),
                                                    visualTransformation = if (showToken) VisualTransformation.None else PasswordVisualTransformation(),
                                                    modifier = Modifier.fillMaxWidth()
                                                )
                                            }

                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = "Tip: Leave Quality on 'Auto' for direct original playback; pick 720p/540p/480p in Player to transcode live.",
                                                    color = palette.textMuted,
                                                    fontSize = metrics.captionSp,
                                                    modifier = Modifier.weight(1f).padding(end = metrics.gapSm)
                                                )
                                                GlassOptionPill("Clear Fields", false, palette) {
                                                    onUpdateSettings(
                                                        settings.copy(
                                                            transcoderServerUrl = "",
                                                            transcoderAccessToken = ""
                                                        )
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                        }

                        SettingsCategory.UPDATES_SYNC -> {
                            SettingsGlassCard(palette = palette) {
                                // Join Beta Toggle right before Check Update (Stable only when OFF, Stable + Beta when ON)
                                GlassToggleRow(
                                    label = "Join Beta Program",
                                    subtitle = if (settings.joinBetaUpdates) {
                                        "Beta channel ON — Check Update fetches both Beta pre-releases and Stable APK builds"
                                    } else {
                                        "Stable only — Check Update ignores Beta builds until enabled"
                                    },
                                    checked = settings.joinBetaUpdates,
                                    palette = palette
                                ) { enabled ->
                                    onUpdateSettings(settings.copy(joinBetaUpdates = enabled))
                                }
                            }

                            // Card A: In-App GitHub Releases Updater
                            SettingsGlassCard(palette = palette) {
                                    val badgeText = when (val st = appUpdateState) {
                                        is AppUpdateUiState.Checking -> "CHECKING..."
                                        is AppUpdateUiState.UpdateAvailable -> if (st.release.isPrerelease) "v${st.release.versionName} BETA" else "v${st.release.versionName} READY"
                                        is AppUpdateUiState.Downloading -> "${(st.progress * 100).toInt()}% DOWNLOADING"
                                        is AppUpdateUiState.PermissionRequired -> "PERMISSION NEEDED"
                                        is AppUpdateUiState.ReadyToInstall -> "READY TO INSTALL"
                                        is AppUpdateUiState.UpToDate -> "UP TO DATE"
                                        is AppUpdateUiState.Error -> "CHECK ISSUE"
                                        AppUpdateUiState.Idle -> "v${BuildConfig.VERSION_NAME}"
                                    }
                                    val isUpdateHighlight = appUpdateState is AppUpdateUiState.UpdateAvailable ||
                                        appUpdateState is AppUpdateUiState.ReadyToInstall ||
                                        appUpdateState is AppUpdateUiState.PermissionRequired

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(
                                            modifier = Modifier.weight(1f).padding(end = metrics.gapSm),
                                            verticalArrangement = Arrangement.spacedBy(metrics.gapXs * 0.5f)
                                        ) {
                                            Row(
                                                horizontalArrangement = Arrangement.spacedBy(metrics.gapSm),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = "GITHUB RELEASES UPDATER",
                                                    color = palette.accent,
                                                    fontSize = metrics.labelSp,
                                                    fontWeight = FontWeight.Bold,
                                                    letterSpacing = metrics.scaledSp(0.7f, min = 0.4f, max = 1.1f)
                                                )
                                                Text(
                                                    text = if (settings.joinBetaUpdates) "BETA" else "STABLE",
                                                    color = palette.textPrimary,
                                                    fontSize = metrics.microSp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(metrics.radiusSm * 0.7f))
                                                        .background(if (settings.joinBetaUpdates) Color(0x38FBBF24) else Color(0x28FFFFFF))
                                                        .padding(horizontal = metrics.gapSm, vertical = metrics.gapXs * 0.5f)
                                                )
                                                Text(
                                                    text = badgeText,
                                                    color = Color.Black,
                                                    fontSize = metrics.microSp,
                                                    fontWeight = FontWeight.Bold,
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(metrics.radiusSm * 0.7f))
                                                        .background(if (isUpdateHighlight) Color(0xFFFBBF24) else palette.accent)
                                                        .padding(horizontal = metrics.gapSm, vertical = metrics.gapXs * 0.5f)
                                                )
                                            }
                                            Text(
                                                text = "Installed: v${BuildConfig.VERSION_NAME} (Build #${BuildConfig.VERSION_CODE})  •  Last checked: ${formatRelativeTime(lastApkCheckMs)}",
                                                color = palette.textSecondary,
                                                fontSize = metrics.captionSp
                                            )
                                        }

                                        Row(horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)) {
                                            GlassOptionPill(
                                                label = if (appUpdateState is AppUpdateUiState.Checking) "Checking..." else "Check Update",
                                                isSelected = true,
                                                palette = palette
                                            ) {
                                                if (appUpdateState !is AppUpdateUiState.Checking) {
                                                    scope.launch {
                                                        val res = AppUpdaterEngine.checkForUpdates(
                                                            context = context,
                                                            store = store,
                                                            manual = true,
                                                            overrideSettings = settings
                                                        )
                                                        lastApkCheckMs = store.getLastApkCheckAtMs()
                                                        when (res) {
                                                            is AppUpdateUiState.UpToDate -> {
                                                                Toast.makeText(context, "ShreeNexus v${res.currentVersion} is up to date", Toast.LENGTH_SHORT).show()
                                                            }
                                                            is AppUpdateUiState.Error -> {
                                                                Toast.makeText(context, res.message, Toast.LENGTH_SHORT).show()
                                                            }
                                                            else -> Unit
                                                        }
                                                    }
                                                }
                                            }

                                            if (isUpdateHighlight || appUpdateState is AppUpdateUiState.Downloading) {
                                                GlassOptionPill(
                                                    label = "Open Prompt",
                                                    isSelected = false,
                                                    palette = palette
                                                ) {
                                                    AppUpdaterEngine.openPromptModal()
                                                }
                                            }
                                        }
                                    }

                                    if (appUpdateState is AppUpdateUiState.Downloading) {
                                        val dl = appUpdateState as AppUpdateUiState.Downloading
                                        LinearProgressIndicator(
                                            progress = { dl.progress },
                                            color = palette.accent,
                                            trackColor = Color(0x33FFFFFF),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(metrics.progressBarHeight)
                                                .clip(CircleShape)
                                        )
                                    } else if (appUpdateState is AppUpdateUiState.Error) {
                                        Text(
                                            text = (appUpdateState as AppUpdateUiState.Error).message,
                                            color = Color(0xFFFCA5A5),
                                            fontSize = metrics.labelSp
                                        )
                                    }

                                    GlassToggleRow(
                                        label = "Silent APK Check on Startup",
                                        subtitle = "Automatically check GitHub Releases in the background on launch and alert only when a newer build is posted",
                                        checked = settings.autoCheckAppUpdates,
                                        palette = palette
                                    ) { enabled ->
                                        onUpdateSettings(settings.copy(autoCheckAppUpdates = enabled))
                                    }

                                    val isUsingDefaultReleaseRepo = settings.githubReleaseRepo.isBlank() ||
                                        settings.githubReleaseRepo.equals(BuildConfig.DEFAULT_GITHUB_REPO, ignoreCase = true)
                                    var showCustomReleaseSource by remember(isUsingDefaultReleaseRepo) {
                                        mutableStateOf(!isUsingDefaultReleaseRepo)
                                    }
                                    var customReleaseDraft by remember(isUsingDefaultReleaseRepo, settings.githubReleaseRepo) {
                                        mutableStateOf(if (isUsingDefaultReleaseRepo) "" else settings.githubReleaseRepo)
                                    }

                                    Column(verticalArrangement = Arrangement.spacedBy(metrics.gapSm)) {
                                        SettingsSubLabel("RELEASE SOURCE", palette)
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
                                        ) {
                                            GlassOptionPill(
                                                label = "Default",
                                                isSelected = !showCustomReleaseSource && isUsingDefaultReleaseRepo,
                                                palette = palette,
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                showCustomReleaseSource = false
                                                onUpdateSettings(settings.copy(githubReleaseRepo = BuildConfig.DEFAULT_GITHUB_REPO))
                                            }
                                            GlassOptionPill(
                                                label = "Custom",
                                                isSelected = showCustomReleaseSource || !isUsingDefaultReleaseRepo,
                                                palette = palette,
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                showCustomReleaseSource = true
                                            }
                                        }
                                        if (!showCustomReleaseSource && isUsingDefaultReleaseRepo) {
                                            Text(
                                                text = "Official Release Channel (Default) • Built-in updates managed automatically",
                                                color = palette.textMuted,
                                                fontSize = metrics.captionSp
                                            )
                                        } else {
                                            Column(verticalArrangement = Arrangement.spacedBy(metrics.gapXs)) {
                                                Text(
                                                    text = "Custom GitHub Releases Repository (owner/repo)",
                                                    color = palette.textSecondary,
                                                    fontSize = metrics.labelSp,
                                                    fontWeight = FontWeight.Medium
                                                )
                                                TvGlassTextField(
                                                    value = customReleaseDraft,
                                                    onValueChange = { raw ->
                                                        customReleaseDraft = raw
                                                        val trimmed = raw.trim()
                                                        if (trimmed.contains('/')) {
                                                            onUpdateSettings(settings.copy(githubReleaseRepo = trimmed))
                                                        }
                                                    },
                                                    placeholder = "owner/repository",
                                                    palette = palette,
                                                    fontSize = metrics.bodySp,
                                                    cornerRadius = metrics.radiusMd,
                                                    backgroundColor = Color(0x55000000),
                                                    modifier = Modifier.fillMaxWidth()
                                                )
                                            }
                                        }
                                    }
                                }

                                // Card B: Background Auto-Sync for AdBlock & IPTV/EPG
                            SettingsGlassCard(palette = palette) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(
                                            modifier = Modifier.weight(1f).padding(end = metrics.gapSm),
                                            verticalArrangement = Arrangement.spacedBy(metrics.gapXs * 0.5f)
                                        ) {
                                            Row(
                                                horizontalArrangement = Arrangement.spacedBy(metrics.gapSm),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = "ADBLOCK & IPTV AUTO-SYNC",
                                                    color = palette.accent,
                                                    fontSize = metrics.labelSp,
                                                    fontWeight = FontWeight.Bold,
                                                    letterSpacing = metrics.scaledSp(0.7f, min = 0.4f, max = 1.1f)
                                                )
                                                Text(
                                                    text = if (contentSyncState.isSyncing) "SYNCING..." else if (settings.autoSyncContentLists) "AUTO ON" else "MANUAL",
                                                    color = Color.Black,
                                                    fontSize = metrics.microSp,
                                                    fontWeight = FontWeight.Bold,
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(metrics.radiusSm * 0.7f))
                                                        .background(if (contentSyncState.isSyncing) Color(0xFFFBBF24) else palette.accent)
                                                        .padding(horizontal = metrics.gapSm, vertical = metrics.gapXs * 0.5f)
                                                )
                                            }
                                            Text(
                                                text = "AdBlock: ${formatRelativeTime(contentSyncState.lastAdBlockSyncAtMs)}  •  IPTV/EPG: ${formatRelativeTime(contentSyncState.lastIptvSyncAtMs)}",
                                                color = palette.textSecondary,
                                                fontSize = metrics.captionSp
                                            )
                                            if (contentSyncState.statusText.isNotBlank() || contentSyncState.lastSummary.isNotBlank()) {
                                                Text(
                                                    text = contentSyncState.statusText.ifBlank { contentSyncState.lastSummary },
                                                    color = palette.accent,
                                                    fontSize = metrics.captionSp,
                                                    fontWeight = FontWeight.Medium
                                                )
                                            }
                                        }

                                        GlassOptionPill(
                                            label = if (contentSyncState.isSyncing) "Syncing..." else "Sync Now",
                                            isSelected = true,
                                            palette = palette
                                        ) {
                                            if (!contentSyncState.isSyncing) {
                                                scope.launch {
                                                    val ok = BackgroundSyncEngine.syncAllContent(context, store, force = true)
                                                    Toast.makeText(
                                                        context,
                                                        if (ok) "AdBlock & IPTV lists updated!" else "Check internet connection to sync",
                                                        Toast.LENGTH_SHORT
                                                    ).show()
                                                }
                                            }
                                        }
                                    }

                                    GlassToggleRow(
                                        label = "Auto-Update AdBlock Filters & IPTV Lists",
                                        subtitle = "Quietly refreshes ShreeShield Pro lists, M3U/Xtream channels & XMLTV EPG on startup and on schedule",
                                        checked = settings.autoSyncContentLists,
                                        palette = palette
                                    ) { enabled ->
                                        val updated = settings.copy(autoSyncContentLists = enabled)
                                        onUpdateSettings(updated)
                                        BackgroundSyncEngine.scheduleOrCancelJob(context, updated)
                                    }

                                    if (settings.autoSyncContentLists) {
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(metrics.gapSm),
                                            verticalArrangement = Arrangement.spacedBy(metrics.gapSm)
                                        ) {
                                            listOf(24 to "Daily (24h)", 72 to "Every 3 Days", 168 to "Weekly (7d)").forEach { (hours, label) ->
                                                GlassOptionPill(
                                                    label = label,
                                                    isSelected = settings.contentSyncIntervalHours == hours,
                                                    palette = palette
                                                ) {
                                                    val updated = settings.copy(contentSyncIntervalHours = hours)
                                                    onUpdateSettings(updated)
                                                    BackgroundSyncEngine.scheduleOrCancelJob(context, updated)
                                                }
                                            }
                                        }

                                        GlassToggleRow(
                                            label = "Background Sync Only on Wi-Fi / Ethernet",
                                            subtitle = "Protects mobile hotspots and cellular plans during large AdBlock or IPTV EPG downloads",
                                            checked = settings.contentSyncWifiOnly,
                                            palette = palette
                                        ) { wifiOnly ->
                                            val updated = settings.copy(contentSyncWifiOnly = wifiOnly)
                                            onUpdateSettings(updated)
                                            BackgroundSyncEngine.scheduleOrCancelJob(context, updated)
                                        }
                                    }
                                }
                        }

                        SettingsCategory.DIAGNOSTICS -> {
                            SettingsGlassCard(palette = palette) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(
                                            modifier = Modifier.weight(1f).padding(end = metrics.gapSm),
                                            verticalArrangement = Arrangement.spacedBy(metrics.gapXs)
                                        ) {
                                            Row(
                                                horizontalArrangement = Arrangement.spacedBy(metrics.gapSm),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = "LOCAL CRASH & OS EXIT LOGGER",
                                                    color = palette.accent,
                                                    fontSize = metrics.labelSp,
                                                    fontWeight = FontWeight.Bold,
                                                    letterSpacing = metrics.scaledSp(0.7f, min = 0.4f, max = 1.1f)
                                                )
                                                Text(
                                                    text = if (crashLogCount > 0) "$crashLogCount SAVED" else "CLEAN",
                                                    color = Color.Black,
                                                    fontSize = metrics.microSp,
                                                    fontWeight = FontWeight.Bold,
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(metrics.radiusSm * 0.7f))
                                                        .background(if (crashLogCount > 0) Color(0xFFFBBF24) else palette.accent)
                                                        .padding(horizontal = metrics.gapSm, vertical = metrics.gapXs * 0.5f)
                                                )
                                            }
                                            Text(
                                                text = "Automatically saves Kotlin crashes, Native/WebView kills, ANRs & OOM exits locally. View on screen, copy, or scan QR from your phone over Wi-Fi.",
                                                color = palette.textMuted,
                                                fontSize = metrics.captionSp
                                            )
                                            Text(
                                                text = "Folder: ${CrashLogger.getDisplayDirectoryPath(context)}",
                                                color = palette.textSecondary,
                                                fontSize = metrics.captionSp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }

                                        Row(horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)) {
                                            GlassOptionPill(
                                                label = "Open Logs",
                                                isSelected = true,
                                                palette = palette
                                            ) {
                                                showCrashLogsDialog = true
                                            }
                                            if (crashLogCount > 0) {
                                                GlassOptionPill(
                                                    label = "Clear",
                                                    isSelected = false,
                                                    palette = palette
                                                ) {
                                                    scope.launch {
                                                        CrashLogger.clearAllLogs(context)
                                                        crashLogCount = 0
                                                        Toast.makeText(context, "Crash logs cleared", Toast.LENGTH_SHORT).show()
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            SettingsCategory.REMOTE_PIP -> {
                                RemoteAndPipSettingsPane(
                                    settings = settings,
                                    palette = palette,
                                    onUpdateSettings = onUpdateSettings
                                )
                            }
                    }
                }
            }
            }
        }
    }

    if (showResetDefaultsDialog) {
        val confirmFocus = remember { FocusRequester() }
        Dialog(
            onDismissRequest = { showResetDefaultsDialog = false },
            properties = NexusDialogProperties
        ) {
            NexusResponsiveDialogHost {
                val dlgMetrics = LocalNexusMetrics.current
                BackHandler { showResetDefaultsDialog = false }
                TvModalFocusAnchor(focusRequester = confirmFocus, enabled = true, keys = arrayOf("resetDefaults"))
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0x66020507))
                        .tvScrimDismiss { showResetDefaultsDialog = false }
                        .nexusDialogSafePadding(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        modifier = Modifier
                            .width(dlgMetrics.dialogWidthCompact)
                            .clip(RoundedCornerShape(dlgMetrics.radiusXl))
                            .background(palette.cardSurfaceBase.copy(alpha = 0.96f))
                            .tvModalSurface(onDismiss = { showResetDefaultsDialog = false })
                            .padding(dlgMetrics.dialogInnerPad),
                        verticalArrangement = Arrangement.spacedBy(dlgMetrics.gapLg)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(dlgMetrics.gapSm)
                        ) {
                            VectorIcon("REFRESH", palette.accent, Modifier.size(dlgMetrics.iconMd))
                            Text(
                                text = "Reset Settings to Defaults?",
                                color = palette.textPrimary,
                                fontSize = dlgMetrics.headingSp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Text(
                            text = "Restores all Appearance, TV & Navigation, Remote & PiP, Video & AI+, YourTube, Browser & Update settings to your compiled DEFAULT_SETTINGS.txt values. Saved IPTV playlists and watch history stay safe.",
                            color = palette.textSecondary,
                            fontSize = dlgMetrics.labelSp,
                            lineHeight = dlgMetrics.scaledSp(16f)
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(dlgMetrics.gapSm, Alignment.End)
                        ) {
                            GlassOptionPill(
                                label = "Cancel",
                                isSelected = false,
                                palette = palette,
                                modifier = Modifier.focusRequester(confirmFocus)
                            ) {
                                showResetDefaultsDialog = false
                            }
                            GlassOptionPill(
                                label = "Reset Defaults",
                                isSelected = true,
                                palette = palette,
                                modifier = Modifier.testTag("confirm_reset_defaults_button")
                            ) {
                                val reset = store.resetSettingsToCompiledDefaults(settings)
                                onUpdateSettings(reset)
                                showResetDefaultsDialog = false
                                Toast.makeText(context, "Restored compiled default settings", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCrashLogsDialog) {
        CrashLogViewerDialog(
            palette = palette,
            onLogsChanged = {
                scope.launch {
                    crashLogCount = CrashLogger.listLogs(context).size
                }
            },
            onDismiss = { showCrashLogsDialog = false }
        )
    }

    if (showVpnDialog) {
        SharedShreeVpnDialog(
            settings = settings,
            palette = palette,
            showSiteRulesTab = false,
            contextSubtitle = "Global ShreeVPN Proxy & System Tunnel",
            onUpdateSettings = onUpdateSettings,
            onClose = { showVpnDialog = false }
        )
    }
}

// Fluid borderless interactive surface for Settings tiles, pills, and rows:
// 60fps Android TV interactive tile surface for Settings:
// - Pre-cached obsidian glass brushes (zero per-frame allocations)
// - Pure GPU scale + lift + horizontal slide springs (zero animated GPU shadow blur thrashing)
// - Luminous dual-tone focus rim for unmistakable 10-foot TV visibility
internal fun Modifier.settingsInteractiveSurface(
    palette: NexusPalette,
    isSelected: Boolean = false,
    cornerRadius: Dp = Dp.Unspecified,
    idleFill: Color = Color(0xC80A1116),
    slideOnFocusDp: Dp = Dp(0f),
    onFocusStateChanged: ((Boolean) -> Unit)? = null,
    onClick: () -> Unit
): Modifier = composed {
    val metrics = LocalNexusMetrics.current
    val tokens = LocalNexusTokens.current
    val uiStyle = LocalAppUiStyle.current
    val isOpenLayout = uiStyle != AppUiStyleMode.CINEMA_CLASSIC
    val resolvedCorner = if (cornerRadius == Dp.Unspecified) metrics.radiusLg else cornerRadius
    var isFocused by remember { mutableStateOf(false) }
    val hoverSource = remember { MutableInteractionSource() }
    val isHovered by hoverSource.collectIsHoveredAsState()
    val shape = remember(resolvedCorner) { RoundedCornerShape(resolvedCorner) }

    // Pre-cache fills synced with structural layout mode (zero idle boxes in TOP_DOCK & OPEN_CANVAS!)
    val focusedBrush = remember(palette, isOpenLayout) {
        if (isOpenLayout) {
            Brush.horizontalGradient(
                listOf(
                    palette.accent.copy(alpha = (0.28f * palette.vibranceMultiplier).coerceIn(0.20f, 0.42f)),
                    palette.secondary.copy(alpha = (0.14f * palette.vibranceMultiplier).coerceIn(0.10f, 0.24f)),
                    palette.cardSurfaceBase.copy(alpha = 0.18f)
                )
            )
        } else {
            palette.glossyCardBrush(focused = true, selected = false)
        }
    }
    val hoveredBrush = remember(palette) {
        Brush.linearGradient(
            listOf(
                lerp(palette.cardSurfaceBase, palette.accent, 0.30f).copy(alpha = 0.94f),
                lerp(palette.cardSurfaceBase, palette.secondary, 0.20f).copy(alpha = 0.94f)
            )
        )
    }
    val selectedBrush = remember(palette, isOpenLayout) {
        if (isOpenLayout) {
            Brush.horizontalGradient(
                listOf(
                    palette.accent.copy(alpha = 0.14f),
                    palette.accent.copy(alpha = 0.04f),
                    Color.Transparent
                )
            )
        } else {
            palette.glossyCardBrush(focused = false, selected = true)
        }
    }
    val idleBrush = remember(idleFill, palette, isOpenLayout) {
        if (isOpenLayout) {
            Brush.verticalGradient(listOf(Color.Transparent, Color.Transparent))
        } else {
            val softBase = if (idleFill.alpha > 0.5f) {
                Color.White.copy(alpha = 0.055f)
            } else {
                idleFill.copy(alpha = idleFill.alpha.coerceAtMost(0.08f))
            }
            Brush.verticalGradient(listOf(softBase, softBase.copy(alpha = softBase.alpha * 0.65f)))
        }
    }

    // Smooth critically-damped spring scale, lift & outer glow aura on TV D-Pad focus and pointer hover
    val scale by animateFloatAsState(
        targetValue = when {
            isFocused -> tokens.focusScaleCard
            isHovered -> 1.018f
            else -> 1.0f
        },
        animationSpec = spring(dampingRatio = 1.0f, stiffness = 380f),
        label = "settingsTileScale"
    )
    val liftY by animateFloatAsState(
        targetValue = when {
            isFocused -> -2.0f
            isHovered -> -1.2f
            else -> 0f
        },
        animationSpec = spring(dampingRatio = 1.0f, stiffness = 380f),
        label = "settingsTileLift"
    )
    val glowAlpha by animateFloatAsState(
        targetValue = when {
            isFocused -> 1.0f
            isHovered -> 0.6f
            else -> 0f
        },
        animationSpec = spring(dampingRatio = 1.0f, stiffness = 400f),
        label = "settingsTileGlow"
    )
    val zeroDp = remember { Dp(0f) }
    val slideX by animateDpAsState(
        targetValue = when {
            slideOnFocusDp <= zeroDp -> zeroDp
            isFocused -> slideOnFocusDp
            isHovered -> slideOnFocusDp * 0.65f
            isSelected -> slideOnFocusDp * 0.30f
            else -> zeroDp
        },
        animationSpec = spring(dampingRatio = 1.0f, stiffness = 380f),
        label = "settingsTileSlideX"
    )
    val bgBrush = when {
        isFocused -> focusedBrush
        isHovered -> hoveredBrush
        isSelected -> selectedBrush
        else -> idleBrush
    }

    val base = this
        .zIndex(if (isFocused) 6f else if (isHovered) 4f else if (isSelected) 1f else 0f)
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
            translationX = slideX.toPx()
            translationY = liftY
            clip = false
        }
        .drawBehind {
            if (glowAlpha > 0.01f) {
                // Vibrant dual-tone focus halo synced with TvFocusModifiers and theme vibrance mode
                val v = palette.vibranceMultiplier
                val baseCr = resolvedCorner.toPx()
                val spreadOuter = (tokens.focusHaloWidth * 2.25f).toPx()
                drawRoundRect(
                    color = palette.focusHaloSecondary.copy(alpha = (0.14f * v * glowAlpha).coerceAtMost(0.32f)),
                    topLeft = Offset(-spreadOuter, -spreadOuter),
                    size = Size(size.width + spreadOuter * 2f, size.height + spreadOuter * 2f),
                    cornerRadius = CornerRadius(baseCr + spreadOuter, baseCr + spreadOuter)
                )
                val spreadMid = (tokens.focusHaloWidth * 1.30f).toPx()
                drawRoundRect(
                    color = palette.accent.copy(alpha = (0.24f * v * glowAlpha).coerceAtMost(0.46f)),
                    topLeft = Offset(-spreadMid, -spreadMid),
                    size = Size(size.width + spreadMid * 2f, size.height + spreadMid * 2f),
                    cornerRadius = CornerRadius(baseCr + spreadMid, baseCr + spreadMid)
                )
                val spreadInner = (tokens.focusHaloWidth * 0.58f).toPx()
                drawRoundRect(
                    color = palette.focusHaloPrimary.copy(alpha = (0.34f * v * glowAlpha).coerceAtMost(0.60f)),
                    topLeft = Offset(-spreadInner, -spreadInner),
                    size = Size(size.width + spreadInner * 2f, size.height + spreadInner * 2f),
                    cornerRadius = CornerRadius(baseCr + spreadInner, baseCr + spreadInner)
                )
            }
        }
        .background(bgBrush, shape)
        // Crisp top specular highlight synced with vibrance mode
        .drawBehind {
            val baseCr = resolvedCorner.toPx()
            val sheenAlpha = when {
                isFocused -> (0.22f * palette.vibranceMultiplier).coerceAtMost(0.32f)
                isHovered -> (0.14f * palette.vibranceMultiplier).coerceAtMost(0.24f)
                isSelected -> 0.09f
                else -> 0.035f
            }
            val sheenH = (size.height * 0.28f).coerceAtMost(20.dp.toPx())
            drawRoundRect(
                brush = Brush.verticalGradient(
                    colors = listOf(Color.White.copy(alpha = sheenAlpha), Color.Transparent),
                    startY = 0f,
                    endY = sheenH
                ),
                topLeft = Offset.Zero,
                size = Size(size.width, sheenH),
                cornerRadius = CornerRadius(baseCr, baseCr)
            )
        }

    // Draw specular border on focused/hovered everywhere, plus subtle bevel on Cinema Classic resting tiles
    val styled = when {
        isFocused -> base.border(
            width = tokens.focusBorderWidth,
            brush = palette.glossyBorderBrush(focused = true, selected = isSelected),
            shape = shape
        )
        isHovered -> base.border(
            width = tokens.focusBorderWidth * 0.85f,
            brush = palette.glossyBorderBrush(focused = true, selected = isSelected),
            shape = shape
        )
        uiStyle == AppUiStyleMode.CINEMA_CLASSIC -> base.border(
            width = tokens.idleBorderWidth,
            color = if (isSelected) palette.accent.copy(alpha = 0.30f) else palette.glassHairline,
            shape = shape
        )
        else -> base
    }

    styled
        .hoverable(interactionSource = hoverSource)
        .tvInteractive(
            onFocusStateChanged = { focused ->
                isFocused = focused
                onFocusStateChanged?.invoke(focused)
            },
            onClick = onClick
        )
}

@Composable
private fun ActiveSelectionDot(isSelected: Boolean, accent: Color) {
    val metrics = LocalNexusMetrics.current
    Box(
        modifier = Modifier
            .size(if (isSelected) metrics.statusDotSize * 1.25f else metrics.statusDotSize)
            .clip(CircleShape)
            .background(if (isSelected) accent else Color(0x2AFFFFFF))
    )
}

// Mode-aware section surface:
// - TOP_DOCK & OPEN_CANVAS: completely unboxed open flow separated by whisper-thin bottom hairlines
// - CINEMA_CLASSIC: structured dark glass card container with subtle hairline bevel
@Composable
internal fun SettingsGlassCard(
    palette: NexusPalette,
    highlighted: Boolean = false,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val metrics = LocalNexusMetrics.current
    val tokens = LocalNexusTokens.current
    val isClassic = LocalAppUiStyle.current == AppUiStyleMode.CINEMA_CLASSIC
    val corner = if (isClassic) metrics.radiusXl else 0.dp
    val shape = remember(corner) { RoundedCornerShape(corner) }
    val bgBrush = remember(palette, highlighted, isClassic) {
        if (!isClassic) {
            if (highlighted) {
                Brush.horizontalGradient(listOf(palette.accent.copy(alpha = 0.05f), Color.Transparent))
            } else {
                Brush.verticalGradient(listOf(Color.Transparent, Color.Transparent))
            }
        } else {
            if (highlighted) {
                Brush.linearGradient(
                    listOf(
                        palette.accent.copy(alpha = 0.14f),
                        palette.cardSurfaceBase.copy(alpha = 0.72f),
                        palette.cardSurfaceBase.copy(alpha = 0.62f)
                    )
                )
            } else {
                Brush.verticalGradient(
                    listOf(
                        palette.cardSurfaceBase.copy(alpha = 0.74f),
                        palette.cardSurfaceBase.copy(alpha = 0.56f)
                    )
                )
            }
        }
    }
    Column(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(bgBrush)
                .then(
                    if (isClassic) Modifier.border(tokens.idleBorderWidth, palette.glassHairline, shape) else Modifier
                )
                .padding(
                    horizontal = if (!isClassic) metrics.gapXs else metrics.gapLg,
                    vertical = if (!isClassic) metrics.gapSm else metrics.gapMd
                ),
            verticalArrangement = Arrangement.spacedBy(metrics.gapMd),
            content = content
        )
        if (!isClassic) {
            Spacer(Modifier.height(metrics.gapSm))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(metrics.hairlineWidth)
                    .background(
                        Brush.horizontalGradient(
                            listOf(
                                palette.accent.copy(alpha = 0.24f),
                                Color.White.copy(alpha = 0.10f),
                                Color.Transparent
                            )
                        )
                    )
            )
        }
    }
}

@Composable
internal fun SettingsSubLabel(label: String, palette: NexusPalette) {
    val metrics = LocalNexusMetrics.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = metrics.gapXs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
    ) {
        Box(
            modifier = Modifier
                .width(metrics.scaledDp(3f, min = 2.5f, max = 4f))
                .height(metrics.scaledDp(12f, min = 10f, max = 16f))
                .clip(CircleShape)
                .background(palette.accent)
        )
        Text(
            text = label,
            color = palette.textSecondary,
            fontFamily = NexusDisplayFont,
            fontSize = metrics.captionSp,
            fontWeight = FontWeight.Bold,
            letterSpacing = metrics.scaledSp(1.1f, min = 0.6f, max = 1.5f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .height(metrics.hairlineWidth)
                .background(
                    Brush.horizontalGradient(
                        listOf(Color.White.copy(alpha = 0.16f), Color.Transparent)
                    )
                )
        )
    }
}

// Reusable choice control: pure inline underlined text tab in Open/Top modes, capsule pill in Classic
@Composable
internal fun GlassOptionPill(
    label: String,
    isSelected: Boolean,
    palette: NexusPalette,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val metrics = LocalNexusMetrics.current
    val isClassic = LocalAppUiStyle.current == AppUiStyleMode.CINEMA_CLASSIC
    var isFocused by remember { mutableStateOf(false) }

    if (!isClassic) {
        val lineW by animateDpAsState(
            targetValue = if (isFocused) metrics.scaledDp(32f, 24f, 40f) else if (isSelected) metrics.scaledDp(20f, 14f, 26f) else 0.dp,
            animationSpec = spring(dampingRatio = 1.0f, stiffness = 400f),
            label = "openOptionUnderline"
        )
        Column(
            modifier = modifier
                .minimumInteractiveComponentSize()
                .tvInteractive(
                    onFocusStateChanged = { isFocused = it },
                    onClick = onClick
                )
                .padding(horizontal = metrics.gapMd, vertical = metrics.gapXs),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(metrics.scaledDp(3f, 2f, 4f))
        ) {
            Text(
                text = label,
                color = if (isFocused) Color.White else if (isSelected) palette.accent else palette.textSecondary,
                fontSize = metrics.labelSp,
                fontWeight = if (isFocused || isSelected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Box(
                modifier = Modifier
                    .width(lineW)
                    .height(metrics.scaledDp(2.5f, 2f, 3.5f))
                    .clip(CircleShape)
                    .background(if (isFocused) Color.White else palette.accent)
            )
        }
    } else {
        Row(
            modifier = modifier
                .minimumInteractiveComponentSize()
                .defaultMinSize(minHeight = metrics.controlPillHeight)
                .settingsInteractiveSurface(
                    palette = palette,
                    isSelected = isSelected,
                    cornerRadius = metrics.scaledDp(99f),
                    idleFill = Color(0x0EFFFFFF),
                    onFocusStateChanged = { isFocused = it },
                    onClick = onClick
                )
                .padding(horizontal = metrics.gapLg, vertical = metrics.gapSm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
        ) {
            if (isSelected) {
                Box(
                    modifier = Modifier
                        .size(metrics.statusDotSize)
                        .clip(CircleShape)
                        .background(if (isFocused) Color.White else palette.accent)
                )
            }
            Text(
                text = label,
                color = if (isFocused) Color.White else if (isSelected) palette.accent else palette.textPrimary,
                fontSize = metrics.labelSp,
                fontWeight = if (isFocused || isSelected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

// Reusable D-Pad focusable toggle row: open hairline ledger row in Open/Top modes, card row in Classic
@Composable
internal fun GlassToggleRow(
    label: String,
    subtitle: String,
    checked: Boolean,
    palette: NexusPalette,
    onCheckedChange: (Boolean) -> Unit
) {
    val metrics = LocalNexusMetrics.current
    val isClassic = LocalAppUiStyle.current == AppUiStyleMode.CINEMA_CLASSIC
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = metrics.rowHeightStandard)
                .settingsInteractiveSurface(
                    palette = palette,
                    isSelected = false,
                    cornerRadius = metrics.radiusMd,
                    idleFill = Color(0x0AFFFFFF)
                ) {
                    onCheckedChange(!checked)
                }
                .padding(
                    horizontal = if (!isClassic) metrics.gapXs else metrics.gapLg,
                    vertical = metrics.gapMd
                ),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = metrics.gapMd), verticalArrangement = Arrangement.spacedBy(metrics.gapXs * 0.5f)) {
                Text(text = label, color = palette.textPrimary, fontSize = metrics.bodySp, fontWeight = FontWeight.Medium)
                Text(text = subtitle, color = palette.textMuted, fontSize = metrics.captionSp)
            }
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                modifier = Modifier.tvSkipFocus(),
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.Black,
                    checkedTrackColor = palette.accent,
                    uncheckedThumbColor = palette.textSecondary,
                    uncheckedTrackColor = Color(0x28FFFFFF),
                    uncheckedBorderColor = Color.Transparent
                )
            )
        }
        if (!isClassic) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(metrics.hairlineWidth)
                    .background(Color.White.copy(alpha = 0.08f))
            )
        }
    }
}

// Compact non-focusable device RAM / Internal Storage gauge tile (open hairline meter vs card tile)
@Composable
internal fun SystemResourceMeterTile(
    title: String,
    primaryText: String,
    trailingText: String,
    progress: Float,
    barColor: Color,
    palette: NexusPalette,
    modifier: Modifier = Modifier
) {
    val metrics = LocalNexusMetrics.current
    val tokens = LocalNexusTokens.current
    val isClassic = LocalAppUiStyle.current == AppUiStyleMode.CINEMA_CLASSIC
    val meterShape = RoundedCornerShape(if (isClassic) metrics.radiusLg else 0.dp)
    Column(
        modifier = modifier
            .clip(meterShape)
            .then(
                if (isClassic) {
                    Modifier
                        .background(palette.cardSurfaceBase.copy(alpha = 0.64f))
                        .border(tokens.idleBorderWidth, palette.glassHairline, meterShape)
                } else {
                    Modifier
                }
            )
            .padding(
                horizontal = if (isClassic) metrics.gapLg else metrics.gapXs,
                vertical = metrics.gapMd
            ),
        verticalArrangement = Arrangement.spacedBy(metrics.gapSm)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                color = barColor,
                fontSize = metrics.captionSp,
                fontWeight = FontWeight.Bold,
                letterSpacing = metrics.scaledSp(0.6f, min = 0.4f, max = 1.0f),
                maxLines = 1
            )
            if (trailingText.isNotEmpty()) {
                Text(
                    text = trailingText,
                    color = palette.textSecondary,
                    fontSize = metrics.captionSp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1
                )
            }
        }
        Text(
            text = primaryText,
            color = palette.textPrimary,
            fontFamily = NexusMonoFont,
            fontSize = metrics.bodySp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        LinearProgressIndicator(
            progress = { progress.coerceIn(0f, 1f) },
            color = barColor,
            trackColor = Color(0x22FFFFFF),
            modifier = Modifier
                .fillMaxWidth()
                .height(metrics.progressBarHeight)
                .clip(CircleShape)
        )
    }
}

// Compact non-focusable storage metric tile displayed inside the Storage Hygiene Monitor card
@Composable
internal fun StorageStatTile(
    label: String,
    value: String,
    palette: NexusPalette,
    modifier: Modifier = Modifier
) {
    val metrics = LocalNexusMetrics.current
    val isOpenStyle = LocalAppUiStyle.current != AppUiStyleMode.CINEMA_CLASSIC
    Column(
        modifier = modifier
            .then(
                if (isOpenStyle) {
                    Modifier.padding(vertical = metrics.gapXs)
                } else {
                    Modifier
                        .clip(RoundedCornerShape(metrics.radiusLg))
                        .background(Color.White.copy(alpha = 0.04f))
                        .padding(horizontal = metrics.gapLg, vertical = metrics.gapMd)
                }
            ),
        verticalArrangement = Arrangement.spacedBy(metrics.gapXs * 0.5f)
    ) {
        Text(
            text = label,
            color = palette.textMuted,
            fontSize = metrics.captionSp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = value,
            color = palette.textPrimary,
            fontFamily = NexusMonoFont,
            fontSize = metrics.bodySp,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
    }
}

@Composable
private fun SettingsAdaptiveContainer(
    isTopMode: Boolean,
    showOpenDivider: Boolean,
    palette: NexusPalette,
    modifier: Modifier = Modifier,
    topCategoryBar: @Composable () -> Unit,
    leftCategoryRail: @Composable () -> Unit,
    detailContent: @Composable (Modifier) -> Unit
) {
    val metrics = LocalNexusMetrics.current
    if (isTopMode) {
        Column(
            modifier = modifier,
            verticalArrangement = Arrangement.spacedBy(metrics.gapMd)
        ) {
            topCategoryBar()
            detailContent(Modifier.weight(1f).fillMaxWidth())
        }
    } else {
        Row(
            modifier = modifier,
            horizontalArrangement = Arrangement.spacedBy(metrics.gapLg)
        ) {
            leftCategoryRail()
            if (showOpenDivider) {
                Box(
                    modifier = Modifier
                        .width(metrics.hairlineWidth)
                        .fillMaxHeight()
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    Color.Transparent,
                                    Color.White.copy(alpha = 0.14f),
                                    palette.accent.copy(alpha = 0.20f),
                                    Color.Transparent
                                )
                            )
                        )
                )
            }
            detailContent(Modifier.weight(1f).fillMaxHeight())
        }
    }
}

private fun formatRelativeTime(tsMs: Long): String {
    if (tsMs <= 0L) return "Never"
    val diffSec = ((System.currentTimeMillis() - tsMs) / 1000L).coerceAtLeast(0L)
    return when {
        diffSec < 60L -> "Just now"
        diffSec < 3600L -> "${diffSec / 60L}m ago"
        diffSec < 86_400L -> "${diffSec / 3600L}h ago"
        else -> "${diffSec / 86_400L}d ago"
    }
}
