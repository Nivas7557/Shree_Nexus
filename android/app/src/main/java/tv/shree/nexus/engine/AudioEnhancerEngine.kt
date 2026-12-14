package tv.shree.nexus.engine

import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.media.audiofx.Virtualizer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import tv.shree.nexus.model.AudioEnhanceMode

/**
 * Native Android AudioEffect DSP pipeline attached directly to ExoPlayer's audioSessionId.
 * Combines LoudnessEnhancer (mode loudness + user 0..+12 dB gain boost), 5-band Equalizer
 * mapped by real band center frequencies, BassBoost, and Spatial Virtualizer (Dolby+ soundstage).
 * All hardware DSP calls are guarded with runCatching and released deterministically on dispose
 * so Android TV/phone audio HAL resources never leak across playback sessions.
 */
private class NativeAudioDspSession(audioSessionId: Int) {
    private var loudnessEnhancer: LoudnessEnhancer? = null
    private var equalizer: Equalizer? = null
    private var bassBoost: BassBoost? = null
    private var virtualizer: Virtualizer? = null

    init {
        if (audioSessionId > 0) {
            loudnessEnhancer = runCatching { LoudnessEnhancer(audioSessionId) }.getOrNull()
            equalizer = runCatching { Equalizer(0, audioSessionId) }.getOrNull()
            bassBoost = runCatching { BassBoost(0, audioSessionId) }.getOrNull()
            virtualizer = runCatching { Virtualizer(0, audioSessionId) }.getOrNull()
        }
    }

    // Apply active AudioEnhanceMode EQ/surround/bass curve + user volume boost gain (0..12 dB)
    fun apply(mode: AudioEnhanceMode, boostDb: Int) {
        val clampedBoostDb = boostDb.coerceIn(0, 12)
        val totalGainMb = (mode.baseGainMb + clampedBoostDb * 100).coerceIn(0, 1600)
        val hasEnhancement = mode != AudioEnhanceMode.OFF || clampedBoostDb > 0

        // 1. LoudnessEnhancer for clean dialogue leveling and volume boost up to +12 dB
        loudnessEnhancer?.let { le ->
            runCatching {
                le.setTargetGain(totalGainMb)
                le.enabled = hasEnhancement && totalGainMb > 0
            }
        }

        // 2. Frequency-aware Equalizer shaping across whatever band count the device Audio HAL exposes
        equalizer?.let { eq ->
            runCatching {
                if (mode == AudioEnhanceMode.OFF) {
                    eq.enabled = false
                } else {
                    val numBands = eq.numberOfBands.toInt().coerceAtLeast(0)
                    val range = eq.bandLevelRange
                    val minMb = range.getOrElse(0) { -1500 }.toInt()
                    val maxMb = range.getOrElse(1) { 1500 }.toInt()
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

        // 3. Hardware BassBoost for Cinema Bass and Dolby Digital+ warmth
        bassBoost?.let { bb ->
            runCatching {
                if (mode == AudioEnhanceMode.OFF || mode.bassStrength <= 0) {
                    bb.enabled = false
                } else {
                    if (bb.strengthSupported) {
                        bb.setStrength(mode.bassStrength.coerceIn(0, 1000))
                    }
                    bb.enabled = true
                }
            }
        }

        // 4. Spatial Virtualizer for wider Dolby Digital+ surround soundstage
        virtualizer?.let { vz ->
            runCatching {
                if (mode == AudioEnhanceMode.OFF || mode.virtualizerStrength <= 0) {
                    vz.enabled = false
                } else {
                    if (vz.strengthSupported) {
                        vz.setStrength(mode.virtualizerStrength.coerceIn(0, 1000))
                    }
                    vz.enabled = true
                }
            }
        }
    }

    // Deterministically disable and release all native AudioEffect handles
    fun release() {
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
        runCatching {
            virtualizer?.enabled = false
            virtualizer?.release()
        }
        loudnessEnhancer = null
        equalizer = null
        bassBoost = null
        virtualizer = null
    }
}

// Lifecycle-aware Composable binding native Android AudioEffect DSP directly to ExoPlayer's active audioSessionId
@Composable
fun AudioEnhancerEffect(
    audioSessionId: Int,
    mode: AudioEnhanceMode,
    boostDb: Int
) {
    val session = remember(audioSessionId) {
        if (audioSessionId > 0) NativeAudioDspSession(audioSessionId) else null
    }

    LaunchedEffect(session, mode, boostDb) {
        session?.apply(mode, boostDb)
    }

    DisposableEffect(session) {
        onDispose {
            session?.release()
        }
    }
}
