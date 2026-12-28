package tv.shree.nexus.ui.components

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.media.AudioManager
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import tv.shree.nexus.engine.ActiveDownloadProgress
import tv.shree.nexus.engine.DeviceHardwareCapabilities
import tv.shree.nexus.engine.NexusFormatters
import tv.shree.nexus.engine.OnlineSubtitleCandidate
import tv.shree.nexus.engine.OnlineSubtitleEngine
import tv.shree.nexus.engine.StreamDownloadManager
import tv.shree.nexus.engine.TimedSubtitleCue
import tv.shree.nexus.model.AiEnhanceMode
import tv.shree.nexus.model.AudioEnhanceMode
import tv.shree.nexus.model.BufferProfile
import tv.shree.nexus.model.CentralPlayerFlavor
import tv.shree.nexus.model.DecoderPriority
import tv.shree.nexus.model.DownloadValidity
import tv.shree.nexus.model.DownloadedStreamRecord
import tv.shree.nexus.model.NexusSettingsState
import tv.shree.nexus.model.PipCorner
import tv.shree.nexus.model.PlayerRemoteAction
import tv.shree.nexus.model.StreamQualityCap
import tv.shree.nexus.model.VideoQualityVariant
import kotlin.math.roundToInt

// Active floating panel mode inside the cinema playback overlay
private enum class OverlayPanelMode {
    NONE,
    AUDIO,
    SUBTITLE,
    QUALITY,
    MORE_TOOLS,
    PLAYER_SETTINGS,
    DOWNLOAD,
    BRIGHTNESS,
    AI_ENHANCE,
    AUDIO_ENHANCE,
    SPEED,
    ASPECT
}

// Inline drop-down sub-menus opened directly inside the single Playback Tools card
private enum class ToolsSubPanel {
    NONE,
    SPEED,
    ASPECT,
    BRIGHTNESS
}

// Represents one selectable audio or subtitle track reported by ExoPlayer
private data class SelectableTrack(
    val label: String,
    val groupIndex: Int,
    val trackIndex: Int,
    val isSelected: Boolean
)

// Safely unwrap Compose LocalContext to its hosting Activity for manual window brightness control
private tailrec fun Context.findHostActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findHostActivity()
    else -> null
}

/**
 * Cinema-Grade Minimal Top + Full Bottom Deck Playback Overlay:
 * - Fullscreen Top: STRICTLY Back button + File Name only (zero top clutter).
 * - Fullscreen Gestures: Left vertical drag -> manual brightness (1%–100% MAX); Right vertical drag -> volume.
 * - Fullscreen Bottom: Ultra-slim 3.5dp seekbar + Lock, Brightness (with 1-tap MAX), AI+ Enhance, Speed,
 *   Dynamic Seek Step (-/+), Play/Pause, Stop, Stream Download + Validity, Audio, CC, Aspect, Player Settings, Exit.
 */
