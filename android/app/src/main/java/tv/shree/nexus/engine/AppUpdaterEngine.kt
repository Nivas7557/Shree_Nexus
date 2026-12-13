package tv.shree.nexus.engine

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import tv.shree.nexus.BuildConfig
import tv.shree.nexus.data.NexusStore
import tv.shree.nexus.model.NexusSettingsState
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

// Metadata parsed from a GitHub Release containing a downloadable Android APK asset
data class ReleaseUpdateInfo(
    val tagName: String,
    val versionName: String,
    val title: String,
    val changelog: String,
    val apkUrl: String,
    val apkFileName: String,
    val apkSizeBytes: Long,
    val publishedAt: String,
    val isPrerelease: Boolean = false
)

// Sealed UI state machine driving Settings cards and the Update Available TV/Mobile glass modal
sealed class AppUpdateUiState {
    data object Idle : AppUpdateUiState()
    data object Checking : AppUpdateUiState()
    data class UpToDate(val currentVersion: String, val checkedAtMs: Long) : AppUpdateUiState()
    data class UpdateAvailable(val release: ReleaseUpdateInfo) : AppUpdateUiState()
    data class Downloading(
        val release: ReleaseUpdateInfo,
        val bytesRead: Long,
        val totalBytes: Long
    ) : AppUpdateUiState() {
        val progress: Float
            get() = if (totalBytes > 0L) (bytesRead.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
    }
    data class PermissionRequired(val release: ReleaseUpdateInfo, val apkFile: File) : AppUpdateUiState()
    data class ReadyToInstall(val release: ReleaseUpdateInfo, val apkFile: File) : AppUpdateUiState()
    data class Error(val message: String) : AppUpdateUiState()
}

/**
 * Zero-dependency In-App GitHub Releases APK Auto-Updater for Android TV & Mobile.
 * - Fetches /releases/latest directly from the configured public GitHub repository (zero tokens needed).
 * - Compares SemVer tags cleanly against BuildConfig.VERSION_NAME (with optional build metadata support).
 * - Streams APK downloads into app cache with ZIP/APK magic-byte verification and FileProvider handoff.
 */
object AppUpdaterEngine {

    private const val STARTUP_CHECK_COOLDOWN_MS = 6L * 60L * 60L * 1000L
    private const val UPDATE_CACHE_DIR = "app_updates"
    private const val MIN_VALID_APK_BYTES = 1L * 1024L * 1024L

    private val updaterScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val checkMutex = Mutex()
    private var activeDownloadJob: Job? = null

    private val _state = MutableStateFlow<AppUpdateUiState>(AppUpdateUiState.Idle)
    val state: StateFlow<AppUpdateUiState> = _state.asStateFlow()

    // Triggers the TV/Mobile popup modal only when an unskipped newer release is detected or user opens it
    private val _showPromptModal = MutableStateFlow(false)
    val showPromptModal: StateFlow<Boolean> = _showPromptModal.asStateFlow()

    fun openPromptModal() {
        _showPromptModal.value = true
    }

    fun dismissPromptModal() {
        _showPromptModal.value = false
    }

    // Remove stale APK installers left in cacheDir/app_updates so TV boxes never waste storage
    fun cleanupCachedApks(context: Context) {
        val dir = File(context.applicationContext.cacheDir, UPDATE_CACHE_DIR)
        if (!dir.exists()) return
        dir.listFiles()?.forEach { file ->
            runCatching { file.delete() }
        }
    }

    // Check GitHub Releases for a newer APK; silent mode respects startup cooldown, toggle, channel preference & skipped version
    suspend fun checkForUpdates(
        context: Context,
        store: NexusStore,
        manual: Boolean,
        overrideSettings: NexusSettingsState? = null
    ): AppUpdateUiState = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        val settings = overrideSettings ?: store.loadSettings()

        if (!manual) {
            if (!settings.autoCheckAppUpdates) return@withContext _state.value
            val lastCheck = store.getLastApkCheckAtMs()
            if ((System.currentTimeMillis() - lastCheck) < STARTUP_CHECK_COOLDOWN_MS) {
                return@withContext _state.value
            }
        }

