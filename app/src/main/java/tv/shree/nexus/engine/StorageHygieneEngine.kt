package tv.shree.nexus.engine

import android.app.ActivityManager
import android.content.Context
import android.os.Environment
import android.os.StatFs
import android.webkit.WebView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import tv.shree.nexus.data.NexusStore
import java.io.File

/**
 * Snapshot of app-owned disk usage broken down by category so users can inspect
 * and prune unwanted caches without disturbing logged-in browser sessions.
 */
data class StorageUsageSnapshot(
    val webViewCacheBytes: Long = 0L,
    val telegramTempBytes: Long = 0L,
    val iptvCacheBytes: Long = 0L,
    val downloadsBytes: Long = 0L,
    val otherCacheBytes: Long = 0L,
    val appDataBytes: Long = 0L
) {
    // Total reclaimable temporary cache bytes (excludes user-saved offline downloads and protected logins/app data)
    val totalCleanableCacheBytes: Long
        get() = webViewCacheBytes + telegramTempBytes + otherCacheBytes

    // Total app-managed disk footprint across cache + IPTV snapshots + downloads + protected app data/logins
    val totalTrackedBytes: Long
        get() = webViewCacheBytes + telegramTempBytes + iptvCacheBytes + downloadsBytes + otherCacheBytes + appDataBytes
}

/**
 * Live device-wide RAM (ActivityManager) and Internal Storage (StatFs) snapshot
 * surfaced in File Manager and Settings.
 */
data class SystemMemorySnapshot(
    val totalRamBytes: Long = 0L,
    val availableRamBytes: Long = 0L,
    val usedRamBytes: Long = 0L,
    val internalTotalBytes: Long = 0L,
    val internalFreeBytes: Long = 0L,
    val internalUsedBytes: Long = 0L
) {
    val ramUsedRatio: Float
        get() = if (totalRamBytes > 0L) (usedRamBytes.toFloat() / totalRamBytes.toFloat()).coerceIn(0f, 1f) else 0f

    val internalUsedRatio: Float
        get() = if (internalTotalBytes > 0L) (internalUsedBytes.toFloat() / internalTotalBytes.toFloat()).coerceIn(0f, 1f) else 0f
}

/**
 * Result returned after a safe storage hygiene pass showing exact reclaimed bytes.
 */
data class StorageCleanResult(
    val bytesFreed: Long,
    val filesRemoved: Int
)

/**
 * Zero-bloat long-term storage hygiene manager for ShreeNexus TV.
 * Automatically prunes unwanted WebView HTTP/code/GPU caches, stale Telegram progressive
 * temp files, orphaned .part download fragments, and orphaned M3U/channel cache files
 * while strictly preserving Cookies, IndexedDB, and Local Storage for logged-in sessions.
 */
object StorageHygieneEngine {

    private val SAFE_SOURCE_ID_REGEX = Regex("[^A-Za-z0-9_-]")

    // Chromium cache/temp subdirectories that are safe to delete without logging users out of Telegram or websites
    private val SAFE_WEBVIEW_CACHE_PATHS = listOf(
        "app_webview/Default/Cache",
        "app_webview/Default/Code Cache",
        "app_webview/Default/GPUCache",
        "app_webview/Default/Service Worker/CacheStorage",
        "app_webview/Default/Service Worker/ScriptCache",
        "app_webview/Default/blob_storage",
        "app_webview/Default/File System",
        "app_webview/Cache",
        "app_webview/GPUCache",
        "app_webview/ShaderCache"
    )

    // Chromium variations seed files that log `Seed missing signature` when truncated or unsigned on disk
    private val STALE_WEBVIEW_VARIATIONS_FILES = listOf(
        "app_webview/variations_seed",
        "app_webview/variations_seed_new",
        "app_webview/variations_stamp"
    )

    // Track whether a live Chromium WebView has been mounted in this process; once active, deleting
    // raw app_webview/Cache files from disk causes native Chromium SIGSEGV/SIGABRT crashes.
    @Volatile
    private var webViewProcessActive: Boolean = false

    fun markWebViewProcessActive() {
        webViewProcessActive = true
    }

    fun isWebViewProcessActive(): Boolean = webViewProcessActive

