package tv.shree.nexus.engine

import android.app.ActivityManager
import android.content.Context
import android.net.Uri
import android.os.Build
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.trackselection.AdaptiveTrackSelection
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.upstream.DefaultAllocator
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.mkv.MatroskaExtractor
import tv.shree.nexus.model.ActiveMediaSession
import tv.shree.nexus.model.DecoderPriority
import tv.shree.nexus.model.NexusSettingsState
import tv.shree.nexus.model.VideoQualityVariant
import tv.shree.nexus.ui.components.StreamQualityController
import java.util.Locale

/**
 * Shared hardware-first video decoder selector for Android TV chips (MediaTek, Amlogic, Realtek).
 * Keeps every compatible decoder in the list so Media3's decoder fallback still works seamlessly
 * if a hardware codec fails to initialize or throws during playback.
 */
@OptIn(UnstableApi::class)
internal fun buildTvMediaCodecSelector(priority: DecoderPriority): MediaCodecSelector {
    return MediaCodecSelector { mimeType, requiresSecureDecoder, requiresTunnelingDecoder ->
        val available = MediaCodecUtil.getDecoderInfos(mimeType, requiresSecureDecoder, requiresTunnelingDecoder)
        if (available.size <= 1 || !mimeType.startsWith("video/", ignoreCase = true)) {
            return@MediaCodecSelector available
        }
        val preferSw = priority == DecoderPriority.SW_FALLBACK
        available.sortedWith(
            compareBy { info ->
                val isSw = isSoftwareVideoDecoder(info.name, info.softwareOnly, info.hardwareAccelerated)
                when {
                    preferSw && isSw -> 0
                    preferSw -> 1
                    isSw -> 1
                    else -> 0
                }
            }
        )
    }
}

internal fun isSoftwareVideoDecoder(
    name: String,
    softwareOnly: Boolean = false,
    hardwareAccelerated: Boolean = true
): Boolean {
    if (softwareOnly) return true
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && !hardwareAccelerated) return true
    val lower = name.lowercase(Locale.US)
    return lower.startsWith("omx.google.") ||
        lower.startsWith("c2.android.") ||
        lower.contains(".sw.") ||
        lower.startsWith("omx.ffmpeg.")
}

/**
 * Build a RAM-tier-aware DefaultTrackSelector tuned for smooth HLS adaptive switching
 * without black-flash non-seamless surface resets on budget Android TV SoCs.
 */
@OptIn(UnstableApi::class)
internal fun buildTvTrackSelector(appCtx: Context, ramTier: DeviceRamTier): DefaultTrackSelector {
    val adaptiveFactory = when (ramTier) {
        DeviceRamTier.ULTRA_LEAN_1GB -> AdaptiveTrackSelection.Factory(
            /* minDurationForQualityIncreaseMs = */ 15_000,
            /* maxDurationForQualityDecreaseMs = */ 12_000,
            /* minDurationToRetainAfterDiscardMs = */ 12_000,
            /* bandwidthFraction = */ 0.65f
        )
        DeviceRamTier.CONSTRAINED_2GB -> AdaptiveTrackSelection.Factory(
            /* minDurationForQualityIncreaseMs = */ 12_000,
            /* maxDurationForQualityDecreaseMs = */ 15_000,
            /* minDurationToRetainAfterDiscardMs = */ 15_000,
            /* bandwidthFraction = */ 0.72f
        )
        DeviceRamTier.STANDARD -> AdaptiveTrackSelection.Factory(
            /* minDurationForQualityIncreaseMs = */ 10_000,
            /* maxDurationForQualityDecreaseMs = */ 20_000,
            /* minDurationToRetainAfterDiscardMs = */ 20_000,
            /* bandwidthFraction = */ 0.78f
        )
    }
    val allowNonSeamless = ramTier == DeviceRamTier.STANDARD
    return DefaultTrackSelector(appCtx, adaptiveFactory).apply {
        parameters = buildUponParameters()
            .setAllowVideoNonSeamlessAdaptiveness(allowNonSeamless)
            .setAllowVideoMixedMimeTypeAdaptiveness(false)
            .setTunnelingEnabled(false)
            .setExceedRendererCapabilitiesIfNecessary(true)
            .build()
    }
}