        // Clean any leftover partial/old installers before starting a fresh lookup
        if (_state.value !is AppUpdateUiState.Downloading) {
            cleanupCachedApks(appCtx)
        }

        val repoSlug = normalizeRepoSlug(settings.githubReleaseRepo)
        if (repoSlug == null) {
            val err = AppUpdateUiState.Error("Invalid GitHub repo format. Use owner/repo")
            if (manual) _state.value = err
            return@withContext err
        }

        return@withContext checkMutex.withLock {
            if (manual) {
                _state.value = AppUpdateUiState.Checking
            }

            val result = fetchLatestReleaseFromGitHub(
                repoSlug = repoSlug,
                includeBeta = settings.joinBetaUpdates
            )
            val now = System.currentTimeMillis()

            result.fold(
                onSuccess = { release ->
                    store.setLastApkCheckAtMs(now)
                    val isNewer = isRemoteVersionNewer(
                        remoteVersion = release.versionName,
                        remoteTag = release.tagName,
                        localVersion = BuildConfig.VERSION_NAME,
                        localVersionCode = BuildConfig.VERSION_CODE
                    )
                    if (!isNewer) {
                        val upToDate = AppUpdateUiState.UpToDate(BuildConfig.VERSION_NAME, now)
                        if (manual) _state.value = upToDate
                        upToDate
                    } else if (!manual && release.tagName.equals(settings.skippedUpdateTag, ignoreCase = true)) {
                        // Silent startup check honors skipped release tag until user checks manually
                        _state.value
                    } else {
                        val available = AppUpdateUiState.UpdateAvailable(release)
                        _state.value = available
                        _showPromptModal.value = true
                        available
                    }
                },
                onFailure = { throwable ->
                    val err = AppUpdateUiState.Error(throwable.message ?: "Unable to check GitHub Releases")
                    if (manual) _state.value = err
                    err
                }
            )
        }
    }

    // Stream-download the selected GitHub Release APK, verify ZIP/APK magic header, and hand off to installer
    fun startDownloadAndInstall(context: Context, release: ReleaseUpdateInfo) {
        val appCtx = context.applicationContext
        if (activeDownloadJob?.isActive == true) return

        _showPromptModal.value = true
        activeDownloadJob = updaterScope.launch {
            val dir = File(appCtx.cacheDir, UPDATE_CACHE_DIR).apply { if (!exists()) mkdirs() }
            cleanupCachedApks(appCtx)

            val safeVer = release.versionName.replace(Regex("[^A-Za-z0-9._-]"), "_")
            val partFile = File(dir, "ShreeNexus_${safeVer}.apk.part")
            val finalFile = File(dir, "ShreeNexus_${safeVer}.apk")

            try {
                _state.value = AppUpdateUiState.Downloading(release, 0L, release.apkSizeBytes)

                val conn = openRedirectSafeConnection(release.apkUrl)
                try {
                    val code = conn.responseCode
                    if (code !in 200..299) {
                        error("Download server returned HTTP $code")
                    }
                    val totalBytes = conn.contentLengthLong.takeIf { it > 0L } ?: release.apkSizeBytes
                    var bytesRead = 0L
                    var lastEmitBytes = 0L

                    BufferedInputStream(conn.inputStream, 32 * 1024).use { input ->
                        FileOutputStream(partFile).use { output ->
                            val buf = ByteArray(16 * 1024)
                            while (true) {
                                coroutineContext.ensureActive()
                                val read = input.read(buf)
                                if (read <= 0) break
                                output.write(buf, 0, read)
                                bytesRead += read
                                if (bytesRead - lastEmitBytes >= 120_000L || (totalBytes > 0L && bytesRead >= totalBytes)) {
                                    lastEmitBytes = bytesRead
                                    _state.value = AppUpdateUiState.Downloading(release, bytesRead, totalBytes)
                                }
                            }
                            output.flush()
                        }
                    }
                } finally {
                    conn.disconnect()
                }

                // Verify minimum size and PKZIP/APK magic bytes ("PK\x03\x04") to reject HTML error pages
                if (!partFile.exists() || partFile.length() < MIN_VALID_APK_BYTES || !hasApkMagicHeader(partFile)) {
                    runCatching { partFile.delete() }
                    error("Downloaded file is not a valid Android APK package")
                }

                if (finalFile.exists()) finalFile.delete()
                if (!partFile.renameTo(finalFile)) {
                    partFile.copyTo(finalFile, overwrite = true)
                    partFile.delete()
                }

                if (canInstallPackages(appCtx)) {
                    _state.value = AppUpdateUiState.ReadyToInstall(release, finalFile)
                    withContext(Dispatchers.Main) {
                        launchPackageInstaller(appCtx, finalFile)
                    }
                } else {
                    _state.value = AppUpdateUiState.PermissionRequired(release, finalFile)
                }
            } catch (ce: CancellationException) {
                runCatching { partFile.delete() }
                _state.value = AppUpdateUiState.UpdateAvailable(release)
                throw ce
            } catch (t: Throwable) {
                runCatching { partFile.delete() }
                _state.value = AppUpdateUiState.Error(t.message ?: "APK download failed")
            }
        }
    }