    // Remove stale/unsigned Chromium variations seed files safely ONLY before WebView native code loads
    fun sanitizeStaleWebViewSeeds(context: Context): Pair<Long, Int> {
        if (webViewProcessActive) return 0L to 0
        val dataDir = context.applicationContext.filesDir.parentFile ?: return 0L to 0
        var freed = 0L
        var removed = 0
        STALE_WEBVIEW_VARIATIONS_FILES.forEach { rel ->
            val file = File(dataDir, rel)
            if (file.exists() && file.isFile) {
                val len = file.length()
                if (runCatching { file.delete() }.getOrDefault(false)) {
                    freed += len
                    removed++
                }
            }
        }
        return freed to removed
    }

    // CacheDir subdirectories owned by Chromium WebView HTTP/shader caches
    private val SAFE_CACHE_DIR_WEBVIEW_NAMES = setOf(
        "WebView",
        "org.chromium.android_webview",
        "webview_cache"
    )

    // Measure current app-owned storage footprint asynchronously on Dispatchers.IO
    suspend fun inspectStorageUsage(context: Context): StorageUsageSnapshot = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        val dataDir = appCtx.filesDir.parentFile
        val cacheDir = appCtx.cacheDir

        var webViewCache = 0L
        if (dataDir != null) {
            SAFE_WEBVIEW_CACHE_PATHS.forEach { rel ->
                webViewCache += calculateSize(File(dataDir, rel))
            }
        }
        SAFE_CACHE_DIR_WEBVIEW_NAMES.forEach { name ->
            webViewCache += calculateSize(File(cacheDir, name))
        }

        val tgTemp = calculateSize(File(cacheDir, "tg_live_cache"))

        var iptvCache = 0L
        cacheDir.listFiles()?.forEach { f ->
            if (f.isFile && f.name.startsWith("iptv_channels_") && f.name.endsWith(".json")) {
                iptvCache += f.length()
            }
        }
        iptvCache += calculateSize(File(appCtx.filesDir, "iptv_playlists"))

        val downloadsDir = File(
            appCtx.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: appCtx.filesDir,
            "ShreeNexusDownloads"
        )
        val downloadsBytes = calculateSize(downloadsDir)

        var otherCache = 0L
        cacheDir.listFiles()?.forEach { child ->
            val name = child.name
            val alreadyCounted = name == "tg_live_cache" ||
                name in SAFE_CACHE_DIR_WEBVIEW_NAMES ||
                (name.startsWith("iptv_channels_") && name.endsWith(".json"))
            if (!alreadyCounted) {
                otherCache += calculateSize(child)
            }
        }

        // Protected non-cache internal app data: WebView logins (Cookies/Local Storage/IndexedDB), prefs & internal files
        var appData = 0L
        appCtx.filesDir.listFiles()?.forEach { child ->
            if (child.name != "iptv_playlists") {
                appData += calculateSize(child)
            }
        }
        if (dataDir != null) {
            val webViewRoot = File(dataDir, "app_webview")
            val totalWebViewDirBytes = calculateSize(webViewRoot)
            var excludedWebViewBytes = 0L
            SAFE_WEBVIEW_CACHE_PATHS.forEach { rel ->
                if (rel.startsWith("app_webview/")) {
                    excludedWebViewBytes += calculateSize(File(dataDir, rel))
                }
            }
            STALE_WEBVIEW_VARIATIONS_FILES.forEach { rel ->
                if (rel.startsWith("app_webview/")) {
                    excludedWebViewBytes += calculateSize(File(dataDir, rel))
                }
            }
            appData += (totalWebViewDirBytes - excludedWebViewBytes).coerceAtLeast(0L)
            appData += calculateSize(File(dataDir, "shared_prefs"))
        }

