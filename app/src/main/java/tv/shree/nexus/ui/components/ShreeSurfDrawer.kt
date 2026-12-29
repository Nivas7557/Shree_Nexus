package tv.shree.nexus.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import tv.shree.nexus.engine.EasyListEngine
import tv.shree.nexus.engine.ShieldFilterPreset
import tv.shree.nexus.model.DetectedMedia
import tv.shree.nexus.model.NexusSettingsState
import java.util.Locale

enum class RightPanelTab {
    STREAM_RADAR,
    SHREE_SHIELD
}

/**
 * TV & touch edge dock pill pinned on the right border of ShreeSurf viewport.
 * Pressing OK opens ShreeSurfDrawerDialog; pressing Left returns focus cleanly to the web viewport.
 */
@Composable
fun StreamRadarDockHandle(
    streamCount: Int,
    pageHasVideoTag: Boolean,
    shieldBlockedCount: Int,
    palette: NexusPalette,
    focusRequester: FocusRequester,
    upTarget: FocusRequester,
    leftTarget: FocusRequester,
    pointerEnabled: Boolean = true,
    onOpenTab: (RightPanelTab) -> Unit,
    modifier: Modifier = Modifier
) {
    val metrics = LocalNexusMetrics.current
    val tokens = LocalNexusTokens.current
    val active = streamCount > 0 || pageHasVideoTag
    val shieldDockRequester = remember { FocusRequester() }
    val dockShape = RoundedCornerShape(
        topStart = tokens.radiusLg,
        bottomStart = tokens.radiusLg,
        topEnd = tokens.radiusMd,
        bottomEnd = tokens.radiusMd
    )
    Column(
        modifier = modifier
            .tvDpadIsolate()
            .padding(end = metrics.gapXs)
            .clip(dockShape)
            .background(palette.cardSurfaceBase.copy(alpha = if (streamCount > 0) 0.94f else 0.84f))
            .then(
                if (streamCount > 0) {
                    Modifier.border(
                        width = metrics.hairlineWidth * 1.2f,
                        color = palette.accent.copy(alpha = 0.55f),
                        shape = dockShape
                    )
                } else {
                    Modifier
                }
            )
            .padding(metrics.gapXs),
        verticalArrangement = Arrangement.spacedBy(metrics.gapSm),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Focusable Radar dock pill: let D-Pad Left follow focusProperties back to WebView and Up return to Toolbar
        Column(
            modifier = Modifier
                .focusRequester(focusRequester)
                .focusProperties {
                    up = upTarget
                    down = shieldDockRequester
                    left = leftTarget
                    right = FocusRequester.Cancel
                }
                .onPreviewKeyEvent { ev ->
                    val isArrow = ev.key == Key.DirectionLeft || ev.key == Key.DirectionUp ||
                        ev.key == Key.DirectionDown || ev.key == Key.DirectionRight
                    if (!isArrow) return@onPreviewKeyEvent false
                    if (ev.type == KeyEventType.KeyUp) return@onPreviewKeyEvent true
                    if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (ev.key) {
                        Key.DirectionLeft -> {
                            runCatching {
                                if (pointerEnabled) leftTarget.requestFocus() else upTarget.requestFocus()
                            }
                            true
                        }
                        Key.DirectionUp -> {
                            runCatching { upTarget.requestFocus() }
                            true
                        }
                        Key.DirectionDown -> {
                            runCatching { shieldDockRequester.requestFocus() }
                            true
                        }
                        Key.DirectionRight -> true
                        else -> false
                    }
                }
                .tvGlassFocusable(palette = palette, isSelected = active, cornerRadius = tokens.radiusMd) {
                    onOpenTab(RightPanelTab.STREAM_RADAR)
                }
                .padding(horizontal = metrics.gapSm, vertical = metrics.gapMd),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(metrics.gapXs)
        ) {
            VectorIcon("STREAM", if (streamCount > 0) palette.accent else palette.textSecondary, Modifier.size(metrics.iconMd))
            Text(
                text = if (streamCount > 0) "$streamCount" else "Radar",
                color = if (streamCount > 0) palette.accent else palette.textPrimary,
                fontSize = metrics.labelSp,
                fontWeight = FontWeight.Bold
            )
        }

        Column(
            modifier = Modifier
                .focusRequester(shieldDockRequester)
                .focusProperties {
                    up = focusRequester
                    left = leftTarget
                    down = FocusRequester.Cancel
                    right = FocusRequester.Cancel
                }
                .onPreviewKeyEvent { ev ->
                    val isArrow = ev.key == Key.DirectionLeft || ev.key == Key.DirectionUp ||
                        ev.key == Key.DirectionDown || ev.key == Key.DirectionRight
                    if (!isArrow) return@onPreviewKeyEvent false
                    if (ev.type == KeyEventType.KeyUp) return@onPreviewKeyEvent true
                    if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (ev.key) {
                        Key.DirectionLeft -> {
                            runCatching {
                                if (pointerEnabled) leftTarget.requestFocus() else upTarget.requestFocus()
                            }
                            true
                        }
                        Key.DirectionUp -> {
                            runCatching { focusRequester.requestFocus() }
                            true
                        }
                        Key.DirectionDown, Key.DirectionRight -> true
                        else -> false
                    }
                }
                .tvGlassFocusable(palette = palette, cornerRadius = tokens.radiusMd) {
                    onOpenTab(RightPanelTab.SHREE_SHIELD)
                }
                .padding(horizontal = metrics.gapSm, vertical = metrics.gapSm),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(tokens.spaceXs * 0.75f)
        ) {
            VectorIcon("SHIELD", palette.accent, Modifier.size(metrics.iconSm))
            Text(
                text = "$shieldBlockedCount",
                color = palette.textSecondary,
                fontSize = metrics.captionSp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

/**
 * Isolated Dialog Window drawer for StreamRadar & ShreeShield.
 * Because it lives in its own Dialog window, WebView focus can NEVER trap or fight TV D-Pad controls.
 */
@Composable
fun ShreeSurfDrawerDialog(
    activeTab: RightPanelTab,
    settings: NexusSettingsState,
    palette: NexusPalette,
    blockedCount: Int,
    currentHost: String,
    customBlockedCountForHost: Int,
    isCurrentSitePaused: Boolean,
    pageHasVideoTag: Boolean,
    detectedMediaList: List<DetectedMedia>,
    onSelectTab: (RightPanelTab) -> Unit,
    onRescanPage: () -> Unit,
    onToggleShield: () -> Unit,
    onToggleCurrentSitePause: () -> Unit,
    onToggleAggressive: () -> Unit,
    onTogglePopupBlock: () -> Unit,
    onToggleThirdPartyRedirectBlock: () -> Unit,
    onToggleElementBlock: () -> Unit,
    onClearCustomBlocks: () -> Unit,
    onApplyShieldPreset: (ShieldFilterPreset) -> Unit,
    onOpenShieldSettings: () -> Unit,
    onPlayStream: (DetectedMedia) -> Unit,
    onSaveStream: (DetectedMedia) -> Unit,
    onDownloadStream: (DetectedMedia) -> Unit,
    onClose: () -> Unit
) {
    // Collect shield engine state in a lifecycle-aware manner so updates pause when backgrounded
    val shieldState by EasyListEngine.state.collectAsStateWithLifecycle()

    val streamTabFocus = remember { FocusRequester() }
    val shieldTabFocus = remember { FocusRequester() }
    val closeFocus = remember { FocusRequester() }
    val rescanFocus = remember { FocusRequester() }
    val firstStreamPlayFocus = remember { FocusRequester() }
    val shieldMasterFocus = remember { FocusRequester() }

    val initialTargetFocus = remember(activeTab, detectedMediaList.isNotEmpty()) {
        when (activeTab) {
            RightPanelTab.STREAM_RADAR -> if (detectedMediaList.isNotEmpty()) firstStreamPlayFocus else rescanFocus
            RightPanelTab.SHREE_SHIELD -> shieldMasterFocus
        }
    }

    Dialog(
        onDismissRequest = onClose,
        properties = NexusDialogProperties
    ) {
        NexusResponsiveDialogHost {
        val safeMetrics = LocalNexusMetrics.current
        val safeTokens = LocalNexusTokens.current
        BackHandler { onClose() }
        // Anchor initial focus only on drawer open or tab switch — never yank focus when live streams arrive
        TvModalFocusAnchor(
            focusRequester = initialTargetFocus,
            enabled = true,
            keys = arrayOf("surfDrawer", activeTab)
        )

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0x4D020706))
                .tvScrimDismiss { onClose() },
            contentAlignment = Alignment.CenterEnd
        ) {
            Column(
                modifier = Modifier
                    .nexusDialogSafePadding()
                    .fillMaxHeight()
                    .width(safeMetrics.drawerWidthWide)
                    .padding(safeMetrics.gapSm)
                    .cinemaDialogSurface(palette = palette, cornerRadius = safeMetrics.radiusXl, borderColor = palette.glassHairline)
                    .tvModalSurface(onDismiss = onClose)
                    .padding(safeMetrics.gapLg),
                verticalArrangement = Arrangement.spacedBy(safeMetrics.gapMd)
            ) {
                val activeBodyTopTarget = when (activeTab) {
                    RightPanelTab.STREAM_RADAR -> rescanFocus
                    RightPanelTab.SHREE_SHIELD -> shieldMasterFocus
                }

                // Header Tabs + Close (flat Row, no focusGroup/tvFocusMemory so D-Pad Down always enters body)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(safeMetrics.gapSm),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .focusRequester(streamTabFocus)
                            .tvFocusDirections(
                                down = activeBodyTopTarget,
                                right = shieldTabFocus
                            )
                            .tvGlassFocusable(
                                palette = palette,
                                isSelected = activeTab == RightPanelTab.STREAM_RADAR,
                                cornerRadius = safeTokens.radiusMd
                            ) { onSelectTab(RightPanelTab.STREAM_RADAR) }
                            .padding(horizontal = safeMetrics.gapSm, vertical = safeMetrics.gapSm),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        VectorIcon("STREAM", if (activeTab == RightPanelTab.STREAM_RADAR) palette.accent else palette.textMuted, Modifier.size(safeMetrics.iconSm))
                        Spacer(Modifier.width(safeMetrics.gapXs))
                        Text(
                            text = "Radar (${detectedMediaList.size})",
                            color = if (activeTab == RightPanelTab.STREAM_RADAR) palette.accent else palette.textPrimary,
                            fontSize = safeMetrics.bodySp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                    }

                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .focusRequester(shieldTabFocus)
                            .tvFocusDirections(
                                left = streamTabFocus,
                                down = activeBodyTopTarget,
                                right = closeFocus
                            )
                            .tvGlassFocusable(
                                palette = palette,
                                isSelected = activeTab == RightPanelTab.SHREE_SHIELD,
                                cornerRadius = safeTokens.radiusMd
                            ) { onSelectTab(RightPanelTab.SHREE_SHIELD) }
                            .padding(horizontal = safeMetrics.gapSm, vertical = safeMetrics.gapSm),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        VectorIcon("SHIELD", if (activeTab == RightPanelTab.SHREE_SHIELD) palette.accent else palette.textMuted, Modifier.size(safeMetrics.iconSm))
                        Spacer(Modifier.width(safeMetrics.gapXs))
                        Text(
                            text = "Shield ($blockedCount)",
                            color = if (activeTab == RightPanelTab.SHREE_SHIELD) palette.accent else palette.textPrimary,
                            fontSize = safeMetrics.bodySp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                    }

                    Box(
                        modifier = Modifier
                            .size(safeMetrics.toolbarBtnHeight)
                            .focusRequester(closeFocus)
                            .tvFocusDirections(
                                left = shieldTabFocus,
                                down = activeBodyTopTarget
                            )
                            .cinemaCircleFocusable(palette.accent) { onClose() },
                        contentAlignment = Alignment.Center
                    ) {
                        VectorIcon("CLOSE", Color.White, Modifier.size(safeMetrics.iconSm))
                    }
                }

                // Drawer Body
                when (activeTab) {
                    RightPanelTab.STREAM_RADAR -> {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(rescanFocus)
                                .tvFocusDirections(
                                    up = streamTabFocus,
                                    down = if (detectedMediaList.isNotEmpty()) firstStreamPlayFocus else FocusRequester.Default
                                )
                                .tvGlassFocusable(palette = palette, cornerRadius = safeTokens.radiusMd) {
                                    onRescanPage()
                                }
                                .padding(horizontal = safeMetrics.gapMd, vertical = safeMetrics.gapSm),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(safeMetrics.gapSm)
                        ) {
                            VectorIcon("REFRESH", palette.accent, Modifier.size(safeMetrics.iconSm))
                            Text(
                                text = "Rescan Page for Video Streams",
                                color = palette.textPrimary,
                                fontSize = safeMetrics.bodySp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f)
                            )
                            if (pageHasVideoTag && detectedMediaList.isEmpty()) {
                                Text("Video Detected", color = palette.accent, fontSize = safeMetrics.labelSp, fontWeight = FontWeight.Bold)
                            }
                        }

                        if (detectedMediaList.isEmpty()) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(safeTokens.radiusLg))
                                    .background(Color.White.copy(alpha = 0.035f))
                                    .padding(safeMetrics.dialogInnerPad),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(safeMetrics.gapSm)
                                ) {
                                    VectorIcon("STREAM", palette.textMuted, Modifier.size(safeMetrics.iconLg))
                                    Text(
                                        text = if (pageHasVideoTag) "Video tag found — start playback briefly or tap Rescan" else "No streams captured yet",
                                        color = palette.textPrimary,
                                        fontSize = safeMetrics.bodySp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = "Play a video on the page or open Telegram media and StreamRadar will capture HLS, MP4, DASH, and Telegram streams automatically.",
                                        color = palette.textMuted,
                                        fontSize = safeMetrics.labelSp
                                    )
                                }
                            }
                        } else {
                            val radarListState = rememberLazyListState()
                            val stableDetectedMedia = remember(detectedMediaList) {
                                detectedMediaList.distinctBy { it.url }
                            }
                            LazyColumn(
                                state = radarListState,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .tvDpadScrollContainer(radarListState, isVertical = true),
                                contentPadding = PaddingValues(vertical = safeMetrics.gapXs, horizontal = safeMetrics.gapXs),
                                verticalArrangement = Arrangement.spacedBy(safeMetrics.gapMd)
                            ) {
                                itemsIndexed(stableDetectedMedia, key = { _, item -> "radar_${item.url}" }) { idx, media ->
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(safeTokens.radiusLg))
                                            .background(Color.White.copy(alpha = 0.042f))
                                            .padding(safeMetrics.gapLg),
                                        verticalArrangement = Arrangement.spacedBy(safeMetrics.gapMd)
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(safeMetrics.gapSm)
                                        ) {
                                            Text(
                                                text = media.format.uppercase(Locale.US),
                                                color = Color.Black,
                                                fontSize = safeMetrics.captionSp,
                                                fontWeight = FontWeight.ExtraBold,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(safeTokens.radiusSm))
                                                    .background(palette.accent)
                                                    .padding(horizontal = safeMetrics.gapSm, vertical = safeTokens.spaceXs * 0.5f)
                                            )
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = media.title.ifBlank { "Captured Stream" },
                                                    color = palette.textPrimary,
                                                    fontSize = safeMetrics.bodySp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = media.host.ifBlank { media.url.take(40) },
                                                    color = palette.textMuted,
                                                    fontSize = safeMetrics.labelSp,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }

                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(safeMetrics.gapSm)
                                        ) {
                                            // Equal-width primary Play button
                                            Row(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .then(
                                                        if (idx == 0) {
                                                            Modifier
                                                                .focusRequester(firstStreamPlayFocus)
                                                                .tvFocusDirections(up = rescanFocus)
                                                        } else {
                                                            Modifier
                                                        }
                                                    )
                                                    .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = safeTokens.radiusSm) {
                                                        onPlayStream(media)
                                                    }
                                                    .padding(horizontal = safeMetrics.gapSm, vertical = safeMetrics.gapSm),
                                                horizontalArrangement = Arrangement.Center,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                VectorIcon("PLAY", palette.accent, Modifier.size(safeMetrics.iconXs))
                                                Spacer(Modifier.width(safeMetrics.gapXs))
                                                Text(
                                                    text = "Play",
                                                    color = palette.accent,
                                                    fontSize = safeMetrics.labelSp,
                                                    fontWeight = FontWeight.Bold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }

                                            // Equal-width Download button with full label
                                            Row(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .tvGlassFocusable(palette = palette, cornerRadius = safeTokens.radiusSm) {
                                                        onDownloadStream(media)
                                                    }
                                                    .padding(horizontal = safeMetrics.gapSm, vertical = safeMetrics.gapSm),
                                                horizontalArrangement = Arrangement.Center,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                VectorIcon("DOWNLOAD", palette.textPrimary, Modifier.size(safeMetrics.iconXs))
                                                Spacer(Modifier.width(safeMetrics.gapXs))
                                                Text(
                                                    text = "Download",
                                                    color = palette.textPrimary,
                                                    fontSize = safeMetrics.labelSp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }

                                            // Equal-width Save to Player button with full label
                                            Row(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .tvGlassFocusable(palette = palette, cornerRadius = safeTokens.radiusSm) {
                                                        onSaveStream(media)
                                                    }
                                                    .padding(horizontal = safeMetrics.gapSm, vertical = safeMetrics.gapSm),
                                                horizontalArrangement = Arrangement.Center,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                VectorIcon("PLUS", palette.secondary, Modifier.size(safeMetrics.iconXs))
                                                Spacer(Modifier.width(safeMetrics.gapXs))
                                                Text(
                                                    text = "Save to Player",
                                                    color = palette.textPrimary,
                                                    fontSize = safeMetrics.labelSp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    RightPanelTab.SHREE_SHIELD -> {
                        val shieldScrollState = rememberScrollState()
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .tvDpadScrollContainer(shieldScrollState, isVertical = true)
                                .verticalScroll(shieldScrollState),
                            verticalArrangement = Arrangement.spacedBy(safeMetrics.gapSm)
                        ) {
                            DrawerToggleRow(
                                label = "ShreeShield Ad & Tracker Blocker",
                                subtitle = "${shieldState.totalActiveFilters} active binary rules • $blockedCount blocked this session",
                                checked = settings.shieldEnabled,
                                palette = palette,
                                modifier = Modifier
                                    .focusRequester(shieldMasterFocus)
                                    .tvFocusDirections(up = shieldTabFocus)
                            ) { onToggleShield() }

                            if (currentHost.isNotBlank()) {
                                DrawerToggleRow(
                                    label = if (isCurrentSitePaused) "Paused on $currentHost" else "Pause Shield on $currentHost",
                                    subtitle = if (isCurrentSitePaused) "Tap to resume blocking on this site" else "Whitelist this host while keeping shield on",
                                    checked = isCurrentSitePaused,
                                    palette = palette
                                ) { onToggleCurrentSitePause() }
                            }

                            DrawerToggleRow(
                                label = "Aggressive Third-Party Blocking",
                                subtitle = "Tightens cross-domain script and iframe blocking",
                                checked = settings.aggressiveAdBlock,
                                palette = palette
                            ) { onToggleAggressive() }

                            DrawerToggleRow(
                                label = "Popup & Popunder Gate",
                                subtitle = "Intercepts ad popunders while prompting on real new tabs",
                                checked = settings.popupBlockEnabled,
                                palette = palette
                            ) { onTogglePopupBlock() }

                            DrawerToggleRow(
                                label = "Block 3rd-Party Redirect Hops",
                                subtitle = "Stops automatic click-jacked off-site redirects",
                                checked = settings.browserBlockThirdPartyRedirects,
                                palette = palette
                            ) { onToggleThirdPartyRedirectBlock() }

                            DrawerToggleRow(
                                label = "Interactive Element Picker",
                                subtitle = "Tap any banner or overlay on the page to hide permanently",
                                checked = settings.elementBlockMode,
                                palette = palette
                            ) { onToggleElementBlock() }

                            if (customBlockedCountForHost > 0) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .tvGlassFocusable(palette = palette, cornerRadius = safeTokens.radiusMd) { onClearCustomBlocks() }
                                        .padding(horizontal = safeMetrics.gapMd, vertical = safeMetrics.gapSm)
                                ) {
                                    Text(
                                        text = "Clear $customBlockedCountForHost Saved Element Rules on $currentHost",
                                        color = Color(0xFFF87171),
                                        fontSize = safeMetrics.bodySp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(safeMetrics.gapSm)
                            ) {
                                listOf(ShieldFilterPreset.BALANCED, ShieldFilterPreset.MAXIMUM).forEach { preset ->
                                    val selected = shieldState.preset == preset
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .tvGlassFocusable(palette = palette, isSelected = selected, cornerRadius = safeTokens.radiusMd) {
                                                onApplyShieldPreset(preset)
                                            }
                                            .padding(vertical = safeMetrics.gapSm),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = preset.label,
                                            color = if (selected) palette.accent else palette.textPrimary,
                                            fontSize = safeMetrics.bodySp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }

                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = safeTokens.radiusMd) {
                                        onOpenShieldSettings()
                                    }
                                    .padding(horizontal = safeMetrics.gapMd, vertical = safeMetrics.gapSm),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "Configure Filter Lists & Manual Rules",
                                    color = palette.accent,
                                    fontSize = safeMetrics.bodySp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
        }
        }
    }
}

@Composable
private fun DrawerToggleRow(
    label: String,
    subtitle: String,
    checked: Boolean,
    palette: NexusPalette,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val metrics = LocalNexusMetrics.current
    val tokens = LocalNexusTokens.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .tvGlassFocusable(palette = palette, isSelected = checked, cornerRadius = tokens.radiusLg, borderlessWhenIdle = true, onClick = onClick)
            .padding(horizontal = metrics.gapLg, vertical = metrics.gapMd),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = metrics.gapSm)) {
            Text(text = label, color = palette.textPrimary, fontSize = metrics.bodySp, fontWeight = FontWeight.SemiBold)
            Text(text = subtitle, color = palette.textMuted, fontSize = metrics.labelSp)
        }
        Switch(
            checked = checked,
            onCheckedChange = { onClick() },
            modifier = Modifier.tvSkipFocus(),
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.Black,
                checkedTrackColor = palette.accent
            )
        )
    }
}
