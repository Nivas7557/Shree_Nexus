package tv.shree.nexus.engine

import android.media.audiofx.BassBoost
import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.media.audiofx.Virtualizer
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import tv.shree.nexus.model.AudioEnhanceMode

/**
 * Hardware-safe native Android AudioEffect DSP pipeline bound to ExoPlayer's active audioSessionId.
 *
 * Speaker & Hardware Protection Guarantees:
 * 1. Pure Native Bypass when OFF + 0 dB: zero AudioEffect handles are allocated or attached,
 *    preserving full native volume, zero AudioFlinger headroom attenuation, and system Dolby passthrough.
 * 2. Never modifies Android system stream volume (AudioManager) — operates strictly within the player's
 *    private audio session.
 * 3. Safe Gain Ceiling: caps user boost to 0..+6 dB and total combined gain to +7.5 dB (API 28+ with
 *    peak limiter) or +5.5 dB (older APIs) while bounding EQ/BassBoost so small mobile & TV micro-speakers
 *    never suffer voice-coil clipping or cone over-excursion.
 * 4. Peak Protection Limiter (API 28+): attaches Android's native DynamicsProcessing soft-knee limiter
 *    at -1.5 dBFS (-3.5 dBFS in Night Loudness) so loud explosions/transients can never hard-clip into
 *    speaker-damaging square waves.
 */
private class NativeAudioDspSession(audioSessionId: Int) {
    private var loudnessEnhancer: LoudnessEnhancer? = null
    private var equalizer: Equalizer? = null
    private var bassBoost: BassBoost? = null
    @Suppress("DEPRECATION")
    private var virtualizer: Virtualizer? = null
    private var safetyLimiter: DynamicsProcessing? = null
    private val hasHardwareLimiter: Boolean

