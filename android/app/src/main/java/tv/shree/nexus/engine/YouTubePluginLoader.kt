package tv.shree.nexus.engine

import android.content.Context
import dalvik.system.DexClassLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import tv.shree.nexus.BuildConfig
import tv.shree.nexus.data.NexusStore
import tv.shree.nexus.model.ActiveMediaSession
import tv.shree.nexus.model.StreamQualityCap
import tv.shree.nexus.model.VideoQualityVariant
import tv.shree.nexus.model.YouTubeVideoItem
import tv.shree.nexus.plugin.YouTubeExtractorPlugin
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale

data class YouTubePluginStatus(
    val isInstalled: Boolean = false,
    val installedVersion: String = "",
    val latestRemoteVersion: String = "",
    val isSyncing: Boolean = false,
    val statusMessage: String = "Plugin not loaded (0 MB RAM used)"
)

/**
 * CloudStream-style Dynamic .dex Hot-Swap Loader (~15 MB active RAM, 0 MB idle):
 * - Fetches optional user-configured media extension .dex/.jar builds strictly from the companion repo.
 * - Verifies DEX/JAR magic header + SHA-256 checksum and enforces read-only permissions (Android 14+).
 * - Releases extension instances cleanly whenever user switches back to 0 MB SmartTube Hybrid mode.
 */
object YouTubePluginLoader {

    private val PLUGIN_RELEASE_TAGS = listOf("media-plugin-latest", "yt-plugin-latest")
    private val MANIFEST_FILE_NAMES = listOf("media-plugin-manifest.json", "plugin-manifest.json")
    private const val DEFAULT_MEDIA_PLUGIN_REPO = "Nivas7557/Shree_Media_Plugins"
    private const val PLUGIN_DIR = "yt_plugins"
    private const val PLUGIN_JAR_NAME = "shree-media-plugin.jar"
    private const val LEGACY_PLUGIN_JAR_NAME = "shree-youtube-plugin.jar"
    private const val PLUGIN_DEX_NAME = "shree-media-plugin.dex"
    private const val LEGACY_PLUGIN_DEX_NAME = "shree-youtube-plugin.dex"
    private const val DEFAULT_ENTRY_CLASS = "tv.shree.nexus.plugin.NewPipeBridgePlugin"
    private const val AUTO_CHECK_COOLDOWN_MS = 12L * 60L * 60L * 1000L

    private val mutex = Mutex()

    @Volatile
    private var activePlugin: YouTubeExtractorPlugin? = null

    @Volatile
    private var activeClassLoader: DexClassLoader? = null

    private val _status = MutableStateFlow(YouTubePluginStatus())
    val status: StateFlow<YouTubePluginStatus> = _status.asStateFlow()

    fun refreshLocalStatus(context: Context, store: NexusStore) {
        val pluginFile = resolveInstalledPluginFile(context)
        val installedVer = store.getYouTubePluginVersion()
        val ready = pluginFile != null
        _status.value = _status.value.copy(
            isInstalled = ready,
            installedVersion = if (ready) installedVer.ifBlank { "installed" } else "",
            statusMessage = when {
                activePlugin != null -> "Active in memory ($installedVer)"
                ready -> "Cached on disk ($installedVer) — loads only when playing"
                else -> "Plugin not downloaded yet"
            }
        )
    }

    fun unload() {
        activePlugin = null
        activeClassLoader = null
        _status.value = _status.value.copy(
            statusMessage = if (_status.value.isInstalled) {
                "Unloaded from RAM (${_status.value.installedVersion})"
            } else {
                "Plugin unloaded (0 MB RAM)"
            }
        )
    }

