package tv.shree.nexus.engine

import android.app.ActivityManager
import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.upstream.DefaultAllocator
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.mkv.MatroskaExtractor
import tv.shree.nexus.model.ActiveMediaSession
import tv.shree.nexus.model.DecoderPriority
import tv.shree.nexus.model.NexusSettingsState
import tv.shree.nexus.model.VideoQualityVariant
import tv.shree.nexus.ui.components.StreamQualityController

/**
 * Dedicated, clean VOD / Stream / YouTube / Telegram playback engine built for Android TV
 * and 32-bit low-RAM Google TV hardware.
 *
 * Guarantees:
 * - Deterministic hardware/software decoder setup with fallback enabled.
 * - `VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF` to prevent Android 14 MediaTek/Amlogic display
 *   surface buffer re-allocation glitches and frame-looping artifacts.
 * - RAM-aware `DefaultAllocator(trimOnReset = true)` so stop/dispose immediately releases buffers.
 * - Clean single-source and split-track (`MergingMediaSource`) construction + in-place quality switching.
 */
@OptIn(UnstableApi::class)
object VideoPlayerEngine {

    data class BuiltPlayerSession(
        val player: ExoPlayer,
        val mediaSourceFactory: DefaultMediaSourceFactory
    )

    // Creates a clean VOD playback session with non-forced decoder selection and optional runtime SW fallback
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
        initialResumeMs: Long,
        forceSoftwareFallback: Boolean = false
    ): BuiltPlayerSession {
        // Free any parked or checked-out Live TV ExoPlayer immediately to prevent hardware MediaCodec contention
        ExoPlayerPool.evictForVodPlayback()

        val appCtx = context.applicationContext
        val connectTimeout = if (useCloudTranscoder || isTelegramLiveProxy) 22_000 else 12_000
        val readTimeout = when {
            isTelegramLiveProxy -> 65_000
            useCloudTranscoder -> 30_000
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

        val httpFactory = androidx.media3.datasource.DataSource.Factory {
            BrowserVpnManager.createMedia3HttpDataSource(
                headers = headers,
                connectTimeoutMs = connectTimeout,
                readTimeoutMs = readTimeout,
                bypassProxy = isTelegramLiveProxy || session.isYourTube
            )
        }
        val dataSourceFactory = DefaultDataSource.Factory(appCtx, httpFactory)
        val extractorsFactory = DefaultExtractorsFactory().apply {
            setConstantBitrateSeekingEnabled(true)
            if (isTelegramProgressiveOnly) {
                // Progressive-only fallback: start decoding Cluster 0 immediately without seeking to EOF Cues
                setMatroskaExtractorFlags(MatroskaExtractor.FLAG_DISABLE_SEEK_FOR_CUES)
            }
        }
        val mediaSourceFactory = DefaultMediaSourceFactory(dataSourceFactory, extractorsFactory)

        // Configure renderers with decoder fallback enabled and software-first selector on fallback
        val codecSelector = DeviceHardwareCapabilities.createMediaCodecSelector(
            priority = settings.decoderPriority,
            forceSoftwareFallback = forceSoftwareFallback
        )
        val extMode = DeviceHardwareCapabilities.resolveExtensionRendererMode(
            priority = settings.decoderPriority,
            forceSoftwareFallback = forceSoftwareFallback
        )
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
            setMediaCodecSelector(codecSelector)
            setExtensionRendererMode(extMode)
        }

        val isLocalPlayback = !isNetworkStream && !isTelegramLiveProxy
        val loadControl = buildLoadControl(
            appCtx = appCtx,
            settings = settings,
            isLocalPlayback = isLocalPlayback,
            isTelegramLiveProxy = isTelegramLiveProxy
        )

        val audioAttrs = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()

        val player = ExoPlayer.Builder(appCtx, renderersFactory)
            .setMediaSourceFactory(mediaSourceFactory)
            .setLoadControl(loadControl)
            .setAudioAttributes(audioAttrs, true)
            .setHandleAudioBecomingNoisy(true)
            .build()
            .apply {
                videoScalingMode = C.VIDEO_SCALING_MODE_SCALE_TO_FIT
                videoChangeFrameRateStrategy = C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF
                if (isNetworkStream && !useCloudTranscoder && !isTelegramLiveProxy) {
                    StreamQualityController.applyQualityCap(this, settings.streamQualityCap)
                }
            }

        if (!isDeadLocalProxy) {
            loadMediaIntoPlayer(
                player = player,
                mediaSourceFactory = mediaSourceFactory,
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

        return BuiltPlayerSession(player = player, mediaSourceFactory = mediaSourceFactory)
    }

    fun switchQualityVariant(
        player: ExoPlayer,
        mediaSourceFactory: DefaultMediaSourceFactory,
        variant: VideoQualityVariant
    ): Long {
        if (variant.videoUrl.isBlank()) return 0L
        val resumePos = runCatching { player.currentPosition.coerceAtLeast(0L) }.getOrDefault(0L)
        val shouldPlay = runCatching { player.playWhenReady }.getOrDefault(true)
        loadMediaIntoPlayer(
            player = player,
            mediaSourceFactory = mediaSourceFactory,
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

    private fun loadMediaIntoPlayer(
        player: ExoPlayer,
        mediaSourceFactory: DefaultMediaSourceFactory,
        videoUri: String,
        audioUri: String,
        formatHint: String,
        startPositionMs: Long,
        playWhenReady: Boolean
    ) {
        runCatching {
            val builder = MediaItem.Builder().setUri(Uri.parse(videoUri))
            val fmtUpper = formatHint.uppercase()
            when {
                fmtUpper.startsWith("HLS") -> builder.setMimeType(MimeTypes.APPLICATION_M3U8)
                fmtUpper.startsWith("DASH") -> builder.setMimeType(MimeTypes.APPLICATION_MPD)
            }
            val primaryItem = builder.build()
            if (audioUri.isNotBlank()) {
                val videoSrc = mediaSourceFactory.createMediaSource(primaryItem)
                val audioSrc = mediaSourceFactory.createMediaSource(MediaItem.fromUri(Uri.parse(audioUri)))
                val merged = MergingMediaSource(videoSrc, audioSrc)
                if (startPositionMs > 0L) {
                    player.setMediaSource(merged, startPositionMs)
                } else {
                    player.setMediaSource(merged)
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
        isTelegramLiveProxy: Boolean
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
                builder.setTargetBufferBytes(20 * 1024 * 1024)
            }
            builder.setPrioritizeTimeOverSizeThresholds(!isUltraLean)
            return builder.build()
        }

        // Honor configured advance buffer up to 120s (2 min) while targetBufferBytes enforces RAM safety on 1-2 GB TVs
        val minBufMs = when (ramTier) {
            DeviceRamTier.ULTRA_LEAN_1GB -> (settings.minBufferSec.coerceIn(2, 8)) * 1000
            DeviceRamTier.CONSTRAINED_2GB -> (settings.minBufferSec.coerceIn(2, 15)) * 1000
            DeviceRamTier.STANDARD -> (settings.minBufferSec.coerceIn(2, 120)) * 1000
        }
        val maxBufMs = when (ramTier) {
            DeviceRamTier.ULTRA_LEAN_1GB -> (settings.maxBufferSec.coerceIn(15, 120) * 1000).coerceAtLeast(minBufMs + 8_000)
            DeviceRamTier.CONSTRAINED_2GB -> (settings.maxBufferSec.coerceIn(15, 120) * 1000).coerceAtLeast(minBufMs + 10_000)
            DeviceRamTier.STANDARD -> (settings.maxBufferSec.coerceIn(20, 300) * 1000).coerceAtLeast(minBufMs + 15_000)
        }
        // Minimize startup/seek resume delay without exceeding minBufMs
        val startBufMs = if (isTelegramLiveProxy || isUltraLean) {
            settings.startBufferMs.coerceIn(800, minBufMs.coerceAtMost(1_500))
        } else {
            settings.startBufferMs.coerceIn(800, minBufMs.coerceAtMost(2_500))
        }
        val rebufMs = if (isTelegramLiveProxy || isUltraLean) {
            settings.rebufferMs.coerceIn(startBufMs, minBufMs.coerceAtMost(2_500))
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
            DeviceRamTier.ULTRA_LEAN_1GB -> 20
            DeviceRamTier.CONSTRAINED_2GB -> if (isTelegramLiveProxy) 28 else if (memClassMb >= 256) 36 else 28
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
