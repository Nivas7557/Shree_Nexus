package tv.shree.nexus.engine

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import tv.shree.nexus.data.NexusStore
import tv.shree.nexus.data.WorkspaceSessionCache
import tv.shree.nexus.model.IptvSourceType
import tv.shree.nexus.model.NexusSettingsState
import java.io.File

// Live status published to Settings "App Updates & Auto-Sync" card
data class ContentSyncUiState(
    val isSyncing: Boolean = false,
    val statusText: String = "",
    val lastAdBlockSyncAtMs: Long = 0L,
    val lastIptvSyncAtMs: Long = 0L,
    val lastSummary: String = ""
)

/**
 * Coordinates non-blocking startup & OS-scheduled background auto-updates for:
 * 1) ShreeShield Pro open-source AdBlock filter lists (EasyListEngine).
 * 2) Saved IPTV M3U/Xtream channel playlists & XMLTV EPG program guides (LiveTvEngine + NexusStore).
 */
object BackgroundSyncEngine {

    private const val JOB_ID_CONTENT_SYNC = 4901
    private val syncMutex = Mutex()

    private val _syncState = MutableStateFlow(ContentSyncUiState())
    val syncState: StateFlow<ContentSyncUiState> = _syncState.asStateFlow()

    fun refreshSnapshotFromStore(store: NexusStore) {
        if (!_syncState.value.isSyncing) {
            _syncState.value = _syncState.value.copy(
                lastAdBlockSyncAtMs = store.getLastAdBlockSyncAtMs(),
                lastIptvSyncAtMs = store.getLastIptvSyncAtMs(),
                lastSummary = store.getLastContentSyncSummary()
            )
        }
    }

    // Schedule or cancel periodic native Android JobScheduler refresh with zero extra APK dependencies
    fun scheduleOrCancelJob(context: Context, settings: NexusSettingsState) {
        val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return
        if (!settings.autoSyncContentLists) {
            scheduler.cancel(JOB_ID_CONTENT_SYNC)
            return
        }

        val intervalMs = settings.contentSyncIntervalHours.coerceIn(24, 168) * 60L * 60L * 1000L
        val networkType = if (settings.contentSyncWifiOnly) {
            JobInfo.NETWORK_TYPE_UNMETERED
        } else {
            JobInfo.NETWORK_TYPE_ANY
        }

        val component = ComponentName(context, ContentSyncJobService::class.java)
        val jobInfo = JobInfo.Builder(JOB_ID_CONTENT_SYNC, component)
            .setPeriodic(intervalMs)
            .setRequiredNetworkType(networkType)
            .setRequiresBatteryNotLow(true)
            .build()

        runCatching { scheduler.schedule(jobInfo) }
    }