    fun cancelActiveDownload() {
        activeDownloadJob?.cancel()
        activeDownloadJob = null
    }

    // Re-check unknown app install permission when returning from system Settings and trigger installer automatically
    fun resumeInstallIfPermitted(context: Context) {
        val current = _state.value
        val appCtx = context.applicationContext
        if (current is AppUpdateUiState.PermissionRequired && current.apkFile.exists() && canInstallPackages(appCtx)) {
            _state.value = AppUpdateUiState.ReadyToInstall(current.release, current.apkFile)
            launchPackageInstaller(appCtx, current.apkFile)
        }
    }

    fun canInstallPackages(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    // Open Android TV / Mobile system settings to toggle "Allow from this source" for ShreeNexus
    fun openUnknownSourcesSettings(context: Context): Boolean {
        return runCatching {
            val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                    data = Uri.parse("package:${context.packageName}")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            } else {
                Intent(Settings.ACTION_SECURITY_SETTINGS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            context.startActivity(intent)
            true
        }.getOrElse {
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                        data = Uri.parse("package:${context.packageName}")
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                )
                true
            }.getOrDefault(false)
        }
    }

    // Launch native Android Package Installer via FileProvider for seamless in-place upgrade
    fun launchPackageInstaller(context: Context, apkFile: File): Boolean {
        if (!apkFile.exists()) return false
        return runCatching {
            val contentUri = FileProvider.getUriForFile(
                context,
                "${BuildConfig.APPLICATION_ID}.fileprovider",
                apkFile
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(contentUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                putExtra(Intent.EXTRA_NOT_UNKNOWN_SOURCE, true)
            }
            context.startActivity(intent)
            true
        }.getOrElse { err ->
            _state.value = AppUpdateUiState.Error(err.message ?: "Unable to launch package installer")
            false
        }
    }

    // Persist skipped release tag and dismiss modal for this version
    fun skipVersion(store: NexusStore, settings: NexusSettingsState, tagName: String, onUpdateSettings: (NexusSettingsState) -> Unit) {
        val next = settings.copy(skippedUpdateTag = tagName.trim())
        store.saveSettings(next)
        onUpdateSettings(next)
        _showPromptModal.value = false
        _state.value = AppUpdateUiState.Idle
    }

    // Fetch latest release metadata from GitHub Releases REST API (zero auth required for public repos)
    // - includeBeta == false: fetches /releases/latest (Stable releases only)
    // - includeBeta == true: fetches /releases?per_page=20 and picks newest non-draft Stable or Beta APK release
    private fun fetchLatestReleaseFromGitHub(
        repoSlug: String,
        includeBeta: Boolean
    ): Result<ReleaseUpdateInfo> {
        return runCatching {
            val apiUrl = if (includeBeta) {
                "https://api.github.com/repos/$repoSlug/releases?per_page=20"
            } else {
                "https://api.github.com/repos/$repoSlug/releases/latest"
            }
            val conn = (URL(apiUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 10_000
                readTimeout = 12_000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
                setRequestProperty("User-Agent", "ShreeNexus/${BuildConfig.VERSION_NAME}")
            }
            try {
                val code = conn.responseCode
                if (code == 404) {
                    error("No GitHub Releases published yet for $repoSlug")
                }
                if (code == 403 || code == 429) {
                    error("GitHub API rate limit reached. Try again later")
                }
                if (code !in 200..299) {
                    error("GitHub Releases returned HTTP $code")
                }
                val raw = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                if (includeBeta) {
                    val arr = JSONArray(raw)
                    for (i in 0 until arr.length()) {
                        val entry = arr.optJSONObject(i) ?: continue
                        val parsed = parseReleaseJson(entry)
                        if (parsed != null) return@runCatching parsed
                    }
                    error("No Stable or Beta APK releases found for $repoSlug")
                } else {
                    val json = JSONObject(raw)
                    if (json.optBoolean("draft", false)) {
                        error("Latest release is marked as draft")
                    }
                    parseReleaseJson(json)
                        ?: error("Latest stable release has no downloadable .apk asset")
                }
            } finally {
                conn.disconnect()
            }
        }
    }

    private fun parseReleaseJson(json: JSONObject): ReleaseUpdateInfo? {
        if (json.optBoolean("draft", false)) return null
        val tagName = json.optString("tag_name").trim()
        val title = json.optString("name").trim().ifBlank { tagName }
        val body = json.optString("body").trim().ifBlank { "Performance, stability, and security improvements." }
        val publishedAt = json.optString("published_at").trim()
        val isPrerelease = json.optBoolean("prerelease", false)

        val assets = json.optJSONArray("assets") ?: return null
        val apkCandidates = mutableListOf<Triple<String, String, Long>>()
        for (i in 0 until assets.length()) {
            val asset = assets.optJSONObject(i) ?: continue
            val name = asset.optString("name").trim()
            val dlUrl = asset.optString("browser_download_url").trim()
            val size = asset.optLong("size", 0L)
            if (name.lowercase(Locale.US).endsWith(".apk") && dlUrl.startsWith("http")) {
                apkCandidates.add(Triple(name, dlUrl, size))
            }
        }
        val best = apkCandidates.firstOrNull { (name, _, _) ->
            val lower = name.lowercase(Locale.US)
            lower.contains("universal") || (lower.contains("release") && !lower.contains("debug"))
        } ?: apkCandidates.firstOrNull { (name, _, _) ->
            !name.lowercase(Locale.US).contains("debug")
        } ?: apkCandidates.firstOrNull() ?: return null

        val chosenName = best.first
        val chosenUrl = best.second
        val chosenSize = best.third
        if (chosenUrl.isBlank()) return null

        val normalizedVer = extractVersionString(tagName).ifBlank {
            extractVersionString(chosenName)
        }.ifBlank {
            tagName.removePrefix("v").removePrefix("V")
        }

        return ReleaseUpdateInfo(
            tagName = tagName,
            versionName = normalizedVer,
            title = title,
            changelog = body,
            apkUrl = chosenUrl,
            apkFileName = chosenName,
            apkSizeBytes = chosenSize,
            publishedAt = publishedAt,
            isPrerelease = isPrerelease
        )
    }

    // Open HTTP connection following cross-host GitHub -> CDN redirects safely (required for release-assets CDN)
    private fun openRedirectSafeConnection(initialUrl: String): HttpURLConnection {
        var currentUrl = initialUrl
        var redirects = 0
        while (redirects < 6) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 12_000
                readTimeout = 30_000
                setRequestProperty("User-Agent", "ShreeNexus/${BuildConfig.VERSION_NAME}")
                setRequestProperty("Accept", "application/vnd.android.package-archive,application/octet-stream,*/*")
            }
            val code = conn.responseCode
            if (code in listOf(HttpURLConnection.HTTP_MOVED_PERM, HttpURLConnection.HTTP_MOVED_TEMP, 307, 308)) {
                val location = conn.getHeaderField("Location").orEmpty().trim()
                conn.disconnect()
                if (location.isBlank()) error("Redirect without location header")
                currentUrl = URL(URL(currentUrl), location).toString()
                redirects++
            } else {
                return conn
            }
        }
        error("Too many redirects while downloading APK")
    }

