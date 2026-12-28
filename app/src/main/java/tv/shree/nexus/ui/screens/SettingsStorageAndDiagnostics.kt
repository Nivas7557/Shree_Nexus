package tv.shree.nexus.ui.screens

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import tv.shree.nexus.data.NexusStore
import tv.shree.nexus.engine.StorageHygieneEngine
import tv.shree.nexus.engine.StorageUsageSnapshot
import tv.shree.nexus.engine.SystemMemorySnapshot
import tv.shree.nexus.engine.TelegramStreamProxy
import tv.shree.nexus.model.NexusSettingsState
import tv.shree.nexus.ui.components.LocalNexusMetrics
import tv.shree.nexus.ui.components.NexusPalette

/**
 * One-tap recovery card resetting Video/Audio enhancers, boost, decoder overrides,
 * and stream buffers to safe Auto defaults while preserving themes, logins, and playlists.
 */
@Composable
internal fun SafeVideoAudioResetCard(
    context: Context,
    settings: NexusSettingsState,
    palette: NexusPalette,
    onUpdateSettings: (NexusSettingsState) -> Unit
) {
    val metrics = LocalNexusMetrics.current
    SettingsGlassCard(palette = palette) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f).padding(end = metrics.gapSm),
                verticalArrangement = Arrangement.spacedBy(metrics.gapXs * 0.5f)
            ) {
                SettingsSubLabel("SAFE VIDEO & AUDIO RECOVERY", palette)
                Text(
                    text = "If any TV box shows black screen, stutter, or distorted sound, restore AI Video/Audio enhancers to OFF, reset volume boost to 0 dB, and return decoders & buffers to safe Auto.",
                    color = palette.textMuted,
                    fontSize = metrics.captionSp
                )
            }
            GlassOptionPill(
                label = "Reset to Safe Auto",
                isSelected = true,
                palette = palette,
                modifier = Modifier.testTag("settings_safe_video_audio_reset_btn")
            ) {
                onUpdateSettings(settings.withSafeVideoAudioReset())
                Toast.makeText(
                    context,
                    "Video & Audio reset to safe Auto (logins & playlists kept safe)",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }
}

/**
 * Settings toggle enabling the compact real-time Media3 + Telegram Virtual-RAM Stats HUD.
 */
@Composable
internal fun LiveStatsHudSettingRow(
    settings: NexusSettingsState,
    palette: NexusPalette,
    onUpdateSettings: (NexusSettingsState) -> Unit
) {
    GlassToggleRow(
        label = "Show Live Player Stats HUD (FPS / Drops / TG Ring)",
        subtitle = "Displays real-time video resolution, codec, dropped frames, buffer depth & Telegram Virtual-RAM ring usage during playback",
        checked = settings.showLivePlayerStats,
        palette = palette,
        modifier = Modifier.testTag("settings_live_player_stats_toggle")
    ) { enabled ->
        onUpdateSettings(settings.copy(showLivePlayerStats = enabled))
    }
}

/**
 * 5-tile storage & memory hygiene card separating protected App Data & Logins from cleanable caches.
 */
