package tv.shree.nexus.ui.components

import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
    sleepTimerMinutes: Int = 0,
    sleepRemainingMin: Int,
    hasPreviousChannel: Boolean,
    showFullscreenDrawer: Boolean,
    showAudioSubSheet: Boolean,
    showAiMenu: Boolean,
    showAudioEnhanceMenu: Boolean = false,
    showQualitySheet: Boolean,
    showSleepMenu: Boolean = false,
    showAspectMenu: Boolean = false,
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
    aspectButtonFocus: FocusRequester = remember { FocusRequester() },
    sleepButtonFocus: FocusRequester = remember { FocusRequester() },
    settingsButtonFocus: FocusRequester,
    onTouchOsd: () -> Unit,
    onHideOsd: () -> Unit,
    onExitFullscreen: () -> Unit,
    onToggleSleepMenu: () -> Unit = {},
    onSelectSleepTimerMin: (Int) -> Unit = {},
    onDismissSleepMenu: () -> Unit = {},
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
    onToggleAspectMenu: () -> Unit = {},
    onSelectResizeMode: (Int) -> Unit = {},
    onDismissAspectMenu: () -> Unit = {},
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

    val hasOpenSubOverlay = showFullscreenDrawer || showLiveSettingsSheet || showVpnSheet ||
        showQualitySheet || showAudioSubSheet || showAiMenu || showAudioEnhanceMenu || showSleepMenu || showAspectMenu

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

            // Sleep Timer selector pill (opens smooth top-right roll-down menu instead of silent cycle)
            Row(
                modifier = Modifier
                    .height(pillH)
                    .focusRequester(sleepButtonFocus)
                    .cinemaCircleFocusable(palette.accent, isActive = sleepRemainingMin > 0 || showSleepMenu) {
                        onTouchOsd()
                        onToggleSleepMenu()
                    }
                    .padding(horizontal = tokens.spaceSm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(tokens.spaceXs)
            ) {
                VectorIcon("CLOCK", if (sleepRemainingMin > 0 || showSleepMenu) palette.accent else Color.White, Modifier.size(metrics.iconSm))
                Text(
                    text = if (sleepRemainingMin > 0) "${sleepRemainingMin}m" else "Sleep",
                    color = if (sleepRemainingMin > 0 || showSleepMenu) palette.accent else Color.White,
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
                            Text("Audio", color = if (showAudioSubSheet) palette.accent else Color.White, fontSize = metrics.microSp, fontWeight = FontWeight.Bold)
                        }

                        // Video Enhancement trigger pill with floating active-mode badge above it.
                        val aiMode = settings.effectiveAiEnhanceMode
                        val isAiOn = aiMode != AiEnhanceMode.OFF
                        FloatingBadgeCinemaPill(
                            badgeText = aiMode.shortLabel,
                            badgeActive = isAiOn,
                            icon = "SPARKLE",
                            label = "Video AI",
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
                            label = "Audio AI",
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

                        // Aspect Ratio trigger pill anchored directly beneath its Fit/Fill/Zoom roll-up popover.
                        Box(
                            modifier = Modifier
                                .height(pillH)
                                .focusRequester(aspectButtonFocus)
                                .popoverAnchorTarget(anchorRegistry, "live_aspect")
                                .cinemaCircleFocusable(palette.accent, isActive = showAspectMenu) {
                                    onTouchOsd()
                                    onToggleAspectMenu()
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
                                color = if (showAspectMenu) palette.accent else Color.White,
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

        // Roll-Up Aspect Ratio Popover anchored directly above the Fit/Fill/Zoom pill
        AnchoredRollUpPopover(
            visible = showAspectMenu,
            registry = anchorRegistry,
            anchorKey = "live_aspect",
            width = metrics.scaledDp(290f),
            palette = palette,
            defaultHorizontalBias = 0.84f,
            onDismiss = onDismissAspectMenu,
            modifier = Modifier.zIndex(25f)
        ) {
            val aspectFocus = remember { FocusRequester() }
            TvModalFocusAnchor(focusRequester = aspectFocus, enabled = true, keys = arrayOf("liveAspectPopover"))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Aspect Ratio / Fit",
                    color = palette.textPrimary,
                    fontSize = metrics.titleSp,
                    fontWeight = FontWeight.Bold
                )
                Box(
                    modifier = Modifier
                        .size(metrics.toolbarBtnHeight)
                        .focusRequester(aspectFocus)
                        .cinemaCircleFocusable(palette.accent) { onDismissAspectMenu() },
                    contentAlignment = Alignment.Center
                ) {
                    VectorIcon("CLOSE", Color.White, Modifier.size(metrics.iconSm))
                }
            }
            val aspectOptions = remember {
                listOf(
                    Triple(AspectRatioFrameLayout.RESIZE_MODE_FIT, "Fit", "Original aspect ratio"),
                    Triple(AspectRatioFrameLayout.RESIZE_MODE_FILL, "Fill", "Stretch to fill 16:9 screen"),
                    Triple(AspectRatioFrameLayout.RESIZE_MODE_ZOOM, "Zoom", "Cinema zoom crop")
                )
            }
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(tokens.spaceXs)
            ) {
                aspectOptions.forEach { (modeInt, label, desc) ->
                    val selected = resizeMode == modeInt
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .tvGlassFocusable(palette = palette, isSelected = selected, cornerRadius = tokens.radiusSm) {
                                onTouchOsd()
                                onSelectResizeMode(modeInt)
                            }
                            .padding(horizontal = tokens.spaceMd, vertical = tokens.spaceSm),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = label,
                                color = if (selected) palette.accent else Color.White,
                                fontSize = metrics.labelSp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                            )
                            Text(
                                text = desc,
                                color = palette.textMuted,
                                fontSize = metrics.microSp
                            )
                        }
                        if (selected) {
                            VectorIcon("CHECK", palette.accent, Modifier.size(metrics.iconSm))
                        }
                    }
                }
            }
        }

        // Smooth top-right Sleep Timer menu below Sleep pill (uses slideInVertically for immediate full-size D-Pad focus).
        AnimatedVisibility(
            visible = showSleepMenu,
            enter = androidx.compose.animation.slideInVertically(tween(150)) { -it / 5 } + fadeIn(tween(120)),
            exit = androidx.compose.animation.slideOutVertically(tween(115)) { -it / 5 } + fadeOut(tween(90)),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = pillH + metrics.padV * 1.4f, end = metrics.padH)
                .zIndex(28f)
        ) {
            val sleepMenuFocus = remember { FocusRequester() }
            TvModalFocusAnchor(focusRequester = sleepMenuFocus, enabled = showSleepMenu, keys = arrayOf("liveSleepRollDown"))
            val sleepOptions = remember { listOf(0 to "Off (Disabled)", 15 to "15 minutes", 30 to "30 minutes", 60 to "60 minutes", 90 to "90 minutes") }
            Column(
                modifier = Modifier
                    .width(metrics.scaledDp(228f))
                    .clip(RoundedCornerShape(tokens.radiusLg))
                    .background(palette.cardSurfaceBase.copy(alpha = 0.96f))
                    .border(metrics.hairlineWidth, palette.glassHairline, RoundedCornerShape(tokens.radiusLg))
                    .tvModalSurface(onDismiss = onDismissSleepMenu, lockFocusExit = true)
                    .padding(tokens.spaceSm),
                verticalArrangement = Arrangement.spacedBy(tokens.spaceXs)
            ) {
                Text(
                    text = "Sleep Timer",
                    color = palette.accent,
                    fontSize = metrics.captionSp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = tokens.spaceSm, vertical = tokens.spaceXs * 0.5f)
                )
                sleepOptions.forEachIndexed { idx, (mins, label) ->
                    val selected = if (mins == 0) sleepRemainingMin <= 0 else sleepTimerMinutes == mins && sleepRemainingMin > 0
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(if (idx == 0) Modifier.focusRequester(sleepMenuFocus) else Modifier)
                            .tvGlassFocusable(
                                palette = palette,
                                isSelected = selected,
                                cornerRadius = tokens.radiusSm,
                                borderlessWhenIdle = true
                            ) {
                                onTouchOsd()
                                onSelectSleepTimerMin(mins)
                            }
                            .padding(horizontal = tokens.spaceSm, vertical = tokens.spaceSm),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = label,
                            color = if (selected) palette.accent else Color.White,
                            fontSize = metrics.labelSp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                        )
                        if (selected) {
                            VectorIcon("CHECK", palette.accent, Modifier.size(metrics.iconXs))
                        }
                    }
                }
            }
        }
    }
}
