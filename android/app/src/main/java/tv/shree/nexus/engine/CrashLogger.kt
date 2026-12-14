package tv.shree.nexus.engine

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import tv.shree.nexus.BuildConfig
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

data class CrashLogEntry(
    val file: File,
    val name: String,
    val badge: String,
    val timestampLabel: String,
    val sizeBytes: Long
)

/**
 * Zero-dependency offline Crash & Exit-Reason Logger for Android TV & Mobile.
 * - Captures uncaught Kotlin/Java exceptions immediately via DefaultUncaughtExceptionHandler.
 * - Captures Android 11+ Native crashes, ANRs, and OOM/Low-Memory kills via ApplicationExitInfo.
 * - Stores bounded plain-text reports in app external files dir (accessible in-app & via LAN QR).
 */
object CrashLogger {
    private const val LOG_DIR_NAME = "crash_logs"
    private const val MAX_LOG_FILES = 10
    private const val MAX_READ_BYTES = 128 * 1024
    private const val MAX_BREADCRUMBS = 20
    private const val PREFS_NAME = "shree_crash_logger_meta"
    private const val KEY_LAST_EXIT_TS = "last_recorded_exit_ts"
    private const val KEY_LAST_SCREEN = "last_active_screen"
    private const val KEY_LAST_EVENT = "last_active_event"

    private val installed = AtomicBoolean(false)
    private val breadcrumbLock = Any()
    private val breadcrumbs = ArrayDeque<String>(MAX_BREADCRUMBS)

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var currentScreenName: String = "LAUNCH"

