package tv.shree.nexus.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tv.shree.nexus.model.DetectedMedia
import tv.shree.nexus.model.NexusSettingsState

enum class RightPanelTab { SNIFFER, SHIELDS }

/**
 * Right-Side Rolling Video Sniffer & Brave Shields Panel:
 * - Auto rolls IN from right when valid video streams are captured.
 * - Rolls OUT and docks cleanly at the right edge when 0 streams exist or when collapsed.
 * - Shows clear intimation ("Tap Play on the video to capture stream") if nothing captured yet.
 */
@Composable
fun RollingSnifferContainer(
    modifier: Modifier = Modifier,
    isExpanded: Boolean,
    activeTab: RightPanelTab,
    settings: NexusSettingsState,
    blockedCount: Int,
    currentHost: String,
    customBlockedCountForHost: Int,
    pageHasVideoTag: Boolean,
    detectedMediaList: List<DetectedMedia>,
    onSelectTab: (RightPanelTab) -> Unit,
    onExpand: (RightPanelTab) -> Unit,
    onCollapse: () -> Unit,
    onRescanPage: () -> Unit,
    onToggleAdBlock: () -> Unit,
    onTogglePopupBlock: () -> Unit,
    onToggleElementBlock: () -> Unit,
    onClearCustomBlocks: () -> Unit,
    onPlayStream: (DetectedMedia) -> Unit,
    onSaveStream: (DetectedMedia) -> Unit,
    onDownloadStream: (DetectedMedia) -> Unit
) {
    Box(modifier = modifier.fillMaxHeight(), contentAlignment = Alignment.CenterEnd) {
        // Docked Right-Edge Handle when Rolled Out (minimal footprint, instant peek)
        AnimatedVisibility(
            visible = !isExpanded,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(120))
        ) {
            Column(
                modifier = Modifier
                    .padding(end = 6.dp)
                    .tvFocusable(
                        accentColor = if (detectedMediaList.isNotEmpty()) NexusColors.CyanAccent else settings.accentColor,
                        isSelected = detectedMediaList.isNotEmpty(),
                        cornerRadius = 12.dp,
                        normalBg = Color(0xE60D1118),
                        onClick = { onExpand(RightPanelTab.SNIFFER) }
                    )
                    .padding(horizontal = 8.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                VectorIcon(
                    type = "STREAM",
                    tint = if (detectedMediaList.isNotEmpty()) NexusColors.CyanAccent else NexusColors.TextSecondary,
                    modifier = Modifier.size(18.dp)
                )
                if (detectedMediaList.isNotEmpty()) {
                    Text(
                        text = detectedMediaList.size.toString(),
                        color = Color.Black,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .background(NexusColors.CyanAccent, RoundedCornerShape(6.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                } else if (pageHasVideoTag) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .background(settings.accentColor, RoundedCornerShape(4.dp))
                    )
                }
                VectorIcon(
                    type = "BACK",
                    tint = NexusColors.TextMuted,
                    modifier = Modifier.size(14.dp)
                )
            }
        }

        // Smooth Roll-In Right Banner
        AnimatedVisibility(
            visible = isExpanded,
            enter = slideInHorizontally(
                initialOffsetX = { it },
                animationSpec = tween(durationMillis = 240)
            ) + fadeIn(tween(180)),
            exit = slideOutHorizontally(
                targetOffsetX = { it },
                animationSpec = tween(durationMillis = 200)
            ) + fadeOut(tween(140))
        ) {
            Column(
                modifier = Modifier
                    .width(320.dp)
                    .fillMaxHeight()
                    .background(Color(0xF50D1118))
                    .border(1.dp, NexusColors.BorderSubtle)
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Header + Roll-Out Close Button
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        DrawerTabChip(
                            label = "Sniffer (${detectedMediaList.size})",
                            selected = activeTab == RightPanelTab.SNIFFER,
                            accentColor = NexusColors.CyanAccent
                        ) { onSelectTab(RightPanelTab.SNIFFER) }

                        DrawerTabChip(
                            label = "Shields ($blockedCount)",
                            selected = activeTab == RightPanelTab.SHIELDS,
                            accentColor = settings.accentColor
                        ) { onSelectTab(RightPanelTab.SHIELDS) }
                    }

                    Box(
                        modifier = Modifier
                            .tvFocusable(accentColor = settings.accentColor, cornerRadius = 8.dp) {
                                onCollapse()
                            }
                            .padding(7.dp)
                    ) {
                        VectorIcon("FORWARD", NexusColors.TextSecondary, Modifier.size(15.dp))
                    }
                }

                when (activeTab) {
                    RightPanelTab.SNIFFER -> {
                        if (detectedMediaList.isEmpty()) {
                            // Clear User Intimation when no stream is captured yet
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(NexusColors.BgCard, RoundedCornerShape(10.dp))
                                    .padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    VectorIcon("STREAM", settings.accentColor, Modifier.size(18.dp))
                                    Text(
                                        text = if (pageHasVideoTag) "Video Detected on Page" else "No Streams Captured Yet",
                                        color = NexusColors.TextPrimary,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                Text(
                                    text = "Videos never auto-play inside browser tabs. Try tapping Play on the webpage video once so ShreeNexus can capture the valid stream link.",
                                    color = NexusColors.TextSecondary,
                                    fontSize = 12.sp,
                                    lineHeight = 17.sp
                                )
                                Row(
                                    modifier = Modifier
                                        .tvFocusable(
                                            accentColor = settings.accentColor,
                                            isSelected = true,
                                            cornerRadius = 8.dp
                                        ) { onRescanPage() }
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    VectorIcon("REFRESH", settings.accentColor, Modifier.size(14.dp))
                                    Text("Rescan Page", color = NexusColors.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Valid Captured Streams",
                                    color = NexusColors.CyanAccent,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Box(
                                    modifier = Modifier
                                        .tvFocusable(accentColor = NexusColors.CyanAccent, cornerRadius = 6.dp) {
                                            onRescanPage()
                                        }
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    Text("Rescan", color = NexusColors.TextSecondary, fontSize = 11.sp)
                                }
                            }

                            LazyColumn(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(detectedMediaList, key = { it.url }) { media ->
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .background(NexusColors.BgCard, RoundedCornerShape(10.dp))
                                            .border(1.dp, NexusColors.BorderSubtle, RoundedCornerShape(10.dp))
                                            .padding(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(7.dp)
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(
                                                text = media.format,
                                                color = Color.Black,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier
                                                    .background(NexusColors.CyanAccent, RoundedCornerShape(4.dp))
                                                    .padding(horizontal = 5.dp, vertical = 2.dp)
                                            )
                                            Text(
                                                text = media.title,
                                                color = NexusColors.TextPrimary,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                        Text(
                                            text = media.host.ifBlank { media.url },
                                            color = NexusColors.TextMuted,
                                            fontSize = 10.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            SnifferActionButton(
                                                icon = "PLAY",
                                                label = "Play",
                                                accentColor = NexusColors.CyanAccent,
                                                modifier = Modifier.weight(1f)
                                            ) { onPlayStream(media) }

                                            SnifferActionButton(
                                                icon = "BOOKMARK",
                                                label = "Save",
                                                accentColor = settings.accentColor,
                                                modifier = Modifier.weight(1f)
                                            ) { onSaveStream(media) }

                                            SnifferActionButton(
                                                icon = "DOWNLOAD",
                                                label = "DL",
                                                accentColor = NexusColors.GreenAccent,
                                                modifier = Modifier.weight(0.85f)
                                            ) { onDownloadStream(media) }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    RightPanelTab.SHIELDS -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(NexusColors.BgCard, RoundedCornerShape(10.dp))
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "Ads & Trackers Blocked: $blockedCount",
                                color = NexusColors.CyanAccent,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                            ShieldToggleRow("Ad & Tracker Blocker", settings.adBlockEnabled, settings.accentColor) {
                                onToggleAdBlock()
                            }
                            ShieldToggleRow("Block Spam Popups", settings.popupBlockEnabled, settings.accentColor) {
                                onTogglePopupBlock()
                            }
                            ShieldToggleRow("Element Picker Mode", settings.elementBlockMode, settings.accentColor) {
                                onToggleElementBlock()
                            }

                            if (currentHost.isNotBlank() && customBlockedCountForHost > 0) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .tvFocusable(accentColor = NexusColors.DangerAccent, cornerRadius = 8.dp) {
                                            onClearCustomBlocks()
                                        }
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        "Reset $customBlockedCountForHost blocked on $currentHost",
                                        color = NexusColors.DangerAccent,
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

@Composable
private fun DrawerTabChip(
    label: String,
    selected: Boolean,
    accentColor: Color,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .tvFocusable(
                accentColor = accentColor,
                isSelected = selected,
                cornerRadius = 8.dp,
                onClick = onClick
            )
            .padding(horizontal = 9.dp, vertical = 6.dp)
    ) {
        Text(
            text = label,
            color = if (selected) accentColor else NexusColors.TextSecondary,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun SnifferActionButton(
    icon: String,
    label: String,
    accentColor: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Row(
        modifier = modifier
            .tvFocusable(
                accentColor = accentColor,
                isSelected = false,
                cornerRadius = 7.dp,
                normalBg = accentColor.copy(alpha = 0.14f),
                onClick = onClick
            )
            .padding(horizontal = 6.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        VectorIcon(icon, accentColor, Modifier.size(12.dp))
        Spacer(Modifier.width(4.dp))
        Text(label, color = NexusColors.TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
private fun ShieldToggleRow(
    label: String,
    checked: Boolean,
    accentColor: Color,
    onToggle: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .tvFocusable(accentColor = accentColor, cornerRadius = 8.dp, normalBg = NexusColors.BgRoot) {
                onToggle()
            }
            .padding(horizontal = 10.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = NexusColors.TextPrimary, fontSize = 12.sp)
        Switch(
            checked = checked,
            onCheckedChange = { onToggle() },
            colors = SwitchDefaults.colors(checkedThumbColor = Color.Black, checkedTrackColor = accentColor)
        )
    }
}
