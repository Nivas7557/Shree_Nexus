package tv.shree.nexus.ui.screens

import android.net.Uri
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.RememberObserver
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.text.Cue
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.SubtitleView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tv.shree.nexus.engine.ActiveDownloadProgress
import tv.shree.nexus.engine.AudioAiEngine
import tv.shree.nexus.engine.AudioEnhancerEffect
import tv.shree.nexus.engine.BrowserVpnManager
import tv.shree.nexus.engine.DeviceHardwareCapabilities
import tv.shree.nexus.engine.ExoPlayerPool
import tv.shree.nexus.engine.OnlineSubtitleEngine
import tv.shree.nexus.engine.StreamDownloadManager
import tv.shree.nexus.engine.TelegramStreamProxy
import tv.shree.nexus.engine.TimedSubtitleCue
import tv.shree.nexus.engine.VideoPlayerEngine
import tv.shree.nexus.model.ActiveMediaSession
import tv.shree.nexus.model.AiEnhanceMode
import tv.shree.nexus.model.BrowserVpnMode
import tv.shree.nexus.model.CentralPlayerFlavor
import tv.shree.nexus.model.DecoderPriority
import tv.shree.nexus.model.DownloadedStreamRecord
import tv.shree.nexus.model.NexusSettingsState
import tv.shree.nexus.model.PendingRecaptureRequest
import tv.shree.nexus.model.StreamQualityCap
import tv.shree.nexus.model.VideoQualityVariant
import tv.shree.nexus.ui.components.AiEnhanceVideoView
import tv.shree.nexus.ui.components.KeepScreenOnEffect
import tv.shree.nexus.ui.components.LivePlayerStatsHud
import tv.shree.nexus.ui.components.LocalNexusMetrics
import tv.shree.nexus.ui.components.LocalNexusTokens
import tv.shree.nexus.ui.components.NexusPalette
import tv.shree.nexus.ui.components.SharedShreeVpnDialog
import tv.shree.nexus.ui.components.ShreePlaybackOverlay
import tv.shree.nexus.ui.components.StreamQualityController
import tv.shree.nexus.ui.components.TelegramResumeStatusPill
import tv.shree.nexus.ui.components.TvModalFocusAnchor
import tv.shree.nexus.ui.components.VectorIcon
import tv.shree.nexus.ui.components.cinemaDialogSurface
import tv.shree.nexus.ui.components.tvGlassFocusable
import tv.shree.nexus.ui.components.tvModalSurface
import tv.shree.nexus.ui.components.tvScrimDismiss
import java.net.URLEncoder
import kotlin.math.abs