        StorageUsageSnapshot(
            webViewCacheBytes = webViewCache,
            telegramTempBytes = tgTemp,
            iptvCacheBytes = iptvCache,
            downloadsBytes = downloadsBytes,
            otherCacheBytes = otherCache,
            appDataBytes = appData
        )
    }

    // Measure live device RAM (ActivityManager) and Internal Storage (StatFs) asynchronously on Dispatchers.IO
    suspend fun inspectSystemMemory(context: Context): SystemMemorySnapshot = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        val (totalRam, availRam) = runCatching {
            val am = appCtx.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            val info = ActivityManager.MemoryInfo()
            am?.getMemoryInfo(info)
            info.totalMem.coerceAtLeast(0L) to info.availMem.coerceAtLeast(0L)
        }.getOrDefault(0L to 0L)
        val usedRam = (totalRam - availRam).coerceAtLeast(0L)

        val (totalStorage, freeStorage) = runCatching {
            val ext = Environment.getExternalStorageDirectory()
            val statExt = runCatching { StatFs(ext.path) }.getOrNull()
            val stat = if (statExt != null && statExt.blockCountLong > 0L) {
                statExt
            } else {
                StatFs(Environment.getDataDirectory().path)
            }
            val total = (stat.blockCountLong * stat.blockSizeLong).coerceAtLeast(0L)
            val free = (stat.availableBlocksLong * stat.blockSizeLong).coerceAtLeast(0L)
            total to free
        }.getOrDefault(0L to 0L)
        val usedStorage = (totalStorage - freeStorage).coerceAtLeast(0L)

        SystemMemorySnapshot(
            totalRamBytes = totalRam,
            availableRamBytes = availRam,
            usedRamBytes = usedRam,
            internalTotalBytes = totalStorage,
            internalFreeBytes = freeStorage,
            internalUsedBytes = usedStorage
        )
    }

    // Run safe automatic storage hygiene on startup/exit/user tap without touching Cookies or logged-in sessions
    suspend fun runSafeAutoHygiene(
        context: Context,
        store: NexusStore,
        clearWebViewDiskCache: Boolean = true,
        activeDownloadUrls: Set<String> = emptySet(),
        activeTelegramFiles: Set<String> = emptySet()
    ): StorageCleanResult = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        var bytesFreed = 0L
        var filesRemoved = 0

        // 1. Wipe idle Telegram progressive .bin files & ring_* Virtual-RAM directories (skip any currently playing/active stream)
        val tgDir = File(appCtx.cacheDir, "tg_live_cache")
        if (tgDir.exists() && tgDir.isDirectory) {
            tgDir.listFiles()?.forEach { entryFile ->
                if (entryFile.absolutePath !in activeTelegramFiles) {
                    if (entryFile.isDirectory) {
                        val (subFreed, subCount) = deleteChildrenSafely(entryFile)
                        bytesFreed += subFreed
                        filesRemoved += subCount
                        runCatching { entryFile.delete() }
                    } else {
                        val len = entryFile.length()
                        if (runCatching { entryFile.delete() }.getOrDefault(false)) {
                            bytesFreed += len
                            filesRemoved++
                        }
                    }
                }
            }
        }

        // 2. Clean orphaned .part temp download files when no active download is running
        val dlDir = File(
            appCtx.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: appCtx.filesDir,
            "ShreeNexusDownloads"
        )
        if (dlDir.exists() && dlDir.isDirectory && activeDownloadUrls.isEmpty()) {
            dlDir.listFiles()?.forEach { file ->
                if (file.isFile && (file.name.endsWith(".part", ignoreCase = true) || file.length() == 0L)) {
                    val len = file.length()
                    if (runCatching { file.delete() }.getOrDefault(false)) {
                        bytesFreed += len
                        filesRemoved++
                    }
                }
            }
        }

        // 3. Remove orphaned local M3U files and channel cache JSONs for deleted IPTV sources
        val validSourceIds = store.loadIptvSources().map { it.id }.toSet()
        val validSafeIds = validSourceIds.map { it.replace(SAFE_SOURCE_ID_REGEX, "_") }.toSet()

        val playlistsDir = File(appCtx.filesDir, "iptv_playlists")
        if (playlistsDir.exists() && playlistsDir.isDirectory) {
            playlistsDir.listFiles()?.forEach { file ->
                val rawId = file.name.removePrefix("playlist_").removeSuffix(".m3u")
                if (rawId !in validSourceIds && rawId !in validSafeIds) {
                    val len = file.length()
                    if (runCatching { file.delete() }.getOrDefault(false)) {
                        bytesFreed += len
                        filesRemoved++
                    }
                }
            }
        }

        val validIptvCaches = mutableListOf<File>()
        appCtx.cacheDir.listFiles()?.forEach { file ->
            if (file.isFile && file.name.startsWith("iptv_channels_") && file.name.endsWith(".json")) {
                val safeId = file.name.removePrefix("iptv_channels_").removeSuffix(".json")
                if (safeId !in validSafeIds) {
                    val len = file.length()
                    if (runCatching { file.delete() }.getOrDefault(false)) {
                        bytesFreed += len
                        filesRemoved++
                    }
                } else {
                    validIptvCaches.add(file)
                }
            }
        }

        // 3b. Enforce LRU eviction policy on IPTV disk caches (max 7 days age & 20 MB total cap, preserving newest source)
        if (validIptvCaches.size > 1) {
            val nowMs = System.currentTimeMillis()
            val maxAgeMs = 7L * 24L * 60L * 60L * 1000L
            val maxBudgetBytes = 20L * 1024L * 1024L
            val sortedNewestFirst = validIptvCaches.sortedByDescending { it.lastModified() }
            val newestProtected = sortedNewestFirst.first()
            var remainingBytes = sortedNewestFirst.sumOf { it.length() }

            sortedNewestFirst.asReversed().forEach { cacheFile ->
                if (cacheFile == newestProtected) return@forEach
                val isExpired = (nowMs - cacheFile.lastModified()) > maxAgeMs
                val overBudget = remainingBytes > maxBudgetBytes
                if (isExpired || overBudget) {
                    val len = cacheFile.length()
                    if (runCatching { cacheFile.delete() }.getOrDefault(false)) {
                        remainingBytes -= len
                        bytesFreed += len
                        filesRemoved++
                    }
                }
            }
        }

        // 4. Prune WebView HTTP/Code/GPU/SW caches ONLY when Chromium WebView is not live in this process;
        // when WebView is active, use WebView.clearCache(true) via clearWebViewHttpCacheSafe() to avoid native crashes.
        if (clearWebViewDiskCache && !webViewProcessActive) {
            val dataDir = appCtx.filesDir.parentFile
            if (dataDir != null) {
                SAFE_WEBVIEW_CACHE_PATHS.forEach { rel ->
                    val target = File(dataDir, rel)
                    if (target.exists()) {
                        val (freed, count) = deleteChildrenSafely(target)
                        bytesFreed += freed
                        filesRemoved += count
                    }
                }
            }
            SAFE_CACHE_DIR_WEBVIEW_NAMES.forEach { name ->
                val target = File(appCtx.cacheDir, name)
                if (target.exists()) {
                    val (freed, count) = deleteChildrenSafely(target)
                    bytesFreed += freed
                    filesRemoved += count
                }
            }
        }

        // 4b. Remove stale/unsigned variations_seed files only before WebView initializes in this process
        if (!webViewProcessActive) {
            val (seedFreed, seedCount) = sanitizeStaleWebViewSeeds(appCtx)
            bytesFreed += seedFreed
            filesRemoved += seedCount
        }

        // 5. Enforce SharedPreferences key bounds so preference XML never bloats over months of browsing
        store.prunePreferencesBounds()

        StorageCleanResult(bytesFreed = bytesFreed, filesRemoved = filesRemoved)
    }

    // Clear live Chromium WebView HTTP cache safely on main thread without deleting logged-in cookies
    fun clearWebViewHttpCacheSafe(webView: WebView?) {
        runCatching {
            webView?.clearCache(true)
            webView?.clearFormData()
        }
    }

    // Delegate human-readable byte formatting to shared NexusFormatters
    fun formatBytes(bytes: Long): String = NexusFormatters.formatBytes(bytes, emptyOnNonPositive = false)

    // Recursively compute total byte size of a file or directory without throwing on unreadable entries
    private fun calculateSize(target: File): Long {
        if (!target.exists()) return 0L
        if (target.isFile) return target.length()
        var total = 0L
        target.listFiles()?.forEach { child ->
            total += calculateSize(child)
        }
        return total
    }

    // Delete all files inside a cache directory while keeping the parent folder structure valid for Chromium
    private fun deleteChildrenSafely(dir: File): Pair<Long, Int> {
        if (!dir.exists()) return 0L to 0
        if (dir.isFile) {
            val len = dir.length()
            return if (runCatching { dir.delete() }.getOrDefault(false)) len to 1 else 0L to 0
        }
        var freed = 0L
        var count = 0
        dir.listFiles()?.forEach { child ->
            if (child.isDirectory) {
                val (subFreed, subCount) = deleteChildrenSafely(child)
                freed += subFreed
                count += subCount
                runCatching { child.delete() }
            } else {
                val len = child.length()
                if (runCatching { child.delete() }.getOrDefault(false)) {
                    freed += len
                    count++
                }
            }
        }
        return freed to count
    }
}