@OptIn(UnstableApi::class)
@Composable
fun ShreePlaybackOverlay(
    player: ExoPlayer,
    title: String,
    palette: NexusPalette,
    settings: NexusSettingsState,
    isFullscreen: Boolean,
    isScreenActive: Boolean = true,
    isLeanbackMode: Boolean = false,
    isNetworkStream: Boolean,
    isDownloadableStream: Boolean,
    activeDownload: ActiveDownloadProgress?,
    downloadedRecord: DownloadedStreamRecord?,
    aspectLabel: String,
    speedLabel: String,
    splitCompareEnabled: Boolean = false,
    onToggleSplitCompare: () -> Unit = {},
    onToggleAiEnhance: () -> Unit,
    onUpdateSettings: (NexusSettingsState) -> Unit,
    onStartDownload: (DownloadValidity) -> Unit,
    onCancelDownload: () -> Unit,
    onPauseDownload: () -> Unit = {},
    onResumeDownload: () -> Unit = {},
    onUpdateDownloadValidity: (String, DownloadValidity) -> Unit,
    onDeleteDownload: (String) -> Unit,
    subtitleOffsetMs: Long = 0L,
    externalSubtitleLabel: String? = null,
    onChangeSubtitleOffset: (Long) -> Unit = {},
    onApplyExternalSubtitles: (String, List<TimedSubtitleCue>) -> Unit = { _, _ -> },
    onPickLocalSubtitleFile: (() -> Unit)? = null,
    onSelectAspect: ((String) -> Unit)? = null,
    onSelectSpeed: ((Float) -> Unit)? = null,
    onToggleFullscreen: () -> Unit,
    onStopAndExit: () -> Unit,
    onBackToLibrary: () -> Unit,
    onOsdVisibilityChanged: (Boolean) -> Unit,
    qualityVariants: List<VideoQualityVariant> = emptyList(),
    activeVariantUrl: String = "",
    onSelectVariant: ((VideoQualityVariant) -> Unit)? = null,
    playerFlavor: CentralPlayerFlavor = CentralPlayerFlavor.STANDARD_VOD,
    isYourTube: Boolean = false,
    isLiveTv: Boolean = false,
    channelName: String = "",
    supportsSystemPip: Boolean = false,
    onEnterOsPip: (() -> Unit)? = null,
    onDockMiniPopup: (() -> Unit)? = null,
    showVpnSheet: Boolean = false,
    onOpenVpn: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val metrics = LocalNexusMetrics.current
    val overlayScope = rememberCoroutineScope()
    val hostActivity = remember(context) { context.findHostActivity() }
    val audioManager = remember(context) {
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    }

    val isYourTubeStyle = isYourTube || playerFlavor == CentralPlayerFlavor.YOURTUBE
    val isLiveTvStyle = isLiveTv || playerFlavor == CentralPlayerFlavor.LIVE_TV

    var isPlaying by remember { mutableStateOf(true) }
    var isBuffering by remember { mutableStateOf(false) }
    var isLocked by remember { mutableStateOf(false) }
    var currentPos by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(1L) }
    var bufferedPos by remember { mutableLongStateOf(0L) }
    var scrubPreviewPos by remember { mutableStateOf<Long?>(null) }
    var showRemainingTime by remember { mutableStateOf(true) }
    var osdVisible by remember(isFullscreen) { mutableStateOf(true) }
    var lastInteractionMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var hudToast by remember { mutableStateOf<String?>(null) }
    var panelMode by remember { mutableStateOf(OverlayPanelMode.NONE) }
    var activeToolsSubPanel by remember { mutableStateOf(ToolsSubPanel.NONE) }
    var selectedValidity by remember { mutableStateOf(DownloadValidity.ONE_WEEK) }
    // Keep latest settings/callback refs so long-lived pointerInput gestures never overwrite newer speed/AI/quality changes
    val latestSettings by rememberUpdatedState(settings)
    val latestOnUpdateSettings by rememberUpdatedState(onUpdateSettings)

    // Reactive video resolution & track revision updated via Player.Listener (avoids stale format or 500ms polling scans)
    var videoHeightState by remember(player) { mutableIntStateOf(runCatching { player.videoFormat?.height ?: 0 }.getOrDefault(0)) }
    var tracksRevision by remember(player) { mutableIntStateOf(0) }

    // Manual fullscreen brightness (-1f = system auto, 0.03f..1.0f = manual override including MAX 100%)
    var manualBrightness by remember(settings.fullscreenBrightness) {
        mutableFloatStateOf(settings.fullscreenBrightness)
    }
    var gestureBrightnessHud by remember { mutableStateOf<Float?>(null) }
    var gestureVolumeHud by remember { mutableStateOf<Float?>(null) }

    val seekStepMs = (settings.seekStepSec.coerceIn(5, 60)) * 1000L
    val displayedPos = scrubPreviewPos ?: currentPos
    val remainingMs = (duration - displayedPos).coerceAtLeast(0L)
    val bufferedAheadSec = ((bufferedPos - currentPos).coerceAtLeast(0L) / 1000L).toInt()
    val bufferedPct = if (duration > 1L) ((bufferedPos.toFloat() / duration.toFloat()) * 100f).roundToInt().coerceIn(0, 100) else 0
    val seekBarRequester = remember { FocusRequester() }
    val playPauseRequester = remember { FocusRequester() }
    val rewindRequester = remember { FocusRequester() }
    val forwardRequester = remember { FocusRequester() }
    val overlayRootRequester = remember { FocusRequester() }
    val unlockRequester = remember { FocusRequester() }

    // Per-button FocusRequesters & anchor registry so every submenu rolls up directly above its clicked pill
    // and returns D-Pad focus to that exact pill upon closing
    val anchorRegistry = rememberPopoverAnchorRegistry()
    val toolsPillRequester = remember { FocusRequester() }
    val aspectPillRequester = remember { FocusRequester() }
    val enhancePillRequester = remember { FocusRequester() }
    val audioEnhancePillRequester = remember { FocusRequester() }
    val downloadPillRequester = remember { FocusRequester() }
    val qualityPillRequester = remember { FocusRequester() }
    val audioPillRequester = remember { FocusRequester() }
    val subtitlePillRequester = remember { FocusRequester() }
    val playerSettingsPillRequester = remember { FocusRequester() }
    val miniQualityRequester = remember { FocusRequester() }
    val miniAudioRequester = remember { FocusRequester() }
    val miniAudioEnhanceRequester = remember { FocusRequester() }
    val miniAiEnhanceRequester = remember { FocusRequester() }
    val miniDownloadRequester = remember { FocusRequester() }
    val miniSettingsRequester = remember { FocusRequester() }
    val speedRowRequester = remember { FocusRequester() }
    val aspectRowRequester = remember { FocusRequester() }
    val brightnessRowRequester = remember { FocusRequester() }
    val miniWorkspaceLayer = rememberTvDpadLayer("video_mini_workspace")
    val returnToSidebar = LocalReturnToSidebar.current
    var activeAnchorKey by remember { mutableStateOf("tools") }
    var lastTriggerRequester by remember { mutableStateOf<FocusRequester?>(null) }
    var pendingToolsRowReturn by remember { mutableStateOf<ToolsSubPanel?>(null) }

    // Suspend idle focus grabbing whenever fullscreen OSD, in-player sheets, or ShreeVPN dialog are visible
    val overlayIdleFocus = isFullscreen && !osdVisible && panelMode == OverlayPanelMode.NONE && !showVpnSheet

    // Apply manual window brightness during fullscreen playback and always restore system default on exit
    DisposableEffect(hostActivity, isFullscreen, manualBrightness) {
        val window = hostActivity?.window
        if (window != null) {
            val lp = window.attributes
            lp.screenBrightness = if (isFullscreen && manualBrightness >= 0f) {
                manualBrightness.coerceIn(0.03f, 1.0f)
            } else {
                WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            }
            window.attributes = lp
        }
        onDispose {
            val w = hostActivity?.window
            if (w != null && !isFullscreen) {
                val lp = w.attributes
                lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                w.attributes = lp
            }
        }
    }

    // Guarantee brightness always resets to system default when leaving the video player completely
    DisposableEffect(hostActivity) {
        onDispose {
            hostActivity?.window?.let { w ->
                val lp = w.attributes
                lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                w.attributes = lp
            }
        }
    }

    // Notify parent player when OSD visibility changes so subtitles automatically lift above controls
    LaunchedEffect(osdVisible, isFullscreen) {
        onOsdVisibilityChanged(if (isFullscreen) osdVisible else true)
    }

    // Show controls and reset the 3.8-second auto-hide countdown timer
    fun touchOsd() {
        osdVisible = true
        lastInteractionMs = System.currentTimeMillis()
    }

    // Open or toggle an anchored roll-up panel while recording its trigger button for anchor & focus return
    fun toggleAnchoredPanel(target: OverlayPanelMode, anchorKey: String, trigger: FocusRequester) {
        touchOsd()
        activeToolsSubPanel = ToolsSubPanel.NONE
        if (panelMode == target) {
            panelMode = OverlayPanelMode.NONE
        } else {
            activeAnchorKey = anchorKey
            lastTriggerRequester = trigger
            panelMode = target
        }
    }

    // Step back cleanly: first collapse any expanded inline Tools dropdown, then dismiss the popover
    fun stepBackPanel() {
        if (panelMode == OverlayPanelMode.MORE_TOOLS && activeToolsSubPanel != ToolsSubPanel.NONE) {
            pendingToolsRowReturn = activeToolsSubPanel
            activeToolsSubPanel = ToolsSubPanel.NONE
        } else {
            activeToolsSubPanel = ToolsSubPanel.NONE
            panelMode = OverlayPanelMode.NONE
        }
        touchOsd()
    }

    // Restore focus back onto the collapsed tool header row after Back/escape closes its inline dropdown
    LaunchedEffect(activeToolsSubPanel, pendingToolsRowReturn) {
        val collapsedFrom = pendingToolsRowReturn
        if (activeToolsSubPanel == ToolsSubPanel.NONE && collapsedFrom != null) {
            pendingToolsRowReturn = null
            delay(28)
            val target = when (collapsedFrom) {
                ToolsSubPanel.SPEED -> speedRowRequester
                ToolsSubPanel.ASPECT -> aspectRowRequester
                ToolsSubPanel.BRIGHTNESS -> brightnessRowRequester
                ToolsSubPanel.NONE -> null
            }
            target?.let { runCatching { it.requestFocus() } }
        }
    }

    // Intercept hardware Back whenever an in-player sheet/drawer is open (both Fullscreen and Mini-Mode)
    BackHandler(enabled = panelMode != OverlayPanelMode.NONE) {
        stepBackPanel()
    }

    // Intercept hardware Back when fullscreen OSD is open to dismiss controls without exiting video
    BackHandler(enabled = isFullscreen && osdVisible && panelMode == OverlayPanelMode.NONE) {
        osdVisible = false
    }

    // Return D-Pad focus smoothly back to the exact trigger pill that opened the submenu (fallback to Play/Pause)
    var hadOpenPanel by remember { mutableStateOf(false) }
    LaunchedEffect(panelMode, isFullscreen, osdVisible, isLocked) {
        if (panelMode != OverlayPanelMode.NONE) {
            hadOpenPanel = true
        } else if (hadOpenPanel && (!isFullscreen || (osdVisible && !isLocked))) {
            hadOpenPanel = false
            delay(32)
            val targetFocus = lastTriggerRequester ?: playPauseRequester
            val restored = runCatching { targetFocus.requestFocus(); true }.getOrDefault(false)
            if (!restored) {
                runCatching { playPauseRequester.requestFocus() }
            }
        } else {
            hadOpenPanel = false
        }
    }

    // Apply brightness immediately and persist using the latest settings snapshot
    fun applyManualBrightness(value: Float) {
        val clamped = if (value < 0f) -1f else value.coerceIn(0.03f, 1.0f)
        manualBrightness = clamped
        latestOnUpdateSettings(latestSettings.copy(fullscreenBrightness = clamped))
    }

    // Event-driven playback state, video resolution, and track list changes (0ms polling overhead while OSD is hidden)
    DisposableEffect(player) {
        runCatching {
            isPlaying = player.isPlaying
            isBuffering = player.playbackState == Player.STATE_BUFFERING
            duration = player.duration.coerceAtLeast(1L)
            currentPos = player.currentPosition.coerceAtLeast(0L)
            bufferedPos = player.bufferedPosition.coerceAtLeast(currentPos)
            videoHeightState = player.videoFormat?.height ?: 0
        }
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING
                if (playbackState == Player.STATE_READY) {
                    runCatching {
                        duration = player.duration.coerceAtLeast(1L)
                        val h = player.videoFormat?.height ?: 0
                        if (h > 0) videoHeightState = h
                    }
                }
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.height > 0) {
                    videoHeightState = videoSize.height
                }
            }

            override fun onTracksChanged(tracks: Tracks) {
                tracksRevision++
            }
        }
        player.addListener(listener)
        onDispose { runCatching { player.removeListener(listener) } }
    }

    // Poll seekbar timeline ONLY while controls are visible on screen (500ms cadence, 0fps when hidden)
    LaunchedEffect(player, isFullscreen, osdVisible) {
        if (isFullscreen && !osdVisible) return@LaunchedEffect
        while (true) {
            val ok = runCatching {
                val dur = player.duration.coerceAtLeast(1L)
                val pos = player.currentPosition.coerceAtLeast(0L)
                val buf = player.bufferedPosition.coerceAtLeast(pos)
                duration = dur
                currentPos = pos
                bufferedPos = buf
            }.isSuccess
            if (!ok) break
            delay(500L)
        }
    }

    // Auto-hide fullscreen OSD after 3.8 seconds of inactivity while playing (pause timer while any menu or VPN sheet is open)
    LaunchedEffect(isFullscreen, osdVisible, lastInteractionMs, isPlaying, panelMode, showVpnSheet) {
        if (isFullscreen && osdVisible && isPlaying && panelMode == OverlayPanelMode.NONE && !showVpnSheet) {
            delay(3800)
            if (System.currentTimeMillis() - lastInteractionMs >= 3700) {
                osdVisible = false
            }
        }
    }

    // Auto-dismiss transient center HUD toast after 1.4s
    LaunchedEffect(hudToast) {
        if (hudToast != null) {
            delay(1400)
            hudToast = null
        }
    }

    // Auto-dismiss vertical swipe brightness/volume meter HUDs cleanly
    LaunchedEffect(gestureBrightnessHud) {
        if (gestureBrightnessHud != null) {
            delay(1000)
            gestureBrightnessHud = null
        }
    }
    LaunchedEffect(gestureVolumeHud) {
        if (gestureVolumeHud != null) {
            delay(1000)
            gestureVolumeHud = null
        }
    }

    // Extract all audio or subtitle tracks safely from the current ExoPlayer MediaItem
    fun collectTracks(trackType: Int): List<SelectableTrack> {
        val out = mutableListOf<SelectableTrack>()
        runCatching {
            val groups = player.currentTracks.groups
            groups.forEachIndexed { gIdx, group ->
                if (group.type == trackType) {
                    for (tIdx in 0 until group.length) {
                        val supported = group.isTrackSupported(tIdx)
                        if (supported || trackType == C.TRACK_TYPE_AUDIO) {
                            val fmt = group.getTrackFormat(tIdx)
                            val rawLang = fmt.language?.trim().orEmpty()
                            val langLabel = if (rawLang.isBlank() || rawLang.equals("und", ignoreCase = true)) {
                                null
                            } else {
                                runCatching {
                                    java.util.Locale.forLanguageTag(rawLang)
                                        .getDisplayLanguage(java.util.Locale.ENGLISH)
                                        .takeIf { it.isNotBlank() && !it.equals(rawLang, ignoreCase = true) }
                                        ?: rawLang.uppercase(java.util.Locale.US)
                                }.getOrDefault(rawLang.uppercase(java.util.Locale.US))
                            }
                            val labelPart = fmt.label?.trim()?.takeIf {
                                it.isNotBlank() && !it.equals(langLabel, ignoreCase = true)
                            }
                            val codecTag = when (fmt.sampleMimeType?.lowercase(java.util.Locale.US)) {
                                "audio/eac3", "audio/eac3-joc" -> "DD+"
                                "audio/ac3" -> "DD"
                                "audio/vnd.dts", "audio/vnd.dts.hd", "audio/vnd.dts.uhd" -> "DTS"
                                "audio/true-hd" -> "TrueHD"
                                "audio/mp4a-latm" -> "AAC"
                                "audio/opus" -> "Opus"
                                "audio/vorbis" -> "Vorbis"
                                "audio/flac" -> "FLAC"
                                "audio/mpeg" -> "MP3"
                                else -> ""
                            }
                            val chTag = if (trackType == C.TRACK_TYPE_AUDIO && fmt.channelCount > 0) {
                                when (fmt.channelCount) {
                                    1 -> "Mono"
                                    2 -> "Stereo"
                                    6 -> "5.1"
                                    8 -> "7.1"
                                    else -> "${fmt.channelCount}ch"
                                }
                            } else ""
                            val baseName = when {
                                labelPart != null && langLabel != null -> "$labelPart ($langLabel)"
                                labelPart != null -> labelPart
                                langLabel != null -> langLabel
                                else -> if (trackType == C.TRACK_TYPE_AUDIO) "Audio ${out.size + 1}" else "Subtitle ${out.size + 1}"
                            }
                            val techInfo = listOf(codecTag, chTag).filter { it.isNotBlank() }.joinToString(" ")
                            val unsupportedTag = if (!supported) " [Unsupported]" else ""
                            val name = if (techInfo.isNotBlank()) "$baseName • $techInfo$unsupportedTag" else "$baseName$unsupportedTag"
                            out.add(SelectableTrack(name, gIdx, tIdx, group.isTrackSelected(tIdx)))
                        }
                    }
                }
            }
        }
        return out
    }

    // Apply user-chosen audio or subtitle track override safely to ExoPlayer
    fun selectTrack(trackType: Int, groupIndex: Int, trackIndex: Int) {
        if (trackType == C.TRACK_TYPE_TEXT && externalSubtitleLabel != null) {
            onApplyExternalSubtitles("", emptyList())
        }
        runCatching {
            val targetGroup = player.currentTracks.groups.getOrNull(groupIndex) ?: return
            val params = player.trackSelectionParameters
                .buildUpon()
                .setTrackTypeDisabled(trackType, false)
                .setOverrideForType(TrackSelectionOverride(targetGroup.mediaTrackGroup, trackIndex))
                .build()
            player.trackSelectionParameters = params
            tracksRevision++
        }
        panelMode = OverlayPanelMode.NONE
        touchOsd()
    }

    // Turn off all subtitle rendering safely in ExoPlayer & clear any loaded external cues
    fun disableSubtitles() {
        if (externalSubtitleLabel != null) {
            onApplyExternalSubtitles("", emptyList())
        }
        runCatching {
            val params = player.trackSelectionParameters
                .buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                .build()
            player.trackSelectionParameters = params
        }
        panelMode = OverlayPanelMode.NONE
        touchOsd()
    }

    // Dispatches customizable Media3 player remote key actions cleanly without UI deadlocks
    fun dispatchPlayerRemoteAction(action: PlayerRemoteAction): Boolean {
        return when (action) {
            PlayerRemoteAction.PLAY_PAUSE -> {
                runCatching {
                    if (player.isPlaying) player.pause() else player.play()
                    hudToast = if (player.isPlaying) "Playing" else "Paused"
                }
                touchOsd()
                true
            }
            PlayerRemoteAction.SEEK_BACK -> {
                runCatching {
                    val target = (player.currentPosition - seekStepMs).coerceAtLeast(0L)
                    player.seekTo(target)
                    hudToast = "-${latestSettings.seekStepSec}s  •  ${formatTime(target)}"
                }
                true
            }
            PlayerRemoteAction.SEEK_FORWARD -> {
                runCatching {
                    val durMs = runCatching { player.duration.coerceAtLeast(1L) }.getOrDefault(duration)
                    val target = (player.currentPosition + seekStepMs).coerceAtMost(durMs)
                    player.seekTo(target)
                    hudToast = "+${latestSettings.seekStepSec}s  •  ${formatTime(target)}"
                }
                true
            }
            PlayerRemoteAction.SHOW_CONTROLS -> {
                touchOsd()
                true
            }
            PlayerRemoteAction.PLAYBACK_TOOLS -> {
                activeAnchorKey = "tools"
                lastTriggerRequester = toolsPillRequester
                activeToolsSubPanel = ToolsSubPanel.NONE
                panelMode = OverlayPanelMode.MORE_TOOLS
                touchOsd()
                true
            }
            PlayerRemoteAction.AUDIO_TRACKS -> {
                activeAnchorKey = "audio"
                lastTriggerRequester = audioPillRequester
                panelMode = OverlayPanelMode.AUDIO
                touchOsd()
                true
            }
            PlayerRemoteAction.SUBTITLES -> {
                activeAnchorKey = "subtitle"
                lastTriggerRequester = subtitlePillRequester
                panelMode = OverlayPanelMode.SUBTITLE
                touchOsd()
                true
            }
            PlayerRemoteAction.BRIGHTNESS_CONTROL -> {
                activeAnchorKey = "tools"
                lastTriggerRequester = toolsPillRequester
                panelMode = OverlayPanelMode.MORE_TOOLS
                activeToolsSubPanel = ToolsSubPanel.BRIGHTNESS
                touchOsd()
                true
            }
            PlayerRemoteAction.AI_ENHANCE_TOGGLE -> {
                onToggleAiEnhance()
                touchOsd()
                true
            }
            PlayerRemoteAction.SYSTEM_PIP -> {
                if (supportsSystemPip && onEnterOsPip != null) {
                    activeToolsSubPanel = ToolsSubPanel.NONE
                    panelMode = OverlayPanelMode.NONE
                    onEnterOsPip()
                } else {
                    hudToast = "System PiP unsupported on this device"
                }
                true
            }
            PlayerRemoteAction.MINI_POPUP -> {
                if (latestSettings.videoMiniPopupEnabled && onDockMiniPopup != null) {
                    activeToolsSubPanel = ToolsSubPanel.NONE
                    panelMode = OverlayPanelMode.NONE
                    onDockMiniPopup()
                } else {
                    hudToast = "Enable Mini Pop-Up in Player Settings"
                }
                true
            }
            PlayerRemoteAction.NONE -> true
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .popoverAnchorHost(anchorRegistry)
            // Mobile-style Fullscreen Gestures: Left vertical drag = Brightness (up to 100% MAX), Right = Volume
            .pointerInput(isFullscreen, isLocked, panelMode) {
                if (!isFullscreen || isLocked || panelMode != OverlayPanelMode.NONE) return@pointerInput
                var isLeftSide = true
                var activeBrightness = if (manualBrightness >= 0f) manualBrightness else 0.5f
                var activeVolFrac = audioManager?.let { am ->
                    val maxVol = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                    am.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / maxVol.toFloat()
                } ?: 0.5f

                detectVerticalDragGestures(
                    onDragStart = { startOffset ->
                        isLeftSide = startOffset.x < size.width * 0.5f
                        activeBrightness = if (manualBrightness >= 0f) manualBrightness else 0.5f
                        audioManager?.let { am ->
                            val maxVol = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                            activeVolFrac = am.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / maxVol.toFloat()
                        }
                    },
                    onVerticalDrag = { change, dragAmount ->
                        change.consume()
                        val deltaFrac = -dragAmount / (size.height.toFloat() * 0.65f).coerceAtLeast(220f)
                        if (isLeftSide) {
                            activeBrightness = (activeBrightness + deltaFrac).coerceIn(0.03f, 1.0f)
                            manualBrightness = activeBrightness
                            gestureBrightnessHud = activeBrightness
                        } else {
                            activeVolFrac = (activeVolFrac + deltaFrac).coerceIn(0f, 1f)
                            audioManager?.let { am ->
                                val maxVol = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                                val targetVol = (activeVolFrac * maxVol).roundToInt().coerceIn(0, maxVol)
                                am.setStreamVolume(AudioManager.STREAM_MUSIC, targetVol, 0)
                            }
                            gestureVolumeHud = activeVolFrac
                        }
                    },
                    onDragEnd = {
                        // Use latestSettings/latestOnUpdateSettings so swiping brightness never clobbers speed/AI+/quality changes
                        if (isLeftSide && manualBrightness >= 0f) {
                            latestOnUpdateSettings(latestSettings.copy(fullscreenBrightness = manualBrightness))
                        }
                    }
                )
            }
            // Mobile-style horizontal drag anywhere on video stage -> smooth precision seek preview + commit
            .pointerInput(isFullscreen, isLocked, panelMode) {
                if (!isFullscreen || isLocked || panelMode != OverlayPanelMode.NONE) return@pointerInput
                var startPosMs = 0L
                var previewTargetMs = 0L
                var totalDeltaX = 0f
                var isValidSeek = false
                detectHorizontalDragGestures(
                    onDragStart = {
                        val dur = runCatching { player.duration }.getOrDefault(C.TIME_UNSET)
                        isValidSeek = dur != C.TIME_UNSET && dur > 5_000L
                        startPosMs = runCatching { player.currentPosition }.getOrDefault(0L).coerceAtLeast(0L)
                        previewTargetMs = startPosMs
                        totalDeltaX = 0f
                    },
                    onHorizontalDrag = { change, dragAmount ->
                        if (!isValidSeek) return@detectHorizontalDragGestures
                        change.consume()
                        totalDeltaX += dragAmount
                        val dur = runCatching { player.duration.coerceAtLeast(1L) }.getOrDefault(1L)
                        val spanMs = (dur.coerceAtMost(180_000L)).toFloat()
                        val deltaMs = ((totalDeltaX / size.width.toFloat().coerceAtLeast(1f)) * spanMs).toLong()
                        previewTargetMs = (startPosMs + deltaMs).coerceIn(0L, dur)
                        val secDelta = ((previewTargetMs - startPosMs) / 1000L).toInt()
                        val sign = if (secDelta >= 0) "+" else ""
                        hudToast = "${if (secDelta >= 0) "⏩" else "⏪"} $sign${secDelta}s  •  ${formatTime(previewTargetMs)}"
                    },
                    onDragEnd = {
                        if (isValidSeek && kotlin.math.abs(previewTargetMs - startPosMs) >= 1_000L) {
                            runCatching { player.seekTo(previewTargetMs) }
                        }
                    }
                )
            }
            .pointerInput(isFullscreen, isLocked, panelMode, seekStepMs) {
                if (!isFullscreen) return@pointerInput
                detectTapGestures(
                    onTap = {
                        if (panelMode != OverlayPanelMode.NONE) {
                            panelMode = OverlayPanelMode.NONE
                            touchOsd()
                        } else {
                            if (osdVisible) osdVisible = false else touchOsd()
                        }
                    },
                    onDoubleTap = { tapOffset ->
                        if (isLocked || panelMode != OverlayPanelMode.NONE) return@detectTapGestures
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        val durMs = runCatching { player.duration.coerceAtLeast(1L) }.getOrDefault(1L)
                        when {
                            tapOffset.x < w * 0.35f -> {
                                runCatching {
                                    val target = (player.currentPosition - seekStepMs).coerceAtLeast(0L)
                                    player.seekTo(target)
                                    hudToast = "⏪ -${latestSettings.seekStepSec}s  •  ${formatTime(target)}"
                                }
                            }
                            tapOffset.x > w * 0.65f -> {
                                runCatching {
                                    val target = (player.currentPosition + seekStepMs).coerceAtMost(durMs)
                                    player.seekTo(target)
                                    hudToast = "⏩ +${latestSettings.seekStepSec}s  •  ${formatTime(target)}"
                                }
                            }
                            else -> {
                                runCatching {
                                    if (player.isPlaying) player.pause() else player.play()
                                    hudToast = if (player.isPlaying) "Playing" else "Paused"
                                }
                                touchOsd()
                            }
                        }
                    }
                )
            }
            .onPreviewKeyEvent { event ->
                // Hardware Back is handled strictly via BackHandler/tvModalSurface to prevent KeyDown/KeyUp double-dismiss leaks
                if (panelMode != OverlayPanelMode.NONE && event.key == Key.Escape && event.type == KeyEventType.KeyUp) {
                    stepBackPanel()
                    return@onPreviewKeyEvent true
                }
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                if (isFullscreen && isLocked) {
                    touchOsd()
                    return@onPreviewKeyEvent false
                }
                // Universal Android TV hardware remote media keys mapped dynamically from Settings -> Remote & PiP
                when (event.key) {
                    Key.MediaPlayPause -> return@onPreviewKeyEvent dispatchPlayerRemoteAction(latestSettings.playerKeyPlayPause)
                    Key.MediaPlay -> {
                        runCatching { player.play() }
                        touchOsd()
                        return@onPreviewKeyEvent true
                    }
                    Key.MediaPause -> {
                        runCatching { player.pause() }
                        touchOsd()
                        return@onPreviewKeyEvent true
                    }
                    Key.MediaRewind -> return@onPreviewKeyEvent dispatchPlayerRemoteAction(latestSettings.playerKeyRewind)
                    Key.MediaFastForward -> return@onPreviewKeyEvent dispatchPlayerRemoteAction(latestSettings.playerKeyFastForward)
                    Key.Menu, Key.Info -> {
                        if (isFullscreen && panelMode == OverlayPanelMode.NONE) {
                            return@onPreviewKeyEvent dispatchPlayerRemoteAction(latestSettings.playerKeyMenu)
                        }
                    }
                    else -> Unit
                }
                if (isFullscreen && !osdVisible && panelMode == OverlayPanelMode.NONE) {
                    when (event.key) {
                        Key.DirectionLeft -> dispatchPlayerRemoteAction(latestSettings.playerKeyLeft)
                        Key.DirectionRight -> dispatchPlayerRemoteAction(latestSettings.playerKeyRight)
                        Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> dispatchPlayerRemoteAction(latestSettings.playerKeyOk)
                        Key.DirectionDown -> dispatchPlayerRemoteAction(latestSettings.playerKeyDown)
                        Key.DirectionUp -> dispatchPlayerRemoteAction(latestSettings.playerKeyUp)
                        else -> false
                    }
                } else if (isFullscreen && osdVisible && panelMode == OverlayPanelMode.NONE) {
                    when (event.key) {
                        Key.DirectionUp -> {
                            // Up slides the control menu down cleanly without trapping focus
                            osdVisible = false
                            true
                        }
                        Key.Back, Key.Escape -> {
                            osdVisible = false
                            true
                        }
                        else -> {
                            lastInteractionMs = System.currentTimeMillis()
                            false
                        }
                    }
                } else {
                    lastInteractionMs = System.currentTimeMillis()
                    false
                }
            }
    ) {
        // Dedicated idle fullscreen D-Pad anchor (disabled & non-focusable whenever OSD, Mini-Mode, or sheets are open)
        TvModalFocusAnchor(
            focusRequester = overlayRootRequester,
            enabled = overlayIdleFocus,
            keys = arrayOf(isFullscreen, osdVisible, panelMode)
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .focusRequester(overlayRootRequester)
                .focusProperties { canFocus = overlayIdleFocus }
                .focusable()
        )

        // Floating Left Vertical Brightness Gesture HUD (Mobile Video Player style)
        gestureBrightnessHud?.let { level ->
            VerticalGestureMeterHud(
                icon = "BRIGHTNESS",
                label = if (level >= 0.99f) "MAX 100%" else "${(level * 100f).roundToInt()}%",
                fraction = level,
                accentColor = if (level >= 0.99f) Color(0xFFF5D687) else palette.accent,
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = metrics.gapLg)
            )
        }

        // Floating Right Vertical Volume Gesture HUD
        gestureVolumeHud?.let { level ->
            VerticalGestureMeterHud(
                icon = if (level <= 0.01f) "MUTE" else "VOLUME",
                label = "${(level * 100f).roundToInt()}%",
                fraction = level,
                accentColor = palette.secondary,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = metrics.gapLg)
            )
        }

        // Sleek Center Floating HUD Toast (lifts cleanly above center transport stage while fullscreen OSD is open)
        if ((isBuffering || hudToast != null) && gestureBrightnessHud == null && gestureVolumeHud == null) {
            val liftAboveCenterTransport = isFullscreen && osdVisible && !isLocked && panelMode == OverlayPanelMode.NONE
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(bottom = if (liftAboveCenterTransport) metrics.scaledDp(138f) else metrics.scaledDp(0f, min = 0f))
                    .background(palette.cardSurfaceBase.copy(alpha = 0.90f), RoundedCornerShape(metrics.radiusPill))
                    .padding(horizontal = metrics.gapLg, vertical = metrics.gapSm)
            ) {
                Text(
                    text = hudToast ?: "Buffering...",
                    color = palette.accent,
                    fontSize = metrics.headingSp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        if (!isFullscreen) {
            val miniBarScrollState = rememberScrollState()

            // Acquire D-Pad focus cleanly on Mini-Mode controls when entering playback or exiting Fullscreen
            LaunchedEffect(isScreenActive, showVpnSheet) {
                if (isScreenActive && panelMode == OverlayPanelMode.NONE && !showVpnSheet) {
                    withFrameNanos { }
                    delay(40L)
                    if (isScreenActive && !isFullscreen && panelMode == OverlayPanelMode.NONE && !showVpnSheet && !miniWorkspaceLayer.hasFocusedNode()) {
                        val focused = runCatching { playPauseRequester.requestFocus(); true }.getOrDefault(false)
                        if (!focused) miniWorkspaceLayer.focusFirstItem()
                    }
                }
            }

            // NORMAL MINI-MODE (Inside Right Pane): Wire full TvDpadEngine navigation across SeekBar & bottom pills
            // Pause mini-mode D-Pad interception whenever any popover or VPN dialog sits above the bottom bar.
            val miniLayerActive = isScreenActive && !isFullscreen && panelMode == OverlayPanelMode.NONE && !showVpnSheet
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .tvDpadWorkspaceLayer(
                        layerId = "video_mini_workspace",
                        isScreenActive = miniLayerActive,
                        exitLeftToSidebar = true,
                        wrapRightToNextRow = false,
                        externalLayer = miniWorkspaceLayer,
                        onEnterOverride = {
                            runCatching { playPauseRequester.requestFocus(); true }.getOrDefault(false)
                        }
                    )
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(metrics.miniBarHeight)
                        .align(Alignment.TopCenter)
                        .background(Brush.verticalGradient(listOf(Color(0xA6000000), Color.Transparent)))
                        .padding(horizontal = metrics.padH, vertical = metrics.gapSm)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = title,
                            color = Color.White,
                            fontSize = metrics.headingSp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = "${formatTime(currentPos)} / ${formatTime(duration)}",
                            color = Color(0xCCFFFFFF),
                            fontSize = metrics.labelSp
                        )
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xD9000000))))
                        .padding(horizontal = metrics.padH, vertical = metrics.gapMd),
                    verticalArrangement = Arrangement.spacedBy(metrics.gapSm)
                ) {
                    // Scrub bar + crisp tabular Elapsed / Buffered / Remaining-Total readout
                    Column(verticalArrangement = Arrangement.spacedBy(metrics.gapXs / 2)) {
                        Media3SeekBar(
                            positionMs = currentPos,
                            durationMs = duration,
                            bufferedMs = bufferedPos,
                            palette = palette,
                            stepSec = settings.seekStepSec,
                            seekBarFocusRequester = seekBarRequester,
                            downFocusRequester = playPauseRequester,
                            modifier = Modifier.fillMaxWidth(),
                            onSeekTo = { target ->
                                player.seekTo(target)
                            },
                            onSeekRelative = { delta ->
                                val target = (player.currentPosition + delta).coerceIn(0L, duration)
                                player.seekTo(target)
                                val sec = (delta / 1000L).toInt()
                                hudToast = "${if (sec >= 0) "+" else ""}${sec}s  •  ${formatTime(target)}"
                            },
                            onTogglePlayPause = {
                                if (player.isPlaying) player.pause() else player.play()
                            },
                            onPreviewPositionChanged = { scrubPreviewPos = it }
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = metrics.gapSm),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = formatTime(displayedPos),
                                color = if (scrubPreviewPos != null) palette.accent else Color.White,
                                fontSize = metrics.bodySp,
                                fontWeight = FontWeight.SemiBold,
                                style = TextStyle(fontFeatureSettings = "tnum")
                            )
                            if (isNetworkStream && duration > 1L) {
                                Text(
                                    text = when {
                                        isBuffering -> "Buffering • $bufferedPct% cached"
                                        bufferedAheadSec > 0 -> "Buffered +${formatTime(bufferedAheadSec * 1000L)} ($bufferedPct%)"
                                        else -> "Buffered $bufferedPct%"
                                    },
                                    color = palette.accent.copy(alpha = 0.85f),
                                    fontSize = metrics.captionSp,
                                    fontWeight = FontWeight.Medium,
                                    style = TextStyle(fontFeatureSettings = "tnum")
                                )
                            }
                            Text(
                                text = if (showRemainingTime) "-${formatTime(remainingMs)}" else formatTime(duration),
                                color = if (scrubPreviewPos != null) palette.accent else Color(0xCCFFFFFF),
                                fontSize = metrics.bodySp,
                                fontWeight = FontWeight.SemiBold,
                                style = TextStyle(fontFeatureSettings = "tnum"),
                                modifier = Modifier
                                    .tvSkipFocus()
                                    .clip(RoundedCornerShape(metrics.radiusSm))
                                    .pointerInput(Unit) {
                                        detectTapGestures { showRemainingTime = !showRemainingTime }
                                    }
                                    .padding(horizontal = metrics.gapXs, vertical = metrics.gapXs / 4)
                            )
                        }
                    }
                    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                        val useScrollMiniBar = maxWidth < metrics.scaledDp(620f)
                        val aiVideoMode = settings.effectiveAiEnhanceMode
                        val isAiVideoOn = aiVideoMode != AiEnhanceMode.OFF
                        val aiAudioMode = settings.audioEnhanceMode
                        val isAiAudioOn = aiAudioMode != AudioEnhanceMode.OFF || settings.audioBoostDb > 0
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(
                                    if (useScrollMiniBar) {
                                        Modifier
                                            .tvDpadScrollContainer(miniBarScrollState, isVertical = false)
                                            .horizontalScroll(miniBarScrollState)
                                    } else {
                                        Modifier
                                    }
                                ),
                            horizontalArrangement = if (useScrollMiniBar) Arrangement.spacedBy(metrics.gapSm) else Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            HeroPlayPauseButton(
                                isPlaying = isPlaying,
                                isBuffering = isBuffering,
                                accentColor = palette.accent,
                                sizeDp = if (isLeanbackMode) 50 else 48,
                                modifier = Modifier
                                    .testTag("mini_player_play_pause")
                                    .focusRequester(playPauseRequester)
                                    .onPreviewKeyEvent { keyEvent ->
                                        if (keyEvent.key == Key.DirectionLeft) {
                                            if (keyEvent.type == KeyEventType.KeyDown) {
                                                returnToSidebar()
                                            }
                                            true
                                        } else {
                                            false
                                        }
                                    }
                            ) {
                                if (player.isPlaying) player.pause() else player.play()
                            }

                            NormalControlPill(
                                icon = "AUDIO_TRACK",
                                label = "Audio",
                                accentColor = palette.accent,
                                isActive = panelMode == OverlayPanelMode.AUDIO,
                                modifier = Modifier
                                    .testTag("mini_player_audio")
                                    .focusRequester(miniAudioRequester)
                                    .popoverAnchorTarget(anchorRegistry, "mini_audio")
                            ) {
                                toggleAnchoredPanel(OverlayPanelMode.AUDIO, "mini_audio", miniAudioRequester)
                            }

                            NormalControlPill(
                                icon = "VOLUME",
                                label = "AI Audio",
                                accentColor = palette.accent,
                                isActive = isAiAudioOn || panelMode == OverlayPanelMode.AUDIO_ENHANCE,
                                modifier = Modifier
                                    .testTag("mini_player_ai_audio")
                                    .focusRequester(miniAudioEnhanceRequester)
                                    .popoverAnchorTarget(anchorRegistry, "mini_audio_enhance")
                            ) {
                                toggleAnchoredPanel(
                                    OverlayPanelMode.AUDIO_ENHANCE,
                                    "mini_audio_enhance",
                                    miniAudioEnhanceRequester
                                )
                            }

                            NormalControlPill(
                                icon = "SPARKLE",
                                label = "AI Video",
                                accentColor = palette.accent,
                                isActive = isAiVideoOn || panelMode == OverlayPanelMode.AI_ENHANCE,
                                modifier = Modifier
                                    .testTag("mini_player_ai_video")
                                    .focusRequester(miniAiEnhanceRequester)
                                    .popoverAnchorTarget(anchorRegistry, "mini_enhance")
                            ) {
                                toggleAnchoredPanel(
                                    OverlayPanelMode.AI_ENHANCE,
                                    "mini_enhance",
                                    miniAiEnhanceRequester
                                )
                            }

                            // Show Download pill strictly for active YourTube & Browser/HTTP streams (never local or offline files)
                            if (isDownloadableStream) {
                                val dlLabel = when {
                                    activeDownload != null && activeDownload.errorMessage == null -> "${(activeDownload.fraction * 100).roundToInt()}%"
                                    downloadedRecord != null -> "Saved"
                                    else -> "Download"
                                }
                                NormalControlPill(
                                    icon = if (downloadedRecord != null) "CHECK" else "DOWNLOAD",
                                    label = dlLabel,
                                    accentColor = palette.accent,
                                    isActive = panelMode == OverlayPanelMode.DOWNLOAD || downloadedRecord != null,
                                    modifier = Modifier
                                        .testTag("mini_player_download")
                                        .focusRequester(miniDownloadRequester)
                                        .popoverAnchorTarget(anchorRegistry, "mini_download")
                                ) {
                                    toggleAnchoredPanel(OverlayPanelMode.DOWNLOAD, "mini_download", miniDownloadRequester)
                                }
                            }

                            NormalControlPill(
                                icon = "FULLSCREEN",
                                label = "Fullscreen",
                                accentColor = palette.accent,
                                modifier = Modifier.testTag("mini_player_fullscreen")
                            ) {
                                onToggleFullscreen()
                            }
                        }
                    }
                }
            }
        } else {
            // FULLSCREEN CINEMA MODE:
            // Animate Top Bar, Center Transport, and Bottom Deck independently so controls glide smoothly
            // without creating a single full-screen offscreen alpha layer over the hardware SurfaceView.
            val showUnlockedOsd = osdVisible && !isLocked
            val showLockedOsd = osdVisible && isLocked
            AnimatedVisibility(
                visible = showLockedOsd,
                enter = fadeIn(tween(220, easing = FastOutSlowInEasing)),
                exit = fadeOut(tween(180, easing = FastOutSlowInEasing)),
                modifier = Modifier.fillMaxSize()
            ) {
                TvModalFocusAnchor(
                    focusRequester = unlockRequester,
                    enabled = isFullscreen && showLockedOsd,
                    keys = arrayOf(osdVisible, isLocked)
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .tvFocusTrap(enabled = true)
                        .padding(metrics.gapLg)
                ) {
                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .focusRequester(unlockRequester)
                            .cinemaCircleFocusable(palette.accent, isActive = true) {
                                isLocked = false
                                touchOsd()
                            }
                            .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
                    ) {
                        VectorIcon("LOCK", palette.accent, Modifier.size(metrics.iconMd))
                        Text("Unlock Screen", color = Color.White, fontSize = metrics.bodySp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .tvFocusTrap(
                        enabled = showUnlockedOsd && panelMode == OverlayPanelMode.NONE && !showVpnSheet,
                        onDismiss = if (showUnlockedOsd && panelMode == OverlayPanelMode.NONE && !showVpnSheet) {
                            { osdVisible = false }
                        } else {
                            null
                        }
                    )
            ) {
                // TOP BAR: STRICTLY Back Button + File Name ONLY
                AnimatedVisibility(
                    visible = showUnlockedOsd,
                    enter = slideInVertically(
                        animationSpec = tween(260, easing = FastOutSlowInEasing),
                        initialOffsetY = { -it / 2 }
                    ) + fadeIn(tween(220, easing = FastOutSlowInEasing)),
                    exit = slideOutVertically(
                        animationSpec = tween(200, easing = FastOutSlowInEasing),
                        targetOffsetY = { -it / 2 }
                    ) + fadeOut(tween(170, easing = FastOutSlowInEasing)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Brush.verticalGradient(listOf(Color(0xB3000000), Color.Transparent)))
                            .padding(horizontal = metrics.gapLg, vertical = metrics.gapLg),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(metrics.gapMd)
                    ) {
                            Box(
                                modifier = Modifier
                                    .size(metrics.playerControlSize)
                                    .focusProperties { down = playPauseRequester }
                                    .cinemaCircleFocusable(palette.accent) { onBackToLibrary() },
                                contentAlignment = Alignment.Center
                            ) {
                                VectorIcon("BACK", Color.White, Modifier.size(metrics.iconMd))
                            }
                            Text(
                                text = title,
                                color = Color.White,
                                style = TextStyle(
                                    fontSize = metrics.titleSp,
                                    fontWeight = FontWeight.SemiBold,
                                    shadow = Shadow(
                                        color = Color(0xCC000000),
                                        offset = Offset(0f, 1.5f),
                                        blurRadius = 4f
                                    )
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            // Reactive resolution badge driven by Player.Listener.onVideoSizeChanged
                            val vHeight = videoHeightState
                            val resTag = when {
                                vHeight >= 2100 -> "4K UHD"
                                vHeight >= 1060 -> "1080p FHD"
                                vHeight >= 700 -> "720p HD"
                                vHeight > 0 -> "${vHeight}p"
                                else -> ""
                            }
                            if (resTag.isNotBlank()) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(metrics.radiusSm))
                                        .background(Color(0x55000000))
                                        .border(metrics.hairlineWidth, palette.accent.copy(alpha = 0.5f), RoundedCornerShape(metrics.radiusSm))
                                        .padding(horizontal = metrics.gapSm, vertical = metrics.gapXs / 2)
                                ) {
                                    Text(
                                        text = resTag,
                                        color = palette.accent,
                                        fontSize = metrics.labelSp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                }

                // CENTER CINEMA TRANSPORT STAGE: Only shown for standard VOD mode (YourTube uses SmartTube bottom bar)
                val showCenterTransport = showUnlockedOsd && panelMode == OverlayPanelMode.NONE && !isYourTubeStyle && !isLiveTvStyle
                AnimatedVisibility(
                    visible = showCenterTransport,
                    enter = fadeIn(tween(240, easing = FastOutSlowInEasing)) +
                        scaleIn(initialScale = 0.90f, animationSpec = tween(260, easing = FastOutSlowInEasing)),
                    exit = fadeOut(tween(170, easing = FastOutSlowInEasing)) +
                        scaleOut(targetScale = 0.92f, animationSpec = tween(170, easing = FastOutSlowInEasing)),
                    modifier = Modifier.align(Alignment.Center)
                ) {
                    TvModalFocusAnchor(
                        focusRequester = playPauseRequester,
                        enabled = isFullscreen && showCenterTransport && !showVpnSheet,
                        keys = arrayOf(isFullscreen, osdVisible, isLocked, panelMode, showVpnSheet)
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(metrics.scaledDp(if (isLeanbackMode) 42f else 34f))
                    ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(metrics.gapSm)
                                ) {
                                    CircleIconControl(
                                        icon = "REWIND_10",
                                        accentColor = palette.accent,
                                        isActive = false,
                                        sizeDp = if (isLeanbackMode) 56 else 48,
                                        modifier = Modifier
                                            .focusRequester(rewindRequester)
                                            .focusProperties {
                                                down = seekBarRequester
                                                right = playPauseRequester
                                            }
                                    ) {
                                        touchOsd()
                                        val target = (player.currentPosition - seekStepMs).coerceAtLeast(0L)
                                        player.seekTo(target)
                                        hudToast = "-${settings.seekStepSec}s  •  ${formatTime(target)}"
                                    }
                                    Text(
                                        text = "-${settings.seekStepSec}s",
                                        color = Color(0xCCFFFFFF),
                                        fontSize = metrics.captionSp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }

                                HeroPlayPauseButton(
                                    isPlaying = isPlaying,
                                    isBuffering = isBuffering,
                                    accentColor = palette.accent,
                                    sizeDp = if (isLeanbackMode) 74 else 64,
                                    modifier = Modifier
                                        .padding(bottom = metrics.gapLg)
                                        .focusRequester(playPauseRequester)
                                        .focusProperties {
                                            down = seekBarRequester
                                            left = rewindRequester
                                            right = forwardRequester
                                        }
                                ) {
                                    touchOsd()
                                    if (player.isPlaying) player.pause() else player.play()
                                }

                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(metrics.gapSm)
                                ) {
                                    CircleIconControl(
                                        icon = "FORWARD_10",
                                        accentColor = palette.accent,
                                        isActive = false,
                                        sizeDp = if (isLeanbackMode) 56 else 48,
                                        modifier = Modifier
                                            .focusRequester(forwardRequester)
                                            .focusProperties {
                                                down = seekBarRequester
                                                left = playPauseRequester
                                            }
                                    ) {
                                        touchOsd()
                                        val target = (player.currentPosition + seekStepMs).coerceAtMost(duration)
                                        player.seekTo(target)
                                        hudToast = "+${settings.seekStepSec}s  •  ${formatTime(target)}"
                                    }
                                    Text(
                                        text = "+${settings.seekStepSec}s",
                                        color = Color(0xCCFFFFFF),
                                        fontSize = metrics.captionSp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                    }
                }

                // BOTTOM CINEMA DECK: Ultra-Slim Seekbar + Airy 5-Pill Primary Cinema Bar
                AnimatedVisibility(
                    visible = showUnlockedOsd,
                    enter = slideInVertically(
                        animationSpec = tween(260, easing = FastOutSlowInEasing),
                        initialOffsetY = { it / 2 }
                    ) + fadeIn(tween(220, easing = FastOutSlowInEasing)),
                    exit = slideOutVertically(
                        animationSpec = tween(200, easing = FastOutSlowInEasing),
                        targetOffsetY = { it / 2 }
                    ) + fadeOut(tween(170, easing = FastOutSlowInEasing)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color.Transparent, Color(0x9E000000), Color(0xEA000000))
                                )
                            )
                            .padding(horizontal = metrics.gapLg, vertical = metrics.gapMd),
                        verticalArrangement = Arrangement.spacedBy(metrics.gapMd)
                    ) {
                            // SmartTube / SnapTube video metadata header
                            if (isYourTubeStyle) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = metrics.gapSm, vertical = metrics.scaledDp(2f)),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(metrics.gapMd)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(metrics.scaledDp(32f, 26f, 38f))
                                            .clip(CircleShape)
                                            .background(palette.accent.copy(alpha = 0.22f))
                                            .border(metrics.hairlineWidth, palette.accent, CircleShape),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = if (channelName.isNotBlank()) channelName.take(1).uppercase() else "Y",
                                            color = palette.accent,
                                            fontSize = metrics.labelSp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = title,
                                            color = Color.White,
                                            fontSize = metrics.headingSp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (channelName.isNotBlank()) {
                                            Text(
                                                text = channelName,
                                                color = palette.accent.copy(alpha = 0.85f),
                                                fontSize = metrics.captionSp,
                                                fontWeight = FontWeight.Medium
                                            )
                                        }
                                    }
                                    val vHeight = videoHeightState
                                    val resTag = when {
                                        vHeight >= 2100 -> "4K UHD"
                                        vHeight >= 1060 -> "1080p FHD"
                                        vHeight >= 700 -> "720p HD"
                                        vHeight > 0 -> "${vHeight}p"
                                        else -> "Auto"
                                    }
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(metrics.radiusSm))
                                            .background(Color(0x66000000))
                                            .border(metrics.hairlineWidth, palette.accent.copy(alpha = 0.6f), RoundedCornerShape(metrics.radiusSm))
                                            .padding(horizontal = metrics.gapSm, vertical = metrics.gapXs / 2)
                                    ) {
                                        Text(
                                            text = resTag,
                                            color = palette.accent,
                                            fontSize = metrics.labelSp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            } else if (isLiveTvStyle) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = metrics.gapSm, vertical = metrics.scaledDp(2f)),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(metrics.radiusSm))
                                                .background(Color(0xFFE53935))
                                                .padding(horizontal = metrics.gapSm, vertical = metrics.scaledDp(3f))
                                        ) {
                                            Text("LIVE", color = Color.White, fontSize = metrics.labelSp, fontWeight = FontWeight.Bold)
                                        }
                                        Text(
                                            text = title,
                                            color = Color.White,
                                            fontSize = metrics.headingSp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Text(
                                        text = "Linear Live Stream • Low Latency",
                                        color = palette.accent,
                                        fontSize = metrics.captionSp,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                            }

                            // Row 1: Accelerated D-Pad & Touch Media3 Scrub Bar with Live Elapsed / Buffered / Remaining Readout
                            if (!isLiveTvStyle) {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(metrics.gapXs / 2)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.Bottom,
                                        horizontalArrangement = Arrangement.spacedBy(metrics.gapMd)
                                    ) {
                                        Text(
                                            text = formatTime(displayedPos),
                                            color = if (scrubPreviewPos != null) palette.accent else Color.White,
                                            fontSize = metrics.scaledSp(if (isLeanbackMode) 14f else 12.5f),
                                            fontWeight = FontWeight.Bold,
                                            style = TextStyle(fontFeatureSettings = "tnum"),
                                            modifier = Modifier.padding(bottom = metrics.gapSm)
                                        )
                                        Media3SeekBar(
                                            positionMs = currentPos,
                                            durationMs = duration,
                                            bufferedMs = bufferedPos,
                                            palette = palette,
                                            stepSec = settings.seekStepSec,
                                            seekBarFocusRequester = seekBarRequester,
                                            downFocusRequester = playPauseRequester,
                                            modifier = Modifier.weight(1f),
                                            onSeekTo = { target ->
                                                touchOsd()
                                                player.seekTo(target)
                                            },
                                            onSeekRelative = { delta ->
                                                touchOsd()
                                                val target = (player.currentPosition + delta).coerceIn(0L, duration)
                                                player.seekTo(target)
                                                val sec = (delta / 1000L).toInt()
                                                hudToast = "${if (sec >= 0) "+" else ""}${sec}s  •  ${formatTime(target)}"
                                            },
                                            onTogglePlayPause = {
                                                touchOsd()
                                                if (player.isPlaying) player.pause() else player.play()
                                            },
                                            onPreviewPositionChanged = { scrubPreviewPos = it },
                                            onUserInteraction = { touchOsd() }
                                        )
                                        // Tap to toggle between Remaining (-HH:MM:SS) and Total (HH:MM:SS)
                                        Text(
                                            text = if (showRemainingTime) "-${formatTime(remainingMs)}" else formatTime(duration),
                                            color = if (scrubPreviewPos != null) palette.accent else Color(0xD9FFFFFF),
                                            fontSize = metrics.scaledSp(if (isLeanbackMode) 14f else 12.5f),
                                            fontWeight = FontWeight.Bold,
                                            style = TextStyle(fontFeatureSettings = "tnum"),
                                            modifier = Modifier
                                                .tvSkipFocus()
                                                .padding(bottom = metrics.gapSm)
                                                .clip(RoundedCornerShape(metrics.radiusSm))
                                                .pointerInput(Unit) {
                                                    detectTapGestures {
                                                        touchOsd()
                                                        showRemainingTime = !showRemainingTime
                                                    }
                                                }
                                                .padding(horizontal = metrics.gapXs, vertical = metrics.gapXs / 4)
                                        )
                                    }

                                    // Subtle timeline telemetry bar: Total duration + buffered ahead status + Leanback D-Pad hint
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = metrics.gapSm),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = if (isNetworkStream && duration > 1L) {
                                                if (bufferedAheadSec > 0) {
                                                    "Total ${formatTime(duration)}  •  Buffered +${formatTime(bufferedAheadSec * 1000L)} ($bufferedPct%)"
                                                } else {
                                                    "Total ${formatTime(duration)}  •  Buffered $bufferedPct%"
                                                }
                                            } else {
                                                "Total ${formatTime(duration)}"
                                            },
                                            color = Color(0xA6FFFFFF),
                                            fontSize = metrics.scaledSp(if (isLeanbackMode) 11f else 10f),
                                            fontWeight = FontWeight.Medium,
                                            style = TextStyle(fontFeatureSettings = "tnum")
                                        )
                                        if (isLeanbackMode && settings.leanbackShowRemoteHints) {
                                            Text(
                                                text = "▲ ${settings.playerKeyUp.label}  •  ▼ ${settings.playerKeyDown.label}  •  ◄► Seek ${settings.seekStepSec}s  •  OK ${settings.playerKeyOk.label}",
                                                color = palette.accent.copy(alpha = 0.88f),
                                                fontSize = metrics.captionSp,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }

                            // Row 2: Compact, overflow-safe Cinema Bar — redundant controls (Speed, Aspect, Brightness, Settings) live cleanly inside Tools roll-up.
                            val detectedVideoQualities = remember(player, tracksRevision) {
                                StreamQualityController.collectVideoQualities(player)
                            }
                            val showVodQualityPill = qualityVariants.size > 1 ||
                                (isNetworkStream && (detectedVideoQualities.size > 1 || settings.transcoderEnabled || settings.streamQualityCap != StreamQualityCap.AUTO))
                            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                                val cinemaBarScrollState = rememberScrollState()
                                val useScrollCinemaBar = maxWidth < metrics.scaledDp(820f)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = metrics.scaledDp(10f), horizontal = metrics.gapSm)
                                        .then(
                                            if (useScrollCinemaBar) {
                                                Modifier
                                                    .tvDpadScrollContainer(cinemaBarScrollState, isVertical = false)
                                                    .horizontalScroll(cinemaBarScrollState)
                                            } else {
                                                Modifier
                                            }
                                        ),
                                    verticalAlignment = Alignment.Bottom,
                                    horizontalArrangement = if (useScrollCinemaBar) Arrangement.spacedBy(metrics.gapXs) else Arrangement.SpaceBetween
                                ) {
                                    if (isLiveTvStyle) {
                                        // Live TV pills (concise labels prevent 16:9 TV right-edge clipping)
                                        val aiMode = settings.effectiveAiEnhanceMode
                                        val isAiOn = aiMode != AiEnhanceMode.OFF
                                        FloatingBadgeCinemaPill(
                                            badgeText = aiMode.shortLabel,
                                            badgeActive = isAiOn,
                                            icon = "SPARKLE",
                                            label = "Video AI",
                                            accentColor = palette.accent,
                                            isActive = isAiOn || panelMode == OverlayPanelMode.AI_ENHANCE,
                                            modifier = Modifier
                                                .focusRequester(enhancePillRequester)
                                                .popoverAnchorTarget(anchorRegistry, "enhance")
                                        ) {
                                            toggleAnchoredPanel(OverlayPanelMode.AI_ENHANCE, "enhance", enhancePillRequester)
                                        }

                                        val audioMode = settings.audioEnhanceMode
                                        val isAudioDspOn = audioMode != AudioEnhanceMode.OFF || settings.audioBoostDb > 0
                                        val audioBadgeText = when {
                                            audioMode != AudioEnhanceMode.OFF && settings.audioBoostDb > 0 ->
                                                "${audioMode.shortLabel} +${settings.audioBoostDb}"
                                            audioMode != AudioEnhanceMode.OFF -> audioMode.shortLabel
                                            settings.audioBoostDb > 0 -> "+${settings.audioBoostDb} dB"
                                            else -> "Off"
                                        }
                                        FloatingBadgeCinemaPill(
                                            badgeText = audioBadgeText,
                                            badgeActive = isAudioDspOn,
                                            icon = "VOLUME",
                                            label = "Audio AI",
                                            accentColor = palette.accent,
                                            isActive = isAudioDspOn || panelMode == OverlayPanelMode.AUDIO_ENHANCE,
                                            modifier = Modifier
                                                .focusRequester(audioEnhancePillRequester)
                                                .popoverAnchorTarget(anchorRegistry, "audio_enhance")
                                        ) {
                                            toggleAnchoredPanel(OverlayPanelMode.AUDIO_ENHANCE, "audio_enhance", audioEnhancePillRequester)
                                        }

                                        CinemaActionPill(
                                            icon = "AUDIO_TRACK",
                                            label = "Audio",
                                            accentColor = palette.accent,
                                            isActive = panelMode == OverlayPanelMode.AUDIO,
                                            modifier = Modifier
                                                .focusRequester(audioPillRequester)
                                                .popoverAnchorTarget(anchorRegistry, "audio")
                                        ) {
                                            toggleAnchoredPanel(OverlayPanelMode.AUDIO, "audio", audioPillRequester)
                                        }

                                        CinemaActionPill(
                                            icon = "ASPECT",
                                            label = aspectLabel,
                                            accentColor = palette.accent,
                                            isActive = panelMode == OverlayPanelMode.ASPECT,
                                            modifier = Modifier
                                                .focusRequester(aspectPillRequester)
                                                .popoverAnchorTarget(anchorRegistry, "aspect")
                                        ) {
                                            toggleAnchoredPanel(OverlayPanelMode.ASPECT, "aspect", aspectPillRequester)
                                        }

                                        if (isNetworkStream) {
                                            val qLabel = StreamQualityController.activeResolutionBadge(player, settings.streamQualityCap)
                                            CinemaActionPill(
                                                icon = "VIDEO",
                                                label = qLabel,
                                                accentColor = palette.accent,
                                                isActive = panelMode == OverlayPanelMode.QUALITY || settings.streamQualityCap != StreamQualityCap.AUTO,
                                                modifier = Modifier
                                                    .focusRequester(qualityPillRequester)
                                                    .popoverAnchorTarget(anchorRegistry, "quality")
                                            ) {
                                                toggleAnchoredPanel(OverlayPanelMode.QUALITY, "quality", qualityPillRequester)
                                            }
                                        }

                                        if (isNetworkStream && onOpenVpn != null) {
                                            ShreeVpnTriggerPill(
                                                settings = settings,
                                                palette = palette,
                                                isActivePanel = showVpnSheet,
                                                cinemaStyle = true,
                                                compactLabel = true,
                                                modifier = Modifier.testTag("player_fullscreen_vpn_btn")
                                            ) {
                                                touchOsd()
                                                onOpenVpn()
                                            }
                                        }

                                        CircleIconControl(
                                            icon = "GEAR",
                                            accentColor = palette.accent,
                                            isActive = panelMode == OverlayPanelMode.PLAYER_SETTINGS,
                                            sizeDp = 38,
                                            modifier = Modifier
                                                .focusRequester(playerSettingsPillRequester)
                                                .popoverAnchorTarget(anchorRegistry, "player_settings")
                                        ) {
                                            toggleAnchoredPanel(OverlayPanelMode.PLAYER_SETTINGS, "player_settings", playerSettingsPillRequester)
                                        }

                                        CinemaActionPill(
                                            icon = "EXIT_FULLSCREEN",
                                            label = "Exit",
                                            accentColor = palette.accent,
                                            isActive = false
                                        ) {
                                            activeToolsSubPanel = ToolsSubPanel.NONE
                                            panelMode = OverlayPanelMode.NONE
                                            onToggleFullscreen()
                                        }
                                    } else {
                                        // 1. Lock
                                        CinemaActionPill(
                                            icon = "LOCK",
                                            label = "Lock",
                                            accentColor = palette.accent,
                                            isActive = false
                                        ) {
                                            isLocked = true
                                            activeToolsSubPanel = ToolsSubPanel.NONE
                                            panelMode = OverlayPanelMode.NONE
                                            touchOsd()
                                        }

                                        // 2. Quick Tools (rolls up Speed, Aspect, Brightness, Player Settings, Stop Playback cleanly)
                                        val toolsLabel = if (speedLabel != "1.0x" && speedLabel != "1x") "Tools • $speedLabel" else "Tools"
                                        CinemaActionPill(
                                            icon = "SLIDERS",
                                            label = toolsLabel,
                                            accentColor = palette.accent,
                                            isActive = panelMode == OverlayPanelMode.MORE_TOOLS ||
                                                panelMode == OverlayPanelMode.BRIGHTNESS ||
                                                panelMode == OverlayPanelMode.PLAYER_SETTINGS,
                                            modifier = Modifier
                                                .focusRequester(toolsPillRequester)
                                                .popoverAnchorTarget(anchorRegistry, "tools")
                                        ) {
                                            toggleAnchoredPanel(OverlayPanelMode.MORE_TOOLS, "tools", toolsPillRequester)
                                        }

                                        // 3. Video AI Enhancement with glowing floating badge
                                        val aiMode = settings.effectiveAiEnhanceMode
                                        val isAiOn = aiMode != AiEnhanceMode.OFF
                                        FloatingBadgeCinemaPill(
                                            badgeText = aiMode.shortLabel,
                                            badgeActive = isAiOn,
                                            icon = "SPARKLE",
                                            label = "Video AI",
                                            accentColor = palette.accent,
                                            isActive = isAiOn || panelMode == OverlayPanelMode.AI_ENHANCE,
                                            modifier = Modifier
                                                .focusRequester(enhancePillRequester)
                                                .popoverAnchorTarget(anchorRegistry, "enhance")
                                        ) {
                                            toggleAnchoredPanel(OverlayPanelMode.AI_ENHANCE, "enhance", enhancePillRequester)
                                        }

                                        // 4. Dedicated Audio AI Enhancer with floating DSP mode badge
                                        val audioMode = settings.audioEnhanceMode
                                        val isAudioDspOn = audioMode != AudioEnhanceMode.OFF || settings.audioBoostDb > 0
                                        val audioBadgeText = when {
                                            audioMode != AudioEnhanceMode.OFF && settings.audioBoostDb > 0 ->
                                                "${audioMode.shortLabel} +${settings.audioBoostDb}"
                                            audioMode != AudioEnhanceMode.OFF -> audioMode.shortLabel
                                            settings.audioBoostDb > 0 -> "+${settings.audioBoostDb} dB"
                                            else -> "Off"
                                        }
                                        FloatingBadgeCinemaPill(
                                            badgeText = audioBadgeText,
                                            badgeActive = isAudioDspOn,
                                            icon = "VOLUME",
                                            label = "Audio AI",
                                            accentColor = palette.accent,
                                            isActive = isAudioDspOn || panelMode == OverlayPanelMode.AUDIO_ENHANCE,
                                            modifier = Modifier
                                                .focusRequester(audioEnhancePillRequester)
                                                .popoverAnchorTarget(anchorRegistry, "audio_enhance")
                                        ) {
                                            toggleAnchoredPanel(OverlayPanelMode.AUDIO_ENHANCE, "audio_enhance", audioEnhancePillRequester)
                                        }

                                        // 5. Download (strictly for YourTube and active Browser/HTTP streams)
                                        if (isDownloadableStream) {
                                            val dl = activeDownload
                                            val isDownloading = dl != null && dl.errorMessage == null
                                            val dlLabel = when {
                                                dl != null && dl.errorMessage == null && dl.isPaused -> "Paused ${(dl.fraction * 100).roundToInt()}%"
                                                dl != null && dl.errorMessage == null -> "${(dl.fraction * 100).roundToInt()}%"
                                                downloadedRecord != null -> "Saved"
                                                else -> "Download"
                                            }
                                            CinemaActionPill(
                                                icon = if (downloadedRecord != null) "CHECK" else "DOWNLOAD",
                                                label = dlLabel,
                                                accentColor = palette.accent,
                                                isActive = isDownloading || downloadedRecord != null || panelMode == OverlayPanelMode.DOWNLOAD,
                                                modifier = Modifier
                                                    .focusRequester(downloadPillRequester)
                                                    .popoverAnchorTarget(anchorRegistry, "download")
                                            ) {
                                                toggleAnchoredPanel(OverlayPanelMode.DOWNLOAD, "download", downloadPillRequester)
                                            }
                                        }

                                        // 6. Quality (only when multiple stream qualities/variants exist or a cap/transcoder is active)
                                        if (showVodQualityPill) {
                                            val qLabel = if (qualityVariants.isNotEmpty()) {
                                                qualityVariants.find { it.videoUrl == activeVariantUrl }?.label ?: "Quality"
                                            } else {
                                                StreamQualityController.activeResolutionBadge(player, settings.streamQualityCap)
                                            }
                                            CinemaActionPill(
                                                icon = "VIDEO",
                                                label = qLabel,
                                                accentColor = palette.accent,
                                                isActive = panelMode == OverlayPanelMode.QUALITY || settings.streamQualityCap != StreamQualityCap.AUTO,
                                                modifier = Modifier
                                                    .focusRequester(qualityPillRequester)
                                                    .popoverAnchorTarget(anchorRegistry, "quality")
                                            ) {
                                                toggleAnchoredPanel(OverlayPanelMode.QUALITY, "quality", qualityPillRequester)
                                            }
                                        }

                                        // 7. ShreeVPN Pro tunnel control for geo-blocked or throttled network streams
                                        if (isNetworkStream && onOpenVpn != null) {
                                            ShreeVpnTriggerPill(
                                                settings = settings,
                                                palette = palette,
                                                isActivePanel = showVpnSheet,
                                                cinemaStyle = true,
                                                compactLabel = true,
                                                modifier = Modifier.testTag("player_fullscreen_vpn_btn")
                                            ) {
                                                touchOsd()
                                                onOpenVpn()
                                            }
                                        }

                                        // 8. Audio Tracks
                                        CinemaActionPill(
                                            icon = "AUDIO_TRACK",
                                            label = "Audio",
                                            accentColor = palette.accent,
                                            isActive = panelMode == OverlayPanelMode.AUDIO,
                                            modifier = Modifier
                                                .focusRequester(audioPillRequester)
                                                .popoverAnchorTarget(anchorRegistry, "audio")
                                        ) {
                                            toggleAnchoredPanel(OverlayPanelMode.AUDIO, "audio", audioPillRequester)
                                        }

                                        // 9. Subtitles / CC
                                        CinemaActionPill(
                                            icon = "SUBTITLES",
                                            label = "Subtitles",
                                            accentColor = palette.accent,
                                            isActive = panelMode == OverlayPanelMode.SUBTITLE,
                                            modifier = Modifier
                                                .focusRequester(subtitlePillRequester)
                                                .popoverAnchorTarget(anchorRegistry, "subtitle")
                                        ) {
                                            toggleAnchoredPanel(OverlayPanelMode.SUBTITLE, "subtitle", subtitlePillRequester)
                                        }

                                        // 10. Exit Fullscreen
                                        CinemaActionPill(
                                            icon = "EXIT_FULLSCREEN",
                                            label = "Exit",
                                            accentColor = palette.accent,
                                            isActive = false
                                        ) {
                                            activeToolsSubPanel = ToolsSubPanel.NONE
                                            panelMode = OverlayPanelMode.NONE
                                            onToggleFullscreen()
                                        }
                                    }
                                }
                            }
                    }
                }
            }
        }

        // FOCUSED SPOTLIGHT DIM SCRIM: softly darkens video & controls whenever any in-player floating sheet is open
        AnimatedVisibility(
            visible = panelMode != OverlayPanelMode.NONE,
            enter = fadeIn(tween(220, easing = FastOutSlowInEasing)),
            exit = fadeOut(tween(180, easing = FastOutSlowInEasing)),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0x4D020706))
                    .tvScrimDismiss {
                        activeToolsSubPanel = ToolsSubPanel.NONE
                        panelMode = OverlayPanelMode.NONE
                        touchOsd()
                    }
            )
        }

        // ANCHORED SINGLE-CARD ROLL-UP PLAYBACK TOOLS (sub-menus drop down smoothly inline — zero side-by-side floating panel & zero bottom-bar duplicates)
        AnchoredRollUpPopover(
            visible = isFullscreen && !isLocked && panelMode == OverlayPanelMode.MORE_TOOLS,
            registry = anchorRegistry,
            anchorKey = "tools",
            width = metrics.drawerWidthMedium.coerceAtLeast(metrics.scaledDp(324f)),
            palette = palette,
            defaultHorizontalBias = 0.18f,
            onDismiss = { stepBackPanel() }
        ) {
            val toolsFocusRequester = remember { FocusRequester() }
            val toolsScrollState = rememberScrollState()
            TvModalFocusAnchor(
                focusRequester = toolsFocusRequester,
                enabled = activeToolsSubPanel == ToolsSubPanel.NONE,
                keys = arrayOf("moreTools")
            )
            val brightnessTag = when {
                manualBrightness < 0f -> "Auto"
                manualBrightness >= 0.99f -> "MAX 100%"
                else -> "${(manualBrightness * 100f).roundToInt()}%"
            }
            val speedOpen = activeToolsSubPanel == ToolsSubPanel.SPEED
            val aspectOpen = activeToolsSubPanel == ToolsSubPanel.ASPECT
            val brightnessOpen = activeToolsSubPanel == ToolsSubPanel.BRIGHTNESS

            SheetHeader(
                title = "Playback Tools",
                palette = palette,
                onClose = {
                    activeToolsSubPanel = ToolsSubPanel.NONE
                    panelMode = OverlayPanelMode.NONE
                }
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .tvDpadScrollContainer(toolsScrollState, isVertical = true)
                    .verticalScroll(toolsScrollState),
                verticalArrangement = Arrangement.spacedBy(metrics.gapSm)
            ) {
                // 1. Playback Speed row (receives initial popover focus directly instead of close [X]).
                QuickToolRow(
                    icon = "PLAY",
                    title = "Playback Speed",
                    value = if (speedOpen) "$speedLabel ▾" else "$speedLabel ›",
                    accentColor = palette.accent,
                    palette = palette,
                    isSelected = speedOpen,
                    modifier = Modifier
                        .focusRequester(toolsFocusRequester)
                        .focusRequester(speedRowRequester)
                ) {
                    touchOsd()
                    activeToolsSubPanel = if (speedOpen) ToolsSubPanel.NONE else ToolsSubPanel.SPEED
                }
                AnimatedVisibility(
                    visible = speedOpen,
                    enter = expandVertically(tween(170)) + fadeIn(tween(130)),
                    exit = shrinkVertically(tween(130)) + fadeOut(tween(90))
                ) {
                    val speedSubFocus = remember { FocusRequester() }
                    TvModalFocusAnchor(focusRequester = speedSubFocus, enabled = speedOpen, keys = arrayOf("inlineSpeed"))
                    val speedOptions = remember { listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f) }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(metrics.radiusMd))
                            .background(Color(0x66040B0A))
                            .border(metrics.hairlineWidth, palette.accent.copy(alpha = 0.28f), RoundedCornerShape(metrics.radiusMd))
                            .padding(metrics.gapSm),
                        verticalArrangement = Arrangement.spacedBy(metrics.gapSm)
                    ) {
                        speedOptions.chunked(4).forEachIndexed { rowIdx, chunk ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
                            ) {
                                chunk.forEachIndexed { colIdx, spd ->
                                    val label = "${spd}x"
                                    val selected = speedLabel.equals(label, ignoreCase = true) ||
                                        (spd == 1.0f && speedLabel == "1x")
                                    OptionChip(
                                        label = if (spd == 1.0f) "1.0x" else label,
                                        isSelected = selected,
                                        palette = palette,
                                        modifier = Modifier
                                            .weight(1f)
                                            .then(if (rowIdx == 0 && colIdx == 0) Modifier.focusRequester(speedSubFocus) else Modifier)
                                    ) {
                                        touchOsd()
                                        if (onSelectSpeed != null) {
                                            onSelectSpeed(spd)
                                        } else {
                                            runCatching { player.setPlaybackSpeed(spd) }
                                        }
                                        hudToast = "Playback Speed: $label"
                                    }
                                }
                            }
                        }
                    }
                }

                // 2. Aspect Ratio + inline drop-down options
                QuickToolRow(
                    icon = "FULLSCREEN",
                    title = "Aspect Ratio",
                    value = if (aspectOpen) "$aspectLabel ▾" else "$aspectLabel ›",
                    accentColor = palette.accent,
                    palette = palette,
                    isSelected = aspectOpen,
                    modifier = Modifier.focusRequester(aspectRowRequester)
                ) {
                    touchOsd()
                    activeToolsSubPanel = if (aspectOpen) ToolsSubPanel.NONE else ToolsSubPanel.ASPECT
                }
                AnimatedVisibility(
                    visible = aspectOpen,
                    enter = expandVertically(tween(170)) + fadeIn(tween(130)),
                    exit = shrinkVertically(tween(130)) + fadeOut(tween(90))
                ) {
                    val aspectSubFocus = remember { FocusRequester() }
                    TvModalFocusAnchor(focusRequester = aspectSubFocus, enabled = aspectOpen, keys = arrayOf("inlineAspect"))
                    val aspectOptions = remember {
                        listOf(
                            "Fit" to "Original aspect ratio",
                            "Fill" to "Stretch to fill screen",
                            "Zoom" to "Cinema zoom crop"
                        )
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(metrics.radiusMd))
                            .background(Color(0x66040B0A))
                            .border(metrics.hairlineWidth, palette.accent.copy(alpha = 0.28f), RoundedCornerShape(metrics.radiusMd))
                            .padding(metrics.gapSm),
                        verticalArrangement = Arrangement.spacedBy(metrics.gapXs)
                    ) {
                        aspectOptions.forEachIndexed { idx, (label, desc) ->
                            val selected = aspectLabel.equals(label, ignoreCase = true)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .then(if (idx == 0) Modifier.focusRequester(aspectSubFocus) else Modifier)
                                    .tvGlassFocusable(palette = palette, isSelected = selected, cornerRadius = metrics.radiusSm) {
                                        touchOsd()
                                        onSelectAspect?.invoke(label)
                                        hudToast = "Aspect Ratio: $label"
                                    }
                                    .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = label,
                                        color = if (selected) palette.accent else Color.White,
                                        fontSize = metrics.labelSp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold
                                    )
                                    Text(
                                        text = desc,
                                        color = palette.textMuted,
                                        fontSize = metrics.microSp,
                                        maxLines = 1
                                    )
                                }
                                if (selected) {
                                    VectorIcon("CHECK", palette.accent, Modifier.size(metrics.iconSm))
                                }
                            }
                        }
                    }
                }

                // 3. Screen Brightness + inline drop-down slider & presets
                QuickToolRow(
                    icon = "BRIGHTNESS",
                    title = "Screen Brightness",
                    value = if (brightnessOpen) "$brightnessTag ▾" else "$brightnessTag ›",
                    accentColor = if (manualBrightness >= 0.99f) Color(0xFFF5D687) else palette.accent,
                    palette = palette,
                    isSelected = brightnessOpen,
                    modifier = Modifier.focusRequester(brightnessRowRequester)
                ) {
                    touchOsd()
                    activeToolsSubPanel = if (brightnessOpen) ToolsSubPanel.NONE else ToolsSubPanel.BRIGHTNESS
                }
                AnimatedVisibility(
                    visible = brightnessOpen,
                    enter = expandVertically(tween(170)) + fadeIn(tween(130)),
                    exit = shrinkVertically(tween(130)) + fadeOut(tween(90))
                ) {
                    val brightSubFocus = remember { FocusRequester() }
                    TvModalFocusAnchor(focusRequester = brightSubFocus, enabled = brightnessOpen, keys = arrayOf("inlineBrightness"))
                    val levels = remember {
                        listOf(
                            -1f to "Auto",
                            0.25f to "25%",
                            0.50f to "50%",
                            0.75f to "75%",
                            1.0f to "MAX"
                        )
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(metrics.radiusMd))
                            .background(Color(0x66040B0A))
                            .border(metrics.hairlineWidth, palette.accent.copy(alpha = 0.28f), RoundedCornerShape(metrics.radiusMd))
                            .padding(metrics.gapSm),
                        verticalArrangement = Arrangement.spacedBy(metrics.gapSm)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(metrics.scaledDp(28f))
                                    .focusRequester(brightSubFocus)
                                    .tvGlassFocusable(palette = palette, cornerRadius = metrics.radiusSm) {
                                        touchOsd()
                                        val base = if (manualBrightness < 0f) 0.5f else manualBrightness
                                        val next = (base - 0.1f).coerceAtLeast(0.05f)
                                        applyManualBrightness(next)
                                        hudToast = "Brightness: ${(next * 100f).roundToInt()}%"
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Text("-", color = Color.White, fontSize = metrics.headingSp, fontWeight = FontWeight.Bold)
                            }
                            LinearProgressIndicator(
                                progress = { if (manualBrightness < 0f) 0.5f else manualBrightness.coerceIn(0.03f, 1f) },
                                color = if (manualBrightness >= 0.99f) Color(0xFFF5D687) else palette.accent,
                                trackColor = Color(0x28FFFFFF),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(metrics.scaledDp(6f))
                                    .clip(RoundedCornerShape(metrics.radiusSm))
                            )
                            Box(
                                modifier = Modifier
                                    .size(metrics.scaledDp(28f))
                                    .tvGlassFocusable(palette = palette, cornerRadius = metrics.radiusSm) {
                                        touchOsd()
                                        val base = if (manualBrightness < 0f) 0.5f else manualBrightness
                                        val next = (base + 0.1f).coerceAtMost(1.0f)
                                        applyManualBrightness(next)
                                        hudToast = if (next >= 0.99f) "Brightness: MAX 100%" else "Brightness: ${(next * 100f).roundToInt()}%"
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Text("+", color = Color.White, fontSize = metrics.headingSp, fontWeight = FontWeight.Bold)
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(metrics.gapXs)
                        ) {
                            levels.forEach { (value, label) ->
                                val selected = if (value < 0f) manualBrightness < 0f else kotlin.math.abs(manualBrightness - value) < 0.04f
                                OptionChip(
                                    label = label,
                                    isSelected = selected,
                                    palette = palette,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    touchOsd()
                                    applyManualBrightness(value)
                                    hudToast = when {
                                        value < 0f -> "Brightness: System Auto"
                                        value >= 0.99f -> "Brightness: MAX 100%"
                                        else -> "Brightness: ${(value * 100f).roundToInt()}%"
                                    }
                                }
                            }
                        }
                    }
                }

                // 4. Optional In-App Mini Pop-Up & System PiP Triggers (gated cleanly by Player Settings)
                if (settings.videoMiniPopupEnabled && onDockMiniPopup != null) {
                    QuickToolRow(
                        icon = "PIP",
                        title = "Mini Pop-Up Player",
                        value = "Float Corner ›",
                        accentColor = palette.accent,
                        palette = palette,
                        modifier = Modifier.testTag("player_tools_mini_popup_btn")
                    ) {
                        activeToolsSubPanel = ToolsSubPanel.NONE
                        panelMode = OverlayPanelMode.NONE
                        onDockMiniPopup()
                    }
                }
                if (supportsSystemPip && onEnterOsPip != null) {
                    QuickToolRow(
                        icon = "PIP",
                        title = "System PiP Window",
                        value = "OS PiP ›",
                        accentColor = palette.accent,
                        palette = palette,
                        modifier = Modifier.testTag("player_tools_os_pip_btn")
                    ) {
                        activeToolsSubPanel = ToolsSubPanel.NONE
                        panelMode = OverlayPanelMode.NONE
                        onEnterOsPip()
                    }
                }

                // 5. Player Settings (rolls up anchored cleanly above Tools pill)
                QuickToolRow(
                    icon = "GEAR",
                    title = "Player Settings",
                    value = "Open ›",
                    accentColor = palette.accent,
                    palette = palette
                ) {
                    toggleAnchoredPanel(OverlayPanelMode.PLAYER_SETTINGS, "tools", toolsPillRequester)
                }

                // 6. Stop Playback (unique action not on main cinema bar)
                QuickToolRow(
                    icon = "STOP",
                    title = "Stop Playback",
                    value = "Close Player",
                    accentColor = palette.danger,
                    palette = palette,
                    isDanger = true
                ) {
                    activeToolsSubPanel = ToolsSubPanel.NONE
                    panelMode = OverlayPanelMode.NONE
                    onStopAndExit()
                }
            }
        }

        // ANCHORED ROLL-UP VIDEO ENHANCEMENT MENU (Rolls up directly above Video Enhancement pill)
        AnchoredRollUpPopover(
            visible = (!isFullscreen || !isLocked) && panelMode == OverlayPanelMode.AI_ENHANCE,
            registry = anchorRegistry,
            anchorKey = if (isFullscreen) "enhance" else "mini_enhance",
            width = metrics.drawerWidthMedium.coerceAtLeast(metrics.scaledDp(324f)),
            palette = palette,
            defaultHorizontalBias = 0.30f,
            onDismiss = {
                panelMode = OverlayPanelMode.NONE
                touchOsd()
            }
        ) {
            AiEnhanceDropUpMenu(
                visible = true,
                activeMode = settings.effectiveAiEnhanceMode,
                strength = settings.aiEnhanceStrength,
                splitCompareEnabled = splitCompareEnabled,
                videoHeight = videoHeightState,
                palette = palette,
                embeddedInPopover = true,
                modifier = Modifier.fillMaxWidth(),
                onSelectMode = { mode ->
                    touchOsd()
                    latestOnUpdateSettings(
                        latestSettings.copy(
                            aiEnhanceEnabled = mode != AiEnhanceMode.OFF,
                            aiEnhanceModeId = mode.id
                        )
                    )
                    hudToast = "Video Enhancement: ${mode.label}"
                },
                onSelectStrength = { lvl ->
                    touchOsd()
                    latestOnUpdateSettings(latestSettings.copy(aiEnhanceStrength = lvl))
                },
                onToggleSplitCompare = {
                    touchOsd()
                    onToggleSplitCompare()
                },
                onDismiss = {
                    panelMode = OverlayPanelMode.NONE
                    touchOsd()
                }
            )
        }

        // ANCHORED ROLL-UP AUDIO ENHANCER DSP MENU (Rolls up directly above Audio Enhancer pill)
        AnchoredRollUpPopover(
            visible = (!isFullscreen || !isLocked) && panelMode == OverlayPanelMode.AUDIO_ENHANCE,
            registry = anchorRegistry,
            anchorKey = if (isFullscreen) "audio_enhance" else "mini_audio_enhance",
            width = metrics.drawerWidthMedium.coerceAtLeast(metrics.scaledDp(324f)),
            palette = palette,
            defaultHorizontalBias = 0.44f,
            onDismiss = {
                panelMode = OverlayPanelMode.NONE
                touchOsd()
            }
        ) {
            AudioEnhancerDropUpMenu(
                visible = true,
                activeMode = settings.audioEnhanceMode,
                boostDb = settings.audioBoostDb,
                palette = palette,
                embeddedInPopover = true,
                modifier = Modifier.fillMaxWidth(),
                onSelectMode = { mode ->
                    touchOsd()
                    latestOnUpdateSettings(
                        latestSettings.copy(
                            audioEnhanceModeId = mode.id,
                            dialogueBoostEnabled = mode == AudioEnhanceMode.VOICE_CLARITY
                        )
                    )
                    hudToast = "Audio Enhancer: ${mode.label}"
                },
                onSelectBoostDb = { db ->
                    touchOsd()
                    latestOnUpdateSettings(latestSettings.copy(audioBoostDb = db))
                    hudToast = if (db == 0) "Volume Boost: 0 dB" else "Volume Boost: +${db} dB"
                },
                onDismiss = {
                    panelMode = OverlayPanelMode.NONE
                    touchOsd()
                }
            )
        }

        // ANCHORED ROLL-UP PLAYBACK SPEED POPOVER (Rolls up directly above Speed pill)
        AnchoredRollUpPopover(
            visible = isFullscreen && !isLocked && panelMode == OverlayPanelMode.SPEED,
            registry = anchorRegistry,
            anchorKey = "speed",
            width = metrics.scaledDp(280f),
            palette = palette,
            defaultHorizontalBias = 0.22f,
            onDismiss = {
                panelMode = OverlayPanelMode.NONE
                touchOsd()
            }
        ) {
            val speedFocusRequester = remember { FocusRequester() }
            TvModalFocusAnchor(focusRequester = speedFocusRequester, enabled = true, keys = arrayOf("speedPopover"))
            SheetHeader(
                title = "Playback Speed",
                palette = palette,
                onClose = {
                    panelMode = OverlayPanelMode.NONE
                    touchOsd()
                }
            )
            val speedOptions = remember { listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f) }
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(metrics.gapSm)
            ) {
                speedOptions.forEachIndexed { idx, spd ->
                    val label = if (spd == 1.0f) "1.0x (Normal)" else "${spd}x"
                    val isSelected = (spd == 1.0f && (speedLabel == "1x" || speedLabel == "1.0x")) ||
                        speedLabel.equals("${spd}x", ignoreCase = true)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(if (idx == 0) Modifier.focusRequester(speedFocusRequester) else Modifier)
                            .tvGlassFocusable(
                                palette = palette,
                                isSelected = isSelected,
                                cornerRadius = metrics.radiusMd,
                                borderlessWhenIdle = true
                            ) {
                                touchOsd()
                                if (onSelectSpeed != null) {
                                    onSelectSpeed(spd)
                                } else {
                                    runCatching { player.setPlaybackSpeed(spd) }
                                }
                                hudToast = "Speed: ${spd}x"
                                panelMode = OverlayPanelMode.NONE
                            }
                            .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = label,
                            color = if (isSelected) palette.accent else Color.White,
                            fontSize = metrics.bodySp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                        )
                        if (isSelected) {
                            VectorIcon("CHECK", palette.accent, Modifier.size(metrics.iconSm))
                        }
                    }
                }
            }
        }

        // ANCHORED ROLL-UP ASPECT RATIO POPOVER (Rolls up directly above Aspect pill)
        AnchoredRollUpPopover(
            visible = isFullscreen && !isLocked && panelMode == OverlayPanelMode.ASPECT,
            registry = anchorRegistry,
            anchorKey = "aspect",
            width = metrics.scaledDp(310f),
            palette = palette,
            defaultHorizontalBias = 0.32f,
            onDismiss = {
                panelMode = OverlayPanelMode.NONE
                touchOsd()
            }
        ) {
            val aspectFocusRequester = remember { FocusRequester() }
            TvModalFocusAnchor(focusRequester = aspectFocusRequester, enabled = true, keys = arrayOf("aspectPopover"))
            SheetHeader(
                title = "Aspect Ratio / Fit",
                palette = palette,
                onClose = {
                    panelMode = OverlayPanelMode.NONE
                    touchOsd()
                }
            )
            val aspectOptions = remember {
                listOf(
                    "Fit" to "Fit to Screen (Original Ratio)",
                    "Fill" to "Stretch to Fill (16:9 Fullscreen)",
                    "Zoom" to "Crop to Fill (Cinema Zoom Crop)"
                )
            }
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(metrics.gapSm)
            ) {
                aspectOptions.forEachIndexed { idx, (mode, desc) ->
                    val isSelected = aspectLabel.equals(mode, ignoreCase = true)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(if (idx == 0) Modifier.focusRequester(aspectFocusRequester) else Modifier)
                            .tvGlassFocusable(
                                palette = palette,
                                isSelected = isSelected,
                                cornerRadius = metrics.radiusMd,
                                borderlessWhenIdle = true
                            ) {
                                touchOsd()
                                onSelectAspect?.invoke(mode)
                                hudToast = "Aspect Ratio: $mode"
                                panelMode = OverlayPanelMode.NONE
                            }
                            .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = mode,
                                color = if (isSelected) palette.accent else Color.White,
                                fontSize = metrics.bodySp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                            )
                            Text(
                                text = desc,
                                color = palette.textMuted,
                                fontSize = metrics.microSp
                            )
                        }
                        if (isSelected) {
                            VectorIcon("CHECK", palette.accent, Modifier.size(metrics.iconSm))
                        }
                    }
                }
            }
        }

        // ANCHORED ROLL-UP BRIGHTNESS POPOVER (Fallback standalone sheet if opened directly)
        BrightnessControlSheet(
            visible = isFullscreen && !isLocked && panelMode == OverlayPanelMode.BRIGHTNESS,
            anchorRegistry = anchorRegistry,
            anchorKey = activeAnchorKey,
            currentBrightness = manualBrightness,
            palette = palette,
            onSelectBrightness = { next ->
                touchOsd()
                applyManualBrightness(next)
                hudToast = when {
                    next < 0f -> "Brightness: System Auto"
                    next >= 0.99f -> "Brightness: MAX 100%"
                    else -> "Brightness: ${(next * 100f).roundToInt()}%"
                }
            },
            onClose = { panelMode = OverlayPanelMode.NONE }
        )

        // ANCHORED ROLL-UP AUDIO / SUBTITLE TRACK SELECTOR (Includes timing sync offset & real online subtitle search)
        val isTrackPanelOpen = (!isFullscreen || !isLocked) && (panelMode == OverlayPanelMode.AUDIO || panelMode == OverlayPanelMode.SUBTITLE)
        val isAudioPanel = panelMode == OverlayPanelMode.AUDIO
        AnchoredRollUpPopover(
            visible = isTrackPanelOpen,
            registry = anchorRegistry,
            anchorKey = when {
                !isFullscreen && isAudioPanel -> "mini_audio"
                isAudioPanel -> "audio"
                else -> "subtitle"
            },
            width = if (isAudioPanel) metrics.drawerWidthNarrow else metrics.drawerWidthMedium,
            palette = palette,
            defaultHorizontalBias = if (isAudioPanel) 0.72f else 0.80f,
            onDismiss = {
                panelMode = OverlayPanelMode.NONE
                touchOsd()
            }
        ) {
            val tracks = remember(player, isAudioPanel, tracksRevision) {
                collectTracks(if (isAudioPanel) C.TRACK_TYPE_AUDIO else C.TRACK_TYPE_TEXT)
            }
            val trackFocusRequester = remember { FocusRequester() }
            TvModalFocusAnchor(focusRequester = trackFocusRequester, enabled = true, keys = arrayOf(panelMode))

            var subSearchQuery by remember(title) { mutableStateOf(OnlineSubtitleEngine.cleanSearchQuery(title)) }
            var subSearchLoading by remember { mutableStateOf(false) }
            var subDownloadingId by remember { mutableStateOf<String?>(null) }
            var subSearchStatus by remember { mutableStateOf<String?>(null) }
            var subCandidates by remember { mutableStateOf<List<OnlineSubtitleCandidate>>(emptyList()) }
            val subPanelScroll = rememberScrollState()

            fun triggerOnlineSubtitleSearch() {
                if (subSearchLoading) return
                subSearchLoading = true
                subSearchStatus = null
                overlayScope.launch {
                    OnlineSubtitleEngine.searchOnline(subSearchQuery)
                        .onSuccess { list ->
                            subCandidates = list
                            subSearchStatus = if (list.isEmpty()) "No subtitles found — try simpler keywords" else "${list.size} subtitles found"
                        }
                        .onFailure { err ->
                            subCandidates = emptyList()
                            subSearchStatus = err.message ?: "Unable to reach subtitle provider"
                        }
                    subSearchLoading = false
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = metrics.dialogMaxHeight * 0.74f)
                    .verticalScroll(subPanelScroll),
                verticalArrangement = Arrangement.spacedBy(metrics.gapSm)
            ) {
                SheetHeader(
                    title = if (isAudioPanel) "Audio Tracks" else "Subtitles (CC)",
                    palette = palette,
                    closeFocusRequester = trackFocusRequester,
                    onClose = { panelMode = OverlayPanelMode.NONE }
                )

                if (!isAudioPanel) {
                    // Subtitle Timing Sync Controls (-5.0s .. +5.0s in 0.25s steps)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(metrics.radiusMd))
                            .background(Color(0x14FFFFFF))
                            .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm),
                        verticalArrangement = Arrangement.spacedBy(metrics.gapXs)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("SUBTITLE TIMING SYNC", color = palette.textMuted, fontSize = metrics.microSp, fontWeight = FontWeight.Bold)
                            Text(
                                text = OnlineSubtitleEngine.formatOffsetLabel(subtitleOffsetMs),
                                color = if (subtitleOffsetMs != 0L) palette.accent else palette.textPrimary,
                                fontSize = metrics.captionSp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(metrics.gapXs)
                        ) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .minimumInteractiveComponentSize()
                                    .testTag("sub_sync_minus")
                                    .tvGlassFocusable(palette = palette, cornerRadius = metrics.radiusSm) {
                                        touchOsd()
                                        val next = (subtitleOffsetMs - 250L).coerceIn(-5_000L, 5_000L)
                                        onChangeSubtitleOffset(next)
                                        hudToast = "Subtitle Sync: ${OnlineSubtitleEngine.formatOffsetLabel(next)}"
                                    }
                                    .padding(vertical = metrics.gapXs),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("-0.25s", color = Color.White, fontSize = metrics.captionSp, fontWeight = FontWeight.Bold)
                            }
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .minimumInteractiveComponentSize()
                                    .testTag("sub_sync_reset")
                                    .tvGlassFocusable(palette = palette, isSelected = subtitleOffsetMs == 0L, cornerRadius = metrics.radiusSm) {
                                        touchOsd()
                                        onChangeSubtitleOffset(0L)
                                        hudToast = "Subtitle Sync: 0.0s"
                                    }
                                    .padding(vertical = metrics.gapXs),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("Reset", color = if (subtitleOffsetMs == 0L) palette.accent else palette.textSecondary, fontSize = metrics.captionSp, fontWeight = FontWeight.SemiBold)
                            }
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .minimumInteractiveComponentSize()
                                    .testTag("sub_sync_plus")
                                    .tvGlassFocusable(palette = palette, cornerRadius = metrics.radiusSm) {
                                        touchOsd()
                                        val next = (subtitleOffsetMs + 250L).coerceIn(-5_000L, 5_000L)
                                        onChangeSubtitleOffset(next)
                                        hudToast = "Subtitle Sync: ${OnlineSubtitleEngine.formatOffsetLabel(next)}"
                                    }
                                    .padding(vertical = metrics.gapXs),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("+0.25s", color = Color.White, fontSize = metrics.captionSp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    if (!externalSubtitleLabel.isNullOrBlank()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(metrics.radiusSm))
                                .background(palette.accent.copy(alpha = 0.14f))
                                .border(metrics.hairlineWidth, palette.accent.copy(alpha = 0.4f), RoundedCornerShape(metrics.radiusSm))
                                .padding(horizontal = metrics.gapMd, vertical = metrics.gapXs),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
                        ) {
                            Text(
                                text = "Loaded: $externalSubtitleLabel",
                                color = palette.accent,
                                fontSize = metrics.captionSp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Box(
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .tvGlassFocusable(palette = palette, cornerRadius = metrics.radiusSm) {
                                        onApplyExternalSubtitles("", emptyList())
                                        hudToast = "External subtitles cleared"
                                    }
                                    .padding(horizontal = metrics.gapSm, vertical = metrics.gapXs),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("Clear", color = palette.danger, fontSize = metrics.microSp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .tvGlassFocusable(palette = palette, cornerRadius = metrics.radiusSm) {
                                disableSubtitles()
                            }
                            .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm)
                    ) {
                        Text("Disable Subtitles", color = palette.textSecondary, fontSize = metrics.bodySp)
                    }

                    // Search Online & Load Local .srt/.vtt Subtitles
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(metrics.radiusMd))
                            .background(Color(0x14FFFFFF))
                            .padding(metrics.gapSm),
                        verticalArrangement = Arrangement.spacedBy(metrics.gapXs)
                    ) {
                        Text("ONLINE & LOCAL SUBTITLES", color = palette.textMuted, fontSize = metrics.microSp, fontWeight = FontWeight.Bold)
                        TvGlassTextField(
                            value = subSearchQuery,
                            onValueChange = { subSearchQuery = it },
                            placeholder = "Movie or episode title...",
                            palette = palette,
                            fontSize = metrics.captionSp,
                            imeAction = ImeAction.Search,
                            onSubmit = { triggerOnlineSubtitleSearch() },
                            qrFieldLabel = "Search Subtitles",
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(metrics.gapXs)
                        ) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .minimumInteractiveComponentSize()
                                    .testTag("sub_search_online_btn")
                                    .tvGlassFocusable(palette = palette, isSelected = subCandidates.isNotEmpty(), cornerRadius = metrics.radiusSm) {
                                        touchOsd()
                                        triggerOnlineSubtitleSearch()
                                    }
                                    .padding(vertical = metrics.gapXs),
                                contentAlignment = Alignment.Center
                            ) {
                                if (subSearchLoading) {
                                    CircularProgressIndicator(modifier = Modifier.size(metrics.iconSm), color = palette.accent, strokeWidth = metrics.scaledDp(2f))
                                } else {
                                    Text("Search Online", color = palette.accent, fontSize = metrics.captionSp, fontWeight = FontWeight.Bold)
                                }
                            }
                            if (onPickLocalSubtitleFile != null) {
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .minimumInteractiveComponentSize()
                                        .testTag("sub_pick_local_btn")
                                        .tvGlassFocusable(palette = palette, cornerRadius = metrics.radiusSm) {
                                            touchOsd()
                                            panelMode = OverlayPanelMode.NONE
                                            onPickLocalSubtitleFile()
                                        }
                                        .padding(vertical = metrics.gapXs),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text("Load .SRT / .VTT", color = Color.White, fontSize = metrics.captionSp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                        if (!subSearchStatus.isNullOrBlank()) {
                            Text(
                                text = subSearchStatus!!,
                                color = palette.textSecondary,
                                fontSize = metrics.microSp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (subCandidates.isNotEmpty()) {
                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = metrics.scaledDp(135f)),
                                verticalArrangement = Arrangement.spacedBy(metrics.gapXs)
                            ) {
                                items(subCandidates, key = { it.id }) { cand ->
                                    val downloadingThis = subDownloadingId == cand.id
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .minimumInteractiveComponentSize()
                                            .tvGlassFocusable(palette = palette, cornerRadius = metrics.radiusSm) {
                                                if (subDownloadingId != null) return@tvGlassFocusable
                                                subDownloadingId = cand.id
                                                overlayScope.launch {
                                                    OnlineSubtitleEngine.downloadSubtitleCues(cand)
                                                        .onSuccess { cues ->
                                                            onApplyExternalSubtitles("${cand.language} • ${cand.title}", cues)
                                                            hudToast = "Loaded ${cand.language} (${cues.size} lines)"
                                                            panelMode = OverlayPanelMode.NONE
                                                        }
                                                        .onFailure { err ->
                                                            subSearchStatus = err.message ?: "Failed to load subtitle"
                                                        }
                                                    subDownloadingId = null
                                                }
                                            }
                                            .padding(horizontal = metrics.gapSm, vertical = metrics.gapXs),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(metrics.gapXs)
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = cand.title,
                                                color = Color.White,
                                                fontSize = metrics.captionSp,
                                                fontWeight = FontWeight.Medium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = "${cand.language} • ${cand.format} • ${cand.sourceLabel}",
                                                color = palette.textMuted,
                                                fontSize = metrics.microSp,
                                                maxLines = 1
                                            )
                                        }
                                        if (downloadingThis) {
                                            CircularProgressIndicator(modifier = Modifier.size(metrics.iconXs), color = palette.accent, strokeWidth = metrics.scaledDp(1.8f))
                                        } else {
                                            Text("Use", color = palette.accent, fontSize = metrics.microSp, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                Text(
                    text = if (isAudioPanel) "AVAILABLE AUDIO STREAMS" else "EMBEDDED TRACKS",
                    color = palette.textMuted,
                    fontSize = metrics.microSp,
                    fontWeight = FontWeight.Bold
                )

                if (tracks.isEmpty()) {
                    Text(
                        text = if (isAudioPanel) "Single default audio stream" else "No embedded subtitles found",
                        color = palette.textMuted,
                        fontSize = metrics.bodySp,
                        modifier = Modifier.padding(vertical = metrics.gapSm)
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.heightIn(max = metrics.scaledDp(150f)),
                        verticalArrangement = Arrangement.spacedBy(metrics.gapSm)
                    ) {
                        items(
                            items = tracks,
                            key = { tr -> "${tr.groupIndex}_${tr.trackIndex}_${tr.label}" }
                        ) { tr ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .minimumInteractiveComponentSize()
                                    .tvGlassFocusable(
                                        palette = palette,
                                        isSelected = tr.isSelected && externalSubtitleLabel.isNullOrBlank(),
                                        cornerRadius = metrics.radiusSm
                                    ) {
                                        selectTrack(
                                            if (isAudioPanel) C.TRACK_TYPE_AUDIO else C.TRACK_TYPE_TEXT,
                                            tr.groupIndex,
                                            tr.trackIndex
                                        )
                                    }
                                    .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = tr.label,
                                    color = if (tr.isSelected && externalSubtitleLabel.isNullOrBlank()) palette.accent else Color.White,
                                    fontSize = metrics.bodySp,
                                    fontWeight = if (tr.isSelected && externalSubtitleLabel.isNullOrBlank()) FontWeight.Bold else FontWeight.Normal,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }

        // ANCHORED ROLL-UP STREAMING QUALITY SELECTOR (Rolls up directly above Quality pill in Fullscreen & Mini-Mode)
        StreamQualitySheet(
            visible = panelMode == OverlayPanelMode.QUALITY && isNetworkStream,
            anchorRegistry = anchorRegistry,
            anchorKey = if (isFullscreen) "quality" else "mini_quality",
            player = player,
            currentCap = settings.streamQualityCap,
            palette = palette,
            qualityVariants = qualityVariants,
            activeVariantUrl = activeVariantUrl,
            tracksRevision = tracksRevision,
            onSelectVariant = { variant ->
                touchOsd()
                onSelectVariant?.invoke(variant)
                hudToast = "Video Quality: ${variant.height}p"
                panelMode = OverlayPanelMode.NONE
            },
            onSelectCap = { cap ->
                touchOsd()
                StreamQualityController.applyQualityCap(player, cap)
                latestOnUpdateSettings(latestSettings.copy(streamQualityCapId = cap.id))
                if (qualityVariants.isNotEmpty() && onSelectVariant != null) {
                    val targetMax = if (cap == StreamQualityCap.AUTO) 1080 else cap.maxHeight
                    val matched = qualityVariants
                        .filter { it.height <= targetMax }
                        .maxByOrNull { it.height }
                        ?: qualityVariants.minByOrNull { it.height }
                    if (matched != null) {
                        onSelectVariant(matched)
                        hudToast = "Quality: ${matched.height}p (${cap.shortLabel})"
                    } else {
                        hudToast = "Stream Quality: ${cap.label}"
                    }
                } else {
                    hudToast = "Stream Quality: ${cap.label}"
                }
                panelMode = OverlayPanelMode.NONE
            },
            onSelectExactTrack = { track ->
                touchOsd()
                StreamQualityController.selectExactVideoTrack(player, track.groupIndex, track.trackIndex)
                hudToast = "Locked Quality: ${track.height}p"
                panelMode = OverlayPanelMode.NONE
            },
            onClose = { panelMode = OverlayPanelMode.NONE }
        )

        // ANCHORED ROLL-UP PLAYER SETTINGS DRAWER (Rolls up above Tools in Fullscreen or Settings in Mini-Mode)
        PlayerSettingsDrawer(
            visible = panelMode == OverlayPanelMode.PLAYER_SETTINGS,
            anchorRegistry = anchorRegistry,
            anchorKey = if (isFullscreen) activeAnchorKey else "mini_settings",
            settings = settings,
            supportsSystemPip = supportsSystemPip,
            palette = palette,
            onUpdateSettings = { updated ->
                touchOsd()
                latestOnUpdateSettings(updated)
                hudToast = "Player Settings Applied"
            },
            onClose = { panelMode = OverlayPanelMode.NONE }
        )

        // ANCHORED ROLL-UP DOWNLOAD & VALIDITY SHEET (Strictly gated for YourTube & active HTTP streams)
        if (panelMode == OverlayPanelMode.DOWNLOAD && isDownloadableStream) {
            StreamDownloadValiditySheet(
                title = title,
                palette = palette,
                activeDownload = activeDownload,
                downloadedRecord = downloadedRecord,
                selectedValidity = selectedValidity,
                onSelectValidity = { selectedValidity = it },
                onStartDownload = {
                    onStartDownload(selectedValidity)
                    hudToast = "Downloading (${selectedValidity.label})"
                },
                onCancelDownload = {
                    onCancelDownload()
                    hudToast = "Download Cancelled"
                },
                onPauseDownload = {
                    onPauseDownload()
                    hudToast = "Download Paused"
                },
                onResumeDownload = {
                    onResumeDownload()
                    hudToast = "Resuming Download..."
                },
                onUpdateValidity = { recId, next ->
                    onUpdateDownloadValidity(recId, next)
                    hudToast = "Validity Updated: ${next.label}"
                },
                onDeleteDownload = { recId ->
                    onDeleteDownload(recId)
                    hudToast = "Offline Copy Deleted"
                },
                onClose = { panelMode = OverlayPanelMode.NONE },
                anchorRegistry = anchorRegistry,
                anchorKey = if (isFullscreen) activeAnchorKey else "mini_download"
            )
        }
    }
}

// Sleek floating vertical brightness/volume meter HUD shown during mobile-style edge swipe gestures
@Composable
private fun VerticalGestureMeterHud(
    icon: String,
    label: String,
    fraction: Float,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    val metrics = LocalNexusMetrics.current
    Column(
        modifier = modifier
            .width(metrics.scaledDp(64f))
            .clip(RoundedCornerShape(metrics.radiusXl))
            .background(Color(0xC406100F))
            .border(metrics.hairlineWidth, accentColor.copy(alpha = 0.45f), RoundedCornerShape(metrics.radiusXl))
            .padding(vertical = metrics.gapMd, horizontal = metrics.gapSm),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(metrics.gapSm)
    ) {
        VectorIcon(icon, accentColor, Modifier.size(metrics.iconMd))
        Box(
            modifier = Modifier
                .width(metrics.scaledDp(7f))
                .height(metrics.scaledDp(104f))
                .clip(RoundedCornerShape(metrics.radiusSm))
                .background(Color(0x33FFFFFF)),
            contentAlignment = Alignment.BottomCenter
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(fraction.coerceIn(0.03f, 1f))
                    .clip(RoundedCornerShape(metrics.radiusSm))
                    .background(accentColor)
            )
        }
        Text(
            text = label,
            color = Color.White,
            fontSize = metrics.captionSp,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
    }
}

// Anchored Roll-Up Brightness Popover (supports Auto, incremental adjustment, and 1-tap MAX 100%)
@Composable
private fun BoxScope.BrightnessControlSheet(
    visible: Boolean,
    anchorRegistry: PopoverAnchorRegistry,
    anchorKey: String,
    currentBrightness: Float,
    palette: NexusPalette,
    onSelectBrightness: (Float) -> Unit,
    onClose: () -> Unit
) {
    val metrics = LocalNexusMetrics.current
    AnchoredRollUpPopover(
        visible = visible,
        registry = anchorRegistry,
        anchorKey = anchorKey,
        width = metrics.drawerWidthMedium,
        palette = palette,
        defaultHorizontalBias = 0.22f,
        onDismiss = onClose
    ) {
        BrightnessControlContent(
            currentBrightness = currentBrightness,
            palette = palette,
            onSelectBrightness = onSelectBrightness,
            onBack = null,
            onClose = onClose
        )
    }
}

// Reusable Brightness control body shared by standalone popover and Tools cascading side-panel
@Composable
private fun ColumnScope.BrightnessControlContent(
    currentBrightness: Float,
    palette: NexusPalette,
    onSelectBrightness: (Float) -> Unit,
    onBack: (() -> Unit)? = null,
    onClose: () -> Unit
) {
    val pct = if (currentBrightness < 0f) -1 else (currentBrightness * 100f).roundToInt()
    val levels = listOf(
        -1f to "Auto",
        0.25f to "25%",
        0.50f to "50%",
        0.75f to "75%",
        1.0f to "MAX 100%"
    )
    val metrics = LocalNexusMetrics.current
    val brightnessFocusRequester = remember { FocusRequester() }
    TvModalFocusAnchor(focusRequester = brightnessFocusRequester, enabled = true, keys = arrayOf("brightnessSheet"))
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(metrics.gapSm)
    ) {
        SheetHeader(
            title = if (pct < 0) "Screen Brightness • Auto" else "Screen Brightness • $pct%",
            palette = palette,
            closeFocusRequester = brightnessFocusRequester,
            onBack = onBack,
            onClose = onClose
        )
        Text(
            text = "Tip: Swipe up/down on the left side of the video anytime to adjust brightness smoothly.",
            color = palette.textMuted,
            fontSize = metrics.captionSp
        )
        // Fine step adjustment bar (-10% / Progress / +10%)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
        ) {
            Box(
                modifier = Modifier
                    .size(metrics.badgeSquareSize)
                    .tvGlassFocusable(palette = palette, cornerRadius = metrics.radiusSm) {
                        val base = if (currentBrightness < 0f) 0.5f else currentBrightness
                        onSelectBrightness((base - 0.1f).coerceAtLeast(0.05f))
                    },
                contentAlignment = Alignment.Center
            ) {
                Text("-", color = Color.White, fontSize = metrics.headingSp, fontWeight = FontWeight.Bold)
            }
            LinearProgressIndicator(
                progress = { if (currentBrightness < 0f) 0.5f else currentBrightness.coerceIn(0.03f, 1f) },
                color = if (currentBrightness >= 0.99f) Color(0xFFF5D687) else palette.accent,
                trackColor = Color(0x28FFFFFF),
                modifier = Modifier
                    .weight(1f)
                    .height(metrics.scaledDp(6f))
                    .clip(RoundedCornerShape(metrics.radiusSm))
            )
            Box(
                modifier = Modifier
                    .size(metrics.badgeSquareSize)
                    .tvGlassFocusable(palette = palette, cornerRadius = metrics.radiusSm) {
                        val base = if (currentBrightness < 0f) 0.5f else currentBrightness
                        onSelectBrightness((base + 0.1f).coerceAtMost(1.0f))
                    },
                contentAlignment = Alignment.Center
            ) {
                Text("+", color = Color.White, fontSize = metrics.headingSp, fontWeight = FontWeight.Bold)
            }
        }
        // Quick presets including 1-tap MAX 100%
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
        ) {
            levels.forEach { (value, label) ->
                val isSelected = if (value < 0f) currentBrightness < 0f else kotlin.math.abs(currentBrightness - value) < 0.04f
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .tvGlassFocusable(palette = palette, isSelected = isSelected, cornerRadius = metrics.radiusSm) {
                            onSelectBrightness(value)
                        }
                        .padding(vertical = metrics.gapSm),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        color = if (isSelected) palette.accent else Color.White,
                        fontSize = metrics.captionSp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

// Anchored Roll-Up In-Player Settings Drawer: Buffer Time, Buffer Size, Start/Rebuffer, Seek Step, Decoder & Subtitles
@Composable
private fun BoxScope.PlayerSettingsDrawer(
    visible: Boolean,
    anchorRegistry: PopoverAnchorRegistry,
    anchorKey: String,
    settings: NexusSettingsState,
    supportsSystemPip: Boolean = false,
    palette: NexusPalette,
    onUpdateSettings: (NexusSettingsState) -> Unit,
    onClose: () -> Unit
) {
    val metrics = LocalNexusMetrics.current
    AnchoredRollUpPopover(
        visible = visible,
        registry = anchorRegistry,
        anchorKey = anchorKey,
        width = metrics.drawerWidthMedium,
        palette = palette,
        defaultHorizontalBias = 0.84f,
        onDismiss = onClose
    ) {
        PlayerSettingsContent(
            settings = settings,
            supportsSystemPip = supportsSystemPip,
            palette = palette,
            onUpdateSettings = onUpdateSettings,
            onBack = null,
            onClose = onClose
        )
    }
}

// Reusable In-Player Settings body shared by dedicated Settings gear popover & Tools cascading side-panel
@Composable
private fun ColumnScope.PlayerSettingsContent(
    settings: NexusSettingsState,
    supportsSystemPip: Boolean = false,
    palette: NexusPalette,
    onUpdateSettings: (NexusSettingsState) -> Unit,
    onBack: (() -> Unit)? = null,
    onClose: () -> Unit
) {
    val metrics = LocalNexusMetrics.current
    val settingsFocusRequester = remember { FocusRequester() }
    TvModalFocusAnchor(focusRequester = settingsFocusRequester, enabled = true, keys = arrayOf("playerSettingsDrawer"))
    SheetHeader(
        title = "Player Settings",
        palette = palette,
        closeFocusRequester = settingsFocusRequester,
        onBack = onBack,
        onClose = onClose
    )

    val settingsScrollState = rememberScrollState()
    val playerHwCtx = LocalContext.current
    val playerHwSnapshot = remember(playerHwCtx) { DeviceHardwareCapabilities.inspect(playerHwCtx) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .weight(1f, fill = false)
            .tvDpadScrollContainer(settingsScrollState, isVertical = true)
            .verticalScroll(settingsScrollState),
        verticalArrangement = Arrangement.spacedBy(metrics.gapMd)
    ) {
        Text(
            text = "${playerHwSnapshot.capabilitySummary}  •  Recommended Buffer: ${playerHwSnapshot.recommendedBufferProfile.label}",
            color = palette.accent,
            fontSize = metrics.captionSp,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            text = playerHwSnapshot.recommendationHint,
            color = palette.textMuted,
            fontSize = metrics.captionSp
        )
        // 1. Buffer Profile Presets
        SettingSectionLabel("Buffer Preset (Stream Stability)", palette)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)) {
            BufferProfile.entries.forEach { preset ->
                val active = settings.minBufferSec == preset.minBufferSec &&
                    settings.maxBufferSec == preset.maxBufferSec &&
                    settings.bufferSizeMb == preset.bufferSizeMb
                OptionChip(
                    label = preset.label,
                    isSelected = active,
                    palette = palette,
                    modifier = Modifier.weight(1f)
                ) {
                    onUpdateSettings(
                        settings.copy(
                            minBufferSec = preset.minBufferSec,
                            maxBufferSec = preset.maxBufferSec,
                            startBufferMs = preset.startBufferMs,
                            rebufferMs = preset.rebufferMs,
                            bufferSizeMb = preset.bufferSizeMb
                        )
                    )
                }
            }
        }

        // 2. Min Buffer Duration
        SettingSectionLabel("Min Buffer Time (${settings.minBufferSec}s)  •  15–45s Retain", palette)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)) {
            listOf(2, 5, 7, 10).forEach { sec ->
                OptionChip("${sec}s", settings.minBufferSec == sec, palette, Modifier.weight(1f)) {
                    val safeMax = settings.maxBufferSec.coerceAtLeast((sec + 20).coerceAtLeast(30))
                    val maxThresholdMs = sec * 1000
                    val safeStart = settings.startBufferMs.coerceAtMost(maxThresholdMs)
                    val safeRebuf = settings.rebufferMs.coerceIn(safeStart, maxThresholdMs)
                    onUpdateSettings(
                        settings.copy(
                            minBufferSec = sec,
                            maxBufferSec = safeMax,
                            startBufferMs = safeStart,
                            rebufferMs = safeRebuf
                        )
                    )
                }
            }
        }

        // 3. Max Buffer Duration
        SettingSectionLabel("Max Buffer Time (${settings.maxBufferSec}s)", palette)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)) {
            listOf(30, 60, 120, 240).forEach { sec ->
                OptionChip("${sec}s", settings.maxBufferSec == sec, palette, Modifier.weight(1f)) {
                    val safeMin = settings.minBufferSec.coerceAtMost(sec - 5).coerceAtLeast(2)
                    onUpdateSettings(settings.copy(minBufferSec = safeMin, maxBufferSec = sec))
                }
            }
        }

        // 4. Target Buffer Memory Size
        val sizeLabel = if (settings.bufferSizeMb <= 0) "Auto" else "${settings.bufferSizeMb} MB"
        SettingSectionLabel("Buffer Memory Size ($sizeLabel)", palette)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)) {
            listOf(0 to "Auto", 64 to "64 MB", 128 to "128 MB", 256 to "256 MB").forEach { (mb, label) ->
                OptionChip(label, settings.bufferSizeMb == mb, palette, Modifier.weight(1f)) {
                    onUpdateSettings(settings.copy(bufferSizeMb = mb))
                }
            }
        }

        // 5. Playback Start / Rebuffer Threshold
        SettingSectionLabel("Start / Rebuffer Threshold", palette)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)) {
            listOf(
                Triple(800, 1500, "0.8s"),
                Triple(1200, 2200, "1.2s"),
                Triple(2500, 4000, "2.5s"),
                Triple(4000, 6000, "4.0s")
            ).forEach { (startMs, rebufMs, label) ->
                OptionChip(label, settings.startBufferMs == startMs, palette, Modifier.weight(1f)) {
                    onUpdateSettings(settings.copy(startBufferMs = startMs, rebufferMs = rebufMs))
                }
            }
        }

        // 6. Seek Step Interval
        SettingSectionLabel("Seek Skip Step (${settings.seekStepSec}s)", palette)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)) {
            listOf(5, 10, 15, 30).forEach { sec ->
                OptionChip("${sec}s", settings.seekStepSec == sec, palette, Modifier.weight(1f)) {
                    onUpdateSettings(settings.copy(seekStepSec = sec))
                }
            }
        }

        // 7. Decoder Priority
        SettingSectionLabel("Video Decoder Mode", palette)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)) {
            DecoderPriority.entries.forEach { mode ->
                OptionChip(mode.label.substringBefore(" "), settings.decoderPriority == mode, palette, Modifier.weight(1f)) {
                    onUpdateSettings(settings.copy(decoderPriorityId = mode.id))
                }
            }
        }

        // 8. Subtitle Size
        SettingSectionLabel("Subtitle Text Size", palette)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)) {
            listOf(0.85f to "Small", 1.05f to "Medium", 1.28f to "Large", 1.50f to "XL").forEach { (scale, label) ->
                OptionChip(label, kotlin.math.abs(settings.subtitleScale - scale) < 0.05f, palette, Modifier.weight(1f)) {
                    onUpdateSettings(settings.copy(subtitleScale = scale))
                }
            }
        }

        // 9. Auto-Resume Toggle
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .tvGlassFocusable(palette = palette, isSelected = settings.autoResumeEnabled, cornerRadius = metrics.radiusMd) {
                    onUpdateSettings(settings.copy(autoResumeEnabled = !settings.autoResumeEnabled))
                }
                .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Auto-Resume Last Position", color = Color.White, fontSize = metrics.bodySp, fontWeight = FontWeight.Medium)
            Text(
                text = if (settings.autoResumeEnabled) "ON" else "OFF",
                color = if (settings.autoResumeEnabled) palette.accent else palette.textMuted,
                fontSize = metrics.labelSp,
                fontWeight = FontWeight.Bold
            )
        }

        // 9b. Live Player Stats HUD Toggle (Res, Codec, Dropped Frames, Buffer & TG Ring)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("player_setting_live_stats_toggle")
                .tvGlassFocusable(palette = palette, isSelected = settings.showLivePlayerStats, cornerRadius = metrics.radiusMd) {
                    onUpdateSettings(settings.copy(showLivePlayerStats = !settings.showLivePlayerStats))
                }
                .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = metrics.gapSm)) {
                Text("Live Stats HUD", color = Color.White, fontSize = metrics.bodySp, fontWeight = FontWeight.Medium)
                Text(
                    text = "Shows real-time decoder, dropped frames, buffer & TG ring",
                    color = palette.textMuted,
                    fontSize = metrics.microSp
                )
            }
            Text(
                text = if (settings.showLivePlayerStats) "ON" else "OFF",
                color = if (settings.showLivePlayerStats) palette.accent else palette.textMuted,
                fontSize = metrics.labelSp,
                fontWeight = FontWeight.Bold
            )
        }

        // 10. Optional In-App Mini Pop-Up Player & Android System PiP Settings
        SettingSectionLabel("Picture-in-Picture & Mini Pop-Up", palette)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("player_setting_mini_popup_toggle")
                .tvGlassFocusable(palette = palette, isSelected = settings.videoMiniPopupEnabled, cornerRadius = metrics.radiusMd) {
                    onUpdateSettings(settings.copy(videoMiniPopupEnabled = !settings.videoMiniPopupEnabled))
                }
                .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = metrics.gapSm)) {
                Text("In-App Mini Pop-Up Player", color = Color.White, fontSize = metrics.bodySp, fontWeight = FontWeight.Medium)
                Text(
                    text = "Optional corner window to browse ShreeSurf or IPTV while watching",
                    color = palette.textMuted,
                    fontSize = metrics.microSp
                )
            }
            Text(
                text = if (settings.videoMiniPopupEnabled) "ON" else "OFF",
                color = if (settings.videoMiniPopupEnabled) palette.accent else palette.textMuted,
                fontSize = metrics.labelSp,
                fontWeight = FontWeight.Bold
            )
        }
        AnimatedVisibility(
            visible = settings.videoMiniPopupEnabled,
            enter = expandVertically(tween(180)) + fadeIn(tween(140)),
            exit = shrinkVertically(tween(140)) + fadeOut(tween(100))
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(metrics.gapXs)
            ) {
                Text("Mini Pop-Up Corner", color = palette.textMuted, fontSize = metrics.microSp, fontWeight = FontWeight.SemiBold)
                PipCorner.entries.chunked(2).forEach { pair ->
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)) {
                        pair.forEach { corner ->
                            OptionChip(
                                label = corner.label,
                                isSelected = settings.pipCorner == corner,
                                palette = palette,
                                modifier = Modifier.weight(1f)
                            ) {
                                onUpdateSettings(settings.copy(pipCornerId = corner.id))
                            }
                        }
                    }
                }
            }
        }
        if (supportsSystemPip) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("player_setting_auto_pip_home_toggle")
                    .tvGlassFocusable(palette = palette, isSelected = settings.pipAutoEnterOnHome, cornerRadius = metrics.radiusMd) {
                        onUpdateSettings(settings.copy(pipAutoEnterOnHome = !settings.pipAutoEnterOnHome))
                    }
                    .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = metrics.gapSm)) {
                    Text("Auto-Enter Android PiP on Home", color = Color.White, fontSize = metrics.bodySp, fontWeight = FontWeight.Medium)
                    Text(
                        text = "Shrinks playback into an OS floating window on Home press",
                        color = palette.textMuted,
                        fontSize = metrics.microSp
                    )
                }
                Text(
                    text = if (settings.pipAutoEnterOnHome) "ON" else "OFF",
                    color = if (settings.pipAutoEnterOnHome) palette.accent else palette.textMuted,
                    fontSize = metrics.labelSp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

// Floating/Anchored Stream Download + Validity Retention Sheet (fixed header & CTA, single smooth scroll, zero clipping!)
@Composable
fun BoxScope.StreamDownloadValiditySheet(
    title: String,
    palette: NexusPalette,
    activeDownload: ActiveDownloadProgress?,
    downloadedRecord: DownloadedStreamRecord?,
    selectedValidity: DownloadValidity,
    onSelectValidity: (DownloadValidity) -> Unit,
    onStartDownload: () -> Unit,
    onCancelDownload: () -> Unit,
    onPauseDownload: () -> Unit = {},
    onResumeDownload: () -> Unit = {},
    onUpdateValidity: (String, DownloadValidity) -> Unit,
    onDeleteDownload: (String) -> Unit,
    onClose: () -> Unit,
    anchorRegistry: PopoverAnchorRegistry? = null,
    anchorKey: String = "download"
) {
    val metrics = LocalNexusMetrics.current
    if (anchorRegistry != null) {
        AnchoredRollUpPopover(
            visible = true,
            registry = anchorRegistry,
            anchorKey = anchorKey,
            width = metrics.drawerWidthMedium.coerceAtLeast(metrics.scaledDp(320f)),
            palette = palette,
            defaultHorizontalBias = 0.48f,
            onDismiss = onClose
        ) {
            StreamDownloadValidityContent(
                title = title,
                palette = palette,
                activeDownload = activeDownload,
                downloadedRecord = downloadedRecord,
                selectedValidity = selectedValidity,
                onSelectValidity = onSelectValidity,
                onStartDownload = onStartDownload,
                onCancelDownload = onCancelDownload,
                onPauseDownload = onPauseDownload,
                onResumeDownload = onResumeDownload,
                onUpdateValidity = onUpdateValidity,
                onDeleteDownload = onDeleteDownload,
                onBack = null,
                onClose = onClose
            )
        }
    } else {
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .width(metrics.modalWidth)
                .heightIn(max = metrics.dialogMaxHeight)
                .padding(horizontal = metrics.padH, vertical = metrics.padV)
                .clip(RoundedCornerShape(metrics.radiusXl))
                .background(palette.cardSurfaceBase.copy(alpha = 0.96f))
                .tvModalSurface(onDismiss = onClose, lockFocusExit = true)
                .padding(metrics.gapLg),
            verticalArrangement = Arrangement.spacedBy(metrics.gapMd)
        ) {
            StreamDownloadValidityContent(
                title = title,
                palette = palette,
                activeDownload = activeDownload,
                downloadedRecord = downloadedRecord,
                selectedValidity = selectedValidity,
                onSelectValidity = onSelectValidity,
                onStartDownload = onStartDownload,
                onCancelDownload = onCancelDownload,
                onPauseDownload = onPauseDownload,
                onResumeDownload = onResumeDownload,
                onUpdateValidity = onUpdateValidity,
                onDeleteDownload = onDeleteDownload,
                onBack = null,
                onClose = onClose
            )
        }
    }
}