    init {
        var limiterOk = false
        if (audioSessionId > 0) {
            // Attach hardware-safe DynamicsProcessing soft limiter first on API 28+ so output peaks stay below 0 dBFS
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                safetyLimiter = runCatching {
                    val config = DynamicsProcessing.Config.Builder(
                        DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
                        2,
                        false, 0,
                        false, 0,
                        false, 0,
                        true
                    ).build()
                    DynamicsProcessing(0, audioSessionId, config).also {
                        limiterOk = true
                    }
                }.getOrNull()
            }
            loudnessEnhancer = runCatching { LoudnessEnhancer(audioSessionId) }.getOrNull()
            equalizer = runCatching { Equalizer(0, audioSessionId) }.getOrNull()
            bassBoost = runCatching { BassBoost(0, audioSessionId) }.getOrNull()
            @Suppress("DEPRECATION")
            virtualizer = runCatching { Virtualizer(0, audioSessionId) }.getOrNull()
        }
        hasHardwareLimiter = limiterOk
    }

    // Apply speaker-safe AudioEnhanceMode DSP curve + clamped user boost (0..+6 dB) with active peak limiting
    fun apply(mode: AudioEnhanceMode, boostDb: Int) {
        val clampedBoostDb = boostDb.coerceIn(0, MAX_SAFE_BOOST_DB)
        // Enforce stricter total gain ceiling on legacy Android <9 devices without DynamicsProcessing limiter
        val maxCombinedGainMb = if (hasHardwareLimiter) MAX_TOTAL_GAIN_MB_LIMITED else MAX_TOTAL_GAIN_MB_LEGACY
        val totalGainMb = (mode.baseGainMb + clampedBoostDb * 100).coerceIn(0, maxCombinedGainMb)
        val hasEnhancement = mode != AudioEnhanceMode.OFF || clampedBoostDb > 0

        // 1. Hardware-safe Peak Protection Limiter (API 28+) prevents digital clipping & speaker fatigue
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            safetyLimiter?.let { dp ->
                runCatching {
                    if (!hasEnhancement) {
                        dp.enabled = false
                    } else {
                        // Night Loudness uses a gentler -3.5 dBFS ceiling to tame sudden loud bursts smoothly
                        val thresholdDb = if (mode == AudioEnhanceMode.NIGHT_LOUDNESS) -3.5f else -1.5f
                        val limiter = DynamicsProcessing.Limiter(
                            true,   // inUse
                            true,   // enabled
                            0,      // linkGroup (stereo-linked so stereo image never shifts)
                            2.0f,   // attackTimeMs (fast enough to catch sharp transients)
                            65.0f,  // releaseTimeMs (smooth natural recovery without pumping)
                            10.0f,  // ratio (brickwall-safe soft limiting)
                            thresholdDb,
                            0.0f    // postGain (zero makeup gain — strictly protective)
                        )
                        dp.setLimiterAllChannelsTo(limiter)
                        dp.enabled = true
                    }
                }
            }
        }

        // 2. Clean LoudnessEnhancer leveling capped strictly within speaker-safe headroom
        loudnessEnhancer?.let { le ->
            runCatching {
                le.setTargetGain(totalGainMb)
                le.enabled = hasEnhancement && totalGainMb > 0
            }
        }

        // 3. Balanced, speaker-safe Equalizer shaping mapped to real device band center frequencies
        equalizer?.let { eq ->
            runCatching {
                if (mode == AudioEnhanceMode.OFF) {
                    eq.enabled = false
                } else {
                    val numBands = eq.numberOfBands.toInt().coerceAtLeast(0)
                    val range = eq.bandLevelRange
                    val minMb = range.getOrElse(0) { -1500 }.toInt().coerceAtLeast(-450)
                    val maxMb = range.getOrElse(1) { 1500 }.toInt().coerceAtMost(380)
                    for (bandIdx in 0 until numBands) {
                        val band = bandIdx.toShort()
                        val centerHz = eq.getCenterFreq(band) / 1000
                        val targetMb = when {
                            centerHz <= 140 -> mode.eqLowMb.toInt()
                            centerHz <= 450 -> mode.eqMidLowMb.toInt()
                            centerHz <= 1500 -> mode.eqMidMb.toInt()
                            centerHz <= 5000 -> mode.eqMidHighMb.toInt()
                            else -> mode.eqHighMb.toInt()
                        }
                        eq.setBandLevel(band, targetMb.coerceIn(minMb, maxMb).toShort())
                    }
                    eq.enabled = true
                }
            }
        }

        // 4. Controlled BassBoost capped to <= 480/1000 so phone & TV micro-speakers never rattle or distort
        bassBoost?.let { bb ->
            runCatching {
                if (mode == AudioEnhanceMode.OFF || mode.bassStrength <= 0) {
                    bb.enabled = false
                } else {
                    if (bb.strengthSupported) {
                        bb.setStrength(mode.bassStrength.coerceIn(0, MAX_SAFE_BASS_STRENGTH))
                    }
                    bb.enabled = true
                }
            }
        }

        // 5. Spatial Virtualizer for wider Dolby Digital+ cinema soundstage without phase harshness
        @Suppress("DEPRECATION")
        virtualizer?.let { vz ->
            runCatching {
                if (mode == AudioEnhanceMode.OFF || mode.virtualizerStrength <= 0) {
                    vz.enabled = false
                } else {
                    if (vz.strengthSupported) {
                        vz.setStrength(mode.virtualizerStrength.coerceIn(0, MAX_SAFE_VIRTUALIZER_STRENGTH))
                    }
                    vz.enabled = true
                }
            }
        }
    }

    // Deterministically disable and release all native AudioEffect handles to prevent HAL leaks
    fun release() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching {
                safetyLimiter?.enabled = false
                safetyLimiter?.release()
            }
        }
        runCatching {
            loudnessEnhancer?.enabled = false
            loudnessEnhancer?.release()
        }
        runCatching {
            equalizer?.enabled = false
            equalizer?.release()
        }
        runCatching {
            bassBoost?.enabled = false
            bassBoost?.release()
        }
        @Suppress("DEPRECATION")
        runCatching {
            virtualizer?.enabled = false
            virtualizer?.release()
        }
        safetyLimiter = null
        loudnessEnhancer = null
        equalizer = null
        bassBoost = null
        virtualizer = null
    }

    companion object {
        const val MAX_SAFE_BOOST_DB = 6
        private const val MAX_TOTAL_GAIN_MB_LIMITED = 750
        private const val MAX_TOTAL_GAIN_MB_LEGACY = 550
        private const val MAX_SAFE_BASS_STRENGTH: Short = 480
        private const val MAX_SAFE_VIRTUALIZER_STRENGTH: Short = 600
    }
}

// Lifecycle-aware Composable that binds native AudioEffect DSP ONLY when enhancement is actively requested
// When OFF + 0 dB, zero AudioEffects are instantiated so native audio plays 100% untouched without HAL attenuation
@Composable
fun AudioEnhancerEffect(
    audioSessionId: Int,
    mode: AudioEnhanceMode,
    boostDb: Int
) {
    val safeBoostDb = boostDb.coerceIn(0, 6)
    val shouldEngageDsp = audioSessionId > 0 && (mode != AudioEnhanceMode.OFF || safeBoostDb > 0)

    val session = remember(audioSessionId, shouldEngageDsp) {
        if (shouldEngageDsp) NativeAudioDspSession(audioSessionId) else null
    }

    LaunchedEffect(session, mode, safeBoostDb) {
        session?.apply(mode, safeBoostDb)
    }

    DisposableEffect(session) {
        onDispose {
            session?.release()
        }
    }
}