    suspend fun ensurePluginSynced(
        context: Context,
        store: NexusStore,
        repoSlugRaw: String,
        force: Boolean = false
    ): Result<YouTubeExtractorPlugin> = withContext(Dispatchers.IO) {
        mutex.withLock {
            val appCtx = context.applicationContext
            val localPlugin = resolveInstalledPluginFile(appCtx)
            val localExists = localPlugin != null
            val localVer = store.getYouTubePluginVersion()

            val cooldownElapsed = (System.currentTimeMillis() - store.getLastYouTubePluginCheckAtMs()) >= AUTO_CHECK_COOLDOWN_MS
            val shouldCheckRemote = force || !localExists || cooldownElapsed

            if (shouldCheckRemote) {
                _status.value = _status.value.copy(isSyncing = true, statusMessage = "Checking companion extension updates...")
                val repoSlug = AppUpdaterEngine.normalizeRepoSlug(repoSlugRaw) ?: DEFAULT_MEDIA_PLUGIN_REPO
                val syncOutcome = runCatching {
                    syncRemotePluginIfNewer(appCtx, store, repoSlug, localVer, force || !localExists)
                }
                syncOutcome.onFailure { err ->
                    if (!localExists) {
                        _status.value = _status.value.copy(
                            isSyncing = false,
                            isInstalled = false,
                            statusMessage = err.message ?: "Failed to sync companion .dex extension"
                        )
                        return@withLock Result.failure(err)
                    }
                }
            }

            loadIntoMemoryLocked(appCtx, store)
        }
    }

