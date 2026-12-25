package tv.shree.nexus.ui.screens

import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import tv.shree.nexus.model.LiveTvRemoteAction
import tv.shree.nexus.model.NexusSettingsState
import tv.shree.nexus.model.PipCorner
import tv.shree.nexus.model.PlayerRemoteAction
import tv.shree.nexus.ui.components.LocalNexusMetrics
import tv.shree.nexus.ui.components.NexusPalette
import tv.shree.nexus.ui.components.VectorIcon

private data class LiveTvKeySlot(
    val id: String,
    val keyLabel: String,
    val defaultAction: LiveTvRemoteAction,
    val currentAction: (NexusSettingsState) -> LiveTvRemoteAction,
    val onApply: (NexusSettingsState, LiveTvRemoteAction) -> NexusSettingsState
)

private data class PlayerKeySlot(
    val id: String,
    val keyLabel: String,
    val defaultAction: PlayerRemoteAction,
    val currentAction: (NexusSettingsState) -> PlayerRemoteAction,
    val onApply: (NexusSettingsState, PlayerRemoteAction) -> NexusSettingsState
)

private val LIVE_TV_KEY_SLOTS = listOf(
    LiveTvKeySlot("live_up", "D-Pad Up", LiveTvRemoteAction.CHANNEL_UP, { it.liveKeyUp }) { s, a -> s.copy(liveKeyUpId = a.id) },
    LiveTvKeySlot("live_down", "D-Pad Down", LiveTvRemoteAction.CHANNEL_DOWN, { it.liveKeyDown }) { s, a -> s.copy(liveKeyDownId = a.id) },
    LiveTvKeySlot("live_left", "D-Pad Left", LiveTvRemoteAction.OPEN_GUIDE, { it.liveKeyLeft }) { s, a -> s.copy(liveKeyLeftId = a.id) },
    LiveTvKeySlot("live_right", "D-Pad Right", LiveTvRemoteAction.SHOW_OSD, { it.liveKeyRight }) { s, a -> s.copy(liveKeyRightId = a.id) },
    LiveTvKeySlot("live_ok", "Center / OK", LiveTvRemoteAction.SHOW_OSD, { it.liveKeyOk }) { s, a -> s.copy(liveKeyOkId = a.id) },
    LiveTvKeySlot("live_menu", "Menu / Info", LiveTvRemoteAction.OPEN_EPG, { it.liveKeyMenu }) { s, a -> s.copy(liveKeyMenuId = a.id) },
    LiveTvKeySlot("live_ch_up", "Channel +", LiveTvRemoteAction.CHANNEL_UP, { it.liveKeyChannelUp }) { s, a -> s.copy(liveKeyChannelUpId = a.id) },
    LiveTvKeySlot("live_ch_down", "Channel −", LiveTvRemoteAction.CHANNEL_DOWN, { it.liveKeyChannelDown }) { s, a -> s.copy(liveKeyChannelDownId = a.id) },
    LiveTvKeySlot("live_play", "Play / Pause", LiveTvRemoteAction.PLAY_PAUSE, { it.liveKeyPlayPause }) { s, a -> s.copy(liveKeyPlayPauseId = a.id) },
    LiveTvKeySlot("live_rw", "Rewind", LiveTvRemoteAction.TIMESHIFT_BACK, { it.liveKeyRewind }) { s, a -> s.copy(liveKeyRewindId = a.id) },
    LiveTvKeySlot("live_ff", "Fast-Forward", LiveTvRemoteAction.TIMESHIFT_FORWARD, { it.liveKeyFastForward }) { s, a -> s.copy(liveKeyFastForwardId = a.id) }
)

private val PLAYER_KEY_SLOTS = listOf(
    PlayerKeySlot("vod_left", "D-Pad Left", PlayerRemoteAction.SEEK_BACK, { it.playerKeyLeft }) { s, a -> s.copy(playerKeyLeftId = a.id) },
    PlayerKeySlot("vod_right", "D-Pad Right", PlayerRemoteAction.SEEK_FORWARD, { it.playerKeyRight }) { s, a -> s.copy(playerKeyRightId = a.id) },
    PlayerKeySlot("vod_up", "D-Pad Up", PlayerRemoteAction.SHOW_CONTROLS, { it.playerKeyUp }) { s, a -> s.copy(playerKeyUpId = a.id) },
    PlayerKeySlot("vod_down", "D-Pad Down", PlayerRemoteAction.SHOW_CONTROLS, { it.playerKeyDown }) { s, a -> s.copy(playerKeyDownId = a.id) },
    PlayerKeySlot("vod_ok", "Center / OK", PlayerRemoteAction.PLAY_PAUSE, { it.playerKeyOk }) { s, a -> s.copy(playerKeyOkId = a.id) },
    PlayerKeySlot("vod_menu", "Menu / Info", PlayerRemoteAction.PLAYBACK_TOOLS, { it.playerKeyMenu }) { s, a -> s.copy(playerKeyMenuId = a.id) },
    PlayerKeySlot("vod_play", "Play / Pause", PlayerRemoteAction.PLAY_PAUSE, { it.playerKeyPlayPause }) { s, a -> s.copy(playerKeyPlayPauseId = a.id) },
    PlayerKeySlot("vod_rw", "Rewind", PlayerRemoteAction.SEEK_BACK, { it.playerKeyRewind }) { s, a -> s.copy(playerKeyRewindId = a.id) },
    PlayerKeySlot("vod_ff", "Fast-Forward", PlayerRemoteAction.SEEK_FORWARD, { it.playerKeyFastForward }) { s, a -> s.copy(playerKeyFastForwardId = a.id) }
)

