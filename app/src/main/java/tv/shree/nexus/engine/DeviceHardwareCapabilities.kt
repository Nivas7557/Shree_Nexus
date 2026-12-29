package tv.shree.nexus.engine

import android.app.ActivityManager
import android.content.Context
import android.hardware.display.DisplayManager
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.os.Build
import android.view.Display
import android.view.View
import androidx.annotation.OptIn
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import tv.shree.nexus.model.BufferProfile
import tv.shree.nexus.model.DecoderPriority

/**
 * Snapshot of real Android TV / device hardware decoding, display, and memory capabilities.
 * Used to expose dynamic, non-forced capability recommendations without locking or overriding
 * Android's native Hardware MediaCodec or HWComposer overlay auto-tuning.
 */
data class DeviceHardwareSnapshot(
    val ramTier: DeviceRamTier,
    val totalRamMb: Long,
    val isLowRamDevice: Boolean,
    val hasHwAvc: Boolean,
    val hasHwHevc: Boolean,
    val hasHwVp9: Boolean,
    val hasHwAv1: Boolean,
    val hasHwDolbyAudio: Boolean,
    val supports4kHw: Boolean,
    val maxHwVideoHeight: Int,
    val supportsHdrDisplay: Boolean,
    val glShaderRecommended: Boolean,
    val recommendedBufferProfile: BufferProfile
) {
    val codecBadges: List<String>
        get() = buildList {
            if (hasHwAvc) add("H.264 HW")
            if (hasHwHevc) add("HEVC HW")
            if (hasHwVp9) add("VP9 HW")
            if (hasHwAv1) add("AV1 HW")
            if (supports4kHw) add("4K") else add("${maxHwVideoHeight}p")
            if (supportsHdrDisplay) add("HDR")
            if (hasHwDolbyAudio) add("Dolby HW")
        }

    val capabilitySummary: String
        get() {
            val ramLabel = when {
                totalRamMb > 0L -> "${totalRamMb} MB RAM"
                ramTier == DeviceRamTier.ULTRA_LEAN_1GB -> "1 GB Tier"
                ramTier == DeviceRamTier.CONSTRAINED_2GB -> "2 GB Tier"
                else -> "Standard RAM"
            }
            val codecs = codecBadges.joinToString(" • ").ifBlank { "Auto MediaCodec" }
            return "$ramLabel • $codecs"
        }

    val recommendationHint: String
        get() = when {
            !glShaderRecommended ->
                "TV Capability Advice: Direct Overlay (Video AI Off) & Auto Decoder with automatic SW fallback give smoothest playback on this RAM tier."
            supports4kHw && supportsHdrDisplay ->
                "TV Capability Advice: Auto Decoder lets your 4K HDR MediaCodec auto-tune with safe SW fallback; Video AI Off avoids extra GPU passes."
            else ->
                "TV Capability Advice: Auto Decoder uses HW when supported and automatically switches to software if a codec or stream fails."
        }
}

object DeviceHardwareCapabilities {

    @Volatile
    private var cachedSnapshot: DeviceHardwareSnapshot? = null

    fun inspect(context: Context): DeviceHardwareSnapshot {
        cachedSnapshot?.let { return it }
        val computed = probeDeviceHardware(context.applicationContext)
        cachedSnapshot = computed
        return computed
    }

    // Resolve Media3 extension renderer mode without ever disabling FFmpeg software fallback
    @OptIn(UnstableApi::class)
    fun resolveExtensionRendererMode(
        priority: DecoderPriority,
        forceSoftwareFallback: Boolean = false
    ): Int {
        // Prefer bundled FFmpeg/SW extension renderers whenever SW mode or runtime fallback is active
        if (forceSoftwareFallback || priority == DecoderPriority.SW_FALLBACK) {
            return DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER
        }
        // Keep extension renderers enabled even for HW_FIRST/AUTO so unsupported HW codecs fall back to SW
        return DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON
    }

