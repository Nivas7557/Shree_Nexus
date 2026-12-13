package tv.shree.nexus.engine

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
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
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import tv.shree.nexus.BuildConfig
import tv.shree.nexus.model.SmartTubeChannel
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

data class SmartTubeInstallInfo(
    val installed: Boolean,
    val packageName: String = "",
    val versionName: String = "",
    val versionCode: Long = 0L,
    val isBeta: Boolean = false
)

data class SmartTubeRemoteRelease(
    val versionName: String,
    val tagName: String,
    val isBeta: Boolean,
    val apkUrl: String,
    val apkFileName: String,
    val apkSizeBytes: Long,
    val notes: String
)

sealed class SmartTubeUpdateUiState {
    data object Idle : SmartTubeUpdateUiState()
    data object Checking : SmartTubeUpdateUiState()
    data class UpToDate(val currentVersion: String, val release: SmartTubeRemoteRelease) : SmartTubeUpdateUiState()
    data class UpdateAvailable(val release: SmartTubeRemoteRelease) : SmartTubeUpdateUiState()
    data class Downloading(val release: SmartTubeRemoteRelease, val bytesRead: Long, val totalBytes: Long) : SmartTubeUpdateUiState() {
        val progress: Float
            get() = if (totalBytes > 0L) (bytesRead.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
    }
    data class PermissionRequired(val release: SmartTubeRemoteRelease, val apkFile: File) : SmartTubeUpdateUiState()
    data class ReadyToInstall(val release: SmartTubeRemoteRelease, val apkFile: File) : SmartTubeUpdateUiState()
    data class Error(val message: String) : SmartTubeUpdateUiState()
}

/**
 * Zero-RAM SmartTube Companion Bridge & Official GitHub Releases Auto-Updater.
 * - Detects installed SmartTube Stable (org.smarttube.stable / legacy com.teamsmart.videomanager.tv)
 *   and SmartTube Beta (com.liskovsoft.smarttubetv.beta).
 * - Launches home, specific YouTube videos, channels, or searches directly inside SmartTube via Intent.
 * - Fetches architecture-matched APK updates directly from yuliskov/SmartTube GitHub Releases.
 */
object SmartTubeBridge {

    private const val SMARTTUBE_REPO = "yuliskov/SmartTube"
    private const val CACHE_DIR = "smarttube_updates"
    private const val MIN_APK_BYTES = 2L * 1024L * 1024L

