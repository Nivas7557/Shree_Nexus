package tv.shree.nexus.ui.components

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.media.AudioManager
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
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
import androidx.compose.foundation.clickable
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.delay
import tv.shree.nexus.engine.ActiveDownloadProgress
import tv.shree.nexus.engine.NexusFormatters
import tv.shree.nexus.engine.StreamDownloadManager
import tv.shree.nexus.model.AiEnhanceMode
import tv.shree.nexus.model.AudioEnhanceMode
import tv.shree.nexus.model.BufferProfile
import tv.shree.nexus.model.DecoderPriority
import tv.shree.nexus.model.DownloadValidity
import tv.shree.nexus.model.DownloadedStreamRecord
import tv.shree.nexus.model.NexusSettingsState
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
    AUDIO_ENHANCE
}

// Secondary cascading side-by-side sub-panel opened directly next to Playback Tools
private enum class ToolsSubPanel {
    NONE,
    SPEED,
    ASPECT,
    BRIGHTNESS,
    DOWNLOAD,
    PLAYER_SETTINGS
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
    onUpdateDownloadValidity: (String, DownloadValidity) -> Unit,
    onDeleteDownload: (String) -> Unit,
    onCycleAspect: () -> Unit,
    onCycleSpeed: () -> Unit,
    onSelectAspect: ((String) -> Unit)? = null,
    onSelectSpeed: ((Float) -> Unit)? = null,
    onToggleFullscreen: () -> Unit,
    onStopAndExit: () -> Unit,
    onBackToLibrary: () -> Unit,
    onOsdVisibilityChanged: (Boolean) -> Unit,
    qualityVariants: List<VideoQualityVariant> = emptyList(),
    activeVariantUrl: String = "",
    onSelectVariant: ((VideoQualityVariant) -> Unit)? = null
) {
    val context = LocalContext.current
    val hostActivity = remember(context) { context.findHostActivity() }
    val audioManager = remember(context) {
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    }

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
    val enhancePillRequester = remember { FocusRequester() }
    val audioEnhancePillRequester = remember { FocusRequester() }
    val downloadPillRequester = remember { FocusRequester() }
    val qualityPillRequester = remember { FocusRequester() }
    val audioPillRequester = remember { FocusRequester() }
    val subtitlePillRequester = remember { FocusRequester() }
    val playerSettingsPillRequester = remember { FocusRequester() }
    val miniQualityRequester = remember { FocusRequester() }
    val miniDownloadRequester = remember { FocusRequester() }
    val miniSettingsRequester = remember { FocusRequester() }
    var activeAnchorKey by remember { mutableStateOf("tools") }
    var lastTriggerRequester by remember { mutableStateOf<FocusRequester?>(null) }

    val overlayIdleFocus = isFullscreen && !osdVisible && panelMode == OverlayPanelMode.NONE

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

    // Step back cleanly: first pop any open side-by-side Tools sub-panel, then dismiss the primary popover
    fun stepBackPanel() {
        if (panelMode == OverlayPanelMode.MORE_TOOLS && activeToolsSubPanel != ToolsSubPanel.NONE) {
            activeToolsSubPanel = ToolsSubPanel.NONE
        } else {
            activeToolsSubPanel = ToolsSubPanel.NONE
            panelMode = OverlayPanelMode.NONE
        }
        touchOsd()
    }

    // Intercept hardware Back whenever an in-player sheet/drawer is open (both Fullscreen and Mini-Mode)
    BackHandler(enabled = panelMode != OverlayPanelMode.NONE) {
        stepBackPanel()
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

    // Auto-hide fullscreen OSD after 3.8 seconds of inactivity while playing (never hide while a panel is open)
    LaunchedEffect(isFullscreen, osdVisible, lastInteractionMs, isPlaying, panelMode) {
        if (isFullscreen && osdVisible && isPlaying && panelMode == OverlayPanelMode.NONE) {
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

    // Extract all supported audio or subtitle tracks safely from the current ExoPlayer MediaItem
    fun collectTracks(trackType: Int): List<SelectableTrack> {
        val out = mutableListOf<SelectableTrack>()
        runCatching {
            val groups = player.currentTracks.groups
            groups.forEachIndexed { gIdx, group ->
                if (group.type == trackType) {
                    for (tIdx in 0 until group.length) {
                        if (group.isTrackSupported(tIdx)) {
                            val fmt = group.getTrackFormat(tIdx)
                            val lang = fmt.language?.uppercase() ?: "UND"
                            val labelPart = fmt.label?.takeIf { it.isNotBlank() }
                            val channels = if (trackType == C.TRACK_TYPE_AUDIO && fmt.channelCount > 0) " • ${fmt.channelCount}ch" else ""
                            val name = if (labelPart != null) "$labelPart ($lang)$channels" else "Track ${out.size + 1} ($lang)$channels"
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
        runCatching {
            val targetGroup = player.currentTracks.groups.getOrNull(groupIndex) ?: return
            val params = player.trackSelectionParameters
                .buildUpon()
                .setTrackTypeDisabled(trackType, false)
                .setOverrideForType(TrackSelectionOverride(targetGroup.mediaTrackGroup, trackIndex))
                .build()
            player.trackSelectionParameters = params
        }
        panelMode = OverlayPanelMode.NONE
        touchOsd()
    }

    // Turn off all subtitle rendering safely in ExoPlayer
    fun disableSubtitles() {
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
                // Universal Android TV hardware remote media keys (work whether OSD is shown or hidden)
                when (event.key) {
                    Key.MediaPlayPause -> {
                        runCatching { if (player.isPlaying) player.pause() else player.play() }
                        touchOsd()
                        return@onPreviewKeyEvent true
                    }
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
                    Key.MediaRewind -> {
                        runCatching {
                            val target = (player.currentPosition - seekStepMs).coerceAtLeast(0L)
                            player.seekTo(target)
                            hudToast = "-${settings.seekStepSec}s  •  ${formatTime(target)}"
                        }
                        return@onPreviewKeyEvent true
                    }
                    Key.MediaFastForward -> {
                        runCatching {
                            val target = (player.currentPosition + seekStepMs).coerceAtMost(duration)
                            player.seekTo(target)
                            hudToast = "+${settings.seekStepSec}s  •  ${formatTime(target)}"
                        }
                        return@onPreviewKeyEvent true
                    }
                    else -> Unit
                }
                if (isFullscreen && !osdVisible && panelMode == OverlayPanelMode.NONE) {
                    when (event.key) {
                        Key.DirectionLeft -> {
                            runCatching {
                                val target = (player.currentPosition - seekStepMs).coerceAtLeast(0L)
                                player.seekTo(target)
                                hudToast = "-${settings.seekStepSec}s  •  ${formatTime(target)}"
                            }
                            true
                        }
                        Key.DirectionRight -> {
                            runCatching {
                                val target = (player.currentPosition + seekStepMs).coerceAtMost(duration)
                                player.seekTo(target)
                                hudToast = "+${settings.seekStepSec}s  •  ${formatTime(target)}"
                            }
                            true
                        }
                        Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                            runCatching { if (player.isPlaying) player.pause() else player.play() }
                            touchOsd()
                            true
                        }
                        Key.DirectionUp, Key.DirectionDown -> {
                            touchOsd()
                            true
                        }
                        else -> false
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
                .then(if (overlayIdleFocus) Modifier.focusable() else Modifier)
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
                    .padding(start = 28.dp)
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
                    .padding(end = 28.dp)
            )
        }

        // Sleek Center Floating HUD Toast (lifts cleanly above center transport stage while fullscreen OSD is open)
        if ((isBuffering || hudToast != null) && gestureBrightnessHud == null && gestureVolumeHud == null) {
            val liftAboveCenterTransport = isFullscreen && osdVisible && !isLocked && panelMode == OverlayPanelMode.NONE
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(bottom = if (liftAboveCenterTransport) 138.dp else 0.dp)
                    .background(Color(0xB8030A09), RoundedCornerShape(24.dp))
                    .border(0.8.dp, palette.accent.copy(alpha = 0.52f), RoundedCornerShape(24.dp))
                    .padding(horizontal = 20.dp, vertical = 9.dp)
            ) {
                Text(
                    text = hudToast ?: "Buffering...",
                    color = palette.accent,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        if (!isFullscreen) {
            val metrics = LocalNexusMetrics.current
            // NORMAL MODE (Inside Right Pane): Clean top title + slim progress + crisp controls (including Download for streams)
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
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "${formatTime(currentPos)} / ${formatTime(duration)}",
                        color = Color(0xCCFFFFFF),
                        fontSize = 11.sp
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xD9000000))))
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Scrub bar + crisp tabular Elapsed / Buffered / Remaining-Total readout
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Media3SeekBar(
                        positionMs = currentPos,
                        durationMs = duration,
                        bufferedMs = bufferedPos,
                        palette = palette,
                        stepSec = settings.seekStepSec,
                        seekBarFocusRequester = seekBarRequester,
                        modifier = Modifier.fillMaxWidth(),
                        onSeekTo = { target -> player.seekTo(target) },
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
                            .padding(horizontal = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = formatTime(displayedPos),
                            color = if (scrubPreviewPos != null) palette.accent else Color.White,
                            fontSize = 11.5.sp,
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
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Medium,
                                style = TextStyle(fontFeatureSettings = "tnum")
                            )
                        }
                        Text(
                            text = if (showRemainingTime) "-${formatTime(remainingMs)}" else formatTime(duration),
                            color = if (scrubPreviewPos != null) palette.accent else Color(0xCCFFFFFF),
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            style = TextStyle(fontFeatureSettings = "tnum"),
                            modifier = Modifier
                                .tvSkipFocus()
                                .clip(RoundedCornerShape(6.dp))
                                .pointerInput(Unit) {
                                    detectTapGestures { showRemainingTime = !showRemainingTime }
                                }
                                .padding(horizontal = 4.dp, vertical = 1.dp)
                        )
                    }
                }
                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                    val useScrollMiniBar = maxWidth < 600.dp
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(if (useScrollMiniBar) Modifier.horizontalScroll(rememberScrollState()) else Modifier),
                        horizontalArrangement = if (useScrollMiniBar) Arrangement.spacedBy(8.dp) else Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        NormalControlPill("BACK", "Back", palette.accent) { onBackToLibrary() }
                        HeroPlayPauseButton(
                            isPlaying = isPlaying,
                            isBuffering = isBuffering,
                            accentColor = palette.accent,
                            sizeDp = if (isLeanbackMode) 50 else 46,
                            modifier = Modifier.focusRequester(playPauseRequester)
                        ) {
                            if (player.isPlaying) player.pause() else player.play()
                        }
                        if (isNetworkStream) {
                            val activeQ = StreamQualityController.activeResolutionBadge(player, settings.streamQualityCap)
                            NormalControlPill(
                                icon = "SLIDERS",
                                label = activeQ,
                                accentColor = palette.accent,
                                modifier = Modifier
                                    .focusRequester(miniQualityRequester)
                                    .popoverAnchorTarget(anchorRegistry, "mini_quality")
                            ) {
                                toggleAnchoredPanel(OverlayPanelMode.QUALITY, "mini_quality", miniQualityRequester)
                            }
                        }
                        if (isDownloadableStream || downloadedRecord != null) {
                            val dlLabel = when {
                                activeDownload != null && activeDownload.errorMessage == null -> "${(activeDownload.fraction * 100).roundToInt()}%"
                                downloadedRecord != null -> "Saved"
                                else -> "Download"
                            }
                            NormalControlPill(
                                icon = if (downloadedRecord != null) "CHECK" else "DOWNLOAD",
                                label = dlLabel,
                                accentColor = palette.accent,
                                modifier = Modifier
                                    .focusRequester(miniDownloadRequester)
                                    .popoverAnchorTarget(anchorRegistry, "mini_download")
                            ) {
                                toggleAnchoredPanel(OverlayPanelMode.DOWNLOAD, "mini_download", miniDownloadRequester)
                            }
                        }
                        // Player Settings rolls up directly above Settings pill in Mini-View
                        NormalControlPill(
                            icon = "GEAR",
                            label = "Settings",
                            accentColor = palette.accent,
                            modifier = Modifier
                                .focusRequester(miniSettingsRequester)
                                .popoverAnchorTarget(anchorRegistry, "mini_settings")
                        ) {
                            toggleAnchoredPanel(OverlayPanelMode.PLAYER_SETTINGS, "mini_settings", miniSettingsRequester)
                        }
                        NormalControlPill("STOP", "Stop", palette.danger) { onStopAndExit() }
                        NormalControlPill("FULLSCREEN", "Fullscreen", palette.accent) { onToggleFullscreen() }
                    }
                }
            }
        } else {
            // FULLSCREEN CINEMA MODE:
            // Direct conditional mount (zero full-screen offscreen alpha layer over hardware SurfaceView -> zero jitter!)
            if (osdVisible) {
                if (isLocked) {
                    TvModalFocusAnchor(
                        focusRequester = unlockRequester,
                        enabled = isFullscreen && osdVisible && isLocked,
                        keys = arrayOf(osdVisible, isLocked)
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .tvFocusTrap(enabled = true)
                            .padding(24.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .focusRequester(unlockRequester)
                                .cinemaCircleFocusable(palette.accent, isActive = true) {
                                    isLocked = false
                                    touchOsd()
                                }
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            VectorIcon("LOCK", palette.accent, Modifier.size(17.dp))
                            Text("Unlock Screen", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .tvFocusTrap(
                                enabled = panelMode == OverlayPanelMode.NONE,
                                onDismiss = if (panelMode == OverlayPanelMode.NONE) {
                                    { osdVisible = false }
                                } else {
                                    null
                                }
                            )
                    ) {
                        // TOP BAR: STRICTLY Back Button + File Name ONLY
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .align(Alignment.TopCenter)
                                .background(Brush.verticalGradient(listOf(Color(0xB3000000), Color.Transparent)))
                                .padding(horizontal = 24.dp, vertical = 18.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .focusProperties { down = playPauseRequester }
                                    .cinemaCircleFocusable(palette.accent) { onBackToLibrary() },
                                contentAlignment = Alignment.Center
                            ) {
                                VectorIcon("BACK", Color.White, Modifier.size(18.dp))
                            }
                            Text(
                                text = title,
                                color = Color.White,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Medium,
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
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(Color(0x55000000))
                                        .border(0.7.dp, palette.accent.copy(alpha = 0.5f), RoundedCornerShape(6.dp))
                                        .padding(horizontal = 8.dp, vertical = 3.dp)
                                ) {
                                    Text(
                                        text = resTag,
                                        color = palette.accent,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }

                        // CENTER CINEMA TRANSPORT STAGE: Airy frameless Rewind / Hero Play-Pause / Forward on OSD wake
                        if (panelMode == OverlayPanelMode.NONE) {
                            TvModalFocusAnchor(
                                focusRequester = playPauseRequester,
                                enabled = isFullscreen && osdVisible && !isLocked && panelMode == OverlayPanelMode.NONE,
                                keys = arrayOf(isFullscreen, osdVisible, isLocked, panelMode)
                            )
                            Row(
                                modifier = Modifier.align(Alignment.Center),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(if (isLeanbackMode) 42.dp else 34.dp)
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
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
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }

                                HeroPlayPauseButton(
                                    isPlaying = isPlaying,
                                    isBuffering = isBuffering,
                                    accentColor = palette.accent,
                                    sizeDp = if (isLeanbackMode) 74 else 64,
                                    modifier = Modifier
                                        .padding(bottom = 18.dp)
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
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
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
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }

                        // BOTTOM CINEMA DECK: Ultra-Slim Seekbar + Airy 5-Pill Primary Cinema Bar
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .align(Alignment.BottomCenter)
                                .background(
                                    Brush.verticalGradient(
                                        listOf(Color.Transparent, Color(0x9E000000), Color(0xEA000000))
                                    )
                                )
                                .padding(horizontal = 28.dp, vertical = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            // Row 1: Accelerated D-Pad & Touch Media3 Scrub Bar with Live Elapsed / Buffered / Remaining Readout
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.Bottom,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Text(
                                        text = formatTime(displayedPos),
                                        color = if (scrubPreviewPos != null) palette.accent else Color.White,
                                        fontSize = if (isLeanbackMode) 14.sp else 12.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        style = TextStyle(fontFeatureSettings = "tnum"),
                                        modifier = Modifier.padding(bottom = 8.dp)
                                    )
                                    Media3SeekBar(
                                        positionMs = currentPos,
                                        durationMs = duration,
                                        bufferedMs = bufferedPos,
                                        palette = palette,
                                        stepSec = settings.seekStepSec,
                                        seekBarFocusRequester = seekBarRequester,
                                        upFocusRequester = playPauseRequester,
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
                                        fontSize = if (isLeanbackMode) 14.sp else 12.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        style = TextStyle(fontFeatureSettings = "tnum"),
                                        modifier = Modifier
                                            .tvSkipFocus()
                                            .padding(bottom = 8.dp)
                                            .clip(RoundedCornerShape(6.dp))
                                            .pointerInput(Unit) {
                                                detectTapGestures {
                                                    touchOsd()
                                                    showRemainingTime = !showRemainingTime
                                                }
                                            }
                                            .padding(horizontal = 4.dp, vertical = 1.dp)
                                    )
                                }

                                // Subtle timeline telemetry bar: Total duration + buffered ahead status + Leanback D-Pad hint
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 6.dp),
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
                                        fontSize = if (isLeanbackMode) 11.sp else 10.sp,
                                        fontWeight = FontWeight.Medium,
                                        style = TextStyle(fontFeatureSettings = "tnum")
                                    )
                                    if (isLeanbackMode && settings.leanbackShowRemoteHints) {
                                        Text(
                                            text = "▲ Center Controls  •  ◄► Seek ${settings.seekStepSec}s  •  OK Play/Pause  •  Back Exit",
                                            color = palette.accent.copy(alpha = 0.88f),
                                            fontSize = 10.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }

                            // Row 2: Responsive Full-Width Cinema Bar with floating mode badges above Video Enhancement & Audio Enhancer
                            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                                val useScrollCinemaBar = maxWidth < 940.dp
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .then(if (useScrollCinemaBar) Modifier.horizontalScroll(rememberScrollState()) else Modifier),
                                    verticalAlignment = Alignment.Bottom,
                                    horizontalArrangement = if (useScrollCinemaBar) Arrangement.spacedBy(8.dp) else Arrangement.SpaceBetween
                                ) {
                                    // 1. Left-most: Lock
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

                                    // 2. Tools (opens cascading side-by-side Speed, Aspect, Brightness, Download & Settings sub-panels)
                                    val toolsLabel = if (speedLabel != "1.0x" && speedLabel != "1x") "Tools • $speedLabel" else "Tools"
                                    CinemaActionPill(
                                        icon = "SLIDERS",
                                        label = toolsLabel,
                                        accentColor = palette.accent,
                                        isActive = panelMode == OverlayPanelMode.MORE_TOOLS ||
                                            panelMode == OverlayPanelMode.BRIGHTNESS,
                                        modifier = Modifier
                                            .focusRequester(toolsPillRequester)
                                            .popoverAnchorTarget(anchorRegistry, "tools")
                                    ) {
                                        toggleAnchoredPanel(OverlayPanelMode.MORE_TOOLS, "tools", toolsPillRequester)
                                    }

                                    // 3. Video Enhancement with glowing floating badge above showing the currently selected mode
                                    val aiMode = settings.effectiveAiEnhanceMode
                                    val isAiOn = aiMode != AiEnhanceMode.OFF
                                    FloatingBadgeCinemaPill(
                                        badgeText = aiMode.shortLabel,
                                        badgeActive = isAiOn,
                                        icon = "SPARKLE",
                                        label = "Video Enhancement",
                                        accentColor = palette.accent,
                                        isActive = isAiOn || panelMode == OverlayPanelMode.AI_ENHANCE,
                                        modifier = Modifier
                                            .focusRequester(enhancePillRequester)
                                            .popoverAnchorTarget(anchorRegistry, "enhance")
                                    ) {
                                        toggleAnchoredPanel(OverlayPanelMode.AI_ENHANCE, "enhance", enhancePillRequester)
                                    }

                                    // 4. Dedicated Audio Enhancer right next to Video Enhancement with floating DSP mode badge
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
                                        label = "Audio Enhancer",
                                        accentColor = palette.accent,
                                        isActive = isAudioDspOn || panelMode == OverlayPanelMode.AUDIO_ENHANCE,
                                        modifier = Modifier
                                            .focusRequester(audioEnhancePillRequester)
                                            .popoverAnchorTarget(anchorRegistry, "audio_enhance")
                                    ) {
                                        toggleAnchoredPanel(OverlayPanelMode.AUDIO_ENHANCE, "audio_enhance", audioEnhancePillRequester)
                                    }

                                    // 5. Download (for streams / saved offline copies) -> rolls up above Download pill
                                    if (isDownloadableStream || downloadedRecord != null) {
                                        val dl = activeDownload
                                        val isDownloading = dl != null && dl.errorMessage == null
                                        val dlLabel = when {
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

                                    // 6. Quality (for network streams) -> rolls up directly above Quality pill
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

                                    // 7. Audio Tracks (explicitly named so it never confuses with Audio Enhancer)
                                    CinemaActionPill(
                                        icon = "AUDIO_TRACK",
                                        label = "Audio Tracks",
                                        accentColor = palette.accent,
                                        isActive = panelMode == OverlayPanelMode.AUDIO,
                                        modifier = Modifier
                                            .focusRequester(audioPillRequester)
                                            .popoverAnchorTarget(anchorRegistry, "audio")
                                    ) {
                                        toggleAnchoredPanel(OverlayPanelMode.AUDIO, "audio", audioPillRequester)
                                    }

                                    // 8. Subtitles -> rolls up directly above Subtitles pill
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

                                    // 9. Dedicated Player Settings Gear Icon Button right on the bottom bar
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

                                    // 10. Right-most: Exit Fullscreen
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
        if (panelMode != OverlayPanelMode.NONE) {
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

        // ANCHORED ROLL-UP QUICK TOOLS MENU with CASCADING SIDE-BY-SIDE SUB-PANELS (uses open right-hand canvas cleanly!)
        val toolsMetrics = LocalNexusMetrics.current
        val subPanelWidth = when (activeToolsSubPanel) {
            ToolsSubPanel.SPEED, ToolsSubPanel.ASPECT -> 228.dp
            else -> 312.dp
        }
        AnchoredRollUpPopover(
            visible = isFullscreen && !isLocked && panelMode == OverlayPanelMode.MORE_TOOLS,
            registry = anchorRegistry,
            anchorKey = "tools",
            width = toolsMetrics.drawerWidthMedium,
            palette = palette,
            defaultHorizontalBias = 0.18f,
            onDismiss = { stepBackPanel() },
            secondaryVisible = activeToolsSubPanel != ToolsSubPanel.NONE,
            secondaryWidth = subPanelWidth,
            secondaryContent = {
                val closeAll: () -> Unit = {
                    activeToolsSubPanel = ToolsSubPanel.NONE
                    panelMode = OverlayPanelMode.NONE
                    touchOsd()
                }
                val backToTools: () -> Unit = {
                    activeToolsSubPanel = ToolsSubPanel.NONE
                    touchOsd()
                }
                when (activeToolsSubPanel) {
                    ToolsSubPanel.SPEED -> {
                        val speedFocus = remember { FocusRequester() }
                        TvModalFocusAnchor(focusRequester = speedFocus, enabled = true, keys = arrayOf("toolsSpeed"))
                        val speedOptions = remember { listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f) }
                        SheetHeader(
                            title = "Playback Speed",
                            palette = palette,
                            closeFocusRequester = speedFocus,
                            onBack = backToTools,
                            onClose = closeAll
                        )
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f, fill = false)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            speedOptions.forEach { spd ->
                                val label = "${spd}x"
                                val selected = speedLabel.equals(label, ignoreCase = true) ||
                                    (spd == 1.0f && speedLabel == "1x")
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .tvGlassFocusable(palette = palette, isSelected = selected, cornerRadius = 9.dp) {
                                            touchOsd()
                                            if (onSelectSpeed != null) {
                                                onSelectSpeed(spd)
                                            } else {
                                                runCatching { player.setPlaybackSpeed(spd) }
                                                onCycleSpeed()
                                            }
                                            hudToast = "Playback Speed: $label"
                                        }
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = if (spd == 1.0f) "1.0x (Normal)" else label,
                                        color = if (selected) palette.accent else Color.White,
                                        fontSize = 12.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                    )
                                    if (selected) {
                                        VectorIcon("CHECK", palette.accent, Modifier.size(14.dp))
                                    }
                                }
                            }
                        }
                    }

                    ToolsSubPanel.ASPECT -> {
                        val aspectFocus = remember { FocusRequester() }
                        TvModalFocusAnchor(focusRequester = aspectFocus, enabled = true, keys = arrayOf("toolsAspect"))
                        val aspectOptions = remember {
                            listOf(
                                "Fit" to "Original aspect ratio with zero cropping",
                                "Fill" to "Stretch video to fill full display",
                                "Zoom" to "Cinema zoom crop to remove black bars"
                            )
                        }
                        SheetHeader(
                            title = "Aspect Ratio",
                            palette = palette,
                            closeFocusRequester = aspectFocus,
                            onBack = backToTools,
                            onClose = closeAll
                        )
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f, fill = false)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            aspectOptions.forEach { (label, desc) ->
                                val selected = aspectLabel.equals(label, ignoreCase = true)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .tvGlassFocusable(palette = palette, isSelected = selected, cornerRadius = 10.dp) {
                                            touchOsd()
                                            if (onSelectAspect != null) {
                                                onSelectAspect(label)
                                            } else {
                                                onCycleAspect()
                                            }
                                            hudToast = "Aspect Ratio: $label"
                                        }
                                        .padding(horizontal = 12.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = label,
                                            color = if (selected) palette.accent else Color.White,
                                            fontSize = 12.sp,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold
                                        )
                                        Text(
                                            text = desc,
                                            color = palette.textMuted,
                                            fontSize = 9.5.sp,
                                            maxLines = 2
                                        )
                                    }
                                    if (selected) {
                                        VectorIcon("CHECK", palette.accent, Modifier.size(14.dp))
                                    }
                                }
                            }
                        }
                    }

                    ToolsSubPanel.BRIGHTNESS -> {
                        BrightnessControlContent(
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
                            onBack = backToTools,
                            onClose = closeAll
                        )
                    }

                    ToolsSubPanel.DOWNLOAD -> {
                        StreamDownloadValidityContent(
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
                            onUpdateValidity = { recId, next ->
                                onUpdateDownloadValidity(recId, next)
                                hudToast = "Validity Updated: ${next.label}"
                            },
                            onDeleteDownload = { recId ->
                                onDeleteDownload(recId)
                                hudToast = "Offline Copy Deleted"
                            },
                            onBack = backToTools,
                            onClose = closeAll
                        )
                    }

                    ToolsSubPanel.PLAYER_SETTINGS -> {
                        PlayerSettingsContent(
                            settings = settings,
                            palette = palette,
                            onUpdateSettings = { updated ->
                                touchOsd()
                                latestOnUpdateSettings(updated)
                                hudToast = "Player Settings Applied"
                            },
                            onBack = backToTools,
                            onClose = closeAll
                        )
                    }

                    ToolsSubPanel.NONE -> Unit
                }
            }
        ) {
            val toolsFocusRequester = remember { FocusRequester() }
            TvModalFocusAnchor(
                focusRequester = toolsFocusRequester,
                enabled = activeToolsSubPanel == ToolsSubPanel.NONE,
                keys = arrayOf("moreTools", activeToolsSubPanel)
            )
            val brightnessTag = when {
                manualBrightness < 0f -> "Auto"
                manualBrightness >= 0.99f -> "MAX 100%"
                else -> "${(manualBrightness * 100f).roundToInt()}%"
            }
            // Keep SheetHeader fixed at top while tool rows scroll cleanly underneath
            SheetHeader(
                title = "Playback Tools",
                palette = palette,
                closeFocusRequester = toolsFocusRequester,
                onClose = {
                    activeToolsSubPanel = ToolsSubPanel.NONE
                    panelMode = OverlayPanelMode.NONE
                }
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(toolsMetrics.gapSm)
            ) {
                QuickToolRow(
                    icon = "PLAY",
                    title = "Playback Speed",
                    value = "$speedLabel ›",
                    accentColor = palette.accent,
                    palette = palette,
                    isSelected = activeToolsSubPanel == ToolsSubPanel.SPEED
                ) {
                    touchOsd()
                    activeToolsSubPanel = if (activeToolsSubPanel == ToolsSubPanel.SPEED) ToolsSubPanel.NONE else ToolsSubPanel.SPEED
                }

                QuickToolRow(
                    icon = "FULLSCREEN",
                    title = "Aspect Ratio",
                    value = "$aspectLabel ›",
                    accentColor = palette.accent,
                    palette = palette,
                    isSelected = activeToolsSubPanel == ToolsSubPanel.ASPECT
                ) {
                    touchOsd()
                    activeToolsSubPanel = if (activeToolsSubPanel == ToolsSubPanel.ASPECT) ToolsSubPanel.NONE else ToolsSubPanel.ASPECT
                }

                QuickToolRow(
                    icon = "BRIGHTNESS",
                    title = "Screen Brightness",
                    value = "$brightnessTag ›",
                    accentColor = if (manualBrightness >= 0.99f) Color(0xFFF5D687) else palette.accent,
                    palette = palette,
                    isSelected = activeToolsSubPanel == ToolsSubPanel.BRIGHTNESS
                ) {
                    touchOsd()
                    activeToolsSubPanel = if (activeToolsSubPanel == ToolsSubPanel.BRIGHTNESS) ToolsSubPanel.NONE else ToolsSubPanel.BRIGHTNESS
                }

                if (isDownloadableStream || downloadedRecord != null) {
                    val dlStatus = when {
                        activeDownload != null && activeDownload.errorMessage == null -> "${(activeDownload.fraction * 100).roundToInt()}%"
                        downloadedRecord != null -> "Saved"
                        else -> "Save"
                    }
                    QuickToolRow(
                        icon = if (downloadedRecord != null) "CHECK" else "DOWNLOAD",
                        title = "Offline Download",
                        value = "$dlStatus ›",
                        accentColor = palette.accent,
                        palette = palette,
                        isSelected = activeToolsSubPanel == ToolsSubPanel.DOWNLOAD
                    ) {
                        touchOsd()
                        activeToolsSubPanel = if (activeToolsSubPanel == ToolsSubPanel.DOWNLOAD) ToolsSubPanel.NONE else ToolsSubPanel.DOWNLOAD
                    }
                }

                QuickToolRow(
                    icon = "LOCK",
                    title = "Lock Screen",
                    value = "Touch & Keys",
                    accentColor = palette.accent,
                    palette = palette
                ) {
                    isLocked = true
                    activeToolsSubPanel = ToolsSubPanel.NONE
                    panelMode = OverlayPanelMode.NONE
                    touchOsd()
                }

                QuickToolRow(
                    icon = "GEAR",
                    title = "Player Settings",
                    value = "Decoder • Buffer ›",
                    accentColor = palette.accent,
                    palette = palette,
                    isSelected = activeToolsSubPanel == ToolsSubPanel.PLAYER_SETTINGS
                ) {
                    touchOsd()
                    activeToolsSubPanel = if (activeToolsSubPanel == ToolsSubPanel.PLAYER_SETTINGS) ToolsSubPanel.NONE else ToolsSubPanel.PLAYER_SETTINGS
                }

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
            visible = isFullscreen && !isLocked && panelMode == OverlayPanelMode.AI_ENHANCE,
            registry = anchorRegistry,
            anchorKey = "enhance",
            width = toolsMetrics.drawerWidthMedium.coerceAtLeast(324.dp),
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
            visible = isFullscreen && !isLocked && panelMode == OverlayPanelMode.AUDIO_ENHANCE,
            registry = anchorRegistry,
            anchorKey = "audio_enhance",
            width = toolsMetrics.drawerWidthMedium.coerceAtLeast(324.dp),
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

        // ANCHORED ROLL-UP AUDIO / SUBTITLE TRACK SELECTOR (Rolls up directly above Audio or Subtitles pill)
        val isTrackPanelOpen = isFullscreen && !isLocked && (panelMode == OverlayPanelMode.AUDIO || panelMode == OverlayPanelMode.SUBTITLE)
        val isAudioPanel = panelMode == OverlayPanelMode.AUDIO
        val trackMetrics = LocalNexusMetrics.current
        AnchoredRollUpPopover(
            visible = isTrackPanelOpen,
            registry = anchorRegistry,
            anchorKey = if (isAudioPanel) "audio" else "subtitle",
            width = trackMetrics.drawerWidthNarrow,
            palette = palette,
            defaultHorizontalBias = if (isAudioPanel) 0.72f else 0.84f,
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
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(trackMetrics.gapSm)
            ) {
                SheetHeader(
                    title = if (isAudioPanel) "Audio Tracks" else "Subtitles (CC)",
                    palette = palette,
                    closeFocusRequester = trackFocusRequester,
                    onClose = { panelMode = OverlayPanelMode.NONE }
                )

                if (!isAudioPanel) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .tvGlassFocusable(palette = palette, cornerRadius = 9.dp) {
                                disableSubtitles()
                            }
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Text("Disable Subtitles", color = palette.textSecondary, fontSize = 12.sp)
                    }
                }

                if (tracks.isEmpty()) {
                    Text(
                        text = if (isAudioPanel) "Single default audio stream" else "No embedded subtitles found",
                        color = palette.textMuted,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.heightIn(max = 210.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(
                            items = tracks,
                            key = { tr -> "${tr.groupIndex}_${tr.trackIndex}_${tr.label}" }
                        ) { tr ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .tvGlassFocusable(
                                        palette = palette,
                                        isSelected = tr.isSelected,
                                        cornerRadius = 9.dp
                                    ) {
                                        selectTrack(
                                            if (isAudioPanel) C.TRACK_TYPE_AUDIO else C.TRACK_TYPE_TEXT,
                                            tr.groupIndex,
                                            tr.trackIndex
                                        )
                                    }
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = tr.label,
                                    color = if (tr.isSelected) palette.accent else Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = if (tr.isSelected) FontWeight.Bold else FontWeight.Normal,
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
            palette = palette,
            onUpdateSettings = { updated ->
                touchOsd()
                latestOnUpdateSettings(updated)
                hudToast = "Player Settings Applied"
            },
            onClose = { panelMode = OverlayPanelMode.NONE }
        )

        // ANCHORED ROLL-UP DOWNLOAD & VALIDITY SHEET (Rolls up directly above Download or Tools pill)
        if (panelMode == OverlayPanelMode.DOWNLOAD) {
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
    Column(
        modifier = modifier
            .width(64.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(Color(0xC406100F))
            .border(0.8.dp, accentColor.copy(alpha = 0.45f), RoundedCornerShape(18.dp))
            .padding(vertical = 12.dp, horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        VectorIcon(icon, accentColor, Modifier.size(18.dp))
        Box(
            modifier = Modifier
                .width(7.dp)
                .height(104.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(Color(0x33FFFFFF)),
            contentAlignment = Alignment.BottomCenter
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(fraction.coerceIn(0.03f, 1f))
                    .clip(RoundedCornerShape(4.dp))
                    .background(accentColor)
            )
        }
        Text(
            text = label,
            color = Color.White,
            fontSize = 10.sp,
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
            fontSize = 10.sp
        )
        // Fine step adjustment bar (-10% / Progress / +10%)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .tvGlassFocusable(palette = palette, cornerRadius = 8.dp) {
                        val base = if (currentBrightness < 0f) 0.5f else currentBrightness
                        onSelectBrightness((base - 0.1f).coerceAtLeast(0.05f))
                    },
                contentAlignment = Alignment.Center
            ) {
                Text("-", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
            LinearProgressIndicator(
                progress = { if (currentBrightness < 0f) 0.5f else currentBrightness.coerceIn(0.03f, 1f) },
                color = if (currentBrightness >= 0.99f) Color(0xFFF5D687) else palette.accent,
                trackColor = Color(0x28FFFFFF),
                modifier = Modifier
                    .weight(1f)
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
            )
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .tvGlassFocusable(palette = palette, cornerRadius = 8.dp) {
                        val base = if (currentBrightness < 0f) 0.5f else currentBrightness
                        onSelectBrightness((base + 0.1f).coerceAtMost(1.0f))
                    },
                contentAlignment = Alignment.Center
            ) {
                Text("+", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            }
        }
        // Quick presets including 1-tap MAX 100%
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            levels.forEach { (value, label) ->
                val isSelected = if (value < 0f) currentBrightness < 0f else kotlin.math.abs(currentBrightness - value) < 0.04f
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .tvGlassFocusable(palette = palette, isSelected = isSelected, cornerRadius = 8.dp) {
                            onSelectBrightness(value)
                        }
                        .padding(vertical = 7.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        color = if (isSelected) palette.accent else Color.White,
                        fontSize = 10.sp,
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

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .weight(1f, fill = false)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Buffer Profile Presets
        SettingSectionLabel("Buffer Preset (Stream Stability)", palette)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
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
        SettingSectionLabel("Min Buffer Time (${settings.minBufferSec}s)", palette)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(10, 15, 30, 60).forEach { sec ->
                OptionChip("${sec}s", settings.minBufferSec == sec, palette, Modifier.weight(1f)) {
                    val safeMax = settings.maxBufferSec.coerceAtLeast(sec + 15)
                    onUpdateSettings(settings.copy(minBufferSec = sec, maxBufferSec = safeMax))
                }
            }
        }

        // 3. Max Buffer Duration
        SettingSectionLabel("Max Buffer Time (${settings.maxBufferSec}s)", palette)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(30, 50, 120, 240).forEach { sec ->
                OptionChip("${sec}s", settings.maxBufferSec == sec, palette, Modifier.weight(1f)) {
                    val safeMin = settings.minBufferSec.coerceAtMost(sec - 5).coerceAtLeast(5)
                    onUpdateSettings(settings.copy(minBufferSec = safeMin, maxBufferSec = sec))
                }
            }
        }

        // 4. Target Buffer Memory Size
        val sizeLabel = if (settings.bufferSizeMb <= 0) "Auto" else "${settings.bufferSizeMb} MB"
        SettingSectionLabel("Buffer Memory Size ($sizeLabel)", palette)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(0 to "Auto", 64 to "64 MB", 128 to "128 MB", 256 to "256 MB").forEach { (mb, label) ->
                OptionChip(label, settings.bufferSizeMb == mb, palette, Modifier.weight(1f)) {
                    onUpdateSettings(settings.copy(bufferSizeMb = mb))
                }
            }
        }

        // 5. Playback Start / Rebuffer Threshold
        SettingSectionLabel("Start / Rebuffer Threshold", palette)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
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
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(5, 10, 15, 30).forEach { sec ->
                OptionChip("${sec}s", settings.seekStepSec == sec, palette, Modifier.weight(1f)) {
                    onUpdateSettings(settings.copy(seekStepSec = sec))
                }
            }
        }

        // 7. Decoder Priority
        SettingSectionLabel("Video Decoder Mode", palette)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            DecoderPriority.entries.forEach { mode ->
                OptionChip(mode.label.substringBefore(" "), settings.decoderPriority == mode, palette, Modifier.weight(1f)) {
                    onUpdateSettings(settings.copy(decoderPriorityId = mode.id))
                }
            }
        }

        // 8. Subtitle Size
        SettingSectionLabel("Subtitle Text Size", palette)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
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
                .tvGlassFocusable(palette = palette, isSelected = settings.autoResumeEnabled, cornerRadius = 10.dp) {
                    onUpdateSettings(settings.copy(autoResumeEnabled = !settings.autoResumeEnabled))
                }
                .padding(horizontal = 12.dp, vertical = 9.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Auto-Resume Last Position", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            Text(
                text = if (settings.autoResumeEnabled) "ON" else "OFF",
                color = if (settings.autoResumeEnabled) palette.accent else palette.textMuted,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold
            )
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
            width = metrics.drawerWidthMedium.coerceAtLeast(320.dp),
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
                .heightIn(max = 460.dp)
                .padding(horizontal = metrics.padH, vertical = metrics.padV)
                .clip(RoundedCornerShape(18.dp))
                .background(palette.cardSurfaceBase.copy(alpha = 0.96f))
                .border(1.dp, palette.accent.copy(alpha = 0.5f), RoundedCornerShape(18.dp))
                .tvModalSurface(onDismiss = onClose, lockFocusExit = true)
                .padding(metrics.gapMd),
            verticalArrangement = Arrangement.spacedBy(metrics.gapSm)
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
    onUpdateValidity: (String, DownloadValidity) -> Unit,
    onDeleteDownload: (String) -> Unit,
    onBack: (() -> Unit)? = null,
    onClose: () -> Unit
) {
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
        fontSize = 12.5.sp,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )

    when {
        activeDownload != null && activeDownload.errorMessage == null -> {
            // Live Download Progress View
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(activeDownload.statusNote, color = palette.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        text = "${(activeDownload.fraction * 100f).roundToInt()}%  •  ${StreamDownloadManager.formatBytes(activeDownload.speedBytesPerSec)}/s",
                        color = Color.White,
                        fontSize = 11.sp
                    )
                }
                LinearProgressIndicator(
                    progress = { activeDownload.fraction.coerceIn(0f, 1f) },
                    color = palette.accent,
                    trackColor = Color(0x28FFFFFF),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                )
                val downloadedText = StreamDownloadManager.formatBytes(activeDownload.downloadedBytes)
                val totalText = if (activeDownload.totalBytes > 0L) " / ${StreamDownloadManager.formatBytes(activeDownload.totalBytes)}" else ""
                Text(
                    text = "$downloadedText$totalText  •  Validity: ${activeDownload.validity.label}",
                    color = palette.textSecondary,
                    fontSize = 11.sp
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .tvGlassFocusable(palette = palette, cornerRadius = 10.dp) {
                            onCancelDownload()
                        }
                        .padding(vertical = 9.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("Cancel Download", color = palette.danger, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        downloadedRecord != null -> {
            // Already Saved Offline: Manage Validity or Delete
            Text(
                text = "Saved locally (${StreamDownloadManager.formatBytes(downloadedRecord.fileSizeBytes)}) • Change retention validity:",
                color = palette.textSecondary,
                fontSize = 10.5.sp
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp)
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
                    .tvGlassFocusable(palette = palette, cornerRadius = 10.dp) {
                        onDeleteDownload(downloadedRecord.id)
                        onClose()
                    }
                    .padding(vertical = 9.dp),
                contentAlignment = Alignment.Center
            ) {
                Text("Delete Offline Copy", color = palette.danger, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }

        else -> {
            // Choose Validity & Start Download (single scrollable middle list, fixed top header & fixed bottom button)
            if (activeDownload?.errorMessage != null) {
                Text(
                    text = "Last attempt failed: ${activeDownload.errorMessage}",
                    color = palette.danger,
                    fontSize = 10.5.sp
                )
            }
            Text(
                text = "Select how long to keep on device (auto-cleans when expired):",
                color = palette.textSecondary,
                fontSize = 10.5.sp
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp)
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
                    .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = 11.dp) {
                        onStartDownload()
                    }
                    .padding(vertical = 10.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                VectorIcon("DOWNLOAD", palette.accent, Modifier.size(15.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Download Now  •  ${selectedValidity.label}",
                    color = Color.White,
                    fontSize = 12.sp,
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
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        DownloadValidity.entries.forEach { option ->
            val isSelected = selected == option
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .tvGlassFocusable(palette = palette, isSelected = isSelected, cornerRadius = 10.dp) {
                        onSelect(option)
                    }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(
                        text = option.label,
                        color = if (isSelected) palette.accent else Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = option.subtitle,
                        color = palette.textMuted,
                        fontSize = 10.sp
                    )
                }
                if (isSelected) {
                    VectorIcon("CHECK", palette.accent, Modifier.size(15.dp))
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
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (onBack != null) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .then(if (closeFocusRequester != null) Modifier.focusRequester(closeFocusRequester) else Modifier)
                    .cinemaCircleFocusable(palette.accent) { onBack() },
                contentAlignment = Alignment.Center
            ) {
                VectorIcon("BACK", Color.White, Modifier.size(13.dp))
            }
        }
        Text(
            text = title,
            color = palette.accent,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Box(
            modifier = Modifier
                .size(28.dp)
                .then(if (onBack == null && closeFocusRequester != null) Modifier.focusRequester(closeFocusRequester) else Modifier)
                .cinemaCircleFocusable(palette.accent) { onClose() },
            contentAlignment = Alignment.Center
        ) {
            VectorIcon("CLOSE", Color.White, Modifier.size(13.dp))
        }
    }
}

@Composable
private fun SettingSectionLabel(text: String, palette: NexusPalette) {
    Text(
        text = text,
        color = palette.textSecondary,
        fontSize = 11.sp,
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
    Box(
        modifier = modifier
            .tvGlassFocusable(palette = palette, isSelected = isSelected, cornerRadius = 8.dp, onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (isSelected) palette.accent else Color.White,
            fontSize = 10.sp,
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
    Box(
        modifier = modifier
            .size(sizeDp.dp)
            .cinemaCircleFocusable(accentColor, isActive = true, onClick = onClick)
            .border(1.8.dp, Color.White.copy(alpha = 0.92f), CircleShape),
        contentAlignment = Alignment.Center
    ) {
        if (isBuffering) {
            BufferingSpinRing(accentColor = accentColor)
        }
        VectorIcon(
            type = if (isPlaying) "PAUSE" else "PLAY",
            tint = Color.White,
            modifier = Modifier.size((sizeDp * 0.44f).dp)
        )
    }
}

// Isolated infinite rotation ring so Compose stops ticking frames completely once buffering ends
@Composable
private fun BufferingSpinRing(accentColor: Color) {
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
    Canvas(modifier = Modifier.fillMaxSize().padding(3.dp)) {
        drawArc(
            color = accentColor,
            startAngle = spinAngle,
            sweepAngle = 110f,
            useCenter = false,
            style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round)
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
    Box(
        modifier = modifier
            .size(sizeDp.dp)
            .cinemaCircleFocusable(accentColor, isActive = isActive, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        VectorIcon(icon, if (isActive) accentColor else Color.White, Modifier.size((sizeDp * 0.46f).dp))
    }
}

// Minimal pill button used in normal right-pane playback mode (Back, Download, Stop, Fullscreen)
@Composable
private fun NormalControlPill(
    icon: String,
    label: String,
    accentColor: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val metrics = LocalNexusMetrics.current
    Row(
        modifier = modifier
            .height(metrics.controlPillHeight)
            .cinemaCircleFocusable(accentColor) { onClick() }
            .padding(horizontal = metrics.gapMd),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        VectorIcon(icon, Color.White, Modifier.size(14.dp))
        Text(label, color = Color.White, fontSize = metrics.labelSp, fontWeight = FontWeight.Medium)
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
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        // Floating active-mode tag hovering cleanly right above the pill button
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .background(if (badgeActive) accentColor.copy(alpha = 0.22f) else Color(0x99060E0D))
                .border(
                    width = 0.85.dp,
                    color = if (badgeActive) accentColor.copy(alpha = 0.82f) else Color(0x45FFFFFF),
                    shape = RoundedCornerShape(999.dp)
                )
                .padding(horizontal = 7.dp, vertical = 1.5.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = badgeText,
                color = if (badgeActive) accentColor else Color(0xCCFFFFFF),
                fontSize = 8.5.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1
            )
        }
        // Main focusable & anchor-tracked cinema pill button
        Row(
            modifier = modifier
                .height(pillHeightDp.dp)
                .cinemaCircleFocusable(accentColor, isActive = isActive, onClick = onClick)
                .padding(horizontal = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            VectorIcon(
                type = icon,
                tint = if (isActive) accentColor else Color.White,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = label,
                color = if (isActive) accentColor else Color.White,
                fontSize = 11.sp,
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
    Row(
        modifier = modifier
            .height(38.dp)
            .cinemaCircleFocusable(accentColor, isActive = isActive, onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        VectorIcon(
            type = icon,
            tint = if (isActive) accentColor else Color.White,
            modifier = Modifier.size(14.5.dp)
        )
        Text(
            text = label,
            color = if (isActive) accentColor else Color.White,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

// Clean full-width labeled action row inside the fullscreen Quick Tools drawer (highlights active cascading sub-panel)
@Composable
private fun QuickToolRow(
    icon: String,
    title: String,
    value: String,
    accentColor: Color,
    palette: NexusPalette,
    isDanger: Boolean = false,
    isSelected: Boolean = false,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .tvGlassFocusable(palette = palette, isSelected = isSelected, cornerRadius = 11.dp, onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.weight(1f)
        ) {
            VectorIcon(
                type = icon,
                tint = if (isDanger) palette.danger else accentColor,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = title,
                color = if (isDanger) palette.danger else if (isSelected) palette.accent else Color.White,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        }
        Text(
            text = value,
            color = if (isDanger) palette.danger.copy(alpha = 0.85f) else accentColor,
            fontSize = 11.5.sp,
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
                .clip(RoundedCornerShape(10.dp))
                .background(palette.accent.copy(alpha = 0.12f))
                .border(0.7.dp, palette.accent.copy(alpha = 0.32f), RoundedCornerShape(10.dp))
                .padding(horizontal = 11.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = if (activeHeight > 0) "Playing: ${activeWidth}×${activeHeight} (${activeHeight}p)" else "Playing: Adaptive Stream",
                    color = palette.accent,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = when {
                        qualityVariants.isNotEmpty() -> "${qualityVariants.size} resolutions available • Switches smoothly at current time"
                        detectedTracks.size > 1 -> "${detectedTracks.size} adaptive server streams available • Zero data waste"
                        else -> "Adaptive cap fetches lower chunks automatically on HLS/DASH"
                    },
                    color = palette.textMuted,
                    fontSize = 9.sp
                )
            }
            if (activeBitrate > 0) {
                Text(
                    text = if (activeBitrate >= 1_000_000) String.format("%.1fM", activeBitrate / 1_000_000f) else "${activeBitrate / 1000}K",
                    color = Color.White,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // 0. Direct Multi-Resolution Variants (YouTube 2160p 4K / 1440p 2K / 1080p / 720p / 480p / 360p / 240p / 144p)
            if (qualityVariants.isNotEmpty() && onSelectVariant != null) {
                SettingSectionLabel("Available Resolutions", palette)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    qualityVariants.forEach { variant ->
                        val isActive = (activeVariantUrl.isNotBlank() && variant.videoUrl == activeVariantUrl) ||
                            (activeVariantUrl.isBlank() && activeHeight > 0 && variant.height == activeHeight)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .tvGlassFocusable(palette = palette, isSelected = isActive, cornerRadius = 10.dp) {
                                    onSelectVariant(variant)
                                }
                                .padding(horizontal = 11.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = variant.label,
                                color = if (isActive) palette.accent else Color.White,
                                fontSize = 12.sp,
                                fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium
                            )
                            if (isActive) {
                                Text("ACTIVE", color = palette.accent, fontSize = 9.sp, fontWeight = FontWeight.ExtraBold)
                            }
                        }
                    }
                }
            }

            // 1. Custom Resolution Cap Tiers (1080p / 720p / 540p / 480p / 360p / Auto)
            SettingSectionLabel(
                if (qualityVariants.isNotEmpty()) "Default Quality Preference" else "Custom Stream Quality Limit",
                palette
            )
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                StreamQualityCap.entries.forEach { cap ->
                    val isSelected = currentCap == cap
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .tvGlassFocusable(palette = palette, isSelected = isSelected, cornerRadius = 10.dp) {
                                onSelectCap(cap)
                            }
                            .padding(horizontal = 11.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = cap.label,
                                color = if (isSelected) palette.accent else Color.White,
                                fontSize = 12.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                            )
                            Text(
                                text = cap.subtitle,
                                color = palette.textMuted,
                                fontSize = 9.sp
                            )
                        }
                        if (isSelected) {
                            VectorIcon("CHECK", palette.accent, Modifier.size(14.dp))
                        }
                    }
                }
            }

            // 2. Exact Adaptive Server Variants (when HLS/DASH manifest exposes multiple tracks)
            if (detectedTracks.size > 1) {
                SettingSectionLabel("Server Adaptive Variants", palette)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    detectedTracks.forEach { tr ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .tvGlassFocusable(palette = palette, isSelected = tr.isSelected, cornerRadius = 10.dp) {
                                    onSelectExactTrack(tr)
                                }
                                .padding(horizontal = 11.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = tr.label,
                                color = if (tr.isSelected) palette.accent else Color.White,
                                fontSize = 12.sp,
                                fontWeight = if (tr.isSelected) FontWeight.Bold else FontWeight.Medium
                            )
                            if (tr.isSelected) {
                                Text("ACTIVE", color = palette.accent, fontSize = 9.sp, fontWeight = FontWeight.ExtraBold)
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
                .padding(end = metrics.padH, bottom = 104.dp)
                .width(metrics.drawerWidthMedium)
                .heightIn(max = 380.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(palette.cardSurfaceBase.copy(alpha = 0.96f))
                .border(0.9.dp, palette.accent.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
                .tvModalSurface(onDismiss = onClose, lockFocusExit = true)
                .padding(metrics.gapMd),
            verticalArrangement = Arrangement.spacedBy(metrics.gapSm),
            content = sheetBody
        )
    }
}

