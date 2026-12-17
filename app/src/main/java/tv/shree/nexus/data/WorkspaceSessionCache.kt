package tv.shree.nexus.data

import tv.shree.nexus.model.EpgProgram
import tv.shree.nexus.model.LiveTvChannel
import tv.shree.nexus.model.YourTubeVideoItem
import tv.shree.nexus.ui.screens.FileEntryUi
import tv.shree.nexus.ui.screens.FileSortMode
import tv.shree.nexus.ui.screens.LocalVideoEntry
import java.io.File

/**
 * Ultra-low-RAM in-memory session cache shared across top-level screens.
 * Preserves parsed playlists, scanned MediaStore libraries, YourTube search/scroll state,
 * and File Manager navigation state across tab/player switches so screens restore in 0ms
 * without re-scanning or flashing spinners, while heavy native resources (ExoPlayer codecs
 * & OpenGL surfaces) are cleanly released off-screen.
 */
object WorkspaceSessionCache {

    // Live TV lightweight session state (no ExoPlayer/Surface references held here!)
    @Volatile var liveSourceId: String? = null
    @Volatile var liveChannels: List<LiveTvChannel> = emptyList()
    @Volatile var liveEpgMap: Map<String, List<EpgProgram>> = emptyMap()
    @Volatile var liveSelectedCategory: String? = null
    @Volatile var liveFavoritesOnlyTab: Boolean = false
    @Volatile var liveSearchQuery: String = ""
    @Volatile var liveActiveChannel: LiveTvChannel? = null
    @Volatile var livePreviousChannel: LiveTvChannel? = null
    @Volatile var liveHasHandledStartupRestore: Boolean = false
    @Volatile var liveLastSyncedAtMs: Long = 0L

    // Video Player lightweight MediaStore scan cache
    @Volatile var videoFolderCache: Map<String, List<LocalVideoEntry>> = emptyMap()
    @Volatile var videoHasScannedOnce: Boolean = false
    @Volatile var videoSelectedFolder: String? = null

    // YourTube natural back-navigation session state (restores exact search, results & scroll on Back)
    @Volatile var yourTubeSearchQuery: String = ""
    @Volatile var yourTubeActiveSearchLabel: String = ""
    @Volatile var yourTubeVideos: List<YourTubeVideoItem> = emptyList()
    @Volatile var yourTubeSelectedChannelId: String? = null
    @Volatile var yourTubeScrollIndex: Int = 0
    @Volatile var yourTubeScrollOffset: Int = 0

    // File Manager lightweight directory & navigation cache
    @Volatile var fmCurrentDirPath: String? = null
    @Volatile var fmSelectedCategory: String = "ALL"
    @Volatile var fmSortMode: FileSortMode = FileSortMode.NAME
    @Volatile var fmIsGridView: Boolean = true
    @Volatile var fmStorageRoots: List<Pair<String, File>> = emptyList()
    @Volatile var fmStorageStats: Triple<Float, Float, Float> = Triple(0f, 0f, 0f)
    @Volatile var fmCachedKey: String = ""
    @Volatile var fmCachedFiles: List<FileEntryUi> = emptyList()

    // Drop EPG programmes that ended more than 2 hours ago so long sessions never accumulate stale guide data
    fun pruneExpiredEpg(nowMs: Long = System.currentTimeMillis()) {
        val current = liveEpgMap
        if (current.isEmpty()) return
        val cutoffMs = nowMs - (2L * 60L * 60L * 1000L)
        val pruned = LinkedHashMap<String, List<EpgProgram>>(current.size)
        var removedAny = false
        for ((key, programs) in current) {
            val active = programs.filter { it.endMs >= cutoffMs }
            if (active.size != programs.size) removedAny = true
            if (active.isNotEmpty()) {
                pruned[key] = active
            }
        }
        if (removedAny) {
            liveEpgMap = pruned
        }
    }

    // Reclaim non-essential in-memory session caches under Android TV memory pressure
    fun evictOnLowMemory(keepActiveLiveChannels: Boolean = true) {
        pruneExpiredEpg()
        videoFolderCache = emptyMap()
        videoHasScannedOnce = false
        fmCachedFiles = emptyList()
        fmCachedKey = ""
        if (!keepActiveLiveChannels) {
            liveChannels = emptyList()
            liveEpgMap = emptyMap()
            liveActiveChannel = null
            livePreviousChannel = null
            yourTubeVideos = emptyList()
            yourTubeScrollIndex = 0
            yourTubeScrollOffset = 0
        }
    }
}