    private fun hasApkMagicHeader(file: File): Boolean {
        return runCatching {
            file.inputStream().use { input ->
                val b = ByteArray(4)
                val read = input.read(b)
                read == 4 && b[0] == 0x50.toByte() && b[1] == 0x4B.toByte() &&
                    b[2] == 0x03.toByte() && b[3] == 0x04.toByte()
            }
        }.getOrDefault(false)
    }

    // Normalize "owner/repo" or full GitHub URL into "owner/repo"
    fun normalizeRepoSlug(raw: String): String? {
        val cleaned = raw.trim()
            .removePrefix("https://github.com/")
            .removePrefix("http://github.com/")
            .removePrefix("github.com/")
            .removeSuffix(".git")
            .trim('/')
        val parts = cleaned.split('/').filter { it.isNotBlank() }
        if (parts.size < 2) return null
        val owner = parts[0]
        val repo = parts[1]
        if (!owner.matches(Regex("[A-Za-z0-9._-]+")) || !repo.matches(Regex("[A-Za-z0-9._-]+"))) {
            return null
        }
        return "$owner/$repo"
    }

    private fun extractVersionString(raw: String): String {
        val match = Regex("""(\d+\.\d+(?:\.\d+)*)""").find(raw)
        return match?.groupValues?.getOrNull(1).orEmpty()
    }

