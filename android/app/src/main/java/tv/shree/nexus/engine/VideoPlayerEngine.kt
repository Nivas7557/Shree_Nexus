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
        // Free any parked Live TV ExoPlayer immediately so TV hardware MediaCodec slots never contend
        ExoPlayerPool.evictIdle()

        val appCtx = context.applicationContext
        val httpFactory = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(if (useCloudTranscoder || isTelegramLiveProxy) 22_000 else 12_000)
            .setReadTimeoutMs(
                when {
                    isTelegramLiveProxy -> 65_000
                    useCloudTranscoder -> 30_000
                    else -> 20_000
                }
            )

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
        httpFactory.setDefaultRequestProperties(headers)

        val dataSourceFactory = DefaultDataSource.Factory(appCtx, httpFactory)
        val extractorsFactory = DefaultExtractorsFactory().apply {
            if (isTelegramProgressiveOnly) {
                // Progressive-only fallback: start decoding Cluster 0 immediately without seeking to EOF Cues
                setMatroskaExtractorFlags(MatroskaExtractor.FLAG_DISABLE_SEEK_FOR_CUES)
                setConstantBitrateSeekingEnabled(true)
            } else if (isTelegramLiveProxy) {
                // Range-seekable local Telegram proxy: keep full Matroska Cues seeking enabled
                setConstantBitrateSeekingEnabled(true)
            }
        }
        val mediaSourceFactory = DefaultMediaSourceFactory(dataSourceFactory, extractorsFactory)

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
            // Keep HW MediaCodec first in HW_FIRST/AUTO while allowing FFmpeg audio fallback for DD+ 5.1 / AC3 / DTS
            val extMode = when (settings.decoderPriority) {
                DecoderPriority.HW_FIRST -> DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON
                DecoderPriority.AUTO -> DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON
                DecoderPriority.SW_FALLBACK -> DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER
            }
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
        val isConstrained = am?.isLowRamDevice == true || (am?.memoryClass ?: 192) <= 256

        val builder = DefaultLoadControl.Builder()
            .setAllocator(DefaultAllocator(true, C.DEFAULT_BUFFER_SEGMENT_SIZE))

        if (isLocalPlayback) {
            builder.setBufferDurationsMs(
                if (isConstrained) 15_000 else DefaultLoadControl.DEFAULT_MIN_BUFFER_MS,
                if (isConstrained) 30_000 else DefaultLoadControl.DEFAULT_MAX_BUFFER_MS,
                500,
                1_000
            )
            builder.setPrioritizeTimeOverSizeThresholds(true)
            return builder.build()
        }

        val minBufMs = if (isTelegramLiveProxy) {
            (settings.minBufferSec.coerceIn(6, 25)) * 1000
        } else {
            (settings.minBufferSec.coerceIn(5, if (isConstrained) 45 else 120)) * 1000
        }
        val maxBufMs = if (isTelegramLiveProxy) {
            (settings.maxBufferSec.coerceIn(15, 45) * 1000).coerceAtLeast(minBufMs + 5_000)
        } else {
            (settings.maxBufferSec.coerceIn(15, if (isConstrained) 60 else 300) * 1000).coerceAtLeast(minBufMs + 5_000)
        }
        val startBufMs = if (isTelegramLiveProxy) {
            settings.startBufferMs.coerceIn(1_200, 2_500)
        } else {
            // Android TV requires at least 1500ms initial buffer to prevent immediate stall and flickering
            settings.startBufferMs.coerceIn(1_500, minBufMs)
        }
        val rebufMs = if (isTelegramLiveProxy) {
            settings.rebufferMs.coerceIn(startBufMs, 3_500)
        } else {
            // Minimum 2500ms rebuffer prevents cyclic buffering jitter on Android TV devices
            settings.rebufferMs.coerceIn(2_500.coerceAtLeast(startBufMs), minBufMs)
        }

        builder.setBufferDurationsMs(minBufMs, maxBufMs, startBufMs, rebufMs)
        val ramSafeCapMb = if (isConstrained) 24 else 48
        val effectiveCapMb = when {
            isTelegramLiveProxy -> 16
            settings.bufferSizeMb > 0 -> settings.bufferSizeMb.coerceAtMost(ramSafeCapMb)
            isConstrained -> ramSafeCapMb
            else -> 0
        }
        if (effectiveCapMb > 0) {
            builder.setTargetBufferBytes(effectiveCapMb * 1024 * 1024)
            builder.setPrioritizeTimeOverSizeThresholds(false)
        } else {
            builder.setPrioritizeTimeOverSizeThresholds(true)
        }
        return builder.build()
    }
}
