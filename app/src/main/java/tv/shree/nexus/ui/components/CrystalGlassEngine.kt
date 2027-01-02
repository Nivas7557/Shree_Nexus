package tv.shree.nexus.ui.components

import androidx.compose.runtime.compositionLocalOf
import tv.shree.nexus.engine.DeviceRamTier
import tv.shree.nexus.model.CrystalQualityMode

/**
 * Resolved per-device crystal glass rendering quality provided at app root.
 */
val LocalCrystalQualityMode = compositionLocalOf { CrystalQualityMode.BALANCED }

/**
 * Resolves [CrystalQualityMode.AUTO] against physical device RAM tier so 1 GB TV boxes
 * default cleanly to [CrystalQualityMode.LITE] while retaining manual overrides.
 */
fun resolveCrystalQuality(mode: CrystalQualityMode, ramTier: DeviceRamTier): CrystalQualityMode =
    when (mode) {
        CrystalQualityMode.AUTO -> when (ramTier) {
            DeviceRamTier.ULTRA_LEAN_1GB -> CrystalQualityMode.LITE
            DeviceRamTier.CONSTRAINED_2GB -> CrystalQualityMode.BALANCED
            DeviceRamTier.STANDARD -> CrystalQualityMode.VIVID
        }
        else -> mode
    }