    // Compare release versions: prioritizes explicit +build suffix and v{STABLE}.{BETA}.{MAIN_BUILD} build numbers against localVersionCode
    internal fun isRemoteVersionNewer(
        remoteVersion: String,
        remoteTag: String,
        localVersion: String,
        localVersionCode: Int
    ): Boolean {
        // 1. Explicit "+123" / "build123" suffix takes precedence when present
        val buildMatch = Regex("""(?:\+|build[._-]?)(\d+)""", RegexOption.IGNORE_CASE).find(remoteTag)
        val explicitRemoteBuild = buildMatch?.groupValues?.getOrNull(1)?.toIntOrNull()
        if (explicitRemoteBuild != null && localVersionCode > 0) {
            return explicitRemoteBuild > localVersionCode
        }

        val remoteParts = parseSemVerParts(remoteVersion)
        val localParts = parseSemVerParts(localVersion)

        // 2. For release tags formatted as v{STABLE}.{BETA}.{MAIN_BUILD} (e.g. v1.0.15), compare MAIN_BUILD against localVersionCode
        //    so a TV already running CI build #15 (0.1.5) or #16 never loops on v1.0.15 or attempts an invalid downgrade.
        if (remoteParts.size == 3 && remoteParts[2] > 0 && localVersionCode > 0) {
            return remoteParts[2] > localVersionCode
        }

        // 3. Fallback standard SemVer comparison for manual 2-part or 0-patch tags (e.g. v2.0, v2.0.0)
        if (remoteParts.isNotEmpty() && localParts.isNotEmpty()) {
            val len = maxOf(remoteParts.size, localParts.size)
            for (i in 0 until len) {
                val r = remoteParts.getOrElse(i) { 0 }
                val l = localParts.getOrElse(i) { 0 }
                if (r > l) return true
                if (r < l) return false
            }
        }
        return false
    }

    private fun parseSemVerParts(ver: String): List<Int> {
        val clean = extractVersionString(ver)
        if (clean.isBlank()) return emptyList()
        return clean.split('.').mapNotNull { it.toIntOrNull() }
    }
}