    suspend fun searchVideos(
        context: Context,
        store: NexusStore,
        repoSlugRaw: String,
        query: String
    ): Result<List<YouTubeVideoItem>> = withContext(Dispatchers.IO) {
        val pluginRes = ensurePluginSynced(context, store, repoSlugRaw, force = false)
        val plugin = pluginRes.getOrElse { return@withContext Result.failure(it) }
        runCatching {
            val raw = plugin.searchVideosJson(query)
            val obj = JSONObject(raw)
            if (obj.has("error") && obj.optString("error").isNotBlank()) {
                error(obj.optString("error"))
            }
            val arr = obj.optJSONArray("items") ?: JSONArray()
            buildList {
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    val videoId = item.optString("videoId").trim()
                    val title = item.optString("title").trim()
                    if (videoId.isNotBlank() && title.isNotBlank()) {
                        add(
                            YouTubeVideoItem(
                                videoId = videoId,
                                title = title,
                                channelName = item.optString("channelName").trim().ifBlank { "YourTube" },
                                channelId = item.optString("channelId").trim(),
                                publishedLabel = item.optString("published").trim(),
                                durationLabel = item.optString("duration").trim(),
                                thumbnailUrl = item.optString("thumbnailUrl").trim()
                                    .ifBlank { "https://i.ytimg.com/vi/$videoId/hqdefault.jpg" }
                            )
                        )
                    }
                }
            }
        }
    }

    suspend fun extractPlayableSession(
        context: Context,
        store: NexusStore,
        repoSlugRaw: String,
        video: YouTubeVideoItem,
        qualityCap: StreamQualityCap
    ): Result<ActiveMediaSession> = withContext(Dispatchers.IO) {
        val pluginRes = ensurePluginSynced(context, store, repoSlugRaw, force = false)
        val plugin = pluginRes.getOrElse { return@withContext Result.failure(it) }
        runCatching {
            val raw = plugin.extractStreamJson(video.watchUrl)
            val json = JSONObject(raw)
            if (json.has("error") && json.optString("error").isNotBlank()) {
                error(json.optString("error"))
            }
            val title = json.optString("title").trim().ifBlank { video.title }
            // Default to crisp 1080p when Auto (instead of forcing 4K), while exposing 4K/2K/1080p/720p/480p/360p/240p/144p in Quality picker
            val targetMaxHeight = if (qualityCap == StreamQualityCap.AUTO) {
                1080
            } else {
                qualityCap.maxHeight.coerceIn(144, 2160)
            }

            val videoOnly = parseStreamCandidates(json.optJSONArray("videoOnlyStreams"))
            val audioStreams = parseStreamCandidates(json.optJSONArray("audioStreams"))
            val muxed = parseStreamCandidates(json.optJSONArray("muxedStreams"))
            val hlsUrl = json.optString("hlsUrl").trim()

            val bestAudio = audioStreams
                .sortedByDescending { (if (it.format.contains("M4A", true)) 100_000 else 0) + it.bitrate }
                .firstOrNull()

            // Build deduplicated YouTube resolution variants sorted high -> low (2160p, 1440p, 1080p, 720p, 480p, 360p, 240p, 144p)
            val variantsByHeight = linkedMapOf<Int, VideoQualityVariant>()

            if (bestAudio != null) {
                videoOnly
                    .filter { it.height >= 144 }
                    .groupBy { it.height }
                    .forEach { (height, group) ->
                        // Prefer hardware-friendly MP4/H.264 or VP9 streams with highest bitrate for each resolution
                        val bestForHeight = group.maxByOrNull { c ->
                            val codecBonus = when {
                                c.format.contains("MP4", ignoreCase = true) || c.format.contains("MPEG", ignoreCase = true) -> 50_000_000L
                                c.format.contains("WEBM", ignoreCase = true) -> 20_000_000L
                                else -> 0L
                            }
                            codecBonus + c.bitrate.toLong()
                        } ?: return@forEach
                        variantsByHeight[height] = VideoQualityVariant(
                            height = height,
                            label = formatResolutionLabel(height, bestForHeight.bitrate),
                            videoUrl = bestForHeight.url,
                            audioUrl = bestAudio.url,
                            bitrateBps = bestForHeight.bitrate,
                            format = bestForHeight.format
                        )
                    }
            }

            muxed
                .filter { it.height >= 144 }
                .groupBy { it.height }
                .forEach { (height, group) ->
                    if (!variantsByHeight.containsKey(height)) {
                        val bestMux = group.maxByOrNull { it.bitrate } ?: return@forEach
                        variantsByHeight[height] = VideoQualityVariant(
                            height = height,
                            label = formatResolutionLabel(height, bestMux.bitrate),
                            videoUrl = bestMux.url,
                            audioUrl = "",
                            bitrateBps = bestMux.bitrate,
                            format = bestMux.format
                        )
                    }
                }

            val allVariants = variantsByHeight.values.sortedByDescending { it.height }

            if (allVariants.isNotEmpty()) {
                val initialVariant = allVariants
                    .filter { it.height <= targetMaxHeight }
                    .maxByOrNull { it.height }
                    ?: allVariants.minByOrNull { it.height }
                    ?: allVariants.first()

                return@runCatching ActiveMediaSession(
                    uri = initialVariant.videoUrl,
                    audioUri = initialVariant.audioUrl,
                    title = title,
                    format = "YT ${initialVariant.height}p",
                    originPageUrl = video.watchUrl,
                    qualityVariants = allVariants
                )
            }

            if (hlsUrl.startsWith("http")) {
                return@runCatching ActiveMediaSession(
                    uri = hlsUrl,
                    title = title,
                    format = "HLS",
                    originPageUrl = video.watchUrl
                )
            }

            error("No playable video stream found for ${video.videoId}")
        }
    }

    private fun formatResolutionLabel(height: Int, bitrateBps: Int): String {
        val tier = when {
            height >= 2100 -> "4K"
            height >= 1400 -> "2K"
            height >= 1060 -> "FHD"
            height >= 700 -> "HD"
            else -> ""
        }
        val base = if (tier.isNotEmpty()) "${height}p $tier" else "${height}p"
        val brText = if (bitrateBps > 0) {
            if (bitrateBps >= 1_000_000) String.format(Locale.US, " • %.1f Mbps", bitrateBps / 1_000_000f)
            else " • ${bitrateBps / 1000} kbps"
        } else ""
        return "$base$brText"
    }

    private data class StreamCandidate(
        val url: String,
        val height: Int,
        val bitrate: Int,
        val format: String
    )

    private fun parseStreamCandidates(arr: JSONArray?): List<StreamCandidate> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val url = o.optString("url").trim()
                if (url.startsWith("http")) {
                    add(
                        StreamCandidate(
                            url = url,
                            height = o.optInt("height", 0),
                            bitrate = o.optInt("bitrate", 0),
                            format = o.optString("format", "")
                        )
                    )
                }
            }
        }
    }

    private fun syncRemotePluginIfNewer(
        appCtx: Context,
        store: NexusStore,
        repoSlug: String,
        localVer: String,
        forceDownload: Boolean
    ) {
        var remoteVersion = ""
        var expectedSha256 = ""
        var entryClass = DEFAULT_ENTRY_CLASS
        var pluginUrl = ""
        var pluginAssetName = PLUGIN_JAR_NAME

        // 1. Primary path: direct GitHub Release asset download on companion repo (neutral tags first, legacy fallback second)
        var resolvedManifest: JSONObject? = null
        var resolvedBaseUrl = ""
        outerLoop@ for (tag in PLUGIN_RELEASE_TAGS) {
            val base = "https://github.com/$repoSlug/releases/download/$tag"
            for (manifestName in MANIFEST_FILE_NAMES) {
                val obj = runCatching {
                    val conn = openRedirectSafeConnection("$base/$manifestName")
                    try {
                        if (conn.responseCode in 200..299) {
                            JSONObject(conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() })
                        } else {
                            null
                        }
                    } finally {
                        conn.disconnect()
                    }
                }.getOrNull()
                if (obj != null) {
                    resolvedManifest = obj
                    resolvedBaseUrl = base
                    break@outerLoop
                }
            }
        }

        if (resolvedManifest != null) {
            remoteVersion = resolvedManifest.optString("version").trim()
            expectedSha256 = resolvedManifest.optString("sha256").trim().lowercase(Locale.US)
            entryClass = resolvedManifest.optString("entryClass").trim().ifBlank { DEFAULT_ENTRY_CLASS }
            val manifestFileName = resolvedManifest.optString("fileName").trim()
            pluginAssetName = when {
                manifestFileName.endsWith(".jar", ignoreCase = true) -> manifestFileName
                manifestFileName.endsWith(".dex", ignoreCase = true) -> manifestFileName
                else -> PLUGIN_JAR_NAME
            }
            pluginUrl = "$resolvedBaseUrl/$pluginAssetName"
        } else {
            // 2. Fallback path: GitHub Releases REST API across companion tags
            var foundTagApi = false
            var manifestUrl = ""
            for (tag in PLUGIN_RELEASE_TAGS) {
                val apiUrl = "https://api.github.com/repos/$repoSlug/releases/tags/$tag"
                val releaseConn = (URL(apiUrl).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = true
                    connectTimeout = 10_000
                    readTimeout = 12_000
                    setRequestProperty("Accept", "application/vnd.github+json")
                    setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
                    setRequestProperty("User-Agent", "ShreeNexus/${BuildConfig.VERSION_NAME}")
                }
                try {
                    val code = releaseConn.responseCode
                    if (code == 404) continue
                    if (code !in 200..299) error("GitHub returned HTTP $code for $repoSlug")
                    val json = JSONObject(releaseConn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() })
                    val assets = json.optJSONArray("assets") ?: continue
                    var foundManifest = ""
                    var foundJar = ""
                    var foundDex = ""
                    for (i in 0 until assets.length()) {
                        val asset = assets.optJSONObject(i) ?: continue
                        val name = asset.optString("name").trim()
                        val dl = asset.optString("browser_download_url").trim()
                        if (name in MANIFEST_FILE_NAMES) foundManifest = dl
                        if (name == PLUGIN_JAR_NAME || name == LEGACY_PLUGIN_JAR_NAME) {
                            foundJar = dl
                            if (pluginAssetName == PLUGIN_JAR_NAME && name == LEGACY_PLUGIN_JAR_NAME && foundJar.isNotBlank()) {
                                pluginAssetName = name
                            } else {
                                pluginAssetName = name
                            }
                        }
                        if (name == PLUGIN_DEX_NAME || name == LEGACY_PLUGIN_DEX_NAME) {
                            foundDex = dl
                            if (foundJar.isBlank()) pluginAssetName = name
                        }
                    }
                    when {
                        foundJar.isNotBlank() -> pluginUrl = foundJar
                        foundDex.isNotBlank() -> pluginUrl = foundDex
                    }
                    if (pluginUrl.isNotBlank()) {
                        manifestUrl = foundManifest
                        foundTagApi = true
                        break
                    }
                } finally {
                    releaseConn.disconnect()
                }
            }
            if (!foundTagApi) {
                error("Extension release not found in $repoSlug — publish via companion repo or update repo in Settings -> YourTube")
            }

            if (manifestUrl.isNotBlank()) {
                val manifestConn = openRedirectSafeConnection(manifestUrl)
                try {
                    if (manifestConn.responseCode in 200..299) {
                        val mJson = JSONObject(manifestConn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() })
                        remoteVersion = mJson.optString("version").trim()
                        expectedSha256 = mJson.optString("sha256").trim().lowercase(Locale.US)
                        entryClass = mJson.optString("entryClass").trim().ifBlank { DEFAULT_ENTRY_CLASS }
                    }
                } finally {
                    manifestConn.disconnect()
                }
            }
        }

        store.setLastYouTubePluginCheckAtMs(System.currentTimeMillis())
        if (!forceDownload && remoteVersion.isNotBlank() && remoteVersion == localVer) {
            _status.value = _status.value.copy(
                isSyncing = false,
                isInstalled = true,
                installedVersion = localVer,
                latestRemoteVersion = remoteVersion,
                statusMessage = "Extension up to date ($localVer)"
            )
            return
        }

        val dir = pluginDir(appCtx).apply { if (!exists()) mkdirs() }
        val localTargetName = if (pluginAssetName.endsWith(".jar", ignoreCase = true)) PLUGIN_JAR_NAME else PLUGIN_DEX_NAME
        val partFile = File(dir, "$localTargetName.part")
        val targetFile = File(dir, localTargetName)
        val cleanupFiles = listOf(
            File(dir, PLUGIN_JAR_NAME),
            File(dir, LEGACY_PLUGIN_JAR_NAME),
            File(dir, PLUGIN_DEX_NAME),
            File(dir, LEGACY_PLUGIN_DEX_NAME)
        ).filter { it.name != localTargetName }

        val pluginConn = openRedirectSafeConnection(pluginUrl)
        try {
            if (pluginConn.responseCode !in 200..299) error("Extension download failed (HTTP ${pluginConn.responseCode})")
            BufferedInputStream(pluginConn.inputStream, 32 * 1024).use { input ->
                FileOutputStream(partFile).use { out ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                    }
                    out.flush()
                }
            }
        } finally {
            pluginConn.disconnect()
        }

        val expectedJar = localTargetName.endsWith(".jar", ignoreCase = true)
        val validMagic = if (expectedJar) isValidZipMagic(partFile) else isValidDexMagic(partFile)
        if (!partFile.exists() || !validMagic) {
            runCatching { partFile.delete() }
            error("Downloaded extension is not a valid Android DEX/JAR archive")
        }
        if (expectedSha256.isNotBlank()) {
            val actualSha = computeSha256(partFile)
            if (!actualSha.equals(expectedSha256, ignoreCase = true)) {
                runCatching { partFile.delete() }
                error("Extension SHA-256 verification failed")
            }
        }

        cleanupFiles.forEach { old ->
            if (old.exists()) {
                old.setWritable(true)
                old.delete()
            }
        }
        if (targetFile.exists()) {
            targetFile.setWritable(true)
            targetFile.delete()
        }
        if (!partFile.renameTo(targetFile)) {
            partFile.copyTo(targetFile, overwrite = true)
            partFile.delete()
        }
        // Mandatory read-only lock before DexClassLoader on Android 14+ (API 34+)
        targetFile.setWritable(false, false)
        targetFile.setReadOnly()

        entryClassFile(appCtx).writeText(entryClass)
        val savedVer = remoteVersion.ifBlank { "latest" }
        store.setYouTubePluginVersion(savedVer)
        activePlugin = null
        activeClassLoader = null
        _status.value = _status.value.copy(
            isSyncing = false,
            isInstalled = true,
            installedVersion = savedVer,
            latestRemoteVersion = savedVer,
            statusMessage = "Updated plugin to $savedVer"
        )
    }

    private fun loadIntoMemoryLocked(appCtx: Context, store: NexusStore): Result<YouTubeExtractorPlugin> {
        activePlugin?.let { return Result.success(it) }
        val target = resolveInstalledPluginFile(appCtx)
            ?: return Result.failure(IllegalStateException("YourTube plugin not installed"))
        return runCatching {
            // Ensure read-only permission even for files upgraded from prior app sessions
            target.setWritable(false, false)
            target.setReadOnly()
            val optDir = File(appCtx.codeCacheDir, "yt_plugins_opt").apply { if (!exists()) mkdirs() }
            val loader = PluginDexClassLoader(
                dexPath = target.absolutePath,
                optimizedDirectory = optDir.absolutePath,
                parent = appCtx.classLoader
            )
            val className = runCatching {
                entryClassFile(appCtx).readText().trim().ifBlank { DEFAULT_ENTRY_CLASS }
            }.getOrDefault(DEFAULT_ENTRY_CLASS)
            val clazz = loader.loadClass(className)
            val instance = clazz.getDeclaredConstructor().newInstance() as YouTubeExtractorPlugin
            activeClassLoader = loader
            activePlugin = instance
            val ver = runCatching { instance.getPluginVersion() }.getOrDefault(store.getYouTubePluginVersion())
            _status.value = _status.value.copy(
                isSyncing = false,
                isInstalled = true,
                installedVersion = ver,
                statusMessage = "Active in memory ($ver)"
            )
            instance
        }.onFailure { err ->
            activePlugin = null
            activeClassLoader = null
            _status.value = _status.value.copy(
                isSyncing = false,
                statusMessage = "Plugin load failed: ${err.message}"
            )
        }
    }

    /**
     * Child-first DexClassLoader isolating plugin dependencies (`j$.*` L8 desugared library classes,
     * `kotlin.*` helpers, `org.schabi.newpipe.*`, Rhino, Protobuf) from the host APK's R8-shrunk
     * `base.apk!classes2.dex`, while keeping Android framework classes and the `YouTubeExtractorPlugin`
     * contract interface strictly parent-first so cross-boundary casting always succeeds.
     */
    private class PluginDexClassLoader(
        dexPath: String,
        optimizedDirectory: String?,
        parent: ClassLoader
    ) : DexClassLoader(dexPath, optimizedDirectory, null, parent) {

        override fun loadClass(name: String, resolve: Boolean): Class<*> {
            if (isParentFirstClass(name)) {
                return super.loadClass(name, resolve)
            }
            synchronized(this) {
                findLoadedClass(name)?.let { loaded ->
                    if (resolve) resolveClass(loaded)
                    return loaded
                }
                return try {
                    findClass(name).also { loaded ->
                        if (resolve) resolveClass(loaded)
                    }
                } catch (_: ClassNotFoundException) {
                    super.loadClass(name, resolve)
                }
            }
        }

        private fun isParentFirstClass(name: String): Boolean {
            return name == YouTubeExtractorPlugin::class.java.name ||
                name.startsWith("java.") ||
                name.startsWith("javax.") ||
                name.startsWith("android.") ||
                name.startsWith("dalvik.") ||
                name.startsWith("org.json.") ||
                name.startsWith("org.xml.") ||
                name.startsWith("org.w3c.")
        }
    }

    private fun pluginDir(context: Context): File = File(context.codeCacheDir, PLUGIN_DIR)
    private fun jarFile(context: Context): File = File(pluginDir(context), PLUGIN_JAR_NAME)
    private fun dexFile(context: Context): File = File(pluginDir(context), PLUGIN_DEX_NAME)
    private fun entryClassFile(context: Context): File = File(pluginDir(context), "entry_class.txt")

    private fun resolveInstalledPluginFile(context: Context): File? {
        val dir = pluginDir(context)
        listOf(PLUGIN_JAR_NAME, LEGACY_PLUGIN_JAR_NAME).forEach { name ->
            val jar = File(dir, name)
            if (jar.exists() && jar.length() > 8_192L && isValidZipMagic(jar)) return jar
        }
        listOf(PLUGIN_DEX_NAME, LEGACY_PLUGIN_DEX_NAME).forEach { name ->
            val dex = File(dir, name)
            if (dex.exists() && dex.length() > 8_192L && isValidDexMagic(dex)) return dex
        }
        return null
    }

    private fun isValidZipMagic(file: File): Boolean = runCatching {
        file.inputStream().use { input ->
            val b = ByteArray(4)
            input.read(b) == 4 && b[0] == 0x50.toByte() && b[1] == 0x4B.toByte() &&
                b[2] == 0x03.toByte() && b[3] == 0x04.toByte()
        }
    }.getOrDefault(false)

    private fun isValidDexMagic(file: File): Boolean = runCatching {
        file.inputStream().use { input ->
            val b = ByteArray(4)
            input.read(b) == 4 && b[0] == 0x64.toByte() && b[1] == 0x65.toByte() &&
                b[2] == 0x78.toByte() && b[3] == 0x0A.toByte()
        }
    }.getOrDefault(false)

    private fun computeSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(16 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                digest.update(buf, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun openRedirectSafeConnection(initialUrl: String): HttpURLConnection {
        var current = initialUrl
        var hops = 0
        while (hops < 6) {
            val conn = (URL(current).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 12_000
                readTimeout = 25_000
                setRequestProperty("User-Agent", "ShreeNexus/${BuildConfig.VERSION_NAME}")
            }
            val code = conn.responseCode
            if (code in listOf(301, 302, 307, 308)) {
                val loc = conn.getHeaderField("Location").orEmpty().trim()
                conn.disconnect()
                if (loc.isBlank()) error("Empty redirect")
                current = URL(URL(current), loc).toString()
                hops++
            } else {
                return conn
            }
        }
        error("Too many redirects")
    }
}