/**
 * Dedicated, clean VOD / Stream / HLS / YouTube / Telegram playback engine built for Android TV
 * and 32-bit low-RAM Google TV hardware.
 *
 * Guarantees:
 * - Hardware-first MediaCodec ordering with full software decoder fallback enabled.
 * - Chunkless HLS preparation + retry policy + RAM-aware adaptive downshift to reduce stalls.
 * - `VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF` to prevent Android 14 MediaTek/Amlogic display
 *   surface buffer re-allocation glitches and frame-looping artifacts.
 * - RAM-aware `DefaultAllocator(trimOnReset = true)` so stop/dispose immediately releases buffers.
 */
@OptIn(UnstableApi::class)
object VideoPlayerEngine {

    private const val VIDEO_JOINING_TIME_MS = 5_000L
    private const val HLS_MIN_RETRY_COUNT = 4

    data class BuiltPlayerSession(
        val player: ExoPlayer,
        val mediaSourceFactory: DefaultMediaSourceFactory,
        val hlsMediaSourceFactory: HlsMediaSource.Factory,
        val bandwidthMeter: DefaultBandwidthMeter,
        val isHlsStream: Boolean
    )

    fun isLikelyHlsUri(uri: String, formatHint: String): Boolean {
        val fmtUpper = formatHint.uppercase(Locale.US)
        if (fmtUpper.startsWith("HLS") || fmtUpper.contains("M3U8")) return true
        val lower = uri.lowercase(Locale.US).substringBefore('?').substringBefore('#')
        return lower.endsWith(".m3u8") || lower.contains("/hls/") || lower.contains("playlist.m3u8")
    }