// Reusable Offline Download & Validity body with fixed top Header + fixed bottom CTA and single scrollable option list
@Composable
private fun ColumnScope.StreamDownloadValidityContent(
    title: String,
    palette: NexusPalette,
    activeDownload: ActiveDownloadProgress?,
    downloadedRecord: DownloadedStreamRecord?,
    selectedValidity: DownloadValidity,
    onSelectValidity: (DownloadValidity) -> Unit,
    onStartDownload: () -> Unit,
    onCancelDownload: () -> Unit,
    onPauseDownload: () -> Unit = {},
    onResumeDownload: () -> Unit = {},
    onUpdateValidity: (String, DownloadValidity) -> Unit,
    onDeleteDownload: (String) -> Unit,
    onBack: (() -> Unit)? = null,
    onClose: () -> Unit
) {
    val metrics = LocalNexusMetrics.current
    val downloadFocusRequester = remember { FocusRequester() }
    TvModalFocusAnchor(focusRequester = downloadFocusRequester, enabled = true, keys = arrayOf("downloadSheet", title))

    // Fixed Header (never clips or scrolls away!)
    SheetHeader(
        title = if (downloadedRecord != null) "Offline Copy • ${downloadedRecord.remainingLabel()}" else "Download Stream Offline",
        palette = palette,
        closeFocusRequester = downloadFocusRequester,
        onBack = onBack,
        onClose = onClose
    )

    Text(
        text = title,
        color = Color.White,
        fontSize = metrics.bodySp,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )

    when {
        activeDownload != null && activeDownload.errorMessage == null -> {
            // Live / Paused Download Progress View
            Column(verticalArrangement = Arrangement.spacedBy(metrics.gapSm)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = activeDownload.statusNote,
                        color = if (activeDownload.isPaused) Color(0xFFFFB74D) else palette.accent,
                        fontSize = metrics.bodySp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = if (activeDownload.isPaused) {
                            "${(activeDownload.fraction * 100f).roundToInt()}%  •  Paused"
                        } else {
                            "${(activeDownload.fraction * 100f).roundToInt()}%  •  ${StreamDownloadManager.formatBytes(activeDownload.speedBytesPerSec)}/s"
                        },
                        color = Color.White,
                        fontSize = metrics.labelSp
                    )
                }
                LinearProgressIndicator(
                    progress = { activeDownload.fraction.coerceIn(0f, 1f) },
                    color = if (activeDownload.isPaused) Color(0xFFFFB74D) else palette.accent,
                    trackColor = Color(0x28FFFFFF),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(metrics.scaledDp(6f))
                        .clip(RoundedCornerShape(metrics.radiusSm))
                )
                val downloadedText = StreamDownloadManager.formatBytes(activeDownload.downloadedBytes)
                val totalText = if (activeDownload.totalBytes > 0L) " / ${StreamDownloadManager.formatBytes(activeDownload.totalBytes)}" else ""
                Text(
                    text = "$downloadedText$totalText  •  Validity: ${activeDownload.validity.label}",
                    color = palette.textSecondary,
                    fontSize = metrics.labelSp
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .testTag("download_pause_resume_btn")
                            .tvGlassFocusable(palette = palette, isSelected = activeDownload.isPaused, cornerRadius = metrics.radiusMd) {
                                if (activeDownload.isPaused) onResumeDownload() else onPauseDownload()
                            }
                            .padding(vertical = metrics.gapSm),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (activeDownload.isPaused) "Resume" else "Pause",
                            color = palette.accent,
                            fontSize = metrics.bodySp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .testTag("download_cancel_btn")
                            .tvGlassFocusable(palette = palette, cornerRadius = metrics.radiusMd) {
                                onCancelDownload()
                            }
                            .padding(vertical = metrics.gapSm),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("Cancel", color = palette.danger, fontSize = metrics.bodySp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        downloadedRecord != null -> {
            // Already Saved Offline: Manage Validity or Delete
            Text(
                text = "Saved locally (${StreamDownloadManager.formatBytes(downloadedRecord.fileSizeBytes)}) • Change retention validity:",
                color = palette.textSecondary,
                fontSize = metrics.captionSp
            )
            val savedScrollState = rememberScrollState()
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .tvDpadScrollContainer(savedScrollState, isVertical = true)
                    .verticalScroll(savedScrollState),
                verticalArrangement = Arrangement.spacedBy(metrics.gapSm)
            ) {
                ValidityOptionList(
                    selected = downloadedRecord.validity,
                    palette = palette,
                    onSelect = { next -> onUpdateValidity(downloadedRecord.id, next) }
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .tvGlassFocusable(palette = palette, cornerRadius = metrics.radiusMd) {
                        onDeleteDownload(downloadedRecord.id)
                        onClose()
                    }
                    .padding(vertical = metrics.gapSm),
                contentAlignment = Alignment.Center
            ) {
                Text("Delete Offline Copy", color = palette.danger, fontSize = metrics.bodySp, fontWeight = FontWeight.Bold)
            }
        }

        else -> {
            // Choose Validity & Start Download (single scrollable middle list, fixed top header & fixed bottom button)
            if (activeDownload?.errorMessage != null) {
                Text(
                    text = "Last attempt failed: ${activeDownload.errorMessage}",
                    color = palette.danger,
                    fontSize = metrics.captionSp
                )
            }
            Text(
                text = "Select how long to keep on device (auto-cleans when expired):",
                color = palette.textSecondary,
                fontSize = metrics.captionSp
            )
            val validityScrollState = rememberScrollState()
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .tvDpadScrollContainer(validityScrollState, isVertical = true)
                    .verticalScroll(validityScrollState),
                verticalArrangement = Arrangement.spacedBy(metrics.gapSm)
            ) {
                ValidityOptionList(
                    selected = selectedValidity,
                    palette = palette,
                    onSelect = onSelectValidity
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = metrics.radiusMd) {
                        onStartDownload()
                    }
                    .padding(vertical = metrics.gapMd),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                VectorIcon("DOWNLOAD", palette.accent, Modifier.size(metrics.iconSm))
                Spacer(Modifier.width(metrics.gapSm))
                Text(
                    text = "Download Now  •  ${selectedValidity.label}",
                    color = Color.White,
                    fontSize = metrics.bodySp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

// Reusable compact validity retention selector list (non-nested scroll so parent owns single scroll smoothly)
@Composable
private fun ValidityOptionList(
    selected: DownloadValidity,
    palette: NexusPalette,
    onSelect: (DownloadValidity) -> Unit
) {
    val metrics = LocalNexusMetrics.current
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(metrics.gapSm)
    ) {
        DownloadValidity.entries.forEach { option ->
            val isSelected = selected == option
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .tvGlassFocusable(palette = palette, isSelected = isSelected, cornerRadius = metrics.radiusMd) {
                        onSelect(option)
                    }
                    .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(metrics.gapXs / 4)) {
                    Text(
                        text = option.label,
                        color = if (isSelected) palette.accent else Color.White,
                        fontSize = metrics.bodySp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = option.subtitle,
                        color = palette.textMuted,
                        fontSize = metrics.captionSp
                    )
                }
                if (isSelected) {
                    VectorIcon("CHECK", palette.accent, Modifier.size(metrics.iconSm))
                }
            }
        }
    }
}

// Fixed sheet/sub-panel header with optional Back navigation arrow on the left and Close button on the right
@Composable
private fun SheetHeader(
    title: String,
    palette: NexusPalette,
    closeFocusRequester: FocusRequester? = null,
    onBack: (() -> Unit)? = null,
    onClose: () -> Unit
) {
    val metrics = LocalNexusMetrics.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(metrics.gapSm),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (onBack != null) {
            Box(
                modifier = Modifier
                    .size(metrics.scaledDp(28f))
                    .then(if (closeFocusRequester != null) Modifier.focusRequester(closeFocusRequester) else Modifier)
                    .cinemaCircleFocusable(palette.accent) { onBack() },
                contentAlignment = Alignment.Center
            ) {
                VectorIcon("BACK", Color.White, Modifier.size(metrics.iconSm))
            }
        }
        Text(
            text = title,
            color = palette.accent,
            fontSize = metrics.headingSp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Box(
            modifier = Modifier
                .size(metrics.scaledDp(28f))
                .then(if (onBack == null && closeFocusRequester != null) Modifier.focusRequester(closeFocusRequester) else Modifier)
                .cinemaCircleFocusable(palette.accent) { onClose() },
            contentAlignment = Alignment.Center
        ) {
            VectorIcon("CLOSE", Color.White, Modifier.size(metrics.iconSm))
        }
    }
}

@Composable
private fun SettingSectionLabel(text: String, palette: NexusPalette) {
    val metrics = LocalNexusMetrics.current
    Text(
        text = text,
        color = palette.textSecondary,
        fontSize = metrics.labelSp,
        fontWeight = FontWeight.SemiBold
    )
}

@Composable
private fun OptionChip(
    label: String,
    isSelected: Boolean,
    palette: NexusPalette,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val metrics = LocalNexusMetrics.current
    Box(
        modifier = modifier
            .tvGlassFocusable(palette = palette, isSelected = isSelected, cornerRadius = metrics.radiusPill, borderlessWhenIdle = !isSelected, onClick = onClick)
            .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (isSelected) palette.accent else Color.White,
            fontSize = metrics.captionSp,
            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

// Hero circular Play/Pause button — buffering animation only mounts when isBuffering is true (0fps when idle)
@Composable
private fun HeroPlayPauseButton(
    isPlaying: Boolean,
    isBuffering: Boolean,
    accentColor: Color,
    sizeDp: Int = 52,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val metrics = LocalNexusMetrics.current
    val buttonSize = metrics.scaledDp(sizeDp.toFloat())
    val iconSize = metrics.scaledDp(sizeDp * 0.44f)
    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .size(buttonSize)
            .cinemaCircleFocusable(accentColor, isActive = true, onClick = onClick)
            .border(
                metrics.scaledDp(1.7f),
                Brush.linearGradient(
                    listOf(
                        Color.White.copy(alpha = 0.96f),
                        accentColor.copy(alpha = 0.55f),
                        Color.White.copy(alpha = 0.88f)
                    )
                ),
                CircleShape
            ),
        contentAlignment = Alignment.Center
    ) {
        if (isBuffering) {
            BufferingSpinRing(accentColor = accentColor)
        }
        VectorIcon(
            type = if (isPlaying) "PAUSE" else "PLAY",
            tint = Color.White,
            modifier = Modifier.size(iconSize)
        )
    }
}

// Isolated infinite rotation ring so Compose stops ticking frames completely once buffering ends
@Composable
private fun BufferingSpinRing(accentColor: Color) {
    val metrics = LocalNexusMetrics.current
    val ringPad = metrics.scaledDp(3f)
    val strokeWidthDp = metrics.scaledDp(2.6f)
    val spinTransition = rememberInfiniteTransition(label = "bufferingSpin")
    val spinAngle by spinTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1050, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "bufferingAngle"
    )
    Canvas(modifier = Modifier.fillMaxSize().padding(ringPad)) {
        drawArc(
            color = accentColor,
            startAngle = spinAngle,
            sweepAngle = 110f,
            useCenter = false,
            style = Stroke(width = strokeWidthDp.toPx(), cap = StrokeCap.Round)
        )
    }
}

// Floating circular icon button used in the bottom cinema control deck
@Composable
private fun CircleIconControl(
    icon: String,
    accentColor: Color,
    isActive: Boolean,
    sizeDp: Int = 36,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val metrics = LocalNexusMetrics.current
    val buttonSize = metrics.scaledDp(sizeDp.toFloat())
    val iconSize = metrics.scaledDp(sizeDp * 0.46f)
    Box(
        modifier = modifier
            .size(buttonSize)
            .cinemaCircleFocusable(accentColor, isActive = isActive, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        VectorIcon(icon, if (isActive) accentColor else Color.White, Modifier.size(iconSize))
    }
}

// Minimal pill button used in normal right-pane playback mode
@Composable
private fun NormalControlPill(
    icon: String,
    label: String,
    accentColor: Color,
    isActive: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val metrics = LocalNexusMetrics.current
    Row(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .height(metrics.controlPillHeight)
            .cinemaCircleFocusable(accentColor, isActive = isActive) { onClick() }
            .padding(horizontal = metrics.gapMd),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
    ) {
        VectorIcon(icon, if (isActive) accentColor else Color.White, Modifier.size(metrics.iconSm))
        Text(
            text = label,
            color = if (isActive) accentColor else Color.White,
            fontSize = metrics.labelSp,
            fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1
        )
    }
}

// Spacious labeled pill with a glowing floating active-mode badge directly above it (used for Video Enhancement & Audio Enhancer)
@Composable
fun FloatingBadgeCinemaPill(
    badgeText: String,
    badgeActive: Boolean,
    icon: String,
    label: String,
    accentColor: Color,
    isActive: Boolean,
    modifier: Modifier = Modifier,
    pillHeightDp: Int = 38,
    onClick: () -> Unit
) {
    val metrics = LocalNexusMetrics.current
    val pillHeight = metrics.scaledDp(pillHeightDp.toFloat())
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(metrics.gapXs)
    ) {
        // Floating active-mode tag hovering cleanly right above the pill button
        Box(
            modifier = Modifier
                .clip(CircleShape)
                .background(if (badgeActive) accentColor.copy(alpha = 0.20f) else Color.Black.copy(alpha = 0.48f))
                .padding(horizontal = metrics.gapSm, vertical = metrics.scaledDp(2f)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = badgeText,
                color = if (badgeActive) accentColor else Color(0xCCFFFFFF),
                fontSize = metrics.microSp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1
            )
        }
        // Main focusable & anchor-tracked cinema pill button
        Row(
            modifier = modifier
                .height(pillHeight)
                .cinemaCircleFocusable(accentColor, isActive = isActive, onClick = onClick)
                .padding(horizontal = metrics.gapSm + metrics.scaledDp(2f)),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(metrics.gapXs)
        ) {
            VectorIcon(
                type = icon,
                tint = if (isActive) accentColor else Color.White,
                modifier = Modifier.size(metrics.iconSm)
            )
            Text(
                text = label,
                color = if (isActive) accentColor else Color.White,
                fontSize = metrics.labelSp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        }
    }
}

// Spacious labeled pill for the fullscreen cinema bottom bar (supports external FocusRequester & popover anchor tracking)
@Composable
private fun CinemaActionPill(
    icon: String,
    label: String,
    accentColor: Color,
    isActive: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val metrics = LocalNexusMetrics.current
    Row(
        modifier = modifier
            .height(metrics.scaledDp(38f))
            .cinemaCircleFocusable(accentColor, isActive = isActive, onClick = onClick)
            .padding(horizontal = metrics.gapSm + metrics.scaledDp(2f)),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(metrics.gapXs)
    ) {
        VectorIcon(
            type = icon,
            tint = if (isActive) accentColor else Color.White,
            modifier = Modifier.size(metrics.iconSm)
        )
        Text(
            text = label,
            color = if (isActive) accentColor else Color.White,
            fontSize = metrics.labelSp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

// Clean full-width labeled action row inside the fullscreen Quick Tools drawer (highlights active inline drop-down)
@Composable
private fun QuickToolRow(
    icon: String,
    title: String,
    value: String,
    accentColor: Color,
    palette: NexusPalette,
    isDanger: Boolean = false,
    isSelected: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val metrics = LocalNexusMetrics.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .tvGlassFocusable(palette = palette, isSelected = isSelected, cornerRadius = metrics.radiusLg, borderlessWhenIdle = !isSelected, onClick = onClick)
            .padding(horizontal = metrics.gapLg, vertical = metrics.gapMd),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(metrics.gapSm),
            modifier = Modifier.weight(1f)
        ) {
            VectorIcon(
                type = icon,
                tint = if (isDanger) palette.danger else accentColor,
                modifier = Modifier.size(metrics.iconMd)
            )
            Text(
                text = title,
                color = if (isDanger) palette.danger else if (isSelected) palette.accent else Color.White,
                fontSize = metrics.bodySp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        }
        Text(
            text = value,
            color = if (isDanger) palette.danger.copy(alpha = 0.85f) else accentColor,
            fontSize = metrics.labelSp,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
    }
}

// Format millisecond duration via shared NexusFormatters utility
fun formatTime(ms: Long): String = NexusFormatters.formatDurationMs(ms)

// Reusable Streaming Quality Selector Sheet (rolls up directly above Quality pill when anchorRegistry is provided)
@OptIn(UnstableApi::class)
@Composable
fun BoxScope.StreamQualitySheet(
    player: ExoPlayer,
    currentCap: StreamQualityCap,
    palette: NexusPalette,
    onSelectCap: (StreamQualityCap) -> Unit,
    onSelectExactTrack: (DetectedVideoQuality) -> Unit,
    onClose: () -> Unit,
    qualityVariants: List<VideoQualityVariant> = emptyList(),
    activeVariantUrl: String = "",
    onSelectVariant: ((VideoQualityVariant) -> Unit)? = null,
    visible: Boolean = true,
    anchorRegistry: PopoverAnchorRegistry? = null,
    anchorKey: String = "quality",
    tracksRevision: Int = 0
) {
    val metrics = LocalNexusMetrics.current
    val sheetBody: @Composable ColumnScope.() -> Unit = {
        val detectedTracks = remember(player, tracksRevision) {
            StreamQualityController.collectVideoQualities(player)
        }
        val activeHeight = player.videoFormat?.height ?: 0
        val activeWidth = player.videoFormat?.width ?: 0
        val activeBitrate = player.videoFormat?.bitrate ?: 0
        val qualityFocusRequester = remember { FocusRequester() }
        TvModalFocusAnchor(focusRequester = qualityFocusRequester, enabled = true, keys = arrayOf("qualitySheet"))
        SheetHeader(
            title = if (qualityVariants.isNotEmpty()) "Video Resolution" else "Stream Quality (Data Saver)",
            palette = palette,
            closeFocusRequester = qualityFocusRequester,
            onClose = onClose
        )

        // Live active resolution & stream bitrate readout
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(metrics.radiusLg))
                .background(palette.accent.copy(alpha = 0.10f))
                .padding(horizontal = metrics.gapLg, vertical = metrics.gapMd),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = if (activeHeight > 0) "Playing: ${activeWidth}×${activeHeight} (${activeHeight}p)" else "Playing: Adaptive Stream",
                    color = palette.accent,
                    fontSize = metrics.labelSp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = when {
                        qualityVariants.isNotEmpty() -> "${qualityVariants.size} resolutions available • Switches smoothly at current time"
                        detectedTracks.size > 1 -> "${detectedTracks.size} adaptive server streams available • Zero data waste"
                        else -> "Adaptive cap fetches lower chunks automatically on HLS/DASH"
                    },
                    color = palette.textMuted,
                    fontSize = metrics.microSp
                )
            }
            if (activeBitrate > 0) {
                Text(
                    text = if (activeBitrate >= 1_000_000) String.format("%.1fM", activeBitrate / 1_000_000f) else "${activeBitrate / 1000}K",
                    color = Color.White,
                    fontSize = metrics.captionSp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        val qualityScrollState = rememberScrollState()
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .tvDpadScrollContainer(qualityScrollState, isVertical = true)
                .verticalScroll(qualityScrollState),
            verticalArrangement = Arrangement.spacedBy(metrics.gapSm)
        ) {
            // 0. Direct Multi-Resolution Variants (YouTube 2160p 4K / 1440p 2K / 1080p / 720p / 480p / 360p / 240p / 144p)
            if (qualityVariants.isNotEmpty() && onSelectVariant != null) {
                SettingSectionLabel("Available Resolutions", palette)
                Column(verticalArrangement = Arrangement.spacedBy(metrics.gapSm)) {
                    qualityVariants.forEach { variant ->
                        val isActive = (activeVariantUrl.isNotBlank() && variant.videoUrl == activeVariantUrl) ||
                            (activeVariantUrl.isBlank() && activeHeight > 0 && variant.height == activeHeight)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .tvGlassFocusable(palette = palette, isSelected = isActive, cornerRadius = metrics.radiusMd) {
                                    onSelectVariant(variant)
                                }
                                .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = variant.label,
                                color = if (isActive) palette.accent else Color.White,
                                fontSize = metrics.bodySp,
                                fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium
                            )
                            if (isActive) {
                                Text("ACTIVE", color = palette.accent, fontSize = metrics.microSp, fontWeight = FontWeight.ExtraBold)
                            }
                        }
                    }
                }
            } else {
                // 1. Custom Resolution Cap Tiers (1080p / 720p / 540p / 480p / 360p / Auto)
                SettingSectionLabel("Custom Stream Quality Limit", palette)
                Column(verticalArrangement = Arrangement.spacedBy(metrics.gapSm)) {
                    StreamQualityCap.entries.forEach { cap ->
                        val isSelected = currentCap == cap
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .tvGlassFocusable(palette = palette, isSelected = isSelected, cornerRadius = metrics.radiusMd) {
                                    onSelectCap(cap)
                                }
                                .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = cap.label,
                                    color = if (isSelected) palette.accent else Color.White,
                                    fontSize = metrics.bodySp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                )
                                Text(
                                    text = cap.subtitle,
                                    color = palette.textMuted,
                                    fontSize = metrics.microSp
                                )
                            }
                            if (isSelected) {
                                VectorIcon("CHECK", palette.accent, Modifier.size(metrics.iconSm))
                            }
                        }
                    }
                }

                // 2. Exact Adaptive Server Variants (when HLS/DASH manifest exposes multiple tracks)
                if (detectedTracks.size > 1) {
                    SettingSectionLabel("Server Adaptive Variants", palette)
                    Column(verticalArrangement = Arrangement.spacedBy(metrics.gapSm)) {
                        detectedTracks.forEach { tr ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .tvGlassFocusable(palette = palette, isSelected = tr.isSelected, cornerRadius = metrics.radiusMd) {
                                        onSelectExactTrack(tr)
                                    }
                                    .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = tr.label,
                                    color = if (tr.isSelected) palette.accent else Color.White,
                                    fontSize = metrics.bodySp,
                                    fontWeight = if (tr.isSelected) FontWeight.Bold else FontWeight.Medium
                                )
                                if (tr.isSelected) {
                                    Text("ACTIVE", color = palette.accent, fontSize = metrics.microSp, fontWeight = FontWeight.ExtraBold)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    if (anchorRegistry != null) {
        AnchoredRollUpPopover(
            visible = visible,
            registry = anchorRegistry,
            anchorKey = anchorKey,
            width = metrics.drawerWidthMedium,
            palette = palette,
            defaultHorizontalBias = 0.62f,
            onDismiss = onClose
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(metrics.gapSm),
                content = sheetBody
            )
        }
    } else if (visible) {
        Column(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = metrics.padH, bottom = metrics.pctH(0.18f, min = metrics.scaledDp(84f)))
                .width(metrics.drawerWidthMedium)
                .heightIn(max = metrics.pctH(0.66f, max = metrics.dialogMaxHeight))
                .clip(RoundedCornerShape(metrics.radiusXl))
                .background(palette.cardSurfaceBase.copy(alpha = 0.96f))
                .tvModalSurface(onDismiss = onClose, lockFocusExit = true)
                .padding(metrics.gapLg),
            verticalArrangement = Arrangement.spacedBy(metrics.gapMd),
            content = sheetBody
        )
    }
}