// Settings pane for Android OS Picture-in-Picture, optional Mini Pop-Up Player, and customizable D-Pad / media remote key mappings
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RemoteAndPipSettingsPane(
    settings: NexusSettingsState,
    palette: NexusPalette,
    onUpdateSettings: (NexusSettingsState) -> Unit
) {
    val context = LocalContext.current
    val metrics = LocalNexusMetrics.current
    val isPipHardwareSupported = remember(context) {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            context.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
    }

    var expandedLiveSlotId by remember { mutableStateOf<String?>(null) }
    var expandedPlayerSlotId by remember { mutableStateOf<String?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(metrics.gapMd)) {
        // Section 1: Android OS Picture-in-Picture & Optional Mini Pop-Up Player
        SettingsGlassCard(palette = palette) {
            SettingsSubLabel("PICTURE-IN-PICTURE & MINI POP-UP", palette)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(metrics.gapSm),
                    modifier = Modifier.weight(1f)
                ) {
                    VectorIcon("PIP", palette.accent, Modifier.size(metrics.iconMd))
                    Column(verticalArrangement = Arrangement.spacedBy(metrics.gapXs * 0.25f)) {
                        Text(
                            text = "ANDROID PIP & IN-APP MINI POP-UP",
                            color = palette.accent,
                            fontSize = metrics.labelSp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (isPipHardwareSupported) {
                                "OS Picture-in-Picture ready on this device"
                            } else {
                                "System PiP unsupported on this Android TV firmware — use In-App Mini Pop-Up below"
                            },
                            color = palette.textMuted,
                            fontSize = metrics.captionSp
                        )
                    }
                }
            }

            if (isPipHardwareSupported) {
                GlassToggleRow(
                    label = "Auto-Enter Android PiP on Home",
                    subtitle = "Automatically shrink fullscreen Media3 playback into an OS PiP window when pressing Home",
                    checked = settings.pipAutoEnterOnHome,
                    palette = palette
                ) { enabled ->
                    onUpdateSettings(settings.copy(pipAutoEnterOnHome = enabled))
                }
            }

            GlassToggleRow(
                label = "Media3 In-App Mini Pop-Up Player (Optional)",
                subtitle = "Keep video playing in a floating corner window while browsing ShreeSurf or Live TV (also in Player Settings)",
                checked = settings.videoMiniPopupEnabled,
                palette = palette
            ) { enabled ->
                onUpdateSettings(settings.copy(videoMiniPopupEnabled = enabled))
            }

            AnimatedVisibility(
                visible = settings.videoMiniPopupEnabled,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(metrics.gapXs)) {
                    Text(
                        text = "Mini Pop-Up Screen Corner",
                        color = palette.textSecondary,
                        fontSize = metrics.labelSp,
                        fontWeight = FontWeight.SemiBold
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(metrics.gapSm),
                        verticalArrangement = Arrangement.spacedBy(metrics.gapSm)
                    ) {
                        PipCorner.entries.forEach { corner ->
                            GlassOptionPill(
                                label = corner.label,
                                isSelected = settings.pipCorner == corner,
                                palette = palette
                            ) {
                                onUpdateSettings(settings.copy(pipCornerId = corner.id))
                            }
                        }
                    }
                }
            }

            if (isPipHardwareSupported) {
                GlassToggleRow(
                    label = "Live TV Android PiP on Home (Optional)",
                    subtitle = "Also shrink fullscreen Live TV channels into OS PiP when pressing Home (also in Live TV Settings)",
                    checked = settings.liveTvPipOnHome,
                    palette = palette
                ) { enabled ->
                    onUpdateSettings(settings.copy(liveTvPipOnHome = enabled))
                }
            }
        }

        // Section 2: Customizable Live TV Fullscreen Remote Key Map
        SettingsGlassCard(palette = palette) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(modifier = Modifier.weight(1f).padding(end = metrics.gapSm)) {
                    SettingsSubLabel("LIVE TV FULLSCREEN REMOTE KEYS", palette)
                }
                GlassOptionPill(
                    label = "Reset Live TV Keys",
                    isSelected = false,
                    palette = palette,
                    modifier = Modifier.testTag("reset_live_tv_keys_button")
                ) {
                    expandedLiveSlotId = null
                    onUpdateSettings(settings.withResetLiveTvKeys())
                    Toast.makeText(context, "Live TV remote keys reset to defaults", Toast.LENGTH_SHORT).show()
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(metrics.gapSm)) {
            LIVE_TV_KEY_SLOTS.forEach { slot ->
                val activeAction = slot.currentAction(settings)
                val isExpanded = expandedLiveSlotId == slot.id
                RemoteKeyAccordionRow(
                    keyLabel = slot.keyLabel,
                    assignedLabel = activeAction.label,
                    isDefault = activeAction == slot.defaultAction,
                    isExpanded = isExpanded,
                    palette = palette,
                    testTag = "remote_key_row_${slot.id}",
                    onToggleExpand = {
                        expandedLiveSlotId = if (isExpanded) null else slot.id
                    }
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(metrics.gapSm),
                        verticalArrangement = Arrangement.spacedBy(metrics.gapSm)
                    ) {
                        LiveTvRemoteAction.entries.forEach { action ->
                            GlassOptionPill(
                                label = action.label,
                                isSelected = activeAction == action,
                                palette = palette
                            ) {
                                onUpdateSettings(slot.onApply(settings, action))
                                expandedLiveSlotId = null
                            }
                        }
                    }
                }
            }
            }
        }

        // Section 3: Customizable Media3 Video Player Fullscreen Remote Key Map
        SettingsGlassCard(palette = palette) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(modifier = Modifier.weight(1f).padding(end = metrics.gapSm)) {
                    SettingsSubLabel("MEDIA3 PLAYER FULLSCREEN REMOTE KEYS", palette)
                }
                GlassOptionPill(
                    label = "Reset Media3 Keys",
                    isSelected = false,
                    palette = palette,
                    modifier = Modifier.testTag("reset_player_keys_button")
                ) {
                    expandedPlayerSlotId = null
                    onUpdateSettings(settings.withResetPlayerKeys())
                    Toast.makeText(context, "Media3 player remote keys reset to defaults", Toast.LENGTH_SHORT).show()
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(metrics.gapSm)) {
                PLAYER_KEY_SLOTS.forEach { slot ->
                    val activeAction = slot.currentAction(settings)
                    val isExpanded = expandedPlayerSlotId == slot.id
                    RemoteKeyAccordionRow(
                        keyLabel = slot.keyLabel,
                        assignedLabel = activeAction.label,
                        isDefault = activeAction == slot.defaultAction,
                        isExpanded = isExpanded,
                        palette = palette,
                        testTag = "remote_key_row_${slot.id}",
                        onToggleExpand = {
                            expandedPlayerSlotId = if (isExpanded) null else slot.id
                        }
                    ) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(metrics.gapSm),
                            verticalArrangement = Arrangement.spacedBy(metrics.gapSm)
                        ) {
                            PlayerRemoteAction.entries.forEach { action ->
                                GlassOptionPill(
                                    label = action.label,
                                    isSelected = activeAction == action,
                                    palette = palette
                                ) {
                                    onUpdateSettings(slot.onApply(settings, action))
                                    expandedPlayerSlotId = null
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// Smooth roll-down accordion row for assigning a hardware remote key without click-to-change cycling
@Composable
private fun RemoteKeyAccordionRow(
    keyLabel: String,
    assignedLabel: String,
    isDefault: Boolean,
    isExpanded: Boolean,
    palette: NexusPalette,
    testTag: String,
    onToggleExpand: () -> Unit,
    optionsContent: @Composable () -> Unit
) {
    val metrics = LocalNexusMetrics.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(metrics.radiusLg))
            .background(if (isExpanded) Color.White.copy(alpha = 0.042f) else Color.White.copy(alpha = 0.02f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = metrics.rowHeightStandard)
                .testTag(testTag)
                .settingsInteractiveSurface(
                    palette = palette,
                    isSelected = isExpanded,
                    cornerRadius = metrics.radiusLg,
                    idleFill = Color.Transparent,
                    onClick = onToggleExpand
                )
                .padding(horizontal = metrics.gapLg, vertical = metrics.gapMd),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(metrics.gapSm),
                modifier = Modifier.weight(1f)
            ) {
                VectorIcon("REMOTE", if (isExpanded) palette.accent else palette.textSecondary, Modifier.size(metrics.iconSm))
                Text(
                    text = keyLabel,
                    color = palette.textPrimary,
                    fontSize = metrics.bodySp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!isDefault) {
                    Text(
                        text = "CUSTOM",
                        color = Color.Black,
                        fontSize = metrics.microSp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(palette.accent)
                            .padding(horizontal = metrics.gapSm * 0.7f, vertical = metrics.gapXs * 0.25f)
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
            ) {
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (isExpanded) palette.accent.copy(alpha = 0.24f) else Color(0x20FFFFFF))
                        .padding(horizontal = metrics.gapMd, vertical = metrics.gapXs * 0.8f)
                ) {
                    Text(
                        text = assignedLabel,
                        color = if (isExpanded) palette.accent else palette.textSecondary,
                        fontSize = metrics.labelSp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = if (isExpanded) "▲" else "▼",
                    color = palette.textMuted,
                    fontSize = metrics.captionSp
                )
            }
        }

        AnimatedVisibility(
            visible = isExpanded,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = metrics.gapLg)
                    .padding(top = metrics.gapXs, bottom = metrics.gapLg)
            ) {
                optionsContent()
            }
        }
    }
}
