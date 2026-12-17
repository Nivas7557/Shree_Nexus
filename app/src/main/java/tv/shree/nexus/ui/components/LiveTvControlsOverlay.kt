package tv.shree.nexus.ui.components

import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.zIndex
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import kotlinx.coroutines.delay
import tv.shree.nexus.model.AiEnhanceMode
import tv.shree.nexus.model.AudioEnhanceMode
import tv.shree.nexus.model.EpgProgram
import tv.shree.nexus.model.LiveTvChannel
import tv.shree.nexus.model.NexusSettingsState
import tv.shree.nexus.model.StreamQualityCap

/**
 * Isolated Fullscreen Live TV Controls Overlay (Zero Video-Surface Overlap / Zero Jitter).
 *
 * Architectural isolation:
 * 1. Owns its own 500ms timeline/timeshift/tech-badge polling strictly while `visible == true`,
 *    so `LiveTvScreen` and `LiveVideoSurface` (`AndroidView`) experience ZERO recompositions
 *    when the controls appear, disappear, or tick!
 * 2. Avoids full-screen `AnimatedVisibility(fadeIn/fadeOut)` alpha offscreen compositing over the
 *    hardware `SurfaceView`, keeping Android TV SurfaceFlinger in HWC zero-jitter overlay mode.
 * 3. Wraps controls in `tvFocusTrap` so D-Pad navigation can never escape out of the HUD.
 */