// Active hardware-accelerated playback host extracted from VideoPlayerScreen so each Compose method verifies cleanly on ART
@OptIn(UnstableApi::class)
@Composable
internal fun ActiveVideoPlaybackStage(
    activeSession: ActiveMediaSession,
    isFullscreen: Boolean,
    isOsPipMode: Boolean,
    isMiniPopupMode: Boolean,
    supportsSystemPip: Boolean,
    isLeanbackMode: Boolean,
    isScreenActive: Boolean,
    settings: NexusSettingsState,
    palette: NexusPalette,
    downloadManager: StreamDownloadManager,
    downloadedRecords: List<DownloadedStreamRecord>,
    activeDownloads: Map<String, ActiveDownloadProgress>,
    vpnTunnelRevision: Long,
    showVpnSheet: Boolean,
    onShowVpnSheetChange: (Boolean) -> Unit,
    onToggleAiEnhance: () -> Unit,
    onUpdateSettings: (NexusSettingsState) -> Unit,
    onExitPlayback: () -> Unit,
    onToggleFullscreen: () -> Unit,
    onEnterOsPip: () -> Unit,
    onDockMiniPopup: (() -> Unit)?,
    onExpandFromMiniPopup: () -> Unit,
    onPlaybackTelemetry: ((ExoPlayer?, Int, Int, Boolean) -> Unit)?,
    onRequestRecapture: (PendingRecaptureRequest) -> Unit,
    onProgressUpdate: (
        uri: String,
        title: String,
        format: String,
        headers: Map<String, String>,
        posMs: Long,
        durMs: Long,
        originPageUrl: String,
        telegramSourceUrl: String
    ) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var resizeMode by remember { mutableIntStateOf(AspectRatioFrameLayout.RESIZE_MODE_FIT) }
    val speeds = remember { listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f) }
    var speedIdx by remember { mutableIntStateOf(2) }

    // Streaming quality and download controls apply strictly to network streams (never local files)
    val isNetworkStream = activeSession.uri.startsWith("http", ignoreCase = true)
    val isOfflineLocalFile = activeSession.uri.startsWith("file://", ignoreCase = true) ||
        activeSession.uri.startsWith("content://", ignoreCase = true) ||
        activeSession.uri.startsWith("/")
    val isYourTubeSession = activeSession.isYourTube || activeSession.playerFlavor == CentralPlayerFlavor.YOURTUBE
    val isBrowserOrHttpStream = isNetworkStream && !isOfflineLocalFile && !activeSession.isLiveTv

    val historyKeyUri = activeSession.sourceStreamUrl?.takeIf { it.startsWith("http", ignoreCase = true) }
        ?: activeSession.uri
    val canonicalStreamUrl = if (isYourTubeSession || isBrowserOrHttpStream) {
        activeSession.sourceStreamUrl?.takeIf { it.startsWith("http", ignoreCase = true) }
            ?: activeSession.uri.takeIf { it.startsWith("http", ignoreCase = true) }
    } else {
        null
    }
    val isDownloadableStream = (isYourTubeSession || isBrowserOrHttpStream) && canonicalStreamUrl != null
    val activeDownload = canonicalStreamUrl?.let { activeDownloads[it] }
    val downloadedRecord = remember(downloadedRecords, historyKeyUri) {
        downloadManager.findOfflineRecord(historyKeyUri)
    }

    // Preserve live playback timestamp across dynamic ExoPlayer rebuilds when buffer/decoder/VPN settings change
    val livePositionRef = remember(activeSession.uri) {
        mutableLongStateOf(if (settings.autoResumeEnabled) activeSession.resumePositionMs else 0L)
    }
    var watchCountRecorded by remember(activeSession.uri) { mutableStateOf(false) }

    // Experiments Cloud Transcoder Relay applies only when explicitly enabled with a non-Auto cap
    val useCloudTranscoder = isNetworkStream &&
        settings.transcoderEnabled &&
        settings.transcoderServerUrl.startsWith("http", ignoreCase = true) &&
        settings.streamQualityCap != StreamQualityCap.AUTO

    var rehydratedStreamUri by remember(activeSession.uri) { mutableStateOf<String?>(null) }
    var sessionReloadNonce by remember(activeSession.uri) { mutableIntStateOf(0) }
    // Tracks per-session automatic software decoder fallback when hardware MediaCodec or GL processing fails
    var forceSoftwareFallback by remember(activeSession.uri) { mutableStateOf(false) }
    val baseStreamUri = rehydratedStreamUri ?: activeSession.uri

    val effectiveStreamUri = remember(
        baseStreamUri,
        useCloudTranscoder,
        settings.transcoderServerUrl,
        settings.streamQualityCapId
    ) {
        if (!useCloudTranscoder) {
            baseStreamUri
        } else {
            val base = settings.transcoderServerUrl.trim().trimEnd('/')
            val encodedSrc = runCatching { URLEncoder.encode(baseStreamUri, "UTF-8") }
                .getOrDefault(baseStreamUri)
            "$base/stream?url=$encodedSrc&q=${settings.streamQualityCap.id}"
        }
    }

    val isTelegramLiveProxy = remember(effectiveStreamUri) {
        TelegramStreamProxy.isLocalTelegramProxyUrl(effectiveStreamUri)
    }
    val isTelegramProgressiveOnly = remember(effectiveStreamUri) {
        effectiveStreamUri.startsWith("http://127.0.0.1:", ignoreCase = true) &&
            effectiveStreamUri.contains("/tg/p/", ignoreCase = true)
    }
    val isDeadLocalProxy = remember(effectiveStreamUri) {
        TelegramStreamProxy.isDeadLocalProxyUrl(effectiveStreamUri)
    }

    val activeTunnelRevision = if (isNetworkStream && !isTelegramLiveProxy && !activeSession.isYourTube) vpnTunnelRevision else 0L
    val activeTranscoderToken = if (useCloudTranscoder) settings.transcoderAccessToken else ""
    val playerConfigKey = remember(
        effectiveStreamUri,
        sessionReloadNonce,
        forceSoftwareFallback,
        settings.minBufferSec,
        settings.maxBufferSec,
        settings.startBufferMs,
        settings.rebufferMs,
        settings.bufferSizeMb,
        settings.decoderPriorityId,
        activeTranscoderToken,
        activeTunnelRevision
    ) {
        "$effectiveStreamUri|$sessionReloadNonce|$forceSoftwareFallback|${settings.minBufferSec}|${settings.maxBufferSec}|${settings.startBufferMs}|${settings.rebufferMs}|${settings.bufferSizeMb}|${settings.decoderPriorityId}|$activeTranscoderToken|$activeTunnelRevision"
    }

    var playbackErrorMessage by remember(playerConfigKey) {
        mutableStateOf(
            if (isDeadLocalProxy) {
                "Local Telegram proxy expired because ShreeSurf was closed. Tap Retry or Re-Capture from Source."
            } else {
                null
            }
        )
    }
    var playerFailureDiagnostic by remember(playerConfigKey) {
        mutableStateOf<BrowserVpnManager.StreamFailureDiagnostic?>(null)
    }

    // Wrap ExoPlayer creation in RememberObserver so aborted compositions never leak codecs
    val builtSessionHolder = remember(playerConfigKey) {
        object : RememberObserver {
            val session = VideoPlayerEngine.createPlaybackSession(
                context = context,
                session = activeSession,
                effectiveStreamUri = effectiveStreamUri,
                settings = settings,
                isNetworkStream = isNetworkStream,
                isTelegramLiveProxy = isTelegramLiveProxy,
                isTelegramProgressiveOnly = isTelegramProgressiveOnly,
                isDeadLocalProxy = isDeadLocalProxy,
                useCloudTranscoder = useCloudTranscoder,
                initialResumeMs = livePositionRef.longValue,
                forceSoftwareFallback = forceSoftwareFallback
            )

            override fun onRemembered() = Unit
            override fun onForgotten() = VideoPlayerEngine.releaseSafely(session.player)
            override fun onAbandoned() = VideoPlayerEngine.releaseSafely(session.player)
        }
    }
    val builtSession = builtSessionHolder.session
    val exoPlayer = builtSession.player
    val sessionMediaSourceFactory = builtSession.mediaSourceFactory

    var activeQualityVariant by remember(activeSession.uri) {
        mutableStateOf(
            activeSession.qualityVariants.firstOrNull { it.videoUrl == activeSession.uri }
                ?: activeSession.qualityVariants.firstOrNull()
        )
    }

    fun switchQualityVariant(variant: VideoQualityVariant) {
        if (variant.videoUrl.isBlank()) return
        activeQualityVariant = variant
        livePositionRef.longValue = VideoPlayerEngine.switchQualityVariant(
            player = exoPlayer,
            mediaSourceFactory = sessionMediaSourceFactory,
            variant = variant
        )
    }

    // Checkpoint playback position every 1s in memory and persist watch history every 5s
    LaunchedEffect(exoPlayer, activeSession.uri) {
        var tickCount = 0
        while (true) {
            delay(1000)
            val posDur = runCatching { exoPlayer.currentPosition to exoPlayer.duration }.getOrNull() ?: break
            val (pos, dur) = posDur
            if (pos > 0L) livePositionRef.longValue = pos
            tickCount++
            if (tickCount % 5 == 0 && pos > 2000L && dur > 0L) {
                onProgressUpdate(
                    historyKeyUri,
                    activeSession.title,
                    activeSession.format,
                    activeSession.headers,
                    pos,
                    dur,
                    activeSession.originPageUrl,
                    activeSession.telegramSourceUrl
                )
                if (!watchCountRecorded && dur > 10_000L && (pos.toFloat() / dur.toFloat()) >= 0.90f) {
                    watchCountRecorded = true
                    downloadManager.recordFullWatch(historyKeyUri)
                }
            }
        }
    }

    DisposableEffect(playerConfigKey) {
        onDispose {
            onPlaybackTelemetry?.invoke(null, 16, 9, false)
            val posDur = runCatching { exoPlayer.currentPosition to exoPlayer.duration }.getOrNull()
            if (posDur != null) {
                val (pos, dur) = posDur
                if (pos > 0L) livePositionRef.longValue = pos
                if (pos > 2000L && dur > 0L) {
                    onProgressUpdate(
                        historyKeyUri,
                        activeSession.title,
                        activeSession.format,
                        activeSession.headers,
                        pos,
                        dur,
                        activeSession.originPageUrl,
                        activeSession.telegramSourceUrl
                    )
                }
            }
        }
    }

    DisposableEffect(effectiveStreamUri, isTelegramLiveProxy) {
        if (isTelegramLiveProxy) {
            TelegramStreamProxy.setActivePlaybackUrl(effectiveStreamUri)
        }
        onDispose {
            if (isTelegramLiveProxy) {
                TelegramStreamProxy.clearActivePlaybackUrl(effectiveStreamUri)
            }
        }
    }

    DisposableEffect(activeSession.uri, effectiveStreamUri) {
        onDispose {
            val appCtx = context.applicationContext
            val activeUrls = downloadManager.activeTasks.value.keys
            tv.shree.nexus.ShreeNexusApplication.appScope.launch(Dispatchers.IO) {
                downloadManager.purgeExpiredDownloads()
                TelegramStreamProxy.cleanupIdleCache(appCtx, activeUrls)
            }
        }
    }

    var aspectFrameRef by remember { mutableStateOf<AspectRatioFrameLayout?>(null) }
    var aiSurfaceRef by remember { mutableStateOf<AiEnhanceVideoView?>(null) }
    var subtitleViewRef by remember { mutableStateOf<SubtitleView?>(null) }
    var subtitleOffsetMs by remember(playerConfigKey) { mutableLongStateOf(0L) }
    var externalSubtitleCues by remember(playerConfigKey) { mutableStateOf<List<TimedSubtitleCue>>(emptyList()) }
    var externalSubtitleLabel by remember(playerConfigKey) { mutableStateOf<String?>(null) }
    val delayedEmbeddedCues = remember(playerConfigKey) { ArrayDeque<Pair<Long, List<Cue>>>() }

    val subtitleFilePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { pickedUri ->
        if (pickedUri != null) {
            scope.launch {
                val cuesResult = withContext(Dispatchers.IO) {
                    runCatching {
                        val bytes = context.contentResolver.openInputStream(pickedUri)?.use { it.readBytes() } ?: ByteArray(0)
                        OnlineSubtitleEngine.extractSubtitleFromBytes(bytes, pickedUri.lastPathSegment.orEmpty())
                    }
                }
                cuesResult.onSuccess { cues ->
                    if (cues.isNotEmpty()) {
                        externalSubtitleCues = cues
                        externalSubtitleLabel = pickedUri.lastPathSegment?.substringAfterLast('/')?.take(32) ?: "Local Subtitle"
                        exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                            .buildUpon()
                            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                            .build()
                        Toast.makeText(context, "Loaded ${cues.size} subtitle lines", Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(context, "No readable .srt or .vtt cues in file", Toast.LENGTH_SHORT).show()
                    }
                }.onFailure {
                    Toast.makeText(context, "Unable to read subtitle file", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    var splitCompareEnabled by remember { mutableStateOf(false) }
    var videoIsPlaying by remember { mutableStateOf(true) }
    var videoWidthPx by remember { mutableIntStateOf(16) }
    var videoHeightPx by remember { mutableIntStateOf(9) }
    var videoAudioSessionId by remember { mutableIntStateOf(0) }
    val isLiveTvStreaming by ExoPlayerPool.liveStreamActive.collectAsStateWithLifecycle()

    LaunchedEffect(exoPlayer, videoWidthPx, videoHeightPx, videoIsPlaying) {
        onPlaybackTelemetry?.invoke(exoPlayer, videoWidthPx, videoHeightPx, videoIsPlaying)
    }
    LaunchedEffect(isLiveTvStreaming, isMiniPopupMode, exoPlayer) {
        if (isLiveTvStreaming && isMiniPopupMode) {
            runCatching { exoPlayer.pause() }
        }
    }
    LaunchedEffect(activeSession.uri, activeSession.title, activeSession.playerFlavor) {
        AudioAiEngine.setContextHint(activeSession.playerFlavor, activeSession.title)
    }

    // Pause MediaCodec/AudioTrack Binder IPC cleanly when app moves to background (CACHED) outside OS PiP mode
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    var pausedByLifecycle by remember(exoPlayer) { mutableStateOf(false) }
    DisposableEffect(lifecycleOwner, exoPlayer, isOsPipMode) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_STOP -> {
                    if (!isOsPipMode) {
                        val wasPlaying = runCatching { exoPlayer.playWhenReady }.getOrDefault(false)
                        if (wasPlaying) {
                            pausedByLifecycle = true
                            runCatching { exoPlayer.playWhenReady = false }
                        }
                    }
                }
                androidx.lifecycle.Lifecycle.Event.ON_START -> {
                    if (pausedByLifecycle) {
                        pausedByLifecycle = false
                        runCatching { exoPlayer.playWhenReady = true }
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    KeepScreenOnEffect(keepOn = videoIsPlaying)
    AudioEnhancerEffect(
        audioSessionId = videoAudioSessionId,
        mode = settings.audioEnhanceMode,
        boostDb = settings.audioBoostDb,
        normalizeLoudness = settings.audioLoudnessNormEnabled
    )

    var liveAutoRetries by remember(playerConfigKey) { mutableIntStateOf(0) }
    var liveRetryJob by remember(playerConfigKey) { mutableStateOf<Job?>(null) }
    var tgRecoveryStatus by remember(playerConfigKey) { mutableStateOf<String?>(null) }

    // Attach ExoPlayer listener for video geometry, subtitle cues, audio DSP ID, and VPN failover errors
    DisposableEffect(exoPlayer, aspectFrameRef, aiSurfaceRef, subtitleViewRef, isTelegramLiveProxy) {
        runCatching {
            videoIsPlaying = exoPlayer.isPlaying
            videoAudioSessionId = exoPlayer.audioSessionId
        }
        val listener = object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    videoWidthPx = videoSize.width
                    videoHeightPx = videoSize.height
                    val ratio = (videoSize.width.toFloat() * videoSize.pixelWidthHeightRatio) / videoSize.height.toFloat()
                    aspectFrameRef?.setAspectRatio(ratio)
                    aiSurfaceRef?.updateVideoDimensions(videoSize.width, videoSize.height)
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                videoIsPlaying = isPlaying
                if (isPlaying) {
                    videoAudioSessionId = runCatching { exoPlayer.audioSessionId }.getOrDefault(videoAudioSessionId)
                }
            }

            override fun onCues(cueGroup: CueGroup) {
                if (externalSubtitleCues.isNotEmpty()) return
                if (subtitleOffsetMs > 0L) {
                    val emitAtMs = runCatching { exoPlayer.currentPosition }.getOrDefault(0L) + subtitleOffsetMs
                    delayedEmbeddedCues.addLast(emitAtMs to cueGroup.cues)
                    while (delayedEmbeddedCues.size > 30) delayedEmbeddedCues.removeFirst()
                } else {
                    subtitleViewRef?.setCues(cueGroup.cues)
                }
            }

            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                if (audioSessionId > 0) videoAudioSessionId = audioSessionId
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) {
                    playbackErrorMessage = null
                    playerFailureDiagnostic = null
                    tgRecoveryStatus = null
                    liveAutoRetries = 0
                    liveRetryJob?.cancel()
                    liveRetryJob = null
                    videoAudioSessionId = runCatching { exoPlayer.audioSessionId }.getOrDefault(videoAudioSessionId)
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                // Automatically switch to SW MediaCodec + FFmpeg if hardware decoding or GL video processing fails
                if (DeviceHardwareCapabilities.isDecoderOrVideoProcessingError(error) &&
                    !forceSoftwareFallback &&
                    settings.decoderPriority != DecoderPriority.SW_FALLBACK
                ) {
                    val resumePos = runCatching { exoPlayer.currentPosition }
                        .getOrDefault(0L)
                        .coerceAtLeast(livePositionRef.longValue)
                    if (resumePos > 0L) livePositionRef.longValue = resumePos
                    if (DeviceHardwareCapabilities.isVideoProcessingError(error) && settings.aiEnhanceEnabled) {
                        onUpdateSettings(settings.copy(aiEnhanceEnabled = false))
                    }
                    forceSoftwareFallback = true
                    playbackErrorMessage = null
                    playerFailureDiagnostic = null
                    Toast.makeText(
                        context,
                        "Hardware decoder unsupported — switched to software fallback",
                        Toast.LENGTH_SHORT
                    ).show()
                    return
                }

                val deadProxyNow = TelegramStreamProxy.isDeadLocalProxyUrl(effectiveStreamUri)
                if (isTelegramLiveProxy && deadProxyNow && activeSession.telegramSourceUrl.isNotBlank() && liveAutoRetries < 2) {
                    liveAutoRetries++
                    tgRecoveryStatus = "Restoring Telegram stream session..."
                    val resumePos = runCatching { exoPlayer.currentPosition }
                        .getOrDefault(0L)
                        .coerceAtLeast(livePositionRef.longValue)
                    if (resumePos > 0L) livePositionRef.longValue = resumePos
                    liveRetryJob?.cancel()
                    liveRetryJob = scope.launch {
                        val recovered = withContext(Dispatchers.IO) {
                            val liveWv = TelegramStreamProxy.findLiveTelegramWebView()
                            val ready = liveWv != null && TelegramStreamProxy.probeTelegramStreamReady(liveWv, activeSession.telegramSourceUrl, 4_500L)
                            if (ready) {
                                TelegramStreamProxy.rehydrateTelegramUrl(
                                    context = context,
                                    telegramSourceUrl = activeSession.telegramSourceUrl,
                                    fileName = activeSession.title,
                                    originPageUrl = activeSession.originPageUrl,
                                    forceResetEntry = true
                                )
                            } else null
                        }
                        if (recovered != null && recovered.url.isNotBlank()) {
                            playbackErrorMessage = null
                            playerFailureDiagnostic = null
                            tgRecoveryStatus = "Session restored — resuming playback..."
                            liveAutoRetries = 0
                            rehydratedStreamUri = recovered.url
                            sessionReloadNonce++
                        } else {
                            tgRecoveryStatus = null
                            exoPlayer.stop()
                            playbackErrorMessage = "Telegram stream session expired or closed. Tap Retry or Re-Capture from Source."
                        }
                    }
                    return
                }
                if (isTelegramLiveProxy && !deadProxyNow && liveAutoRetries < 3) {
                    val attempt = ++liveAutoRetries
                    tgRecoveryStatus = "Buffering Telegram stream (retry $attempt/3)..."
                    val resumePos = runCatching { exoPlayer.currentPosition }
                        .getOrDefault(0L)
                        .coerceAtLeast(livePositionRef.longValue)
                    if (resumePos > 0L) livePositionRef.longValue = resumePos
                    liveRetryJob?.cancel()
                    liveRetryJob = scope.launch {
                        delay(650L * attempt)
                        if (TelegramStreamProxy.isDeadLocalProxyUrl(effectiveStreamUri)) {
                            val recovered = if (activeSession.telegramSourceUrl.isNotBlank()) {
                                withContext(Dispatchers.IO) {
                                    val liveWv = TelegramStreamProxy.findLiveTelegramWebView()
                                    val ready = liveWv != null && TelegramStreamProxy.probeTelegramStreamReady(liveWv, activeSession.telegramSourceUrl, 4_500L)
                                    if (ready) {
                                        TelegramStreamProxy.rehydrateTelegramUrl(
                                            context = context,
                                            telegramSourceUrl = activeSession.telegramSourceUrl,
                                            fileName = activeSession.title,
                                            originPageUrl = activeSession.originPageUrl,
                                            forceResetEntry = true
                                        )
                                    } else null
                                }
                            } else {
                                null
                            }
                            if (recovered != null && recovered.url.isNotBlank()) {
                                playbackErrorMessage = null
                                playerFailureDiagnostic = null
                                tgRecoveryStatus = "Session restored — resuming playback..."
                                liveAutoRetries = 0
                                rehydratedStreamUri = recovered.url
                                sessionReloadNonce++
                            } else {
                                tgRecoveryStatus = null
                                exoPlayer.stop()
                                playbackErrorMessage = "Telegram stream session expired or closed. Tap Retry or Re-Capture from Source."
                            }
                            return@launch
                        }
                        runCatching {
                            exoPlayer.prepare()
                            if (!isTelegramProgressiveOnly && resumePos > 3000L) exoPlayer.seekTo(resumePos)
                            exoPlayer.playWhenReady = true
                        }
                    }
                    return
                }

                val diag = if (isNetworkStream && !deadProxyNow) {
                    BrowserVpnManager.classifyPlaybackFailure(
                        error = error,
                        vpnEnabled = settings.browserVpnEnabled,
                        activeNode = BrowserVpnManager.activeRelayNode
                    )
                } else {
                    null
                }

                if (diag != null &&
                    diag.kind == BrowserVpnManager.StreamFailureKind.PROXY_OR_TUNNEL_ERROR &&
                    settings.browserVpnEnabled &&
                    settings.browserVpnMode == BrowserVpnMode.AUTO_COUNTRY &&
                    !isTelegramLiveProxy &&
                    liveAutoRetries < 2
                ) {
                    liveAutoRetries++
                    runCatching { exoPlayer.currentPosition }.getOrNull()?.takeIf { it > 0L }?.let {
                        livePositionRef.longValue = it
                    }
                    val switched = BrowserVpnManager.failoverAndReconnect(context, settings, showToast = false)
                    if (switched != null) {
                        Toast.makeText(
                            context,
                            "Relay stalled — switching to ${switched.flag} ${switched.countryName}...",
                            Toast.LENGTH_SHORT
                        ).show()
                        return
                    }
                }

                exoPlayer.stop()
                playerFailureDiagnostic = diag
                val detail = error.cause?.message?.take(72) ?: error.errorCodeName
                playbackErrorMessage = when {
                    isOfflineLocalFile -> "Could not decode or read this local file ($detail)."
                    isTelegramLiveProxy && deadProxyNow -> "Telegram stream session expired or closed. Tap Retry or Re-Capture from Source."
                    isTelegramLiveProxy -> "Telegram chunk timed out or stalled ($detail). Tap Retry or Re-Capture from Source."
                    diag != null && diag.kind != BrowserVpnManager.StreamFailureKind.NONE -> diag.detail
                    else -> "Stream link expired or failed to load ($detail)."
                }
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            liveRetryJob?.cancel()
            liveRetryJob = null
            exoPlayer.removeListener(listener)
        }
    }

    // Push GPU shader & subtitle state directly to native views without recomposing the video surface
    LaunchedEffect(exoPlayer, aiSurfaceRef) { aiSurfaceRef?.attachPlayer(exoPlayer) }
    LaunchedEffect(settings.aiEnhanceEnabled, settings.aiEnhanceModeId, settings.aiEnhanceStrength, splitCompareEnabled, aiSurfaceRef) {
        aiSurfaceRef?.setEnhanceMode(settings.effectiveAiEnhanceMode)
        aiSurfaceRef?.setEnhanceStrength(settings.aiEnhanceStrength)
        aiSurfaceRef?.setSplitCompare(splitCompareEnabled)
    }
    LaunchedEffect(exoPlayer, settings.streamQualityCapId, isNetworkStream, isTelegramLiveProxy) {
        if (isNetworkStream && !isTelegramLiveProxy) {
            StreamQualityController.applyQualityCap(exoPlayer, settings.streamQualityCap)
        }
    }
    LaunchedEffect(settings.subtitleScale, subtitleViewRef) {
        subtitleViewRef?.setFractionalTextSize(SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * settings.subtitleScale)
    }
    LaunchedEffect(exoPlayer, subtitleViewRef, externalSubtitleCues, subtitleOffsetMs) {
        if (externalSubtitleCues.isEmpty() && subtitleOffsetMs <= 0L) {
            delayedEmbeddedCues.clear()
            return@LaunchedEffect
        }
        var lastPushedCues: List<Cue>? = null
        while (true) {
            val pos = runCatching { exoPlayer.currentPosition }.getOrDefault(0L)
            if (externalSubtitleCues.isNotEmpty()) {
                val active = OnlineSubtitleEngine.cuesAtPosition(externalSubtitleCues, pos, subtitleOffsetMs)
                val mapped = OnlineSubtitleEngine.toMedia3Cues(active)
                if (mapped != lastPushedCues) {
                    lastPushedCues = mapped
                    subtitleViewRef?.setCues(mapped)
                }
            } else if (subtitleOffsetMs > 0L) {
                var latestDue: List<Cue>? = null
                while (delayedEmbeddedCues.isNotEmpty() && delayedEmbeddedCues.first().first <= pos) {
                    latestDue = delayedEmbeddedCues.removeFirst().second
                }
                if (latestDue != null && latestDue != lastPushedCues) {
                    lastPushedCues = latestDue
                    subtitleViewRef?.setCues(latestDue)
                }
            }
            delay(95L)
        }
    }
    LaunchedEffect(isFullscreen, isOsPipMode, isMiniPopupMode, subtitleViewRef) {
        val pad = when {
            isOsPipMode || isMiniPopupMode -> 0.08f
            isFullscreen -> 0.27f
            else -> 0.25f
        }
        subtitleViewRef?.setBottomPaddingFraction(pad)
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        IsolatedVideoPlaybackSurface(
            player = exoPlayer,
            resizeMode = resizeMode,
            aiEnhanceMode = settings.effectiveAiEnhanceMode,
            aiEnhanceStrength = settings.aiEnhanceStrength,
            splitCompare = splitCompareEnabled,
            onRefsReady = { af, glView ->
                aspectFrameRef = af
                aiSurfaceRef = glView
            },
            modifier = Modifier.fillMaxSize()
        )

        VideoSubtitleLayer(
            subtitleScale = settings.subtitleScale,
            isOsPipMode = isOsPipMode,
            isMiniPopupMode = isMiniPopupMode,
            isFullscreen = isFullscreen,
            onSubtitleViewReady = { subtitleViewRef = it }
        )

        if (splitCompareEnabled && !isOsPipMode && !isMiniPopupMode) {
            SplitCompareBadges(
                enhancedLabel = settings.effectiveAiEnhanceMode.shortLabel.uppercase(),
                palette = palette,
                modifier = Modifier.align(Alignment.TopCenter)
            )
        }

        // Sync GL fallback callback so direct SurfaceView downgrade also updates Video AI toggle
        LaunchedEffect(aiSurfaceRef, settings) {
            aiSurfaceRef?.onGlFallbackToDirect = {
                if (settings.aiEnhanceEnabled) {
                    onUpdateSettings(settings.copy(aiEnhanceEnabled = false))
                }
            }
        }

        if (!isOsPipMode && !isMiniPopupMode) {
            val hudMetrics = LocalNexusMetrics.current
            LivePlayerStatsHud(
                visible = settings.showLivePlayerStats,
                player = exoPlayer,
                streamUri = effectiveStreamUri,
                decoderPriority = if (forceSoftwareFallback) DecoderPriority.SW_FALLBACK else settings.decoderPriority,
                palette = palette,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = hudMetrics.gapMd, end = hudMetrics.gapMd)
                    .zIndex(14f)
            )
            TelegramResumeStatusPill(
                statusText = tgRecoveryStatus,
                palette = palette,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = hudMetrics.gapLg)
                    .zIndex(15f)
            )
        }

        if (isMiniPopupMode && !isOsPipMode) {
            MiniPopupPlayerOverlay(
                player = exoPlayer,
                title = activeSession.title,
                isPlaying = videoIsPlaying,
                hasError = playbackErrorMessage != null,
                supportsSystemPip = supportsSystemPip,
                palette = palette,
                onExpand = onExpandFromMiniPopup,
                onEnterOsPip = onEnterOsPip,
                onClose = {
                    exoPlayer.stop()
                    onExitPlayback()
                }
            )
        } else if (!isOsPipMode) {
            ShreePlaybackOverlay(
                player = exoPlayer,
                title = activeSession.title,
                palette = palette,
                settings = settings,
                isFullscreen = isFullscreen,
                isScreenActive = isScreenActive && playbackErrorMessage == null && !showVpnSheet,
                isLeanbackMode = isLeanbackMode,
                isNetworkStream = isNetworkStream,
                isDownloadableStream = isDownloadableStream,
                activeDownload = activeDownload,
                downloadedRecord = downloadedRecord,
                aspectLabel = when (resizeMode) {
                    AspectRatioFrameLayout.RESIZE_MODE_FILL -> "Fill"
                    AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> "Zoom"
                    else -> "Fit"
                },
                speedLabel = "${speeds[speedIdx]}x",
                splitCompareEnabled = splitCompareEnabled,
                onToggleSplitCompare = { splitCompareEnabled = !splitCompareEnabled },
                onToggleAiEnhance = onToggleAiEnhance,
                onUpdateSettings = onUpdateSettings,
                onStartDownload = { validity ->
                    canonicalStreamUrl?.let { url ->
                        downloadManager.startDownload(
                            sourceUrl = url,
                            title = activeSession.title,
                            format = activeSession.format,
                            headers = activeSession.headers,
                            validity = validity
                        )
                    }
                },
                onCancelDownload = { canonicalStreamUrl?.let { downloadManager.cancelDownload(it) } },
                onPauseDownload = { canonicalStreamUrl?.let { downloadManager.pauseDownload(it) } },
                onResumeDownload = { canonicalStreamUrl?.let { downloadManager.resumeDownload(it) } },
                onUpdateDownloadValidity = { recId, validity -> downloadManager.updateValidity(recId, validity) },
                onDeleteDownload = { recId -> downloadManager.deleteDownload(recId) },
                subtitleOffsetMs = subtitleOffsetMs,
                externalSubtitleLabel = externalSubtitleLabel,
                onChangeSubtitleOffset = { subtitleOffsetMs = it.coerceIn(-5_000L, 5_000L) },
                onApplyExternalSubtitles = { label, cues ->
                    externalSubtitleCues = cues
                    externalSubtitleLabel = label.takeIf { it.isNotBlank() && cues.isNotEmpty() }
                    if (cues.isNotEmpty()) {
                        runCatching {
                            exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                                .buildUpon()
                                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                                .build()
                        }
                    } else {
                        subtitleViewRef?.setCues(emptyList())
                    }
                },
                onPickLocalSubtitleFile = { runCatching { subtitleFilePicker.launch(arrayOf("*/*")) } },
                onSelectAspect = { label ->
                    resizeMode = when (label.lowercase()) {
                        "fill" -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                        "zoom" -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                        else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                    }
                },
                onSelectSpeed = { targetSpeed ->
                    val found = speeds.indexOfFirst { abs(it - targetSpeed) < 0.01f }
                    if (found >= 0) speedIdx = found
                    exoPlayer.setPlaybackSpeed(targetSpeed)
                },
                onToggleFullscreen = onToggleFullscreen,
                onStopAndExit = {
                    exoPlayer.stop()
                    onExitPlayback()
                },
                onBackToLibrary = onExitPlayback,
                onOsdVisibilityChanged = { visible ->
                    val bottomFraction = if (isFullscreen && visible) 0.27f else if (!isFullscreen) 0.25f else 0.08f
                    subtitleViewRef?.setBottomPaddingFraction(bottomFraction)
                },
                qualityVariants = activeSession.qualityVariants,
                activeVariantUrl = activeQualityVariant?.videoUrl ?: activeSession.uri,
                onSelectVariant = if (activeSession.qualityVariants.isNotEmpty()) {
                    { variant -> switchQualityVariant(variant) }
                } else {
                    null
                },
                playerFlavor = activeSession.playerFlavor,
                isYourTube = activeSession.isYourTube,
                isLiveTv = activeSession.isLiveTv,
                supportsSystemPip = supportsSystemPip,
                onEnterOsPip = onEnterOsPip,
                onDockMiniPopup = if (settings.videoMiniPopupEnabled) onDockMiniPopup else null,
                showVpnSheet = showVpnSheet,
                onOpenVpn = if (isNetworkStream) {
                    {
                        runCatching { exoPlayer.currentPosition }.getOrNull()?.takeIf { it > 0L }?.let {
                            livePositionRef.longValue = it
                        }
                        onShowVpnSheetChange(true)
                    }
                } else {
                    null
                }
            )
        }

        if (!isOsPipMode && !isMiniPopupMode) {
            playbackErrorMessage?.let { errText ->
                VideoPlaybackErrorDialog(
                    errText = errText,
                    activeSession = activeSession,
                    canonicalStreamUrl = canonicalStreamUrl,
                    resumePositionMs = livePositionRef.longValue,
                    isNetworkStream = isNetworkStream,
                    isOfflineLocalFile = isOfflineLocalFile,
                    isTelegramLiveProxy = isTelegramLiveProxy,
                    isDeadLocalProxy = isDeadLocalProxy || TelegramStreamProxy.isDeadLocalProxyUrl(effectiveStreamUri),
                    diag = playerFailureDiagnostic,
                    isScreenActive = isScreenActive,
                    showVpnSheet = showVpnSheet,
                    settings = settings,
                    palette = palette,
                    onRetry = {
                        val deadNow = isTelegramLiveProxy && TelegramStreamProxy.isDeadLocalProxyUrl(effectiveStreamUri)
                        if (isTelegramLiveProxy && activeSession.telegramSourceUrl.isNotBlank()) {
                            tgRecoveryStatus = "Restoring Telegram stream & resuming..."
                            scope.launch {
                                val resumePos = runCatching { exoPlayer.currentPosition }
                                    .getOrDefault(0L)
                                    .coerceAtLeast(livePositionRef.longValue)
                                if (resumePos > 0L) livePositionRef.longValue = resumePos
                                val recovered = withContext(Dispatchers.IO) {
                                    val liveWv = TelegramStreamProxy.findLiveTelegramWebView()
                                    val ready = liveWv != null && TelegramStreamProxy.probeTelegramStreamReady(liveWv, activeSession.telegramSourceUrl, 4_500L)
                                    if (ready) {
                                        TelegramStreamProxy.rehydrateTelegramUrl(
                                            context = context,
                                            telegramSourceUrl = activeSession.telegramSourceUrl,
                                            fileName = activeSession.title,
                                            originPageUrl = activeSession.originPageUrl,
                                            forceResetEntry = true
                                        )
                                    } else null
                                }
                                if (recovered != null && recovered.url.isNotBlank()) {
                                    playbackErrorMessage = null
                                    playerFailureDiagnostic = null
                                    tgRecoveryStatus = "Session restored — resuming playback..."
                                    liveAutoRetries = 0
                                    rehydratedStreamUri = recovered.url
                                    sessionReloadNonce++
                                    Toast.makeText(context, "Stream session restored — resuming...", Toast.LENGTH_SHORT).show()
                                } else {
                                    tgRecoveryStatus = null
                                    val fallbackOrigin = activeSession.originPageUrl.ifBlank { "https://web.telegram.org/k/" }
                                    Toast.makeText(context, "Session closed — re-capturing from source...", Toast.LENGTH_SHORT).show()
                                    exoPlayer.stop()
                                    onRequestRecapture(
                                        PendingRecaptureRequest(
                                            oldUri = canonicalStreamUrl ?: activeSession.uri,
                                            title = activeSession.title,
                                            format = activeSession.format,
                                            originPageUrl = fallbackOrigin,
                                            telegramSourceUrl = activeSession.telegramSourceUrl,
                                            resumePositionMs = livePositionRef.longValue.coerceAtLeast(activeSession.resumePositionMs)
                                        )
                                    )
                                }
                            }
                        } else if (deadNow) {
                            val fallbackOrigin = activeSession.originPageUrl.ifBlank { "https://web.telegram.org/k/" }
                            Toast.makeText(context, "Session closed — re-capturing from source...", Toast.LENGTH_SHORT).show()
                            exoPlayer.stop()
                            onRequestRecapture(
                                PendingRecaptureRequest(
                                    oldUri = canonicalStreamUrl ?: activeSession.uri,
                                    title = activeSession.title,
                                    format = activeSession.format,
                                    originPageUrl = fallbackOrigin,
                                    telegramSourceUrl = activeSession.telegramSourceUrl,
                                    resumePositionMs = livePositionRef.longValue.coerceAtLeast(activeSession.resumePositionMs)
                                )
                            )
                        } else {
                            liveRetryJob?.cancel()
                            liveRetryJob = null
                            playbackErrorMessage = null
                            playerFailureDiagnostic = null
                            liveAutoRetries = 0
                            val resumePos = runCatching { exoPlayer.currentPosition }
                                .getOrDefault(0L)
                                .coerceAtLeast(livePositionRef.longValue)
                            exoPlayer.prepare()
                            if (!isTelegramProgressiveOnly && resumePos > 3000L) exoPlayer.seekTo(resumePos)
                            exoPlayer.playWhenReady = true
                        }
                    },
                    onClearError = {
                        playbackErrorMessage = null
                        playerFailureDiagnostic = null
                        liveAutoRetries = 0
                    },
                    onOpenVpn = { onShowVpnSheetChange(true) },
                    onUpdateSettings = onUpdateSettings,
                    onRequestRecapture = { req ->
                        exoPlayer.stop()
                        onRequestRecapture(req)
                    },
                    onExit = {
                        exoPlayer.stop()
                        onExitPlayback()
                    }
                )
            }
        }

        if (showVpnSheet) {
            SharedShreeVpnDialog(
                settings = settings,
                palette = palette,
                showSiteRulesTab = false,
                contextSubtitle = "Video Player Geo-Unlock & Stream Proxy",
                onUpdateSettings = { updated ->
                    onUpdateSettings(updated)
                    if (playbackErrorMessage != null) {
                        playbackErrorMessage = null
                        playerFailureDiagnostic = null
                    }
                },
                onClose = { onShowVpnSheetChange(false) }
            )
        }
    }
}

// Independent Media3 SubtitleView overlay so subtitle layout updates never force SurfaceView re-layout
@OptIn(UnstableApi::class)
@Composable
private fun VideoSubtitleLayer(
    subtitleScale: Float,
    isOsPipMode: Boolean,
    isMiniPopupMode: Boolean,
    isFullscreen: Boolean,
    onSubtitleViewReady: (SubtitleView) -> Unit
) {
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { ctx ->
            SubtitleView(ctx).apply {
                isFocusable = false
                isFocusableInTouchMode = false
                setApplyEmbeddedStyles(false)
                setApplyEmbeddedFontSizes(false)
                setStyle(
                    CaptionStyleCompat(
                        android.graphics.Color.WHITE,
                        android.graphics.Color.TRANSPARENT,
                        android.graphics.Color.TRANSPARENT,
                        CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW,
                        android.graphics.Color.BLACK,
                        null
                    )
                )
                setFractionalTextSize(SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * subtitleScale)
                setBottomPaddingFraction(
                    when {
                        isOsPipMode || isMiniPopupMode -> 0.08f
                        isFullscreen -> 0.27f
                        else -> 0.25f
                    }
                )
                onSubtitleViewReady(this)
            }
        }
    )
}

// Floating Before | After badge when GPU Split-Screen Compare is active
@Composable
private fun SplitCompareBadges(
    enhancedLabel: String,
    palette: NexusPalette,
    modifier: Modifier = Modifier
) {
    val metrics = LocalNexusMetrics.current
    Row(
        modifier = modifier.padding(top = metrics.scaledDp(64f)),
        horizontalArrangement = Arrangement.spacedBy(metrics.scaledDp(24f))
    ) {
        Text(
            text = "ORIGINAL",
            color = Color.White,
            fontSize = metrics.captionSp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .clip(RoundedCornerShape(metrics.radiusSm))
                .background(Color(0xA6000000))
                .padding(horizontal = metrics.gapSm, vertical = metrics.scaledDp(3f))
        )
        Text(
            text = enhancedLabel,
            color = palette.accent,
            fontSize = metrics.captionSp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .clip(RoundedCornerShape(metrics.radiusSm))
                .background(Color(0xA6000000))
                .padding(horizontal = metrics.gapSm, vertical = metrics.scaledDp(3f))
        )
    }
}

// Source-aware playback recovery dialog for offline files, network streams, VPN geo-blocks, and browser recapture
@Composable
private fun VideoPlaybackErrorDialog(
    errText: String,
    activeSession: ActiveMediaSession,
    canonicalStreamUrl: String?,
    resumePositionMs: Long,
    isNetworkStream: Boolean,
    isOfflineLocalFile: Boolean,
    isTelegramLiveProxy: Boolean,
    isDeadLocalProxy: Boolean,
    diag: BrowserVpnManager.StreamFailureDiagnostic?,
    isScreenActive: Boolean,
    showVpnSheet: Boolean,
    settings: NexusSettingsState,
    palette: NexusPalette,
    onRetry: () -> Unit,
    onClearError: () -> Unit,
    onOpenVpn: () -> Unit,
    onUpdateSettings: (NexusSettingsState) -> Unit,
    onRequestRecapture: (PendingRecaptureRequest) -> Unit,
    onExit: () -> Unit
) {
    val context = LocalContext.current
    val metrics = LocalNexusMetrics.current
    val offerVpnBypass = isNetworkStream && !isDeadLocalProxy && (diag?.shouldOfferVpnBypass == true || !settings.browserVpnEnabled)
    val canBrowserRecapture = isNetworkStream &&
        !isOfflineLocalFile &&
        !activeSession.isYourTube &&
        (isTelegramLiveProxy || activeSession.originPageUrl.startsWith("http", ignoreCase = true))
    val recaptureOrigin = if (canBrowserRecapture) {
        activeSession.originPageUrl.ifBlank {
            if (isTelegramLiveProxy) "https://web.telegram.org/k/" else ""
        }
    } else {
        ""
    }
    val errorPrimaryFocus = remember { FocusRequester() }
    val focusRetry = true
    val focusRecapture = false
    val focusBack = false

    BackHandler(enabled = isScreenActive && !showVpnSheet) { onExit() }
    TvModalFocusAnchor(
        focusRequester = errorPrimaryFocus,
        enabled = isScreenActive && !showVpnSheet,
        keys = arrayOf(errText, isDeadLocalProxy, recaptureOrigin, showVpnSheet)
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .zIndex(50f)
            .background(palette.solidBg.copy(alpha = 0.84f))
            .tvScrimDismiss { },
        contentAlignment = Alignment.Center
    ) {
        val errorTokens = LocalNexusTokens.current
        Column(
            modifier = Modifier
                .width(metrics.dialogWidthMedium)
                .heightIn(max = metrics.dialogMaxHeight)
                .cinemaDialogSurface(palette = palette, cornerRadius = errorTokens.radiusXl)
                .tvModalSurface(onDismiss = onExit)
                .padding(metrics.dialogInnerPad),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(metrics.gapMd)
        ) {
            Box(
                modifier = Modifier
                    .size(metrics.scaledDp(48f))
                    .clip(RoundedCornerShape(metrics.radiusLg))
                    .background(palette.danger.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                VectorIcon("REFRESH", palette.accent, Modifier.size(metrics.iconLg))
            }
            Text(
                text = when {
                    isOfflineLocalFile -> "Local Video Playback Issue"
                    isTelegramLiveProxy && isDeadLocalProxy -> "Stream Session Expired"
                    isTelegramLiveProxy -> "Stream Interrupted"
                    diag != null && diag.kind != BrowserVpnManager.StreamFailureKind.NONE -> diag.headline
                    else -> "Stream Unavailable"
                },
                color = palette.textPrimary,
                fontSize = metrics.titleSp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = activeSession.title,
                color = palette.accent,
                fontSize = metrics.bodySp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = errText,
                color = palette.textSecondary,
                fontSize = metrics.bodySp,
                maxLines = 3
            )
            Spacer(Modifier.height(metrics.scaledDp(2f)))
            Row(
                horizontalArrangement = Arrangement.spacedBy(metrics.gapMd),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .then(if (focusRetry) Modifier.focusRequester(errorPrimaryFocus) else Modifier)
                        .tvGlassFocusable(palette = palette, isSelected = focusRetry, cornerRadius = metrics.radiusMd) {
                            onRetry()
                        }
                        .padding(horizontal = metrics.padH, vertical = metrics.gapMd),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
                ) {
                    VectorIcon("PLAY", palette.accent, Modifier.size(metrics.iconSm))
                    Text("Retry", color = palette.textPrimary, fontSize = metrics.bodySp, fontWeight = FontWeight.Bold)
                }
                if (recaptureOrigin.isNotBlank()) {
                    Row(
                        modifier = Modifier
                            .then(if (focusRecapture) Modifier.focusRequester(errorPrimaryFocus) else Modifier)
                            .tvGlassFocusable(palette = palette, isSelected = focusRecapture, cornerRadius = metrics.radiusMd) {
                                onRequestRecapture(
                                    PendingRecaptureRequest(
                                        oldUri = canonicalStreamUrl ?: activeSession.uri,
                                        title = activeSession.title,
                                        format = activeSession.format,
                                        originPageUrl = recaptureOrigin,
                                        telegramSourceUrl = activeSession.telegramSourceUrl,
                                        resumePositionMs = resumePositionMs.coerceAtLeast(activeSession.resumePositionMs)
                                    )
                                )
                            }
                            .padding(horizontal = metrics.padH, vertical = metrics.gapMd),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
                    ) {
                        VectorIcon("REFRESH", palette.accent, Modifier.size(metrics.iconSm))
                        Text("Re-Capture from Source", color = palette.textPrimary, fontSize = metrics.bodySp, fontWeight = FontWeight.Bold)
                    }
                }
                Row(
                    modifier = Modifier
                        .then(if (focusBack) Modifier.focusRequester(errorPrimaryFocus) else Modifier)
                        .tvGlassFocusable(palette = palette, cornerRadius = metrics.radiusMd) { onExit() }
                        .padding(horizontal = metrics.padH, vertical = metrics.gapMd),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
                ) {
                    VectorIcon("BACK", palette.textSecondary, Modifier.size(metrics.iconSm))
                    Text("Back", color = palette.textSecondary, fontSize = metrics.bodySp, fontWeight = FontWeight.SemiBold)
                }
            }
            if (offerVpnBypass) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(metrics.gapMd),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .testTag("player_error_vpn_bypass_btn")
                            .tvGlassFocusable(palette = palette, isSelected = settings.browserVpnEnabled, cornerRadius = metrics.radiusMd) {
                                onClearError()
                                if (settings.browserVpnEnabled && settings.browserVpnMode == BrowserVpnMode.AUTO_COUNTRY) {
                                    val switched = BrowserVpnManager.failoverAndReconnect(context, settings, showToast = false)
                                    if (switched != null) {
                                        Toast.makeText(
                                            context,
                                            "Retrying via ${switched.flag} ${switched.countryName}...",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                } else {
                                    val updated = settings.copy(
                                        browserVpnEnabled = true,
                                        browserVpnModeId = BrowserVpnMode.AUTO_COUNTRY.id
                                    )
                                    onUpdateSettings(updated)
                                    BrowserVpnManager.refreshNodesAndConnect(
                                        context = context,
                                        settings = updated,
                                        autoConnectIfEnabled = true
                                    )
                                }
                            }
                            .padding(horizontal = metrics.padH, vertical = metrics.gapMd),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
                    ) {
                        VectorIcon("VPN", palette.accent, Modifier.size(metrics.iconSm))
                        Text(
                            text = if (settings.browserVpnEnabled) "Switch Relay" else "Bypass w/ ShreeVPN",
                            color = palette.accent,
                            fontSize = metrics.bodySp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    if (settings.browserVpnEnabled) {
                        Row(
                            modifier = Modifier
                                .testTag("player_error_go_direct_btn")
                                .tvGlassFocusable(palette = palette, cornerRadius = metrics.radiusMd) {
                                    val updated = settings.copy(browserVpnEnabled = false)
                                    onUpdateSettings(updated)
                                    BrowserVpnManager.syncWebViewProxy(enabled = false, mode = updated.browserVpnMode)
                                    onClearError()
                                    onRetry()
                                }
                                .padding(horizontal = metrics.padH, vertical = metrics.gapMd),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
                        ) {
                            VectorIcon("CLOSE", palette.textPrimary, Modifier.size(metrics.iconSm))
                            Text("Go Direct", color = palette.textPrimary, fontSize = metrics.bodySp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    Row(
                        modifier = Modifier
                            .testTag("player_error_open_vpn_btn")
                            .tvGlassFocusable(palette = palette, cornerRadius = metrics.radiusMd) { onOpenVpn() }
                            .padding(horizontal = metrics.padH, vertical = metrics.gapMd),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
                    ) {
                        VectorIcon("SLIDERS", palette.textPrimary, Modifier.size(metrics.iconSm))
                        Text("Pick Country", color = palette.textPrimary, fontSize = metrics.bodySp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

// Isolated hardware/GLSL video surface host decoupled from OSD and subtitle layout passes
@OptIn(UnstableApi::class)
@Composable
private fun IsolatedVideoPlaybackSurface(
    player: ExoPlayer,
    resizeMode: Int,
    aiEnhanceMode: AiEnhanceMode,
    aiEnhanceStrength: Float,
    splitCompare: Boolean,
    onRefsReady: (AspectRatioFrameLayout, AiEnhanceVideoView) -> Unit,
    modifier: Modifier = Modifier
) {
    var localAspect by remember { mutableStateOf<AspectRatioFrameLayout?>(null) }
    var localGlView by remember { mutableStateOf<AiEnhanceVideoView?>(null) }
    var lastAttachedPlayer by remember { mutableStateOf<ExoPlayer?>(null) }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            FrameLayout(ctx).apply {
                setBackgroundColor(android.graphics.Color.BLACK)
                keepScreenOn = true
                isFocusable = false
                isFocusableInTouchMode = false
                descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS

                val aspectFrame = AspectRatioFrameLayout(ctx).apply {
                    layoutParams = FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        Gravity.CENTER
                    )
                    this.resizeMode = resizeMode
                }

                val glVideo = AiEnhanceVideoView(ctx, initialMode = aiEnhanceMode).apply {
                    layoutParams = FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT
                    )
                    setEnhanceStrength(aiEnhanceStrength)
                    setSplitCompare(splitCompare)
                    attachPlayer(player)
                }

                aspectFrame.addView(glVideo)
                addView(aspectFrame)

                localAspect = aspectFrame
                localGlView = glVideo
                lastAttachedPlayer = player
                onRefsReady(aspectFrame, glVideo)
            }
        },
        update = {
            if (localAspect?.resizeMode != resizeMode) {
                localAspect?.resizeMode = resizeMode
            }
            localGlView?.setEnhanceMode(aiEnhanceMode)
            localGlView?.setEnhanceStrength(aiEnhanceStrength)
            localGlView?.setSplitCompare(splitCompare)
            if (lastAttachedPlayer !== player) {
                localGlView?.attachPlayer(player)
                lastAttachedPlayer = player
            }
        }
    )
}

// Compact floating corner Mini Pop-Up Player overlay when docked while browsing ShreeSurf or Live TV
@Composable
private fun MiniPopupPlayerOverlay(
    player: ExoPlayer,
    title: String,
    isPlaying: Boolean,
    hasError: Boolean,
    supportsSystemPip: Boolean,
    palette: NexusPalette,
    onExpand: () -> Unit,
    onEnterOsPip: () -> Unit,
    onClose: () -> Unit
) {
    val metrics = LocalNexusMetrics.current
    var controlsVisible by remember { mutableStateOf(true) }
    var isMuted by remember(player) {
        mutableStateOf(runCatching { player.volume <= 0.01f }.getOrDefault(false))
    }

    LaunchedEffect(controlsVisible, isPlaying, hasError) {
        if (controlsVisible && isPlaying && !hasError) {
            delay(3200L)
            controlsVisible = false
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { controlsVisible = !controlsVisible },
                    onDoubleTap = { onExpand() }
                )
            }
    ) {
        AnimatedVisibility(
            visible = controlsVisible || hasError || !isPlaying,
            enter = fadeIn(tween(150)),
            exit = fadeOut(tween(180)),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color(0xB8000000), Color(0x30000000), Color(0xCC000000))
                        )
                    )
                    .padding(horizontal = metrics.gapSm, vertical = metrics.gapXs)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(metrics.gapXs)
                ) {
                    Text(
                        text = if (hasError) "Playback Issue • Tap Expand" else title,
                        color = if (hasError) palette.danger else Color.White,
                        fontSize = metrics.captionSp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (supportsSystemPip) {
                        Box(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .size(metrics.controlPillHeight)
                                .testTag("mini_popup_os_pip_btn")
                                .tvGlassFocusable(palette = palette, cornerRadius = metrics.radiusSm) {
                                    onEnterOsPip()
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            VectorIcon("PIP", palette.accent, Modifier.size(metrics.iconSm))
                        }
                    }
                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .size(metrics.controlPillHeight)
                            .testTag("mini_popup_close_btn")
                            .tvGlassFocusable(palette = palette, cornerRadius = metrics.radiusSm) {
                                onClose()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        VectorIcon("CLOSE", Color.White, Modifier.size(metrics.iconSm))
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("mini_popup_expand_btn")
                            .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = metrics.radiusSm) {
                                onExpand()
                            }
                            .padding(horizontal = metrics.gapSm, vertical = metrics.gapXs),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(metrics.gapXs)
                    ) {
                        VectorIcon("FULLSCREEN", palette.accent, Modifier.size(metrics.iconSm))
                        Text(
                            text = "Expand",
                            color = palette.accent,
                            fontSize = metrics.microSp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(metrics.gapXs)
                    ) {
                        Box(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .size(metrics.controlPillHeight)
                                .testTag("mini_popup_play_pause_btn")
                                .tvGlassFocusable(palette = palette, cornerRadius = metrics.radiusSm) {
                                    runCatching { if (player.isPlaying) player.pause() else player.play() }
                                    controlsVisible = true
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            VectorIcon(
                                type = if (isPlaying) "PAUSE" else "PLAY",
                                tint = Color.White,
                                modifier = Modifier.size(metrics.iconSm)
                            )
                        }
                        Box(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .size(metrics.controlPillHeight)
                                .testTag("mini_popup_mute_btn")
                                .tvGlassFocusable(palette = palette, isSelected = isMuted, cornerRadius = metrics.radiusSm) {
                                    val nextMuted = !isMuted
                                    isMuted = nextMuted
                                    runCatching { player.volume = if (nextMuted) 0f else 1f }
                                    controlsVisible = true
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            VectorIcon(
                                type = if (isMuted) "MUTE" else "VOLUME",
                                tint = if (isMuted) palette.danger else Color.White,
                                modifier = Modifier.size(metrics.iconSm)
                            )
                        }
                    }
                }
            }
        }
    }
}