@Composable
internal fun StorageBreakdownCard(
    context: Context,
    store: NexusStore,
    scope: CoroutineScope,
    palette: NexusPalette,
    isCompactDetail: Boolean,
    storageSnapshot: StorageUsageSnapshot?,
    systemMemory: SystemMemorySnapshot?,
    isCleaningCache: Boolean,
    activeDownloadUrls: Set<String>,
    onCleaningChange: (Boolean) -> Unit,
    onClearBrowserCacheNow: () -> Unit,
    onSnapshotsUpdated: (StorageUsageSnapshot, SystemMemorySnapshot) -> Unit
) {
    val metrics = LocalNexusMetrics.current
    SettingsGlassCard(palette = palette) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f).padding(end = metrics.gapSm),
                verticalArrangement = Arrangement.spacedBy(metrics.gapXs * 0.5f)
            ) {
                Text(
                    text = "STORAGE HYGIENE & CACHE MONITOR",
                    color = palette.accent,
                    fontSize = metrics.labelSp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = metrics.scaledSp(0.7f, min = 0.4f, max = 1.1f)
                )
                Text(
                    text = "Separates protected App Data & Logins from cleanable Browser/Telegram Virtual-RAM caches.",
                    color = palette.textMuted,
                    fontSize = metrics.captionSp
                )
            }
            GlassOptionPill(
                label = if (isCleaningCache) "Cleaning..." else "Clean Cache Now",
                isSelected = !isCleaningCache,
                palette = palette,
                modifier = Modifier.testTag("settings_clean_cache_btn")
            ) {
                if (!isCleaningCache) {
                    onCleaningChange(true)
                    onClearBrowserCacheNow()
                    scope.launch {
                        TelegramStreamProxy.cleanupIdleCache(context, activeDownloadUrls)
                        val protectedTg = TelegramStreamProxy.getProtectedCacheFilePaths(activeDownloadUrls)
                        val result = StorageHygieneEngine.runSafeAutoHygiene(
                            context = context,
                            store = store,
                            clearWebViewDiskCache = true,
                            activeDownloadUrls = activeDownloadUrls,
                            activeTelegramFiles = protectedTg
                        )
                        val updatedStorage = StorageHygieneEngine.inspectStorageUsage(context)
                        val updatedMem = StorageHygieneEngine.inspectSystemMemory(context)
                        onSnapshotsUpdated(updatedStorage, updatedMem)
                        onCleaningChange(false)
                        val msg = if (result.bytesFreed > 0L) {
                            "Cleaned ${StorageHygieneEngine.formatBytes(result.bytesFreed)} (${result.filesRemoved} files) • Logins kept safe"
                        } else {
                            "Already clean! Zero unwanted cache found"
                        }
                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }

        val memSnap = systemMemory
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
        ) {
            SystemResourceMeterTile(
                title = "INTERNAL STORAGE",
                primaryText = memSnap?.takeIf { it.internalTotalBytes > 0L }?.let {
                    "${StorageHygieneEngine.formatBytes(it.internalUsedBytes)} / ${StorageHygieneEngine.formatBytes(it.internalTotalBytes)}"
                } ?: "...",
                trailingText = memSnap?.takeIf { it.internalTotalBytes > 0L }?.let {
                    "${StorageHygieneEngine.formatBytes(it.internalFreeBytes)} free"
                } ?: "",
                progress = memSnap?.internalUsedRatio ?: 0f,
                barColor = palette.accent,
                palette = palette,
                modifier = Modifier.weight(1f)
            )
            SystemResourceMeterTile(
                title = "DEVICE RAM",
                primaryText = memSnap?.takeIf { it.totalRamBytes > 0L }?.let {
                    "${StorageHygieneEngine.formatBytes(it.usedRamBytes)} / ${StorageHygieneEngine.formatBytes(it.totalRamBytes)}"
                } ?: "...",
                trailingText = memSnap?.takeIf { it.totalRamBytes > 0L }?.let {
                    "${StorageHygieneEngine.formatBytes(it.availableRamBytes)} free"
                } ?: "",
                progress = memSnap?.ramUsedRatio ?: 0f,
                barColor = if ((memSnap?.ramUsedRatio ?: 0f) > 0.85f) palette.danger else palette.secondary,
                palette = palette,
                modifier = Modifier.weight(1f)
            )
        }

        val snap = storageSnapshot
        val statEntries = listOf(
            "App Data & Logins" to (snap?.let { StorageHygieneEngine.formatBytes(it.appDataBytes) } ?: "..."),
            "Browser Cache" to (snap?.let { StorageHygieneEngine.formatBytes(it.webViewCacheBytes) } ?: "..."),
            "TG Virtual-RAM" to (snap?.let { StorageHygieneEngine.formatBytes(it.telegramTempBytes) } ?: "..."),
            "IPTV Cache" to (snap?.let { StorageHygieneEngine.formatBytes(it.iptvCacheBytes) } ?: "..."),
            "Offline Videos" to (snap?.let { StorageHygieneEngine.formatBytes(it.downloadsBytes) } ?: "...")
        )
        val statCols = if (isCompactDetail) 2 else 3
        Column(
            modifier = Modifier.testTag("settings_storage_breakdown_grid"),
            verticalArrangement = Arrangement.spacedBy(metrics.gapSm)
        ) {
            statEntries.chunked(statCols).forEach { rowStats ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
                ) {
                    rowStats.forEach { (label, value) ->
                        StorageStatTile(
                            label = label,
                            value = value,
                            palette = palette,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
        if (snap != null) {
            Text(
                text = "Protected Data: ${StorageHygieneEngine.formatBytes(snap.appDataBytes)}  •  Cleanable Cache: ${StorageHygieneEngine.formatBytes(snap.totalCleanableCacheBytes)}  •  Total Tracked: ${StorageHygieneEngine.formatBytes(snap.totalTrackedBytes)}",
                color = palette.textSecondary,
                fontSize = metrics.captionSp
            )
        }
    }
}