    // Order decoder candidates so software codecs try first when SW fallback is requested while keeping all fallbacks
    fun <T> orderMediaCodecCandidates(
        candidates: List<T>,
        preferSoftware: Boolean,
        isSoftware: (T) -> Boolean
    ): List<T> {
        if (!preferSoftware || candidates.size <= 1) return candidates
        val sw = ArrayList<T>(candidates.size)
        val hw = ArrayList<T>(candidates.size)
        for (item in candidates) {
            if (isSoftware(item)) sw.add(item) else hw.add(item)
        }
        if (sw.isEmpty() || hw.isEmpty()) return candidates
        return buildList(candidates.size) {
            addAll(sw)
            addAll(hw)
        }
    }

    // Build a MediaCodecSelector that avoids forced HW locks and moves SW codecs ahead during SW fallback
    @OptIn(UnstableApi::class)
    fun createMediaCodecSelector(
        priority: DecoderPriority,
        forceSoftwareFallback: Boolean = false
    ): MediaCodecSelector {
        val preferSw = forceSoftwareFallback || priority == DecoderPriority.SW_FALLBACK
        if (!preferSw) return MediaCodecSelector.DEFAULT
        return MediaCodecSelector { mimeType, requiresSecureDecoder, requiresTunnelingDecoder ->
            val defaultList = MediaCodecSelector.DEFAULT.getDecoderInfos(
                mimeType,
                requiresSecureDecoder,
                requiresTunnelingDecoder
            )
            orderMediaCodecCandidates(defaultList, preferSoftware = true) { codec ->
                codec.softwareOnly || isSoftwareCodecName(codec.name)
            }
        }
    }

    // Detect MediaCodec decoder or video-processing failures that should trigger automatic SW fallback
    fun isDecoderOrVideoProcessingError(error: PlaybackException): Boolean {
        return when (error.errorCode) {
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
            PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
            PlaybackException.ERROR_CODE_DECODING_RESOURCES_RECLAIMED,
            PlaybackException.ERROR_CODE_VIDEO_FRAME_PROCESSOR_INIT_FAILED,
            PlaybackException.ERROR_CODE_VIDEO_FRAME_PROCESSING_FAILED -> true
            else -> hasCodecOrGlCause(error.cause)
        }
    }

    // Distinguish OpenGL/video-frame processing failures so GL AI Enhance can step down cleanly to SurfaceView
    fun isVideoProcessingError(error: PlaybackException): Boolean {
        if (error.errorCode == PlaybackException.ERROR_CODE_VIDEO_FRAME_PROCESSOR_INIT_FAILED ||
            error.errorCode == PlaybackException.ERROR_CODE_VIDEO_FRAME_PROCESSING_FAILED
        ) {
            return true
        }
        var cur: Throwable? = error.cause
        var depth = 0
        while (cur != null && depth < 6) {
            val msg = cur.message.orEmpty()
            if (msg.contains("EGL", ignoreCase = true) ||
                msg.contains("SurfaceTexture", ignoreCase = true) ||
                msg.contains("VideoFrameProcessor", ignoreCase = true)
            ) {
                return true
            }
            cur = cur.cause
            depth++
        }
        return false
    }

    // Avoid forcing View.LAYER_TYPE_HARDWARE on WebView tabs so Chromium can manage VRAM & SW fallback safely
    @Suppress("UNUSED_PARAMETER")
    fun resolveWebViewLayerType(context: Context): Int = View.LAYER_TYPE_NONE

    // Inspect Throwable chain for vendor MediaCodec / EGL errors without matching plain network drops
    private fun hasCodecOrGlCause(root: Throwable?): Boolean {
        var cur = root
        var depth = 0
        while (cur != null && depth < 6) {
            if (cur is MediaCodec.CodecException) return true
            val clsName = cur.javaClass.simpleName
            val msg = cur.message.orEmpty()
            if (clsName.contains("Decoder", ignoreCase = true) ||
                clsName.contains("Codec", ignoreCase = true) ||
                msg.contains("MediaCodec", ignoreCase = true) ||
                msg.contains("Decoder init failed", ignoreCase = true) ||
                msg.contains("EGL", ignoreCase = true)
            ) {
                return true
            }
            cur = cur.cause
            depth++
        }
        return false
    }

