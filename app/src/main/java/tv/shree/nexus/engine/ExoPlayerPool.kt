package tv.shree.nexus.engine

import android.app.ActivityManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLivePlaybackSpeedControl
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.exoplayer.upstream.DefaultAllocator
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import tv.shree.nexus.model.DecoderPriority
import tv.shree.nexus.model.LiveTvBufferProfile
import java.util.concurrent.atomic.AtomicReference

/**
 * Immutable configuration key describing a pooled Live TV ExoPlayer instance.
 * Two acquisitions with an identical config reuse the same warm ExoPlayer instance
 * without tearing down or re-allocating native Media3 threads/decoders.
 */
data class LivePlayerPoolConfig(
    val bufferProfileId: String,
    val minBufferMs: Int,
    val maxBufferMs: Int,
    val startBufferMs: Int,
    val rebufferMs: Int,
    val timeshiftMinutes: Int,
    val decoderPriority: DecoderPriority,
    val forceSoftwareFallback: Boolean = false
) {
    companion object {
        // Build pooled Live TV config including runtime software fallback flag
        fun from(
            profile: LiveTvBufferProfile,
            timeshiftMinutes: Int,
            decoderPriority: DecoderPriority,
            forceSoftwareFallback: Boolean = false
        ): LivePlayerPoolConfig {
            return LivePlayerPoolConfig(
                bufferProfileId = profile.id,
                minBufferMs = profile.minBufferMs,
                maxBufferMs = profile.maxBufferMs,
                startBufferMs = profile.startBufferMs,
                rebufferMs = profile.rebufferMs,
                timeshiftMinutes = timeshiftMinutes.coerceIn(0, 20),
                decoderPriority = decoderPriority,
                forceSoftwareFallback = forceSoftwareFallback
            )
        }
    }
}

/**
 * Thread-safe single-slot ExoPlayer instance pool for ShreeNexus Live TV.
 *
 * Design goals for Android TV stability:
 * 1. Reuses one warm ExoPlayer across rapid channel zaps and brief tab switches without MediaCodec churn.
 * 2. Uses DefaultAllocator(trimOnReset = true) with device-RAM-aware buffer caps so stop()/clearMediaItems()
 *    immediately trims allocated byte segments back to 0 MB on 1-2 GB Android TV boxes.
 * 3. Parks off-screen instances (surface detached, playback stopped, media items cleared) and automatically
 *    evicts them after IDLE_EVICT_DELAY_MS so idle players never hold memory or hardware decoder slots.
 * 4. Exposes evictIdle() for immediate hardware MediaCodec handoff when VideoPlayerScreen opens or when
 *    Android dispatches onTrimMemory().
 */
@OptIn(UnstableApi::class)
object ExoPlayerPool {

    private const val IDLE_EVICT_DELAY_MS = 35_000L

    private val lock = Any()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val liveHeadersRef = AtomicReference<Map<String, String>>(emptyMap())

    private var pooledPlayer: ExoPlayer? = null
    private var pooledConfig: LivePlayerPoolConfig? = null
    private var isCheckedOut: Boolean = false
    private var idleEvictRunnable: Runnable? = null

    // Reactive Live TV stream activity state observed by the main screen live status badge
    private val _liveStreamActive = MutableStateFlow(false)
    val liveStreamActive: StateFlow<Boolean> = _liveStreamActive.asStateFlow()

    /** Update HTTP headers dynamically for the next Live TV channel request without rebuilding the player. */
    fun updateLiveHeaders(headers: Map<String, String>) {
        liveHeadersRef.set(headers.toMap())
    }

    /** Compute a safe RAM-aware buffer cap based on Android TV device RAM tier and timeshift setting. */
    fun computeLiveBufferCapBytes(context: Context, timeshiftMinutes: Int): Int {
        val ramTier = MemoryGuardEngine.detectDeviceRamTier(context)
        return when (ramTier) {
            DeviceRamTier.ULTRA_LEAN_1GB -> if (timeshiftMinutes <= 0) 10 * 1024 * 1024 else 14 * 1024 * 1024
            DeviceRamTier.CONSTRAINED_2GB -> if (timeshiftMinutes <= 0) 12 * 1024 * 1024 else 18 * 1024 * 1024
            DeviceRamTier.STANDARD -> if (timeshiftMinutes <= 0) 20 * 1024 * 1024 else 32 * 1024 * 1024
        }
    }