@OptIn(UnstableApi::class)
@Composable
fun LiveTvFullscreenControlsOverlay(
    visible: Boolean,
    player: ExoPlayer?,
    channel: LiveTvChannel,
    nowProg: EpgProgram?,
    nextProg: EpgProgram?,
    isPlaying: Boolean,
    isFav: Boolean,
    isMuted: Boolean,
    resizeMode: Int,
    sleepRemainingMin: Int,
    hasPreviousChannel: Boolean,
    showFullscreenDrawer: Boolean,
    showAudioSubSheet: Boolean,
    showAiMenu: Boolean,
    showAudioEnhanceMenu: Boolean = false,
    showQualitySheet: Boolean,
    showLiveSettingsSheet: Boolean,
    showVpnSheet: Boolean = false,
    splitCompareEnabled: Boolean,
    settings: NexusSettingsState,
    palette: NexusPalette,
    playPauseFocusRequester: FocusRequester,
    anchorRegistry: PopoverAnchorRegistry,
    channelsButtonFocus: FocusRequester,
    audioSubButtonFocus: FocusRequester,
    aiButtonFocus: FocusRequester,
    audioEnhanceButtonFocus: FocusRequester = remember { FocusRequester() },
    qualityButtonFocus: FocusRequester,
    settingsButtonFocus: FocusRequester,
    onTouchOsd: () -> Unit,
    onHideOsd: () -> Unit,
    onExitFullscreen: () -> Unit,
    onCycleSleepTimer: () -> Unit,
    onSwapLastChannel: () -> Unit,
    onZapChannel: (Int) -> Unit,
    onSeekTo: (Long) -> Unit,
    onSeekRelative: (Long) -> Unit,
    onGoLive: () -> Unit,
    onToggleDrawer: () -> Unit,
    onToggleFavorite: () -> Unit,
    onToggleMute: () -> Unit,
    onToggleAudioSub: () -> Unit,
    onToggleAiMenu: () -> Unit,
    onToggleAudioEnhanceMenu: () -> Unit = {},
    onToggleQualitySheet: () -> Unit,
    onCycleAspect: () -> Unit,
    onToggleLiveSettings: () -> Unit,
    onOpenVpn: () -> Unit = {},
    onSelectAiMode: (AiEnhanceMode) -> Unit,
    onSelectAiStrength: (Float) -> Unit,
    onToggleSplitCompare: () -> Unit,
    onToggleDialogueBoost: () -> Unit,
    onSelectAudioEnhanceMode: (AudioEnhanceMode) -> Unit = {},
    onSelectAudioBoostDb: (Int) -> Unit = {},
    onDismissAiMenu: () -> Unit,
    onDismissAudioEnhanceMenu: () -> Unit = {}
) {
    if (!visible) return
    val metrics = LocalNexusMetrics.current
    val tokens = LocalNexusTokens.current
    val pillH = metrics.controlPillHeight
    val pillHeightDpInt = pillH.value.toInt()

    // Isolated timeline & tech-badge state: ONLY polls while OSD is on-screen (0 recompositions when hidden!)
    var livePositionMs by remember(player, channel.id) { mutableLongStateOf(0L) }
    var liveDurationMs by remember(player, channel.id) { mutableLongStateOf(0L) }
    var liveBufferedMs by remember(player, channel.id) { mutableLongStateOf(0L) }
    var liveBehindMs by remember(player, channel.id) { mutableLongStateOf(0L) }
    var canSeekLive by remember(player, channel.id) { mutableStateOf(false) }
    var streamTechBadge by remember(player, channel.id) { mutableStateOf("") }

    LaunchedEffect(player, channel.id, settings.liveTvTimeshiftMinutes) {
        if (player == null) return@LaunchedEffect
        while (true) {
            val ok = runCatching {
                val dur = player.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: 0L
                val pos = player.currentPosition.coerceAtLeast(0L)
                val buf = player.bufferedPosition.coerceAtLeast(pos)
                liveDurationMs = dur
                livePositionMs = pos
                liveBufferedMs = buf
                canSeekLive = player.isCurrentMediaItemSeekable || dur > 5_000L || settings.liveTvTimeshiftMinutes > 0
                liveBehindMs = if (player.isCurrentMediaItemLive && player.currentLiveOffset != C.TIME_UNSET) {
                    player.currentLiveOffset.coerceAtLeast(0L)
                } else if (dur > 0L) {
                    (dur - pos).coerceAtLeast(0L)
                } else {
                    0L
                }

                val vf = player.videoFormat
                streamTechBadge = if (vf != null && vf.height > 0) {
                    val res = if (vf.height >= 2100) "4K" else "${vf.height}p"
                    val fps = if (vf.frameRate > 1f) " • ${vf.frameRate.toInt()}fps" else ""
                    val codec = when {
                        vf.sampleMimeType?.contains("hevc", ignoreCase = true) == true -> " • HEVC"
                        vf.sampleMimeType?.contains("av01", ignoreCase = true) == true -> " • AV1"
                        vf.sampleMimeType?.contains("avc", ignoreCase = true) == true -> " • H.264"
                        else -> ""
                    }
                    "$res$fps$codec"
                } else {
                    ""
                }
            }.isSuccess
            if (!ok) break
            delay(500L)
        }
    }

    val hasOpenSubOverlay = showFullscreenDrawer || showLiveSettingsSheet || showVpnSheet || showQualitySheet || showAudioSubSheet || showAiMenu || showAudioEnhanceMenu

    Box(
        modifier = Modifier
            .fillMaxSize()
            .tvFocusTrap(
                enabled = !hasOpenSubOverlay,
                onDismiss = if (!hasOpenSubOverlay) onHideOsd else null
            )
    ) {
        // Top Bar: Back + Channel Name + Live Stream Tech Badge + Quick CH-/CH+ & Last CH Recall
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .background(Brush.verticalGradient(listOf(Color(0xCC000000), Color.Transparent)))
                .padding(horizontal = metrics.padH, vertical = metrics.padV),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(tokens.spaceSm)
        ) {
            Box(
                modifier = Modifier
                    .size(metrics.toolbarBtnHeight)
                    .cinemaCircleFocusable(palette.accent) { onExitFullscreen() },
                contentAlignment = Alignment.Center
            ) {
                VectorIcon("BACK", Color.White, Modifier.size(metrics.iconMd))
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(tokens.spaceXs * 0.25f)) {
                Text(
                    text = if (settings.liveTvShowChannelNumbers) {
                        "${channel.channelNumber.toString().padStart(3, '0')}  ${channel.name}"
                    } else {
                        channel.name
                    },
                    color = Color.White,
                    fontSize = metrics.headingSp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (streamTechBadge.isNotBlank() || channel.groupTitle.isNotBlank()) {
                    Text(
                        text = listOfNotNull(
                            channel.groupTitle.takeIf { it.isNotBlank() },
                            streamTechBadge.takeIf { it.isNotBlank() }
                        ).joinToString("  •  "),
                        color = palette.textSecondary,
                        fontSize = metrics.captionSp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Quick-access ShreeVPN Pro pill in Live TV Fullscreen Top Bar
            ShreeVpnTriggerPill(
                settings = settings,
                palette = palette,
                isActivePanel = showVpnSheet,
                cinemaStyle = true
            ) {
                onTouchOsd()
                onOpenVpn()
            }

            // 1-Click Sleep Timer pill (Off -> 15m -> 30m -> 60m -> 90m)
            Row(
                modifier = Modifier
                    .height(pillH)
                    .cinemaCircleFocusable(palette.accent, isActive = sleepRemainingMin > 0) {
                        onTouchOsd()
                        onCycleSleepTimer()
                    }
                    .padding(horizontal = tokens.spaceSm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(tokens.spaceXs)
            ) {
                VectorIcon("CLOCK", if (sleepRemainingMin > 0) palette.accent else Color.White, Modifier.size(metrics.iconSm))
                Text(
                    text = if (sleepRemainingMin > 0) "${sleepRemainingMin}m" else "Sleep",
                    color = if (sleepRemainingMin > 0) palette.accent else Color.White,
                    fontSize = metrics.captionSp,
                    fontWeight = FontWeight.Bold
                )
            }

            // 1-Click Last Channel Recall button
            if (hasPreviousChannel) {
                Row(
                    modifier = Modifier
                        .height(pillH)
                        .cinemaCircleFocusable(palette.accent) {
                            onTouchOsd()
                            onSwapLastChannel()
                        }
                        .padding(horizontal = tokens.spaceSm),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(tokens.spaceXs)
                ) {
                    VectorIcon("REFRESH", palette.accent, Modifier.size(metrics.iconSm))
                    Text("Last CH", color = Color.White, fontSize = metrics.captionSp, fontWeight = FontWeight.Bold)
                }
            }

            // Quick Prev / Next Channel zap pills
            Box(
                modifier = Modifier
                    .size(pillH)
                    .cinemaCircleFocusable(palette.accent) {
                        onTouchOsd()
                        onZapChannel(-1)
                    },
                contentAlignment = Alignment.Center
            ) {
                VectorIcon("PREV", Color.White, Modifier.size(metrics.iconSm))
            }
            Box(
                modifier = Modifier
                    .size(pillH)
                    .cinemaCircleFocusable(palette.accent) {
                        onTouchOsd()
                        onZapChannel(+1)
                    },
                contentAlignment = Alignment.Center
            ) {
                VectorIcon("NEXT", Color.White, Modifier.size(metrics.iconSm))
            }
        }

        // Bottom Live Deck: EPG Now/Next + Custom Media3 Timeshift Control View + Action Pills
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000), Color(0xF0000000))))
                .padding(horizontal = metrics.padH, vertical = metrics.padV),
            verticalArrangement = Arrangement.spacedBy(tokens.spaceSm)
        ) {
            if (nowProg != null) {
                Column(verticalArrangement = Arrangement.spacedBy(tokens.spaceXs)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "NOW: ${nowProg.title}",
                            color = Color.White,
                            fontSize = metrics.labelSp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (nextProg != null) {
                            Text(
                                text = "NEXT: ${nextProg.title}",
                                color = palette.textSecondary,
                                fontSize = metrics.captionSp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    LinearProgressIndicator(
                        progress = { nowProg.progressFraction() },
                        color = palette.accent,
                        trackColor = Color(0x33FFFFFF),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(metrics.progressBarHeight)
                            .clip(RoundedCornerShape(tokens.radiusSm * 0.25f))
                    )
                }
            }

            Media3PlaybackControlView(
                isPlaying = isPlaying,
                positionMs = livePositionMs,
                durationMs = liveDurationMs,
                bufferedMs = liveBufferedMs,
                palette = palette,
                seekStepSec = 10,
                isLiveTimeshift = true,
                liveBehindMs = liveBehindMs,
                canSeekLive = canSeekLive,
                playPauseFocusRequester = playPauseFocusRequester,
                onTogglePlayPause = {
                    player?.let { if (it.isPlaying) it.pause() else it.play() }
                },
                onSeekTo = onSeekTo,
                onSeekRelative = onSeekRelative,
                onGoLive = onGoLive,
                onUserInteraction = onTouchOsd,
                trailingControls = {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(tokens.spaceXs)
                    ) {
                        // Channels quick-drawer trigger pill with anchor + focus return support.
                        Row(
                            modifier = Modifier
                                .height(pillH)
                                .focusRequester(channelsButtonFocus)
                                .popoverAnchorTarget(anchorRegistry, "live_channels")
                                .cinemaCircleFocusable(palette.accent, isActive = showFullscreenDrawer) {
                                    onTouchOsd()
                                    onToggleDrawer()
                                }
                                .padding(horizontal = tokens.spaceSm),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(tokens.spaceXs)
                        ) {
                            VectorIcon("LIST", palette.accent, Modifier.size(metrics.iconSm))
                            Text("Channels", color = Color.White, fontSize = metrics.captionSp, fontWeight = FontWeight.Bold)
                        }

                        Box(
                            modifier = Modifier
                                .size(pillH)
                                .cinemaCircleFocusable(palette.accent, isActive = isFav) {
                                    onTouchOsd()
                                    onToggleFavorite()
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            VectorIcon(if (isFav) "STAR_FILLED" else "STAR", if (isFav) Color(0xFFF5D687) else Color.White, Modifier.size(metrics.iconSm))
                        }

                        Box(
                            modifier = Modifier
                                .size(pillH)
                                .cinemaCircleFocusable(palette.accent, isActive = isMuted) {
                                    onTouchOsd()
                                    onToggleMute()
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            VectorIcon(if (isMuted) "MUTE" else "VOLUME", Color.White, Modifier.size(metrics.iconSm))
                        }

                        // Audio Tracks / Closed Captions trigger pill anchored directly beneath its roll-up popover.
                        Box(
                            modifier = Modifier
                                .height(pillH)
                                .focusRequester(audioSubButtonFocus)
                                .popoverAnchorTarget(anchorRegistry, "live_audio_sub")
                                .cinemaCircleFocusable(palette.accent, isActive = showAudioSubSheet) {
                                    onTouchOsd()
                                    onToggleAudioSub()
                                }
                                .padding(horizontal = tokens.spaceSm),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("Audio Tracks", color = if (showAudioSubSheet) palette.accent else Color.White, fontSize = metrics.microSp, fontWeight = FontWeight.Bold)
                        }

                        // Video Enhancement trigger pill with floating active-mode badge above it.
                        val aiMode = settings.effectiveAiEnhanceMode
                        val isAiOn = aiMode != AiEnhanceMode.OFF
                        FloatingBadgeCinemaPill(
                            badgeText = aiMode.shortLabel,
                            badgeActive = isAiOn,
                            icon = "SPARKLE",
                            label = "Video Enhancement",
                            accentColor = palette.accent,
                            isActive = isAiOn || showAiMenu,
                            pillHeightDp = pillHeightDpInt,
                            modifier = Modifier
                                .focusRequester(aiButtonFocus)
                                .popoverAnchorTarget(anchorRegistry, "live_ai")
                        ) {
                            onTouchOsd()
                            onToggleAiMenu()
                        }

                        // Dedicated Audio Enhancer trigger pill right beside Video Enhancement with floating DSP mode badge.
                        val audioMode = settings.audioEnhanceMode
                        val isAudioDspOn = audioMode != AudioEnhanceMode.OFF || settings.audioBoostDb > 0
                        val audioBadge = when {
                            audioMode != AudioEnhanceMode.OFF && settings.audioBoostDb > 0 ->
                                "${audioMode.shortLabel} +${settings.audioBoostDb}"
                            audioMode != AudioEnhanceMode.OFF -> audioMode.shortLabel
                            settings.audioBoostDb > 0 -> "+${settings.audioBoostDb} dB"
                            else -> "Off"
                        }
                        FloatingBadgeCinemaPill(
                            badgeText = audioBadge,
                            badgeActive = isAudioDspOn,
                            icon = "VOLUME",
                            label = "Audio Enhancer",
                            accentColor = palette.accent,
                            isActive = isAudioDspOn || showAudioEnhanceMenu,
                            pillHeightDp = pillHeightDpInt,
                            modifier = Modifier
                                .focusRequester(audioEnhanceButtonFocus)
                                .popoverAnchorTarget(anchorRegistry, "live_audio_enhance")
                        ) {
                            onTouchOsd()
                            onToggleAudioEnhanceMenu()
                        }

                        // Stream quality cap / resolution selector pill anchored directly beneath its roll-up popover.
                        val qBadge = StreamQualityController.activeResolutionBadge(player, settings.streamQualityCap)
                        Box(
                            modifier = Modifier
                                .height(pillH)
                                .focusRequester(qualityButtonFocus)
                                .popoverAnchorTarget(anchorRegistry, "live_quality")
                                .cinemaCircleFocusable(palette.accent, isActive = showQualitySheet) {
                                    onTouchOsd()
                                    onToggleQualitySheet()
                                }
                                .padding(horizontal = tokens.spaceSm),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = qBadge,
                                color = if (settings.streamQualityCap != StreamQualityCap.AUTO) palette.accent else Color.White,
                                fontSize = metrics.microSp,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        Box(
                            modifier = Modifier
                                .height(pillH)
                                .cinemaCircleFocusable(palette.accent) {
                                    onTouchOsd()
                                    onCycleAspect()
                                }
                                .padding(horizontal = tokens.spaceSm),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = when (resizeMode) {
                                    AspectRatioFrameLayout.RESIZE_MODE_FILL -> "Fill"
                                    AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> "Zoom"
                                    else -> "Fit"
                                },
                                color = Color.White,
                                fontSize = metrics.microSp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        // Live TV Settings gear button anchored directly beneath its roll-up settings popover.
                        Box(
                            modifier = Modifier
                                .size(pillH)
                                .focusRequester(settingsButtonFocus)
                                .popoverAnchorTarget(anchorRegistry, "live_settings")
                                .cinemaCircleFocusable(palette.accent, isActive = showLiveSettingsSheet) {
                                    onTouchOsd()
                                    onToggleLiveSettings()
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            VectorIcon("GEAR", if (showLiveSettingsSheet) palette.accent else Color.White, Modifier.size(metrics.iconSm))
                        }

                        Box(
                            modifier = Modifier
                                .size(pillH)
                                .cinemaCircleFocusable(palette.accent) { onExitFullscreen() },
                            contentAlignment = Alignment.Center
                        ) {
                            VectorIcon("EXIT_FULLSCREEN", Color.White, Modifier.size(metrics.iconSm))
                        }
                    }
                }
            )
        }

        // Roll-Up Video Enhancement Popover anchored directly above the Video Enhancement pill
        val liveVideoHeight = runCatching { player?.videoFormat?.height ?: 0 }.getOrDefault(0)
        AnchoredRollUpPopover(
            visible = showAiMenu,
            registry = anchorRegistry,
            anchorKey = "live_ai",
            width = metrics.drawerWidthMedium,
            palette = palette,
            defaultHorizontalBias = 0.65f,
            onDismiss = onDismissAiMenu,
            modifier = Modifier.zIndex(25f)
        ) {
            AiEnhanceDropUpMenu(
                visible = true,
                activeMode = settings.effectiveAiEnhanceMode,
                strength = settings.aiEnhanceStrength,
                splitCompareEnabled = splitCompareEnabled,
                videoHeight = liveVideoHeight,
                palette = palette,
                embeddedInPopover = true,
                modifier = Modifier.fillMaxWidth(),
                onSelectMode = onSelectAiMode,
                onSelectStrength = onSelectAiStrength,
                onToggleSplitCompare = onToggleSplitCompare,
                onDismiss = onDismissAiMenu
            )
        }

        // Roll-Up Audio Enhancer DSP Popover anchored directly above the Audio Enhancer pill
        AnchoredRollUpPopover(
            visible = showAudioEnhanceMenu,
            registry = anchorRegistry,
            anchorKey = "live_audio_enhance",
            width = metrics.drawerWidthMedium,
            palette = palette,
            defaultHorizontalBias = 0.74f,
            onDismiss = onDismissAudioEnhanceMenu,
            modifier = Modifier.zIndex(25f)
        ) {
            AudioEnhancerDropUpMenu(
                visible = true,
                activeMode = settings.audioEnhanceMode,
                boostDb = settings.audioBoostDb,
                palette = palette,
                embeddedInPopover = true,
                modifier = Modifier.fillMaxWidth(),
                onSelectMode = onSelectAudioEnhanceMode,
                onSelectBoostDb = onSelectAudioBoostDb,
                onDismiss = onDismissAudioEnhanceMenu
            )
        }
    }
}