    fun createPlaybackSession(
        context: Context,
        session: ActiveMediaSession,
        effectiveStreamUri: String,
        settings: NexusSettingsState,
        isNetworkStream: Boolean,
        isTelegramLiveProxy: Boolean,
        isTelegramProgressiveOnly: Boolean,
        isDeadLocalProxy: Boolean,
        useCloudTranscoder: Boolean,
        initialResumeMs: Long
    ): BuiltPlayerSession {
        // Free any parked or checked-out Live TV ExoPlayer immediately to prevent hardware MediaCodec contention
        ExoPlayerPool.evictForVodPlayback()

        val appCtx = context.applicationContext
        val ramTier = MemoryGuardEngine.detectDeviceRamTier(appCtx)
        val isHlsStream = isNetworkStream &&
            !isTelegramLiveProxy &&
            !useCloudTranscoder &&
            isLikelyHlsUri(effectiveStreamUri, session.format)

        val connectTimeout = if (useCloudTranscoder || isTelegramLiveProxy) 22_000 else 12_000
        val readTimeout = when {
            isTelegramLiveProxy -> 65_000
            useCloudTranscoder -> 30_000
            isHlsStream -> 25_000
            else -> 20_000
        }

        val headers = session.headers.toMutableMap()
        if (isTelegramLiveProxy) {
            headers["X-Shree-Player"] = "1"
        }
        if (headers.keys.none { it.equals("User-Agent", ignoreCase = true) }) {
            headers["User-Agent"] = ShreeSurfCoreEngine.cachedHttpUserAgent()
        }
        if (useCloudTranscoder) {
            headers.entries.find { it.key.equals("Referer", ignoreCase = true) }?.value?.let {
                headers["X-Original-Referer"] = it
            }
            headers.entries.find { it.key.equals("Cookie", ignoreCase = true) }?.value?.let {
                headers["X-Original-Cookie"] = it
            }
            headers.entries.find { it.key.equals("User-Agent", ignoreCase = true) }?.value?.let {
                headers["X-Original-UA"] = it
            }
            if (settings.transcoderAccessToken.isNotBlank()) {
                headers["Authorization"] = "Bearer ${settings.transcoderAccessToken.trim()}"
            }
        }

        val bandwidthMeter = DefaultBandwidthMeter.Builder(appCtx).build()

        val httpFactory = androidx.media3.datasource.DataSource.Factory {
            BrowserVpnManager.createMedia3HttpDataSource(
                headers = headers,
                connectTimeoutMs = connectTimeout,
                readTimeoutMs = readTimeout,
                bypassProxy = isTelegramLiveProxy || session.isYourTube
            )
        }
        val dataSourceFactory = DefaultDataSource.Factory(appCtx, httpFactory).apply {
            setTransferListener(bandwidthMeter)
        }
        val extractorsFactory = DefaultExtractorsFactory().apply {
            setConstantBitrateSeekingEnabled(true)
            if (isTelegramProgressiveOnly) {
                // Progressive-only fallback: start decoding Cluster 0 immediately without seeking to EOF Cues
                setMatroskaExtractorFlags(MatroskaExtractor.FLAG_DISABLE_SEEK_FOR_CUES)
            }
        }
        val loadErrorPolicy = DefaultLoadErrorHandlingPolicy(
            if (isHlsStream) HLS_MIN_RETRY_COUNT else DefaultLoadErrorHandlingPolicy.DEFAULT_MIN_LOADABLE_RETRY_COUNT
        )
        val mediaSourceFactory = DefaultMediaSourceFactory(dataSourceFactory, extractorsFactory)
            .setLoadErrorHandlingPolicy(loadErrorPolicy)
        val hlsMediaSourceFactory = HlsMediaSource.Factory(dataSourceFactory)
            .setAllowChunklessPreparation(true)
            .setLoadErrorHandlingPolicy(loadErrorPolicy)

        val renderersFactory = object : DefaultRenderersFactory(appCtx) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean
            ): AudioSink {
                return DefaultAudioSink.Builder(context)
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .setAudioProcessors(arrayOf(AudioAiEngine.createExoAudioProcessor()))
                    .build()
            }
        }.apply {
            setEnableDecoderFallback(true)
            setAllowedVideoJoiningTimeMs(VIDEO_JOINING_TIME_MS)
            setMediaCodecSelector(buildTvMediaCodecSelector(settings.decoderPriority))
            // Keep HW MediaCodec first in HW_FIRST/AUTO while allowing FFmpeg audio fallback for DD+ 5.1 / AC3 / DTS
            val extMode = when (settings.decoderPriority) {
                DecoderPriority.HW_FIRST -> DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON
                DecoderPriority.AUTO -> DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON
                DecoderPriority.SW_FALLBACK -> DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER
            }
            setExtensionRendererMode(extMode)
        }

        val trackSelector = buildTvTrackSelector(appCtx, ramTier)

        val isLocalPlayback = !isNetworkStream && !isTelegramLiveProxy
        val loadControl = buildLoadControl(
            appCtx = appCtx,
            settings = settings,
            isLocalPlayback = isLocalPlayback,
            isTelegramLiveProxy = isTelegramLiveProxy,
            isHlsStream = isHlsStream
        )

        val audioAttrs = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()

        val player = ExoPlayer.Builder(appCtx, renderersFactory)
            .setMediaSourceFactory(mediaSourceFactory)
            .setTrackSelector(trackSelector)
            .setBandwidthMeter(bandwidthMeter)
            .setLoadControl(loadControl)
            .setAudioAttributes(audioAttrs, true)
            .setHandleAudioBecomingNoisy(true)
            .build()
            .apply {
                videoScalingMode = C.VIDEO_SCALING_MODE_SCALE_TO_FIT
                // Disable seamless frame-rate surface switching to prevent MediaTek/Mali TV BufferQueue frame-loop bugs
                videoChangeFrameRateStrategy = C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF
                if (isNetworkStream && !useCloudTranscoder && !isTelegramLiveProxy) {
                    StreamQualityController.applyQualityCap(this, settings.streamQualityCap)
                }
            }

        if (!isDeadLocalProxy) {
            loadMediaIntoPlayer(
                player = player,
                mediaSourceFactory = mediaSourceFactory,
                hlsMediaSourceFactory = hlsMediaSourceFactory,
                videoUri = effectiveStreamUri,
                audioUri = if (useCloudTranscoder) "" else session.audioUri,
                formatHint = if (useCloudTranscoder) "" else session.format,
                startPositionMs = if (initialResumeMs > 3_000L && !useCloudTranscoder && !isTelegramProgressiveOnly) {
                    initialResumeMs
                } else {
                    0L
                },
                playWhenReady = true
            )
        }

        return BuiltPlayerSession(
            player = player,
            mediaSourceFactory = mediaSourceFactory,
            hlsMediaSourceFactory = hlsMediaSourceFactory,
            bandwidthMeter = bandwidthMeter,
            isHlsStream = isHlsStream
        )
    }

    fun switchQualityVariant(
        player: ExoPlayer,
        mediaSourceFactory: DefaultMediaSourceFactory,
        hlsMediaSourceFactory: HlsMediaSource.Factory? = null,
        variant: VideoQualityVariant
    ): Long {
        if (variant.videoUrl.isBlank()) return 0L
        val resumePos = runCatching { player.currentPosition.coerceAtLeast(0L) }.getOrDefault(0L)
        val shouldPlay = runCatching { player.playWhenReady }.getOrDefault(true)
        loadMediaIntoPlayer(
            player = player,
            mediaSourceFactory = mediaSourceFactory,
            hlsMediaSourceFactory = hlsMediaSourceFactory,
            videoUri = variant.videoUrl,
            audioUri = variant.audioUrl,
            formatHint = "",
            startPositionMs = resumePos,
            playWhenReady = shouldPlay
        )
        return resumePos
    }

    fun releaseSafely(player: ExoPlayer?) {
        if (player == null) return
        runCatching {
            player.playWhenReady = false
            player.clearVideoSurface()
            player.stop()
            player.clearMediaItems()
            player.release()
        }
    }

    private fun createOptimalMediaSource(
        mediaSourceFactory: DefaultMediaSourceFactory,
        hlsMediaSourceFactory: HlsMediaSource.Factory?,
        item: MediaItem,
        videoUri: String,
        formatHint: String
    ): MediaSource {
        return if (hlsMediaSourceFactory != null && isLikelyHlsUri(videoUri, formatHint)) {
            hlsMediaSourceFactory.createMediaSource(item)
        } else {
            mediaSourceFactory.createMediaSource(item)
        }
    }

    private fun loadMediaIntoPlayer(
        player: ExoPlayer,
        mediaSourceFactory: DefaultMediaSourceFactory,
        hlsMediaSourceFactory: HlsMediaSource.Factory?,
        videoUri: String,
        audioUri: String,
        formatHint: String,
        startPositionMs: Long,
        playWhenReady: Boolean
    ) {
        runCatching {
            val builder = MediaItem.Builder().setUri(Uri.parse(videoUri))
            val fmtUpper = formatHint.uppercase(Locale.US)
            when {
                fmtUpper.startsWith("HLS") || isLikelyHlsUri(videoUri, formatHint) ->
                    builder.setMimeType(MimeTypes.APPLICATION_M3U8)
                fmtUpper.startsWith("DASH") ->
                    builder.setMimeType(MimeTypes.APPLICATION_MPD)
            }
            val primaryItem = builder.build()
            if (audioUri.isNotBlank()) {
                val videoSrc = createOptimalMediaSource(
                    mediaSourceFactory = mediaSourceFactory,
                    hlsMediaSourceFactory = hlsMediaSourceFactory,
                    item = primaryItem,
                    videoUri = videoUri,
                    formatHint = formatHint
                )
                val audioSrc = mediaSourceFactory.createMediaSource(MediaItem.fromUri(Uri.parse(audioUri)))
                val merged = MergingMediaSource(videoSrc, audioSrc)
                if (startPositionMs > 0L) {
                    player.setMediaSource(merged, startPositionMs)
                } else {
                    player.setMediaSource(merged)
                }
            } else if (hlsMediaSourceFactory != null && isLikelyHlsUri(videoUri, formatHint)) {
                val hlsSource = hlsMediaSourceFactory.createMediaSource(primaryItem)
                if (startPositionMs > 0L) {
                    player.setMediaSource(hlsSource, startPositionMs)
                } else {
                    player.setMediaSource(hlsSource)
                }
            } else {
                if (startPositionMs > 0L) {
                    player.setMediaItem(primaryItem, startPositionMs)
                } else {
                    player.setMediaItem(primaryItem)
                }
            }
            player.prepare()
            player.playWhenReady = playWhenReady
        }
    }

    private fun buildLoadControl(
        appCtx: Context,
        settings: NexusSettingsState,
        isLocalPlayback: Boolean,
        isTelegramLiveProxy: Boolean,
        isHlsStream: Boolean
    ): DefaultLoadControl {
        val am = appCtx.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val ramTier = MemoryGuardEngine.detectDeviceRamTier(appCtx)
        val isUltraLean = ramTier == DeviceRamTier.ULTRA_LEAN_1GB
        val isConstrained = ramTier != DeviceRamTier.STANDARD

        val builder = DefaultLoadControl.Builder()
            .setAllocator(DefaultAllocator(true, C.DEFAULT_BUFFER_SEGMENT_SIZE))

        if (isLocalPlayback) {
            builder.setBufferDurationsMs(
                when (ramTier) {
                    DeviceRamTier.ULTRA_LEAN_1GB -> 5_000
                    DeviceRamTier.CONSTRAINED_2GB -> 8_000
                    DeviceRamTier.STANDARD -> DefaultLoadControl.DEFAULT_MIN_BUFFER_MS
                },
                when (ramTier) {
                    DeviceRamTier.ULTRA_LEAN_1GB -> 12_000
                    DeviceRamTier.CONSTRAINED_2GB -> 24_000
                    DeviceRamTier.STANDARD -> DefaultLoadControl.DEFAULT_MAX_BUFFER_MS
                },
                500,
                1_000
            )
            builder.setBackBuffer(
                when (ramTier) {
                    DeviceRamTier.ULTRA_LEAN_1GB -> 15_000
                    DeviceRamTier.CONSTRAINED_2GB -> 30_000
                    DeviceRamTier.STANDARD -> 45_000
                },
                /* retainBackBufferFromKeyframe = */ true
            )
            if (isUltraLean) {
                builder.setTargetBufferBytes(24 * 1024 * 1024)
            }
            builder.setPrioritizeTimeOverSizeThresholds(!isUltraLean)
            return builder.build()
        }

        // Honor configured advance buffer up to 120s (2 min) while targetBufferBytes enforces RAM safety on 1-2 GB TVs
        val minBufMs = when (ramTier) {
            DeviceRamTier.ULTRA_LEAN_1GB -> (settings.minBufferSec.coerceIn(4, 10)) * 1000
            DeviceRamTier.CONSTRAINED_2GB -> (settings.minBufferSec.coerceIn(4, 18)) * 1000
            DeviceRamTier.STANDARD -> (settings.minBufferSec.coerceIn(2, 120)) * 1000
        }
        val maxBufMs = when (ramTier) {
            DeviceRamTier.ULTRA_LEAN_1GB -> (settings.maxBufferSec.coerceIn(15, 120) * 1000).coerceAtLeast(minBufMs + 10_000)
            DeviceRamTier.CONSTRAINED_2GB -> (settings.maxBufferSec.coerceIn(15, 120) * 1000).coerceAtLeast(minBufMs + 12_000)
            DeviceRamTier.STANDARD -> (settings.maxBufferSec.coerceIn(20, 300) * 1000).coerceAtLeast(minBufMs + 15_000)
        }
        // Minimize startup/seek resume delay while ensuring enough rebuffer cushion to avoid stutter loops
        val startBufMs = if (isTelegramLiveProxy || isUltraLean) {
            settings.startBufferMs.coerceIn(900, minBufMs.coerceAtMost(1_500))
        } else {
            settings.startBufferMs.coerceIn(800, minBufMs.coerceAtMost(2_200))
        }
        val rebufMs = if (isTelegramLiveProxy || isUltraLean) {
            settings.rebufferMs.coerceIn(startBufMs.coerceAtLeast(1_500), minBufMs.coerceAtMost(3_000))
        } else {
            val rebufFloor = 2_000.coerceAtMost(minBufMs).coerceAtLeast(startBufMs)
            settings.rebufferMs.coerceIn(rebufFloor, minBufMs)
        }

        // Retain only already-played continuous window (15s on 1GB TV, 30s on 2GB, 45s on 3GB+) — zero backward network prefetch
        val backBufferMs = when (ramTier) {
            DeviceRamTier.ULTRA_LEAN_1GB -> 15_000
            DeviceRamTier.CONSTRAINED_2GB -> 30_000
            DeviceRamTier.STANDARD -> 45_000
        }

        builder
            .setBufferDurationsMs(minBufMs, maxBufMs, startBufMs, rebufMs)
            .setBackBuffer(backBufferMs, /* retainBackBufferFromKeyframe = */ true)

        val memClassMb = (am?.memoryClass ?: 192).coerceAtLeast(96)
        val ramSafeCapMb = when (ramTier) {
            DeviceRamTier.ULTRA_LEAN_1GB -> 28
            DeviceRamTier.CONSTRAINED_2GB -> if (memClassMb >= 256) 48 else 40
            DeviceRamTier.STANDARD -> 96
        }
        val effectiveCapMb = when {
            settings.bufferSizeMb > 0 -> settings.bufferSizeMb.coerceAtMost(ramSafeCapMb)
            isConstrained -> ramSafeCapMb
            else -> 0
        }
        if (effectiveCapMb > 0) {
            builder.setTargetBufferBytes(effectiveCapMb * 1024 * 1024)
            // Enforce hard byte ceiling on 1-2 GB TVs so 120s forward + 15-30s retention never blows out JVM heap
            builder.setPrioritizeTimeOverSizeThresholds(!isConstrained && settings.bufferSizeMb <= 0)
        } else {
            builder.setPrioritizeTimeOverSizeThresholds(true)
        }
        return builder.build()
    }
}
