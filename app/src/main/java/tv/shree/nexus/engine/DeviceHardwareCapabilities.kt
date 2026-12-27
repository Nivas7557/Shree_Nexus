package tv.shree.nexus.engine

import android.app.ActivityManager
import android.content.Context
import android.hardware.display.DisplayManager
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.os.Build
import android.view.Display
import tv.shree.nexus.model.BufferProfile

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
                "TV Capability Advice: Direct Hardware Overlay (Video AI Off) & Auto Decoder give smoothest native playback on this RAM tier."
            supports4kHw && supportsHdrDisplay ->
                "TV Capability Advice: Auto Decoder lets your 4K HDR MediaCodec auto-tune cleanly; Video AI Off keeps 0-copy HW overlay."
            else ->
                "TV Capability Advice: Auto Decoder lets Android TV HW MediaCodec auto-tune frame rate and codecs without forced overrides."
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
        val name = info.name.lowercase()
        return name.startsWith("omx.google.") ||
            name.startsWith("c2.android.") ||
            (!name.startsWith("omx.") && !name.startsWith("c2."))
    }
}