    // Match Android system/software codec name prefixes uniformly across pre-Q and Q+ devices
    internal fun isSoftwareCodecName(rawName: String): Boolean {
        val name = rawName.lowercase()
        return name.startsWith("omx.google.") ||
            name.startsWith("c2.android.") ||
            (!name.startsWith("omx.") && !name.startsWith("c2."))
    }

    private fun probeDeviceHardware(appCtx: Context): DeviceHardwareSnapshot {
        val ramTier = MemoryGuardEngine.detectDeviceRamTier(appCtx)
        val am = appCtx.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        val hasMem = runCatching { am?.getMemoryInfo(memInfo) }.isSuccess && am != null
        val totalRamMb = if (hasMem) (memInfo.totalMem / (1024L * 1024L)).coerceAtLeast(0L) else 0L
        val isLowRam = am?.isLowRamDevice == true || ramTier == DeviceRamTier.ULTRA_LEAN_1GB

        var hasHwAvc = false
        var hasHwHevc = false
        var hasHwVp9 = false
        var hasHwAv1 = false
        var hasHwDolbyAudio = false
        var maxHwHeight = 1080
        var supports4k = false

        runCatching {
            val codecList = MediaCodecList(MediaCodecList.REGULAR_CODECS)
            for (info in codecList.codecInfos) {
                if (info.isEncoder) continue
                val isSw = isSoftwareCodec(info)
                for (type in info.supportedTypes) {
                    val lower = type.lowercase()
                    if (!isSw) {
                        when (lower) {
                            "video/avc" -> hasHwAvc = true
                            "video/hevc" -> hasHwHevc = true
                            "video/x-vnd.on2.vp9" -> hasHwVp9 = true
                            "video/av01" -> hasHwAv1 = true
                            "audio/ac3", "audio/eac3", "audio/eac3-joc" -> hasHwDolbyAudio = true
                        }
                        if (lower.startsWith("video/")) {
                            val caps = runCatching { info.getCapabilitiesForType(type) }.getOrNull()
                            val heights = caps?.videoCapabilities?.supportedHeights
                            if (heights != null && heights.upper >= 2160) {
                                supports4k = true
                                maxHwHeight = maxOf(maxHwHeight, 2160)
                            } else if (heights != null && heights.upper > maxHwHeight) {
                                maxHwHeight = heights.upper
                            }
                        }
                    }
                }
            }
        }

        val supportsHdr = runCatching {
            val dm = appCtx.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
            val display = dm?.getDisplay(Display.DEFAULT_DISPLAY)
            @Suppress("DEPRECATION")
            val hdrTypes = display?.hdrCapabilities?.supportedHdrTypes
            hdrTypes != null && hdrTypes.isNotEmpty()
        }.getOrDefault(false)

        val glRecommended = ramTier != DeviceRamTier.ULTRA_LEAN_1GB
        val recommendedBuf = when (ramTier) {
            DeviceRamTier.ULTRA_LEAN_1GB -> BufferProfile.BALANCED
            DeviceRamTier.CONSTRAINED_2GB -> BufferProfile.BALANCED
            DeviceRamTier.STANDARD -> BufferProfile.CINEMA
        }

        return DeviceHardwareSnapshot(
            ramTier = ramTier,
            totalRamMb = totalRamMb,
            isLowRamDevice = isLowRam,
            hasHwAvc = hasHwAvc,
            hasHwHevc = hasHwHevc,
            hasHwVp9 = hasHwVp9,
            hasHwAv1 = hasHwAv1,
            hasHwDolbyAudio = hasHwDolbyAudio,
            supports4kHw = supports4k,
            maxHwVideoHeight = maxHwHeight,
            supportsHdrDisplay = supportsHdr,
            glShaderRecommended = glRecommended,
            recommendedBufferProfile = recommendedBuf
        )
    }

    private fun isSoftwareCodec(info: MediaCodecInfo): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return info.isSoftwareOnly
        }
        return isSoftwareCodecName(info.name)
    }
}