    private val breadcrumbStampFmt = ThreadLocal.withInitial { SimpleDateFormat("HH:mm:ss", Locale.US) }
    private val fileStampFmt = ThreadLocal.withInitial { SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US) }
    private val humanStampFmt = ThreadLocal.withInitial { SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US) }
    private val listDateFmt = ThreadLocal.withInitial { SimpleDateFormat("dd MMM yyyy, hh:mm:ss a", Locale.US) }

    // Install global uncaught exception hook once at process startup without blocking default system exit
    fun install(context: Context) {
        val appCtx = context.applicationContext
        appContext = appCtx
        if (!installed.compareAndSet(false, true)) return

        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                writeUncaughtCrashReport(appCtx, thread, throwable)
            }
            // Delegate to Android's default handler so the crashed process terminates cleanly
            previousHandler?.uncaughtException(thread, throwable)
        }
    }

    // Record active workspace screen name for crash context breadcrumbs (persisted for sudden SIGKILL diagnostics)
    fun recordScreen(screenName: String) {
        currentScreenName = screenName
        appContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            ?.edit()
            ?.putString(KEY_LAST_SCREEN, screenName)
            ?.apply()
        recordEvent("SCREEN", screenName)
    }

    // Append lightweight bounded diagnostic breadcrumb (thread-safe, persists critical breadcrumbs asynchronously)
    fun recordEvent(tag: String, detail: String) {
        val stamp = breadcrumbStampFmt.get()?.format(Date()).orEmpty()
        val entry = "[$stamp] $tag: ${detail.take(120)}"
        synchronized(breadcrumbLock) {
            if (breadcrumbs.size >= MAX_BREADCRUMBS) {
                breadcrumbs.removeFirst()
            }
            breadcrumbs.addLast(entry)
        }
        if (tag == "SCREEN" || tag == "MEMORY" || tag == "LIFECYCLE" || tag == "PLAYBACK" || tag == "ERROR") {
            appContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                ?.edit()
                ?.putString(KEY_LAST_EVENT, entry)
                ?.apply()
        }
    }

    // Resolve crash log directory (prefers external app files dir so user can also inspect via File Manager)
    fun getLogDirectory(context: Context): File {
        val base = context.applicationContext.getExternalFilesDir(null)
            ?: context.applicationContext.filesDir
        val dir = File(base, LOG_DIR_NAME)
        if (!dir.exists()) runCatching { dir.mkdirs() }
        return dir
    }

    fun getDisplayDirectoryPath(context: Context): String = getLogDirectory(context).absolutePath

    // Inspect Android 11+ OS process exit reasons on Dispatchers.IO to catch Native/WebView/OpenGL/OOM/ANR kills
    suspend fun captureSystemExitReasons(context: Context) = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return@withContext
        val appCtx = context.applicationContext
        runCatching {
            val am = appCtx.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return@withContext
            val exits = am.getHistoricalProcessExitReasons(appCtx.packageName, 0, 5)
            if (exits.isEmpty()) return@withContext

            val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val lastRecordedTs = prefs.getLong(KEY_LAST_EXIT_TS, 0L)
            val persistedScreen = prefs.getString(KEY_LAST_SCREEN, null).orEmpty().ifBlank { "UNKNOWN" }
            val persistedEvent = prefs.getString(KEY_LAST_EVENT, null).orEmpty()
            var newestRecordedTs = lastRecordedTs
            var wroteAnyReport = false

            // Process oldest-to-newest so timestamps advance monotonically
            exits.sortedBy { it.timestamp }.forEach { info ->
                if (info.timestamp <= lastRecordedTs) return@forEach
                if (info.timestamp > newestRecordedTs) {
                    newestRecordedTs = info.timestamp
                }
                val tag = mapAbnormalExitTag(info.reason) ?: return@forEach

                // Benign OS background/cached SIGKILL (e.g. Android TV idle reap or APK update) is not a user crash
                if (info.reason == ApplicationExitInfo.REASON_SIGNALED &&
                    info.importance > ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE
                ) {
                    return@forEach
                }

                val tsDate = Date(info.timestamp)
                val stampFile = fileStampFmt.get()?.format(tsDate).orEmpty()
                val stampHuman = humanStampFmt.get()?.format(tsDate).orEmpty()
                val importanceLabel = mapImportanceLabel(info.importance)
                val traceText = readBoundedTrace(info)

                val report = buildString {
                    appendLine("=== ShreeNexus TV System Exit Report ===")
                    appendLine("Type       : $tag")
                    appendLine("Time       : $stampHuman")
                    appendLine("App        : v${BuildConfig.VERSION_NAME} (Build #${BuildConfig.VERSION_CODE})")
                    appendLine("Device     : ${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE} / API ${Build.VERSION.SDK_INT})")
                    appendLine("Process    : ${info.processName} (PID ${info.pid})")
                    appendLine("Importance : $importanceLabel (${info.importance})")
                    appendLine("Last Screen: $persistedScreen")
                    if (persistedEvent.isNotBlank()) {
                        appendLine("Last Event : $persistedEvent")
                    }
                    appendLine("Status/PSS : status=${info.status}, pss=${info.pss / 1024} MB, rss=${info.rss / 1024} MB")
                    appendLine("Description: ${info.description.orEmpty().ifBlank { "OS terminated process ($tag)" }}")
                    appendLine()
                    if (traceText.isNotBlank()) {
                        appendLine("--- OS Trace Excerpt ---")
                        appendLine(traceText)
                    } else {
                        appendLine("(No native trace stream attached by Android OS for this exit type.)")
                    }
                }

                val outFile = File(getLogDirectory(appCtx), "exit_${stampFile}_${tag.lowercase(Locale.US)}.txt")
                outFile.writeText(report, Charsets.UTF_8)
                wroteAnyReport = true
            }

            if (newestRecordedTs > lastRecordedTs) {
                prefs.edit().putLong(KEY_LAST_EXIT_TS, newestRecordedTs).apply()
                if (wroteAnyReport) {
                    pruneOldLogs(getLogDirectory(appCtx))
                }
            }
        }
    }

    // List saved crash & exit log files newest-first on IO dispatcher
    suspend fun listLogs(context: Context): List<CrashLogEntry> = withContext(Dispatchers.IO) {
        val dir = getLogDirectory(context)
        val fmt = listDateFmt.get() ?: SimpleDateFormat("dd MMM yyyy, hh:mm:ss a", Locale.US)
        dir.listFiles { f -> f.isFile && f.name.endsWith(".txt", ignoreCase = true) }
            ?.sortedByDescending { it.lastModified() }
            ?.map { file ->
                val lower = file.name.lowercase(Locale.US)
                val badge = when {
                    lower.contains("native") -> "NATIVE"
                    lower.contains("anr") -> "ANR"
                    lower.contains("oom") || lower.contains("low_memory") -> "OOM"
                    lower.startsWith("exit_") -> "EXIT"
                    else -> "CRASH"
                }
                CrashLogEntry(
                    file = file,
                    name = file.name,
                    badge = badge,
                    timestampLabel = fmt.format(Date(file.lastModified())),
                    sizeBytes = file.length()
                )
            }
            ?: emptyList()
    }

    // Read a crash log file safely with an upper byte bound so huge traces cannot spike TV RAM
    suspend fun readLogContent(file: File): String = withContext(Dispatchers.IO) {
        runCatching {
            if (!file.exists()) return@withContext "Log file no longer exists."
            val bytes = file.inputStream().use { input ->
                val buffer = ByteArrayOutputStream()
                val chunk = ByteArray(4096)
                var total = 0
                while (total < MAX_READ_BYTES) {
                    val read = input.read(chunk, 0, minOf(chunk.size, MAX_READ_BYTES - total))
                    if (read <= 0) break
                    buffer.write(chunk, 0, read)
                    total += read
                }
                buffer.toByteArray()
            }
            val text = String(bytes, Charsets.UTF_8)
            if (file.length() > MAX_READ_BYTES) {
                "$text\n\n... [Truncated at ${MAX_READ_BYTES / 1024} KB for low-RAM safety]"
            } else {
                text
            }
        }.getOrElse { "Unable to read log file: ${it.message}" }
    }

    // Delete all stored crash reports
    suspend fun clearAllLogs(context: Context): Int = withContext(Dispatchers.IO) {
        val dir = getLogDirectory(context)
        var removed = 0
        dir.listFiles()?.forEach { f ->
            if (f.isFile && f.delete()) removed++
        }
        removed
    }

    // Synchronous crash writer invoked inside UncaughtExceptionHandler right before process exit
    private fun writeUncaughtCrashReport(context: Context, thread: Thread, throwable: Throwable) {
        val now = Date()
        val fileStamp = fileStampFmt.get()?.format(now).orEmpty()
        val humanStamp = humanStampFmt.get()?.format(now).orEmpty()
        val sw = StringWriter()
        throwable.printStackTrace(PrintWriter(sw))

        val runtime = Runtime.getRuntime()
        val usedMb = (runtime.totalMemory() - runtime.freeMemory()) / (1024L * 1024L)
        val maxMb = runtime.maxMemory() / (1024L * 1024L)
        val recentTrail = synchronized(breadcrumbLock) { breadcrumbs.toList() }

        val report = buildString {
            appendLine("=== ShreeNexus TV Crash Report ===")
            appendLine("Time       : $humanStamp")
            appendLine("App        : v${BuildConfig.VERSION_NAME} (Build #${BuildConfig.VERSION_CODE})")
            appendLine("Device     : ${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE} / API ${Build.VERSION.SDK_INT})")
            appendLine("ABI        : ${Build.SUPPORTED_ABIS.joinToString(", ")}")
            appendLine("Screen     : $currentScreenName")
            appendLine("Thread     : ${thread.name} (id=${thread.id})")
            appendLine("Heap Memory: ${usedMb} MB / ${maxMb} MB")
            appendLine("Exception  : ${throwable::class.java.name}: ${throwable.message.orEmpty()}")
            appendLine()
            if (recentTrail.isNotEmpty()) {
                appendLine("--- Recent Breadcrumbs ---")
                recentTrail.forEach { appendLine(it) }
                appendLine()
            }
            appendLine("--- Full Stack Trace ---")
            append(sw.toString())
        }

        val dir = getLogDirectory(context)
        val outFile = File(dir, "crash_$fileStamp.txt")
        outFile.writeText(report, Charsets.UTF_8)
        pruneOldLogs(dir)
    }

    private fun pruneOldLogs(dir: File) {
        val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".txt", ignoreCase = true) }
            ?.sortedByDescending { it.lastModified() }
            ?: return
        if (files.size > MAX_LOG_FILES) {
            files.drop(MAX_LOG_FILES).forEach { runCatching { it.delete() } }
        }
    }

    private fun mapAbnormalExitTag(reason: Int): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        return when (reason) {
            ApplicationExitInfo.REASON_CRASH_NATIVE -> "NATIVE_CRASH"
            ApplicationExitInfo.REASON_ANR -> "ANR_HANG"
            ApplicationExitInfo.REASON_LOW_MEMORY -> "OOM_LOW_MEMORY"
            ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "EXCESSIVE_RESOURCE"
            ApplicationExitInfo.REASON_SIGNALED -> "SIGNAL_KILL"
            else -> null
        }
    }

    // Translate Android ActivityManager importance bucket into human-readable foreground/background state
    private fun mapImportanceLabel(importance: Int): String = when {
        importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND -> "FOREGROUND"
        importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE -> "FOREGROUND_SERVICE"
        importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE -> "VISIBLE"
        importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_PERCEPTIBLE -> "PERCEPTIBLE"
        importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_SERVICE -> "SERVICE"
        importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_TOP_SLEEPING -> "TOP_SLEEPING"
        importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_CACHED -> "CACHED"
        else -> "GONE"
    }

    private fun readBoundedTrace(info: ApplicationExitInfo): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return ""
        return runCatching {
            info.traceInputStream?.use { stream ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(4096)
                var total = 0
                val limit = 48 * 1024
                while (total < limit) {
                    val n = stream.read(buf, 0, minOf(buf.size, limit - total))
                    if (n <= 0) break
                    out.write(buf, 0, n)
                    total += n
                }
                String(out.toByteArray(), Charsets.UTF_8)
            }.orEmpty()
        }.getOrDefault("")
    }
}

