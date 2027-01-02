package tv.shree.nexus.engine

import android.content.Context
import android.content.Intent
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
import java.util.Locale
import java.util.concurrent.atomic.AtomicReference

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
    private const val SILENT_FAILURE_RETRY_COOLDOWN_MS = 15L * 60L * 1000L
    private const val UPDATE_CACHE_DIR = "app_updates"
    private const val MIN_VALID_APK_BYTES = 1L * 1024L * 1024L

    private val updaterScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val checkMutex = Mutex()
    private var activeDownloadJob: Job? = null
    // Tracks the open APK download socket so Cancel unblocks InputStream.read() immediately
    private val activeDownloadConn = AtomicReference<HttpURLConnection?>(null)
    // In-memory deduplication guards preventing overlapping silent checks or repeat popups for the same tag
    @Volatile
    private var lastSilentAttemptMs: Long = 0L
    @Volatile
    private var lastPromptedTagInSession: String? = null

    private val SAFE_VER_REGEX = Regex("[^A-Za-z0-9._-]")
    private val REPO_SEGMENT_REGEX = Regex("[A-Za-z0-9._-]+")
    private val NEXUS_BETA_REGEX = Regex("""(\d+\.(?:beta|b)(\d+)\.(\d+))""", RegexOption.IGNORE_CASE)
    private val NEXUS_STABLE_REGEX = Regex("""(\d+\.0\.(\d+))""")
    private val NEXUS_TESTING_REGEX = Regex("""(testing\.(\d+))""", RegexOption.IGNORE_CASE)
    private val VERSION_REGEX = Regex("""(\d+\.\d+(?:\.\d+)*)""")
    private val BUILD_TAG_REGEX = Regex("""(?:\+|build[._-]?)(\d+)""", RegexOption.IGNORE_CASE)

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

    // Check GitHub Releases for a newer APK; prevents duplicate in-flight checks, repeat silent popups, and respects cooldown/channel/skipped tag
    suspend fun checkForUpdates(
        context: Context,
        store: NexusStore,
        manual: Boolean,
        overrideSettings: NexusSettingsState? = null
    ): AppUpdateUiState = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        val settings = overrideSettings ?: store.loadSettings()

        if (!manual && !settings.autoCheckAppUpdates) {
            return@withContext _state.value
        }

        // Skip immediately if another update check is already running (prevents duplicate concurrent GitHub API calls)
        if (!checkMutex.tryLock()) {
            return@withContext _state.value
        }

        try {
            val nowBefore = System.currentTimeMillis()
            if (!manual) {
                val lastCheck = store.getLastApkCheckAtMs()
                if ((nowBefore - lastCheck) < STARTUP_CHECK_COOLDOWN_MS) {
                    return@withContext _state.value
                }
                if ((nowBefore - lastSilentAttemptMs) < SILENT_FAILURE_RETRY_COOLDOWN_MS) {
                    return@withContext _state.value
                }
                lastSilentAttemptMs = nowBefore
            }

            // Never clobber an active download / ready installer during a silent background check
            val existingState = _state.value
            val isActiveInstallFlow = existingState is AppUpdateUiState.Downloading ||
                existingState is AppUpdateUiState.PermissionRequired ||
                existingState is AppUpdateUiState.ReadyToInstall
            if (!manual && isActiveInstallFlow) {
                return@withContext existingState
            }

            // Clean any leftover partial/old installers before starting a fresh lookup
            if (!isActiveInstallFlow) {
                cleanupCachedApks(appCtx)
            }

            val repoSlug = normalizeRepoSlug(settings.githubReleaseRepo)
            if (repoSlug == null) {
                val err = AppUpdateUiState.Error("Invalid GitHub repo format. Use owner/repo")
                if (manual) _state.value = err
                return@withContext err
            }

            if (manual) {
                _state.value = AppUpdateUiState.Checking
            }

            val result = fetchLatestReleaseFromGitHub(
                repoSlug = repoSlug,
                includeBeta = settings.joinBetaUpdates,
                forceRefresh = manual
            )
            val now = System.currentTimeMillis()

            result.fold(
                onSuccess = { release ->
                    store.setLastApkCheckAtMs(now)
                    lastSilentAttemptMs = now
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
                    } else if (!manual && isSameReleaseInProgress(_state.value, release.tagName)) {
                        // Avoid duplicating state updates or re-opening modal for the exact same active release
                        _state.value
                    } else if (!manual && release.tagName.equals(lastPromptedTagInSession, ignoreCase = true)) {
                        // Keep UpdateAvailable state for Settings card without popping the dialog again in this session
                        val available = AppUpdateUiState.UpdateAvailable(release)
                        _state.value = available
                        available
                    } else {
                        val available = AppUpdateUiState.UpdateAvailable(release)
                        _state.value = available
                        lastPromptedTagInSession = release.tagName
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
        } finally {
            checkMutex.unlock()
        }
    }

    private fun isSameReleaseInProgress(current: AppUpdateUiState, tagName: String): Boolean {
        val activeTag = when (current) {
            is AppUpdateUiState.Downloading -> current.release.tagName
            is AppUpdateUiState.PermissionRequired -> current.release.tagName
            is AppUpdateUiState.ReadyToInstall -> current.release.tagName
            else -> null
        }
        return activeTag != null && activeTag.equals(tagName, ignoreCase = true)
    }

    // Stream-download the selected GitHub Release APK, verify ZIP/APK magic header, and hand off to installer
    fun startDownloadAndInstall(context: Context, release: ReleaseUpdateInfo) {
        val appCtx = context.applicationContext
        if (activeDownloadJob?.isActive == true) return

        _showPromptModal.value = true
        activeDownloadJob = updaterScope.launch {
            val dir = File(appCtx.cacheDir, UPDATE_CACHE_DIR).apply { if (!exists()) mkdirs() }
            cleanupCachedApks(appCtx)

            val safeVer = release.versionName.replace(SAFE_VER_REGEX, "_")
            val partFile = File(dir, "ShreeNexus_${safeVer}.apk.part")
            val finalFile = File(dir, "ShreeNexus_${safeVer}.apk")

            try {
                _state.value = AppUpdateUiState.Downloading(release, 0L, release.apkSizeBytes)

                val conn = NexusHttpUtils.openRedirectSafeConnection(
                    initialUrl = release.apkUrl,
                    headers = mapOf(
                        "User-Agent" to "ShreeNexus/${BuildConfig.VERSION_NAME}",
                        "Accept" to "application/vnd.android.package-archive,application/octet-stream,*/*"
                    ),
                    connectTimeoutMs = 12_000,
                    readTimeoutMs = 30_000,
                    onConnectionOpened = { activeDownloadConn.set(it) }
                )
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
                    activeDownloadConn.compareAndSet(conn, null)
                    conn.disconnect()
                }

                // Verify minimum size and PKZIP/APK magic bytes ("PK\x03\x04") to reject HTML error pages
                if (!partFile.exists() || partFile.length() < MIN_VALID_APK_BYTES || !NexusHttpUtils.isZipMagic(partFile)) {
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
                // If user cancelled mid-read, disconnecting the socket may throw IOException before CancellationException
                if (activeDownloadJob?.isCancelled == true) {
                    _state.value = AppUpdateUiState.UpdateAvailable(release)
                } else {
                    _state.value = AppUpdateUiState.Error(t.message ?: "APK download failed")
                }
            }
        }
    }

    // Cancel active APK download and immediately disconnect any blocked socket read
    fun cancelActiveDownload() {
        activeDownloadJob?.cancel()
        activeDownloadJob = null
        runCatching { activeDownloadConn.getAndSet(null)?.disconnect() }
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

    private fun displayRepoName(repoSlug: String): String {
        val def = BuildConfig.DEFAULT_GITHUB_REPO.trim()
        return if (def.isNotBlank() && repoSlug.trim().equals(def, ignoreCase = true)) {
            "default release channel"
        } else {
            repoSlug
        }
    }

    @Volatile
    private var cachedRelease: ReleaseUpdateInfo? = null
    @Volatile
    private var cachedRepoSlug: String? = null
    @Volatile
    private var cachedIncludeBeta: Boolean? = null
    @Volatile
    private var cachedReleaseTime = 0L
    private const val RELEASE_CACHE_TTL_MS = 30L * 60L * 1000L // 30 minutes

    private fun matchingCachedRelease(repoSlug: String, includeBeta: Boolean): ReleaseUpdateInfo? {
        val cached = cachedRelease ?: return null
        val sameRepo = cachedRepoSlug.equals(repoSlug, ignoreCase = true)
        val sameChannel = cachedIncludeBeta == includeBeta
        return if (sameRepo && sameChannel) cached else null
    }

    // Fetch latest release metadata from GitHub Releases REST API (zero auth required for public repos)
    // - includeBeta == false: queries releases list and picks newest non-draft Stable release with valid APK
    // - includeBeta == true: queries releases list and picks newest non-draft Stable or Beta release with valid APK
    private fun fetchLatestReleaseFromGitHub(
        repoSlug: String,
        includeBeta: Boolean,
        forceRefresh: Boolean
    ): Result<ReleaseUpdateInfo> {
        val existingCached = matchingCachedRelease(repoSlug, includeBeta)
        if (!forceRefresh && existingCached != null && (System.currentTimeMillis() - cachedReleaseTime) < RELEASE_CACHE_TTL_MS) {
            return Result.success(existingCached)
        }
        return runCatching {
            val apiUrl = "https://api.github.com/repos/$repoSlug/releases?per_page=15"
            val conn = NexusHttpUtils.openRedirectSafeConnection(
                initialUrl = apiUrl,
                headers = mapOf(
                    "Accept" to "application/vnd.github+json",
                    "X-GitHub-Api-Version" to "2022-11-28",
                    "User-Agent" to "ShreeNexus/${BuildConfig.VERSION_NAME}"
                ),
                connectTimeoutMs = 10_000,
                readTimeoutMs = 12_000
            )
            try {
                val code = conn.responseCode
                val shownRepo = displayRepoName(repoSlug)
                if (code == 404) {
                    error("No GitHub Releases published yet for $shownRepo")
                }
                if (code == 403 || code == 429) {
                    if (existingCached != null) {
                        return@runCatching existingCached
                    }
                    error("GitHub API rate limit reached (60 req/hr per IP). Please wait a few minutes or use Custom release source.")
                }
                if (code !in 200..299) {
                    if (existingCached != null) {
                        return@runCatching existingCached
                    }
                    error("GitHub Releases returned HTTP $code")
                }
                val raw = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                val arr = JSONArray(raw)
                for (i in 0 until arr.length()) {
                    val entry = arr.optJSONObject(i) ?: continue
                    if (entry.optBoolean("draft", false)) continue
                    val isPre = entry.optBoolean("prerelease", false)
                    if (!includeBeta && isPre) continue
                    val parsed = parseReleaseJson(entry)
                    if (parsed != null) {
                        cachedRelease = parsed
                        cachedRepoSlug = repoSlug
                        cachedIncludeBeta = includeBeta
                        cachedReleaseTime = System.currentTimeMillis()
                        return@runCatching parsed
                    }
                }
                error(if (includeBeta) "No Stable or Beta APK releases found for $shownRepo" else "No Stable APK releases found for $shownRepo")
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
        if (!owner.matches(REPO_SEGMENT_REGEX) || !repo.matches(REPO_SEGMENT_REGEX)) {
            return null
        }
        return "$owner/$repo"
    }

    private fun extractVersionString(raw: String): String {
        NEXUS_BETA_REGEX.find(raw)?.groupValues?.getOrNull(1)?.let { return it }
        NEXUS_STABLE_REGEX.find(raw)?.groupValues?.getOrNull(1)?.let { return it }
        NEXUS_TESTING_REGEX.find(raw)?.groupValues?.getOrNull(1)?.let { return it }
        val match = VERSION_REGEX.find(raw)
        return match?.groupValues?.getOrNull(1).orEmpty()
    }

    // Extract monotonic CI build number from Nexus Stable (1.0.100003), Beta (1.beta2.100005), or Testing (testing.100001) tags
    private fun extractNexusBuildNumber(raw: String): Int? {
        NEXUS_BETA_REGEX.find(raw)?.groupValues?.getOrNull(3)?.toIntOrNull()?.let { return it }
        NEXUS_STABLE_REGEX.find(raw)?.groupValues?.getOrNull(2)?.toIntOrNull()?.let { return it }
        NEXUS_TESTING_REGEX.find(raw)?.groupValues?.getOrNull(2)?.toIntOrNull()?.let { return it }
        return null
    }

    // Compare release versions: prioritizes explicit +build suffix, Nexus CI monotonic build numbers, and standard SemVer
    internal fun isRemoteVersionNewer(
        remoteVersion: String,
        remoteTag: String,
        localVersion: String,
        localVersionCode: Int
    ): Boolean {
        // 1. Explicit "+123" / "build123" / "_b123" suffix takes precedence when present
        val buildMatch = BUILD_TAG_REGEX.find(remoteTag)
        val explicitRemoteBuild = buildMatch?.groupValues?.getOrNull(1)?.toIntOrNull()
        if (explicitRemoteBuild != null && localVersionCode > 0) {
            return explicitRemoteBuild > localVersionCode
        }

        // 2. Nexus CI monotonic scheme (Stable vM.0.BUILD, Beta vM.betaB.BUILD, Testing testing.BUILD)
        // All channels share one strictly monotonic versionCode, so comparing build number handles
        // Beta <-> Stable <-> Testing <-> Dev upgrades cleanly with zero false-positive beta regex bugs.
        val remoteNexusBuild = extractNexusBuildNumber(remoteTag) ?: extractNexusBuildNumber(remoteVersion)
        if (remoteNexusBuild != null && localVersionCode > 0) {
            val isLocalTesting = NEXUS_TESTING_REGEX.containsMatchIn(localVersion)
            val isRemoteBeta = NEXUS_BETA_REGEX.containsMatchIn(remoteTag) || NEXUS_BETA_REGEX.containsMatchIn(remoteVersion)
            if (isLocalTesting || isRemoteBeta || remoteNexusBuild >= 100_000) {
                return remoteNexusBuild > localVersionCode
            }
        }

        val remoteParts = parseSemVerParts(remoteVersion)
        val localParts = parseSemVerParts(localVersion)

        if (remoteParts.isEmpty()) return false

        // 3. Legacy CI scheme: v{MAJOR}.{MINOR}.{BUILD_NUM} where build < 100000
        if (remoteParts.size >= 3 && localVersionCode > 0) {
            val remoteBuild = remoteParts[2]
            if (localParts.firstOrNull() == 0) {
                return remoteBuild > localVersionCode
            }
            if (localParts.size >= 3 && remoteParts[0] == localParts[0] && remoteParts[1] == localParts[1]) {
                return remoteBuild > maxOf(localParts[2], localVersionCode)
            }
            if (remoteBuild in 1..localVersionCode) {
                return false
            }
        }

        // 4. Standard SemVer comparison (major.minor.patch)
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
        if (NEXUS_BETA_REGEX.matches(clean) || NEXUS_TESTING_REGEX.matches(clean)) return emptyList()
        return clean.split('.').mapNotNull { it.toIntOrNull() }
    }
}