    // Check active network connectivity and optional Wi-Fi / Ethernet unmetered constraint
    fun isNetworkAllowed(context: Context, wifiOnly: Boolean): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        val hasInternet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        if (!hasInternet) return false
        return if (wifiOnly) {
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        } else {
            true
        }
    }

    // Sync AdBlock rules + saved IPTV playlists/XMLTV EPG when due or manually triggered
    suspend fun syncAllContent(
        context: Context,
        store: NexusStore,
        force: Boolean = false
    ): Boolean = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        val settings = store.loadSettings()

        if (!force && !settings.autoSyncContentLists) {
            // Still pre-warm local compiled AdBlock hash cache from disk in ~50ms with zero network traffic
            EasyListEngine.syncWithCadence(appCtx, maxAgeMs = Long.MAX_VALUE / 2, forceRedownload = false)
            refreshSnapshotFromStore(store)
            return@withContext false
        }

        if (!force && !isNetworkAllowed(appCtx, settings.contentSyncWifiOnly)) {
            EasyListEngine.syncWithCadence(appCtx, maxAgeMs = Long.MAX_VALUE / 2, forceRedownload = false)
            refreshSnapshotFromStore(store)
            return@withContext false
        }

        if (!isNetworkAllowed(appCtx, wifiOnly = false)) {
            if (force) {
                _syncState.value = _syncState.value.copy(
                    isSyncing = false,
                    statusText = "No active internet connection"
                )
            }
            return@withContext false
        }

        return@withContext syncMutex.withLock {
            val now = System.currentTimeMillis()
            val cadenceMs = settings.contentSyncIntervalHours.coerceIn(24, 168) * 60L * 60L * 1000L

            _syncState.value = _syncState.value.copy(
                isSyncing = true,
                statusText = if (force) "Updating ShreeShield Pro lists..." else "Checking AdBlock filters..."
            )

            // 1. Sync ShreeShield Pro AdBlock rules according to configured cadence
            val adBlockDue = force || (now - store.getLastAdBlockSyncAtMs()) >= cadenceMs ||
                store.getLastAdBlockSyncAtMs() == 0L
            try {
                EasyListEngine.syncWithCadence(
                    context = appCtx,
                    maxAgeMs = cadenceMs,
                    forceRedownload = force
                )
                if (adBlockDue || EasyListEngine.state.value.lastUpdatedMs > store.getLastAdBlockSyncAtMs()) {
                    store.setLastAdBlockSyncAtMs(System.currentTimeMillis())
                }
            } catch (ce: kotlinx.coroutines.CancellationException) {
                throw ce
            } catch (_: Throwable) {
                // Keep previously compiled EasyList cache active on transient network errors
            }
            val filterCount = EasyListEngine.state.value.totalActiveFilters

            // 2. Sync all configured IPTV playlists & XMLTV EPG feeds if due (or forced)
            val savedSources = store.loadIptvSources()
            var refreshedSources = 0
            var totalChannels = 0
            val updatedSources = savedSources.toMutableList()
            val preferredSourceId = settings.liveTvLastSourceId.ifBlank { savedSources.firstOrNull()?.id.orEmpty() }

            for (idx in updatedSources.indices) {
                val src = updatedSources[idx]
                if (src.type == IptvSourceType.M3U_LOCAL && !File(src.localFilePath).exists()) continue
                val sourceDue = force || (now - src.updatedAt) >= cadenceMs || store.loadCachedChannels(src.id).isEmpty()
                if (!sourceDue) {
                    totalChannels += src.lastChannelCount
                    continue
                }

                _syncState.value = _syncState.value.copy(
                    statusText = "Syncing IPTV: ${src.name}..."
                )

                val parsedResult = try {
                    LiveTvEngine.loadChannels(src)
                } catch (ce: kotlinx.coroutines.CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    null
                }
                if (parsedResult != null && parsedResult.channels.isNotEmpty()) {
                    store.saveCachedChannels(src.id, parsedResult.channels)
                    val resolvedEpgUrl = src.epgUrl.ifBlank { parsedResult.discoveredEpgUrl }
                    val updatedSrc = src.copy(
                        lastChannelCount = parsedResult.channels.size,
                        epgUrl = resolvedEpgUrl,
                        updatedAt = System.currentTimeMillis()
                    )
                    updatedSources[idx] = updatedSrc
                    refreshedSources++
                    totalChannels += parsedResult.channels.size

                    // Refresh XMLTV EPG guide strictly for the selected primary IPTV source (avoids idx == 0 overwriting preferredSourceId)
                    val isPrimarySource = if (preferredSourceId.isNotBlank()) {
                        src.id == preferredSourceId
                    } else {
                        idx == 0
                    }
                    if (resolvedEpgUrl.isNotBlank() && isPrimarySource) {
                        _syncState.value = _syncState.value.copy(
                            statusText = "Refreshing EPG guide: ${src.name}..."
                        )
                        val validKeys = buildSet {
                            parsedResult.channels.forEach { ch ->
                                if (ch.tvgId.isNotBlank()) add(ch.tvgId.lowercase())
                                if (ch.name.isNotBlank()) add(ch.name.lowercase())
                            }
                        }
                        val freshEpg = LiveTvEngine.loadXmltvEpg(resolvedEpgUrl, validKeys)
                        if (isPrimarySource) {
                            WorkspaceSessionCache.liveSourceId = src.id
                            WorkspaceSessionCache.liveChannels = parsedResult.channels
                            if (freshEpg.isNotEmpty()) {
                                WorkspaceSessionCache.liveEpgMap = freshEpg
                            }
                            WorkspaceSessionCache.liveLastSyncedAtMs = System.currentTimeMillis()
                        }
                    } else if (isPrimarySource) {
                        WorkspaceSessionCache.liveSourceId = src.id
                        WorkspaceSessionCache.liveChannels = parsedResult.channels
                        WorkspaceSessionCache.liveLastSyncedAtMs = System.currentTimeMillis()
                    }
                } else {
                    totalChannels += src.lastChannelCount
                }
            }

            if (refreshedSources > 0) {
                store.saveIptvSources(updatedSources)
                store.setLastIptvSyncAtMs(System.currentTimeMillis())
            } else if (savedSources.isNotEmpty() && store.getLastIptvSyncAtMs() == 0L) {
                store.setLastIptvSyncAtMs(System.currentTimeMillis())
            }

            val summary = buildString {
                append("AdBlock: ")
                append(formatCompactRules(filterCount))
                if (savedSources.isNotEmpty()) {
                    append("  •  IPTV: ")
                    append(if (totalChannels > 0) "$totalChannels ch" else "${savedSources.size} lists")
                }
            }
            store.setLastContentSyncSummary(summary)

            _syncState.value = ContentSyncUiState(
                isSyncing = false,
                statusText = if (force) "Lists updated successfully" else "",
                lastAdBlockSyncAtMs = store.getLastAdBlockSyncAtMs(),
                lastIptvSyncAtMs = store.getLastIptvSyncAtMs(),
                lastSummary = summary
            )
            true
        }
    }

    private fun formatCompactRules(count: Int): String {
        return when {
            count >= 1_000_000 -> String.format("%.1fM rules", count / 1_000_000f)
            count >= 1_000 -> "${count / 1_000}K rules"
            else -> "$count rules"
        }
    }
}

/**
 * Native OS JobService running periodic background AdBlock/IPTV list updates and silent APK checks
 * without any WorkManager dependency overhead.
 */
class ContentSyncJobService : JobService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var activeJob: Job? = null

    override fun onStartJob(params: JobParameters?): Boolean {
        val appCtx = applicationContext
        activeJob = serviceScope.launch {
            try {
                val store = NexusStore(appCtx)
                BackgroundSyncEngine.syncAllContent(appCtx, store, force = false)
                AppUpdaterEngine.checkForUpdates(appCtx, store, manual = false)
            } finally {
                jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters?): Boolean {
        activeJob?.cancel()
        activeJob = null
        return true
    }

    // Cancel service coroutine scope cleanly when Android destroys the JobService
    override fun onDestroy() {
        super.onDestroy()
        serviceScope.cancel()
    }
}