/**
 * Ephemeral zero-dependency LAN HTTP server that serves a single crash log to a phone browser
 * over local Wi-Fi (copy or download .txt) and shuts down immediately when the QR modal closes.
 */
class CrashLogLanServer(
    private val fileName: String,
    private val logContent: String
) {
    private val token = UUID.randomUUID().toString().replace("-", "").take(4)
    // 4-thread pool ensures acceptLoop + parallel browser requests (HTML + favicon + download) never starve
    private val executor = Executors.newFixedThreadPool(4)

    @Volatile
    private var running = false
    private var serverSocket: ServerSocket? = null

    fun start(): String? {
        if (running) return null
        val ip = NexusHttpUtils.discoverLanIpv4() ?: return null
        return runCatching {
            val ss = ServerSocket(0, 16, InetAddress.getByName("0.0.0.0"))
            serverSocket = ss
            running = true
            val url = "http://$ip:${ss.localPort}/log/$token"
            executor.execute { acceptLoop(ss) }
            url
        }.getOrNull()
    }

    fun stop() {
        running = false
        runCatching { serverSocket?.close() }
        serverSocket = null
        runCatching { executor.shutdownNow() }
    }

    private fun acceptLoop(ss: ServerSocket) {
        while (running && !ss.isClosed) {
            val client = runCatching { ss.accept() }.getOrNull() ?: break
            if (!running || executor.isShutdown) {
                runCatching { client.close() }
                break
            }
            runCatching {
                executor.execute { handleClient(client) }
            }.onFailure {
                runCatching { client.close() }
            }
        }
    }

    private fun handleClient(socket: Socket) {
        socket.use { s ->
            runCatching {
                s.soTimeout = 8_000
                val input = BufferedInputStream(s.getInputStream(), 4096)
                val reqLine = readAsciiLine(input) ?: return
                val path = reqLine.split(" ").getOrNull(1) ?: "/"
                // Drain remaining request headers
                while (true) {
                    val line = readAsciiLine(input) ?: break
                    if (line.isEmpty()) break
                }

                if (!path.contains(token)) {
                    writeResponse(s, 404, "text/plain; charset=utf-8", "Session expired.")
                    return
                }

                if (path.startsWith("/raw/$token")) {
                    writeResponse(
                        s,
                        200,
                        "text/plain; charset=utf-8",
                        logContent,
                        extraHeaders = "Content-Disposition: attachment; filename=\"${sanitizeHeaderFileName(fileName)}\"\r\n"
                    )
                } else {
                    writeResponse(s, 200, "text/html; charset=utf-8", buildViewerHtml())
                }
            }
        }
    }

    private fun buildViewerHtml(): String {
        val escapedName = escapeHtml(fileName)
        val escapedLog = escapeHtml(logContent)
        return """
            <!doctype html>
            <html lang="en">
            <head>
              <meta charset="utf-8" />
              <meta name="viewport" content="width=device-width,initial-scale=1" />
              <title>ShreeNexus Crash Log — $escapedName</title>
              <style>
                body{margin:0;padding:16px;background:#07110d;color:#ecfdf5;font-family:system-ui,-apple-system,sans-serif;}
                .bar{display:flex;gap:10px;flex-wrap:wrap;align-items:center;justify-content:space-between;margin-bottom:12px;}
                .title{font-size:15px;font-weight:700;color:#6ee7b7;word-break:break-all;}
                .btns{display:flex;gap:8px;}
                button,a{padding:10px 14px;border-radius:10px;border:1px solid #34d399;background:#0d2b20;color:#ecfdf5;font-weight:700;font-size:13px;text-decoration:none;cursor:pointer;}
                pre{margin:0;padding:14px;border-radius:12px;background:#040a08;border:1px solid rgba(110,231,183,0.28);font-size:12px;line-height:1.45;white-space:pre-wrap;word-break:break-word;overflow-x:auto;}
              </style>
            </head>
            <body>
              <div class="bar">
                <div class="title">$escapedName</div>
                <div class="btns">
                  <button onclick="copyLog()" id="copyBtn">Copy Log</button>
                  <a href="/raw/$token">Download .txt</a>
                </div>
              </div>
              <pre id="logBox">$escapedLog</pre>
              <script>
                function copyLog(){
                  var txt = document.getElementById('logBox').innerText;
                  if (navigator.clipboard && navigator.clipboard.writeText) {
                    navigator.clipboard.writeText(txt).then(function(){
                      document.getElementById('copyBtn').innerText = 'Copied!';
                    });
                  } else {
                    var ta = document.createElement('textarea');
                    ta.value = txt; document.body.appendChild(ta); ta.select();
                    document.execCommand('copy'); document.body.removeChild(ta);
                    document.getElementById('copyBtn').innerText = 'Copied!';
                  }
                }
              </script>
            </body>
            </html>
        """.trimIndent()
    }

    private fun writeResponse(
        socket: Socket,
        status: Int,
        contentType: String,
        body: String,
        extraHeaders: String = ""
    ) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val statusText = if (status == 200) "OK" else "Not Found"
        val header = buildString {
            append("HTTP/1.1 $status $statusText\r\n")
            append("Content-Type: $contentType\r\n")
            append("Content-Length: ${bytes.size}\r\n")
            append("Cache-Control: no-store\r\n")
            append(extraHeaders)
            append("Connection: close\r\n\r\n")
        }
        val out = socket.getOutputStream()
        out.write(header.toByteArray(Charsets.US_ASCII))
        out.write(bytes)
        out.flush()
    }

    private fun readAsciiLine(input: BufferedInputStream): String? {
        val buf = ByteArrayOutputStream()
        var prev = -1
        while (true) {
            val b = input.read()
            if (b == -1) return if (buf.size() == 0) null else buf.toString("ISO-8859-1")
            if (b == '\n'.code) {
                val raw = buf.toString("ISO-8859-1")
                return if (prev == '\r'.code && raw.isNotEmpty()) raw.dropLast(1) else raw
            }
            buf.write(b)
            prev = b
        }
    }

    private fun escapeHtml(input: String): String = input
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")

    private fun sanitizeHeaderFileName(name: String): String =
        name.replace(SAFE_HEADER_NAME_REGEX, "_").ifBlank { "crash_log.txt" }

    companion object {
        private val SAFE_HEADER_NAME_REGEX = Regex("[^A-Za-z0-9._-]")
    }
}