    /**
     * Acquire the pooled Live TV ExoPlayer on the main thread.
     * Reuses a parked instance if [config] matches; otherwise releases any mismatched instance and creates a fresh one.
     */
    fun acquireLivePlayer(context: Context, config: LivePlayerPoolConfig): ExoPlayer {
        synchronized(lock) {
            cancelIdleEvictLocked()
            val existing = pooledPlayer
            if (existing != null && pooledConfig == config && !isCheckedOut) {
                isCheckedOut = true
                _liveStreamActive.value = true
                return existing
            }
            if (existing != null && !isCheckedOut) {
                releaseSafely(existing)
                pooledPlayer = null
                pooledConfig = null
            }

            val created = buildLiveExoPlayer(context.applicationContext, config)
            pooledPlayer = created
            pooledConfig = config
            isCheckedOut = true
            _liveStreamActive.value = true
            return created
        }
    }

    /**
     * Return a Live TV ExoPlayer when the composable disposes or Mini-Preview pauses.
     * Immediately detaches surface, stops network/decoder work, and trims buffers to 0 MB via trimOnReset=true.
     * If [keepWarm] is true, keeps the stopped player ready for instant re-entry for 35s before auto-evicting.
     */
    fun releaseOrParkLivePlayer(player: ExoPlayer?, keepWarm: Boolean) {
        if (player == null) return
        val runnableToRun = Runnable {
            synchronized(lock) {
                cancelIdleEvictLocked()
                stopAndTrimSafely(player)
                if (pooledPlayer === player) {
                    isCheckedOut = false
                    _liveStreamActive.value = false
                    if (keepWarm) {
                        scheduleIdleEvictLocked(player)
                    } else {
                        releaseSafely(player)
                        pooledPlayer = null
                        pooledConfig = null
                    }
                } else {
                    releaseSafely(player)
                }
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            runnableToRun.run()
        } else {
            mainHandler.post(runnableToRun)
        }
    }

    /**
     * Immediately evict any parked (idle) Live TV ExoPlayer to free RAM and hardware MediaCodec slots
     * (e.g., before starting VOD playback in VideoPlayerScreen or when Android reports memory pressure).
     * Never tears down an actively playing player that is currently checked out on screen.
     */
    fun evictIdle() {
        val task = Runnable {
            synchronized(lock) {
                cancelIdleEvictLocked()
                val existing = pooledPlayer
                if (existing != null && !isCheckedOut) {
                    releaseSafely(existing)
                    pooledPlayer = null
                    pooledConfig = null
                }
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            task.run()
        } else {
            mainHandler.post(task)
        }
    }

    /**
     * Stop and evict any Live TV player (idle or checked-out) before starting VOD.
     * Prevents MediaCodec ERROR_INSUFFICIENT_RESOURCE on single-decoder Android TV chips.
     */
    fun evictForVodPlayback() {
        // Enforce cleanup on main thread to guarantee synchronous decoder release before VOD init
        val task = Runnable {
            synchronized(lock) {
                cancelIdleEvictLocked()
                val existing = pooledPlayer
                if (existing != null) {
                    // Detach surface and release native audio/video decoders immediately
                    releaseSafely(existing)
                    pooledPlayer = null
                    pooledConfig = null
                    isCheckedOut = false
                    _liveStreamActive.value = false
                }
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            task.run()
        } else {
            mainHandler.post(task)
        }
    }

    /**
     * Force-release any pooled player during full app teardown (MainActivity shutdown).
     */
    fun evictAll() {
        val task = Runnable {
            synchronized(lock) {
                cancelIdleEvictLocked()
                val existing = pooledPlayer
                if (existing != null) {
                    releaseSafely(existing)
                }
                pooledPlayer = null
                pooledConfig = null
                isCheckedOut = false
                _liveStreamActive.value = false
                liveHeadersRef.set(emptyMap())
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            task.run()
        } else {
            mainHandler.post(task)
        }
    }

    private fun buildLiveExoPlayer(appContext: Context, config: LivePlayerPoolConfig): ExoPlayer {
        val backBufferMs = config.timeshiftMinutes.coerceIn(0, 20) * 60_000
        val dynamicHttpFactory = DataSource.Factory {
            BrowserVpnManager.createMedia3HttpDataSource(
                headers = liveHeadersRef.get(),
                connectTimeoutMs = 10_000,
                readTimeoutMs = 15_000
            )
        }
        val dataSourceFactory = DefaultDataSource.Factory(appContext, dynamicHttpFactory)
        val extractorsFactory = DefaultExtractorsFactory().setConstantBitrateSeekingEnabled(true)
        val mediaSourceFactory = DefaultMediaSourceFactory(dataSourceFactory, extractorsFactory)
        // Configure Live TV renderers with automatic software MediaCodec + FFmpeg fallback
        val codecSelector = DeviceHardwareCapabilities.createMediaCodecSelector(
            priority = config.decoderPriority,
            forceSoftwareFallback = config.forceSoftwareFallback
        )
        val extMode = DeviceHardwareCapabilities.resolveExtensionRendererMode(
            priority = config.decoderPriority,
            forceSoftwareFallback = config.forceSoftwareFallback
        )
        val renderersFactory = object : DefaultRenderersFactory(appContext) {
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
        // trimOnReset = true ensures stop() + clearMediaItems() immediately frees allocated buffer chunks
        val allocator = DefaultAllocator(true, C.DEFAULT_BUFFER_SEGMENT_SIZE)
        val targetBufferBytes = computeLiveBufferCapBytes(appContext, config.timeshiftMinutes)
        val liveMinMs = config.minBufferMs.coerceAtLeast(2_000)
        val liveMaxMs = config.maxBufferMs.coerceAtLeast(liveMinMs + 5_000)
        val liveStartMs = config.startBufferMs.coerceIn(500, liveMinMs)
        val liveRebufMs = config.rebufferMs.coerceIn(liveStartMs, liveMinMs)
        val isUltraLean = MemoryGuardEngine.detectDeviceRamTier(appContext) == DeviceRamTier.ULTRA_LEAN_1GB
        val loadControl = DefaultLoadControl.Builder()
            .setAllocator(allocator)
            .setBufferDurationsMs(
                liveMinMs,
                liveMaxMs,
                liveStartMs,
                liveRebufMs
            )
            .setTargetBufferBytes(targetBufferBytes)
            .setPrioritizeTimeOverSizeThresholds(!isUltraLean)
            .setBackBuffer(backBufferMs, backBufferMs > 0)
            .build()

        val audioAttrs = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()

        // Lock live fallback speed to 1.0x so IPTV HLS streams with uneven segment durations never micro-stutter
        val steadyLiveSpeedControl = DefaultLivePlaybackSpeedControl.Builder()
            .setFallbackMinPlaybackSpeed(1.0f)
            .setFallbackMaxPlaybackSpeed(1.0f)
            .build()

        return ExoPlayer.Builder(appContext, renderersFactory)
            .setMediaSourceFactory(mediaSourceFactory)
            .setLoadControl(loadControl)
            .setLivePlaybackSpeedControl(steadyLiveSpeedControl)
            .setAudioAttributes(audioAttrs, true)
            .setHandleAudioBecomingNoisy(true)
            .build()
            .apply {
                videoScalingMode = C.VIDEO_SCALING_MODE_SCALE_TO_FIT
                videoChangeFrameRateStrategy = C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF
            }
    }

    private fun scheduleIdleEvictLocked(target: ExoPlayer) {
        val runnable = Runnable {
            synchronized(lock) {
                if (pooledPlayer === target && !isCheckedOut) {
                    releaseSafely(target)
                    pooledPlayer = null
                    pooledConfig = null
                }
                idleEvictRunnable = null
            }
        }
        idleEvictRunnable = runnable
        mainHandler.postDelayed(runnable, IDLE_EVICT_DELAY_MS)
    }

    private fun cancelIdleEvictLocked() {
        idleEvictRunnable?.let { mainHandler.removeCallbacks(it) }
        idleEvictRunnable = null
    }

    private fun stopAndTrimSafely(player: ExoPlayer) {
        runCatching {
            player.playWhenReady = false
            player.clearVideoSurface()
            player.stop()
            player.clearMediaItems()
        }
    }

    private fun releaseSafely(player: ExoPlayer) {
        stopAndTrimSafely(player)
        runCatching { player.release() }
    }
}
