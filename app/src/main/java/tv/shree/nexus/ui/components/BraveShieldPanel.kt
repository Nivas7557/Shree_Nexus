package tv.shree.nexus.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tv.shree.nexus.model.DetectedMedia
import tv.shree.nexus.model.NexusSettingsState

// Active tab inside the right-side floating browser drawer
enum class RightPanelTab { STREAM_RADAR, SHREE_SHIELD }

// Right-Side Floating Rolling Drawer for ShreeSurf:
// - StreamRadar: Auto-rolls IN when valid streams are detected; docks cleanly on the right edge when empty.
// - ShreeShield: Ad/tracker protection summary + collapsible Advanced Controls (Element Blocker, Popups, Site Rules).
@Composable
fun RollingSnifferContainer(
    modifier: Modifier = Modifier,
    isExpanded: Boolean,
    activeTab: RightPanelTab,
    settings: NexusSettingsState,
    palette: NexusPalette,
    blockedCount: Int,
    currentHost: String,
    customBlockedCountForHost: Int,
    isCurrentSitePaused: Boolean = false,
    pageHasVideoTag: Boolean,
    detectedMediaList: List<DetectedMedia>,
    onSelectTab: (RightPanelTab) -> Unit,
    onExpand: (RightPanelTab) -> Unit,
    onCollapse: () -> Unit,
    onRescanPage: () -> Unit,
    onToggleShield: () -> Unit,
    onToggleCurrentSitePause: () -> Unit = {},
    onToggleAggressive: () -> Unit,
    onTogglePopupBlock: () -> Unit,
    onToggleThirdPartyRedirectBlock: () -> Unit,
    onToggleElementBlock: () -> Unit,
    onClearCustomBlocks: () -> Unit,
    onPlayStream: (DetectedMedia) -> Unit,
    onSaveStream: (DetectedMedia) -> Unit,
    onDownloadStream: (DetectedMedia) -> Unit
) {
    var advancedExpanded by remember { mutableStateOf(false) }

    Box(modifier = modifier.fillMaxHeight(), contentAlignment = Alignment.CenterEnd) {
        // Slim Glossy Dock Handle on Right Edge when Rolled Out
        AnimatedVisibility(
            visible = !isExpanded,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(120))
        ) {
            Column(
                modifier = Modifier
                    .padding(end = 8.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(palette.bgMid.copy(alpha = 0.88f))
                    .tvGlassFocusable(
                        palette = palette,
                        isSelected = detectedMediaList.isNotEmpty(),
                        cornerRadius = 16.dp
                    ) { onExpand(RightPanelTab.STREAM_RADAR) }
                    .padding(horizontal = 8.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                VectorIcon(
                    type = "STREAM",
                    tint = if (detectedMediaList.isNotEmpty()) palette.accent else palette.textSecondary,
                    modifier = Modifier.size(18.dp)
                )
                if (detectedMediaList.isNotEmpty()) {
                    Text(
                        text = detectedMediaList.size.toString(),
                        color = Color.Black,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .background(palette.accent, CircleShape)
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                } else if (pageHasVideoTag) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(palette.secondary)
                    )
                }
                VectorIcon("CHEVRON_LEFT", palette.textMuted, Modifier.size(13.dp))
            }
        }

        // Smooth Floating Roll-In Glass Panel from Right Edge
        AnimatedVisibility(
            visible = isExpanded,
            enter = slideInHorizontally(initialOffsetX = { it }, animationSpec = tween(240)) + fadeIn(tween(180)),
            exit = slideOutHorizontally(targetOffsetX = { it }, animationSpec = tween(200)) + fadeOut(tween(140))
        ) {
            val metrics = LocalNexusMetrics.current
            val drawerFocusRequester = remember { FocusRequester() }
            TvAutoFocusEffect(focusRequester = drawerFocusRequester, enabled = isExpanded, keys = arrayOf(activeTab))

            Column(
                modifier = Modifier
                    .width(metrics.drawerWidthMedium)
                    .fillMaxHeight()
                    .background(palette.bgTop.copy(alpha = 0.96f))
                    .border(0.75.dp, palette.glassHairline)
                    .tvModalCardContainer(focusRequester = drawerFocusRequester, onDismiss = onCollapse)
                    .padding(metrics.gapMd),
                verticalArrangement = Arrangement.spacedBy(metrics.gapMd)
            ) {
                // Header Tabs + Roll-Out Button
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        GlassDrawerTab(
                            label = "StreamRadar (${detectedMediaList.size})",
                            selected = activeTab == RightPanelTab.STREAM_RADAR,
                            palette = palette
                        ) { onSelectTab(RightPanelTab.STREAM_RADAR) }

                        GlassDrawerTab(
                            label = "ShreeShield ($blockedCount)",
                            selected = activeTab == RightPanelTab.SHREE_SHIELD,
                            palette = palette
                        ) { onSelectTab(RightPanelTab.SHREE_SHIELD) }
                    }

                    Box(
                        modifier = Modifier
                            .tvGlassFocusable(palette = palette, cornerRadius = 8.dp, borderlessWhenIdle = true) {
                                onCollapse()
                            }
                            .padding(7.dp)
                    ) {
                        VectorIcon("CHEVRON_RIGHT", palette.textSecondary, Modifier.size(15.dp))
                    }
                }

                when (activeTab) {
                    RightPanelTab.STREAM_RADAR -> {
                        if (detectedMediaList.isEmpty()) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(palette.glossyCardBrush(false, false))
                                    .border(0.75.dp, palette.glossyBorderBrush(false, false), RoundedCornerShape(14.dp))
                                    .padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    VectorIcon("STREAM", palette.accent, Modifier.size(18.dp))
                                    Text(
                                        text = if (pageHasVideoTag) "Video Player Found on Page" else "No Valid Streams Yet",
                                        color = palette.textPrimary,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                Text(
                                    text = "Videos never auto-play inside browser tabs. Try tapping Play on the webpage video once so StreamRadar can capture the link.",
                                    color = palette.textSecondary,
                                    fontSize = 12.sp,
                                    lineHeight = 17.sp
                                )
                                Row(
                                    modifier = Modifier
                                        .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = 9.dp) {
                                            onRescanPage()
                                        }
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    VectorIcon("REFRESH", palette.accent, Modifier.size(14.dp))
                                    Text("Rescan Page", color = palette.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Captured Valid Streams",
                                    color = palette.accent,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Box(
                                    modifier = Modifier
                                        .tvGlassFocusable(palette = palette, cornerRadius = 7.dp, borderlessWhenIdle = true) {
                                            onRescanPage()
                                        }
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    Text("Rescan", color = palette.textSecondary, fontSize = 11.sp)
                                }
                            }

                            LazyColumn(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(9.dp)
                            ) {
                                items(detectedMediaList, key = { it.url }) { media ->
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(13.dp))
                                            .background(palette.glossyCardBrush(false, false))
                                            .border(0.75.dp, palette.glossyBorderBrush(false, false), RoundedCornerShape(13.dp))
                                            .padding(11.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(7.dp)
                                        ) {
                                            Text(
                                                text = media.format,
                                                color = Color.Black,
                                                fontSize = 9.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier
                                                    .background(palette.accent, RoundedCornerShape(5.dp))
                                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                            if (media.sizeLabel.isNotBlank()) {
                                                Text(
                                                    text = media.sizeLabel,
                                                    color = palette.secondary,
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                            }
                                            Text(
                                                text = media.title,
                                                color = palette.textPrimary,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                        Text(
                                            text = media.host.ifBlank { media.url },
                                            color = palette.textMuted,
                                            fontSize = 10.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        val isTelegramLink = media.format.equals("TG", ignoreCase = true)
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            if (isTelegramLink) {
                                                RadarActionChip("PLAY", "Open In-App", palette, true, Modifier.weight(1.1f)) {
                                                    onPlayStream(media)
                                                }
                                                RadarActionChip("BOOKMARK", "Bookmark", palette, false, Modifier.weight(1f)) {
                                                    onSaveStream(media)
                                                }
                                            } else {
                                                RadarActionChip("PLAY", "Play", palette, true, Modifier.weight(1f)) {
                                                    onPlayStream(media)
                                                }
                                                RadarActionChip("BOOKMARK", "Save", palette, false, Modifier.weight(1f)) {
                                                    onSaveStream(media)
                                                }
                                                RadarActionChip("DOWNLOAD", "DL", palette, false, Modifier.weight(0.85f)) {
                                                    onDownloadStream(media)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    RightPanelTab.SHREE_SHIELD -> {
                        // Clean ShreeShield Panel: Master Toggle + Collapsible Advanced Controls
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(palette.glossyCardBrush(false, false))
                                .border(0.75.dp, palette.glossyBorderBrush(false, false), RoundedCornerShape(14.dp))
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            // Top Site Status + Master Shield Toggle (single unified D-Pad stop)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .tvGlassFocusable(
                                        palette = palette,
                                        isSelected = settings.shieldEnabled,
                                        cornerRadius = 11.dp
                                    ) { onToggleShield() }
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = if (settings.shieldEnabled) "ShreeShield is UP" else "ShreeShield is OFF",
                                        color = if (settings.shieldEnabled) palette.accent else palette.textMuted,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = currentHost.ifBlank { "ShreeSurf Start" },
                                        color = palette.textSecondary,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Switch(
                                    checked = settings.shieldEnabled,
                                    onCheckedChange = { onToggleShield() },
                                    modifier = Modifier.tvNonFocusableChild(),
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = Color.Black,
                                        checkedTrackColor = palette.accent
                                    )
                                )
                            }

                            // Brave Per-Site Shields Switch (pause protection for this domain only without disabling global Shields)
                            if (settings.shieldEnabled && currentHost.isNotBlank()) {
                                val siteUp = !isCurrentSitePaused
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .tvGlassFocusable(
                                            palette = palette,
                                            isSelected = isCurrentSitePaused,
                                            cornerRadius = 10.dp,
                                            borderlessWhenIdle = siteUp
                                        ) { onToggleCurrentSitePause() }
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                        Text(
                                            text = if (siteUp) "This Site: Shields UP" else "This Site: Shields PAUSED",
                                            color = if (siteUp) palette.textPrimary else palette.secondary,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = if (siteUp) "Tap to allow ads/scripts on $currentHost" else "Global protection stays ON for other sites",
                                            color = palette.textMuted,
                                            fontSize = 10.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Switch(
                                        checked = siteUp,
                                        onCheckedChange = { onToggleCurrentSitePause() },
                                        modifier = Modifier.tvNonFocusableChild(),
                                        colors = SwitchDefaults.colors(
                                            checkedThumbColor = Color.Black,
                                            checkedTrackColor = palette.accent
                                        )
                                    )
                                }
                            }

                            // Clean Blocked Counter Banner
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color(0x33000000))
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Trackers & Ads Blocked", color = palette.textSecondary, fontSize = 12.sp)
                                Text(
                                    text = "$blockedCount",
                                    color = palette.accent,
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            // Collapsible Advanced Controls Row (Clean, zero clutter)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .tvGlassFocusable(palette = palette, cornerRadius = 9.dp, borderlessWhenIdle = true) {
                                        advancedExpanded = !advancedExpanded
                                    }
                                    .padding(horizontal = 8.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Advanced Controls",
                                    color = palette.textPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                VectorIcon(
                                    type = if (advancedExpanded) "CHEVRON_DOWN" else "CHEVRON_RIGHT",
                                    tint = palette.accent,
                                    modifier = Modifier.size(15.dp)
                                )
                            }

                            AnimatedVisibility(
                                visible = advancedExpanded,
                                enter = expandVertically(tween(200)) + fadeIn(tween(150)),
                                exit = shrinkVertically(tween(180)) + fadeOut(tween(120))
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    ShieldOptionRow("Aggressive Ad Filtering", settings.aggressiveAdBlock, palette) {
                                        onToggleAggressive()
                                    }
                                    ShieldOptionRow("Block Popups & Overlays", settings.popupBlockEnabled, palette) {
                                        onTogglePopupBlock()
                                    }
                                    ShieldOptionRow("Block 3rd-Party Redirects", settings.browserBlockThirdPartyRedirects, palette) {
                                        onToggleThirdPartyRedirectBlock()
                                    }
                                    ShieldOptionRow("Element Blocker Picker", settings.elementBlockMode, palette) {
                                        onToggleElementBlock()
                                    }

                                    if (currentHost.isNotBlank() && customBlockedCountForHost > 0) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .tvGlassFocusable(palette = palette, cornerRadius = 8.dp) {
                                                    onClearCustomBlocks()
                                                }
                                                .padding(horizontal = 10.dp, vertical = 8.dp)
                                        ) {
                                            Text(
                                                text = "Clear $customBlockedCountForHost hidden elements on $currentHost",
                                                color = palette.danger,
                                                fontSize = 11.sp,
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
            }
        }
    }
}

// Tab switcher pill at the top of the right-side floating panel
@Composable
private fun GlassDrawerTab(
    label: String,
    selected: Boolean,
    palette: NexusPalette,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .tvGlassFocusable(
                palette = palette,
                isSelected = selected,
                cornerRadius = 9.dp,
                borderlessWhenIdle = true,
                onClick = onClick
            )
            .padding(horizontal = 9.dp, vertical = 6.dp)
    ) {
        Text(
            text = label,
            color = if (selected) palette.accent else palette.textSecondary,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

// Action button (Play / Save / Download) displayed on each captured StreamRadar item
@Composable
private fun RadarActionChip(
    icon: String,
    label: String,
    palette: NexusPalette,
    primary: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Row(
        modifier = modifier
            .tvGlassFocusable(
                palette = palette,
                isSelected = primary,
                cornerRadius = 8.dp,
                onClick = onClick
            )
            .padding(horizontal = 6.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        VectorIcon(icon, if (primary) palette.accent else palette.textPrimary, Modifier.size(12.dp))
        Spacer(Modifier.width(4.dp))
        Text(label, color = palette.textPrimary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

// Single toggle row inside ShreeShield's collapsible Advanced Controls
@Composable
private fun ShieldOptionRow(
    label: String,
    checked: Boolean,
    palette: NexusPalette,
    onToggle: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .tvGlassFocusable(palette = palette, cornerRadius = 9.dp, borderlessWhenIdle = true) {
                onToggle()
            }
            .padding(horizontal = 8.dp, vertical = 3.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = palette.textPrimary, fontSize = 12.sp)
        Switch(
            checked = checked,
            onCheckedChange = { onToggle() },
            modifier = Modifier.tvNonFocusableChild(),
            colors = SwitchDefaults.colors(checkedThumbColor = Color.Black, checkedTrackColor = palette.accent)
        )
    }
}