    private val STABLE_PACKAGES = listOf(
        "org.smarttube.stable",
        "com.teamsmart.videomanager.tv"
    )
    private val BETA_PACKAGES = listOf(
        "com.liskovsoft.smarttubetv.beta"
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var downloadJob: Job? = null

    private val _updateState = MutableStateFlow<SmartTubeUpdateUiState>(SmartTubeUpdateUiState.Idle)
    val updateState: StateFlow<SmartTubeUpdateUiState> = _updateState.asStateFlow()

    fun detectInstalled(context: Context, preferred: SmartTubeChannel): SmartTubeInstallInfo {
        val pm = context.packageManager
        val ordered = if (preferred == SmartTubeChannel.BETA) {
            BETA_PACKAGES + STABLE_PACKAGES
        } else {
            STABLE_PACKAGES + BETA_PACKAGES
        }
        for (pkg in ordered) {
            val info = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0L))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getPackageInfo(pkg, 0)
                }
            }.getOrNull()
            if (info != null) {
                val verCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode else {
                    @Suppress("DEPRECATION")
                    info.versionCode.toLong()
                }
                return SmartTubeInstallInfo(
                    installed = true,
                    packageName = pkg,
                    versionName = info.versionName ?: "",
                    versionCode = verCode,
                    isBeta = pkg in BETA_PACKAGES
                )
            }
        }
        return SmartTubeInstallInfo(installed = false)
    }

    fun launchHome(context: Context, preferred: SmartTubeChannel): Boolean {
        val installed = detectInstalled(context, preferred)
        if (!installed.installed) return false
        return runCatching {
            val launch = context.packageManager.getLaunchIntentForPackage(installed.packageName)?.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            } ?: return false
            context.startActivity(launch)
            true
        }.getOrDefault(false)
    }

    fun openVideo(context: Context, videoIdOrUrl: String, preferred: SmartTubeChannel): Boolean {
        val installed = detectInstalled(context, preferred)
        if (!installed.installed) return false
        val videoId = extractYouTubeVideoId(videoIdOrUrl)
        val targetUrl = if (videoId != null) {
            "https://www.youtube.com/watch?v=$videoId"
        } else {
            videoIdOrUrl.trim()
        }
        if (targetUrl.isBlank()) return launchHome(context, preferred)
        return runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(targetUrl)).apply {
                setPackage(installed.packageName)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrElse {
            launchHome(context, preferred)
        }
    }

    fun openChannel(context: Context, channelId: String, preferred: SmartTubeChannel): Boolean {
        val installed = detectInstalled(context, preferred)
        if (!installed.installed) return false
        val clean = channelId.trim()
        if (clean.isBlank()) return launchHome(context, preferred)
        return runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/channel/$clean")).apply {
                setPackage(installed.packageName)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrElse {
            launchHome(context, preferred)
        }
    }

    fun openSearch(context: Context, query: String, preferred: SmartTubeChannel): Boolean {
        val installed = detectInstalled(context, preferred)
        if (!installed.installed) return false
        val encoded = URLEncoder.encode(query.trim(), Charsets.UTF_8.name())
        return runCatching {
            val intent = Intent(
                Intent.ACTION_VIEW,
                Uri.parse("https://www.youtube.com/results?search_query=$encoded")
            ).apply {
                setPackage(installed.packageName)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrElse {
            launchHome(context, preferred)
        }
    }

    fun extractYouTubeVideoId(rawUrl: String): String? {
        val trimmed = rawUrl.trim()
        if (trimmed.isBlank()) return null
        if (trimmed.matches(Regex("^[A-Za-z0-9_-]{11}$"))) return trimmed
        val uri = runCatching { Uri.parse(trimmed) }.getOrNull() ?: return null
        val host = uri.host.orEmpty().lowercase(Locale.US)
        if (!host.contains("youtube.com") && !host.contains("youtu.be") && !host.contains("youtube-nocookie.com")) {
            return null
        }
        val queryV = uri.getQueryParameter("v")?.trim()
        if (!queryV.isNullOrBlank() && queryV.length >= 11) return queryV.take(11)
        val segs = uri.pathSegments
        if (host.contains("youtu.be") && segs.isNotEmpty()) {
            return segs.first().takeIf { it.length >= 11 }?.take(11)
        }
        val idx = segs.indexOfFirst { it == "shorts" || it == "live" || it == "embed" || it == "v" }
        if (idx >= 0 && idx + 1 < segs.size) {
            return segs[idx + 1].takeIf { it.length >= 11 }?.take(11)
        }
        return null
    }

    fun isYouTubeUrl(url: String): Boolean {
        val host = runCatching { Uri.parse(url.trim()).host.orEmpty().lowercase(Locale.US) }.getOrDefault("")
        return host.contains("youtube.com") || host.contains("youtu.be") || host.contains("youtube-nocookie.com")
    }

    suspend fun checkLatestRelease(
        context: Context,
        channel: SmartTubeChannel,
        updateUiState: Boolean = true
    ): SmartTubeUpdateUiState = withContext(Dispatchers.IO) {
        if (updateUiState) _updateState.value = SmartTubeUpdateUiState.Checking
        val installed = detectInstalled(context, channel)
        val wantBeta = channel == SmartTubeChannel.BETA

        val result = runCatching {
            val apiUrl = "https://api.github.com/repos/$SMARTTUBE_REPO/releases?per_page=10"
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
                if (code !in 200..299) error("GitHub returned HTTP $code")
                val raw = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                val releases = JSONArray(raw)
                pickMatchingRelease(releases, wantBeta)
                    ?: error("No matching SmartTube ${channel.label} APK found on GitHub Releases")
            } finally {
                conn.disconnect()
            }
        }

        val uiState = result.fold(
            onSuccess = { remote ->
                if (installed.installed && !isVersionNewer(remote.versionName, installed.versionName)) {
                    SmartTubeUpdateUiState.UpToDate(installed.versionName.ifBlank { remote.versionName }, remote)
                } else {
                    SmartTubeUpdateUiState.UpdateAvailable(remote)
                }
            },
            onFailure = { err ->
                SmartTubeUpdateUiState.Error(err.message ?: "Unable to check SmartTube releases")
            }
        )
        if (updateUiState || uiState is SmartTubeUpdateUiState.UpdateAvailable) {
            _updateState.value = uiState
        }
        uiState
    }

    fun startDownloadAndInstall(context: Context, release: SmartTubeRemoteRelease) {
        val appCtx = context.applicationContext
        if (downloadJob?.isActive == true) return
        downloadJob = scope.launch {
            val dir = File(appCtx.cacheDir, CACHE_DIR).apply { if (!exists()) mkdirs() }
            cleanupCache(appCtx)
            val partFile = File(dir, "smarttube_dl.apk.part")
            val finalFile = File(dir, "SmartTube_${release.versionName.replace(Regex("[^A-Za-z0-9._-]"), "_")}.apk")
            try {
                _updateState.value = SmartTubeUpdateUiState.Downloading(release, 0L, release.apkSizeBytes)
                val conn = openRedirectSafeConnection(release.apkUrl)
                try {
                    if (conn.responseCode !in 200..299) error("Download returned HTTP ${conn.responseCode}")
                    val total = conn.contentLengthLong.takeIf { it > 0L } ?: release.apkSizeBytes
                    var readTotal = 0L
                    var lastEmit = 0L
                    BufferedInputStream(conn.inputStream, 32 * 1024).use { input ->
                        FileOutputStream(partFile).use { out ->
                            val buf = ByteArray(16 * 1024)
                            while (true) {
                                coroutineContext.ensureActive()
                                val n = input.read(buf)
                                if (n <= 0) break
                                out.write(buf, 0, n)
                                readTotal += n
                                if (readTotal - lastEmit >= 120_000L || (total > 0L && readTotal >= total)) {
                                    lastEmit = readTotal
                                    _updateState.value = SmartTubeUpdateUiState.Downloading(release, readTotal, total)
                                }
                            }
                            out.flush()
                        }
                    }
                } finally {
                    conn.disconnect()
                }

                if (!partFile.exists() || partFile.length() < MIN_APK_BYTES || !isZipMagic(partFile)) {
                    runCatching { partFile.delete() }
                    error("Invalid APK file downloaded")
                }
                if (finalFile.exists()) finalFile.delete()
                if (!partFile.renameTo(finalFile)) {
                    partFile.copyTo(finalFile, overwrite = true)
                    partFile.delete()
                }

                if (AppUpdaterEngine.canInstallPackages(appCtx)) {
                    _updateState.value = SmartTubeUpdateUiState.ReadyToInstall(release, finalFile)
                    withContext(Dispatchers.Main) {
                        AppUpdaterEngine.launchPackageInstaller(appCtx, finalFile)
                    }
                } else {
                    _updateState.value = SmartTubeUpdateUiState.PermissionRequired(release, finalFile)
                }
            } catch (ce: CancellationException) {
                runCatching { partFile.delete() }
                _updateState.value = SmartTubeUpdateUiState.UpdateAvailable(release)
                throw ce
            } catch (t: Throwable) {
                runCatching { partFile.delete() }
                _updateState.value = SmartTubeUpdateUiState.Error(t.message ?: "SmartTube download failed")
            }
        }
    }

    fun resumeInstallIfPermitted(context: Context) {
        val current = _updateState.value
        val appCtx = context.applicationContext
        if (current is SmartTubeUpdateUiState.PermissionRequired && current.apkFile.exists() && AppUpdaterEngine.canInstallPackages(appCtx)) {
            _updateState.value = SmartTubeUpdateUiState.ReadyToInstall(current.release, current.apkFile)
            AppUpdaterEngine.launchPackageInstaller(appCtx, current.apkFile)
        }
    }

    fun cancelDownload() {
        downloadJob?.cancel()
        downloadJob = null
    }

    fun cleanupCache(context: Context) {
        val dir = File(context.applicationContext.cacheDir, CACHE_DIR)
        if (!dir.exists()) return
        dir.listFiles()?.forEach { runCatching { it.delete() } }
    }

    private fun pickMatchingRelease(releases: JSONArray, wantBeta: Boolean): SmartTubeRemoteRelease? {
        val supportedAbis = Build.SUPPORTED_ABIS.map { it.lowercase(Locale.US) }
        val preferArm64 = supportedAbis.any { it.contains("arm64") }
        val preferArm32 = supportedAbis.any { it.contains("armeabi-v7a") || it.contains("armeabi") }

        var fallbackMatch: SmartTubeRemoteRelease? = null
        for (i in 0 until releases.length()) {
            val rel = releases.optJSONObject(i) ?: continue
            if (rel.optBoolean("draft", false)) continue
            val tag = rel.optString("tag_name").trim()
            val name = rel.optString("name").trim()
            val prerelease = rel.optBoolean("prerelease", false)
            val releaseSaysBeta = prerelease || tag.contains("beta", ignoreCase = true) || name.contains("beta", ignoreCase = true)
            if (wantBeta && !releaseSaysBeta) continue
            if (!wantBeta && releaseSaysBeta) continue

            val assets = rel.optJSONArray("assets") ?: continue
            val apks = mutableListOf<Triple<String, String, Long>>()
            for (j in 0 until assets.length()) {
                val asset = assets.optJSONObject(j) ?: continue
                val assetName = asset.optString("name").trim()
                val dl = asset.optString("browser_download_url").trim()
                val sz = asset.optLong("size", 0L)
                if (assetName.lowercase(Locale.US).endsWith(".apk") && dl.startsWith("http")) {
                    apks.add(Triple(assetName, dl, sz))
                }
            }
            if (apks.isEmpty()) continue

            val channelFiltered = apks.filter { (n, _, _) ->
                val lower = n.lowercase(Locale.US)
                if (wantBeta) lower.contains("beta") || !lower.contains("stable") else lower.contains("stable") || !lower.contains("beta")
            }.ifEmpty { apks }

            val bestApk = when {
                preferArm64 -> channelFiltered.firstOrNull { it.first.contains("arm64", ignoreCase = true) }
                preferArm32 -> channelFiltered.firstOrNull { it.first.contains("armeabi-v7a", ignoreCase = true) }
                else -> null
            } ?: channelFiltered.firstOrNull { it.first.contains("universal", ignoreCase = true) }
                ?: channelFiltered.first()

            val ver = Regex("""(\d+\.\d+(?:\.\d+)*)""").find(tag)?.groupValues?.getOrNull(1)
                ?: Regex("""(\d+\.\d+(?:\.\d+)*)""").find(bestApk.first)?.groupValues?.getOrNull(1)
                ?: tag

            val candidate = SmartTubeRemoteRelease(
                versionName = ver,
                tagName = tag,
                isBeta = wantBeta,
                apkUrl = bestApk.second,
                apkFileName = bestApk.first,
                apkSizeBytes = bestApk.third,
                notes = rel.optString("body").trim().take(280)
            )
            if (preferArm64 && bestApk.first.contains("arm64", ignoreCase = true)) return candidate
            if (preferArm32 && bestApk.first.contains("armeabi-v7a", ignoreCase = true)) return candidate
            if (fallbackMatch == null) fallbackMatch = candidate
        }
        return fallbackMatch
    }

    private fun isVersionNewer(remote: String, local: String): Boolean {
        val r = Regex("""\d+""").findAll(remote).mapNotNull { it.value.toIntOrNull() }.toList()
        val l = Regex("""\d+""").findAll(local).mapNotNull { it.value.toIntOrNull() }.toList()
        if (r.isEmpty() || l.isEmpty()) return remote != local
        val len = maxOf(r.size, l.size)
        for (i in 0 until len) {
            val rv = r.getOrElse(i) { 0 }
            val lv = l.getOrElse(i) { 0 }
            if (rv > lv) return true
            if (rv < lv) return false
        }
        return false
    }

    private fun openRedirectSafeConnection(initialUrl: String): HttpURLConnection {
        var current = initialUrl
        var hops = 0
        while (hops < 6) {
            val conn = (URL(current).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 12_000
                readTimeout = 30_000
                setRequestProperty("User-Agent", "ShreeNexus/${BuildConfig.VERSION_NAME}")
                setRequestProperty("Accept", "application/vnd.android.package-archive,*/*")
            }
            val code = conn.responseCode
            if (code in listOf(301, 302, 307, 308)) {
                val loc = conn.getHeaderField("Location").orEmpty().trim()
                conn.disconnect()
                if (loc.isBlank()) error("Empty redirect header")
                current = URL(URL(current), loc).toString()
                hops++
            } else {
                return conn
            }
        }
        error("Too many redirects")
    }

    private fun isZipMagic(file: File): Boolean = runCatching {
        file.inputStream().use { input ->
            val b = ByteArray(4)
            input.read(b) == 4 && b[0] == 0x50.toByte() && b[1] == 0x4B.toByte() &&
                b[2] == 0x03.toByte() && b[3] == 0x04.toByte()
        }
    }.getOrDefault(false)
}
