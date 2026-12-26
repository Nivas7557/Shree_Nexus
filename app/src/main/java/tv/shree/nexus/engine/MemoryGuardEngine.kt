package tv.shree.nexus.engine

import android.app.ActivityManager
import android.content.ComponentCallbacks2
import android.content.Context
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import tv.shree.nexus.data.WorkspaceSessionCache
import tv.shree.nexus.ui.screens.VideoThumbCache
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

// Graduated memory pressure tiers aligned with Android ComponentCallbacks2 and TV lmkd thresholds
enum class MemoryPressureTier {
    NORMAL,
    MODERATE,
    LOW,
    CRITICAL
}

// Physical device RAM profile so 1 GB, 2 GB, and 3+ GB TVs tune player buffers safely
enum class DeviceRamTier {
    ULTRA_LEAN_1GB,
    CONSTRAINED_2GB,
    STANDARD
}

// Callback interface for screens and engines subscribing to OS or watchdog low-memory warnings
fun interface MemoryWarningListener {
    fun onMemoryPressure(tier: MemoryPressureTier, availRamMb: Long, reason: String)
}

// Live RAM & LMKD guard telemetry snapshot
data class MemoryGuardStatus(
    val tier: MemoryPressureTier = MemoryPressureTier.NORMAL,
    val isLowRamDevice: Boolean = false,
    val availRamMb: Long = 0L,
    val totalRamMb: Long = 0L,
    val heapUsedMb: Long = 0L,
    val heapMaxMb: Long = 0L,
    val trimCount: Int = 0,
    val lastTrimReason: String = "",
    val lastTrimTimeMs: Long = 0L
)

/**
 * Process-wide Low-Memory Warning & Automated LMKD Cache Trim Engine for low-RAM Android TV boxes.
 * - Handles Application + Activity ComponentCallbacks2.onTrimMemory() & onLowMemory() callbacks.
 * - Runs a lightweight foreground-only LMKD watchdog that monitors ActivityManager.MemoryInfo and JVM heap
 *   to trim thumbnail caches, idle ExoPlayer slots, Telegram block buffers, expired EPG data, and idle
 *   hidden WebViews BEFORE Android's lmkd daemon sends SIGKILL (status=9).
 */
object MemoryGuardEngine {

    private const val LOW_RAM_TV_THRESHOLD_MB = 2_600L
    private const val DEDUP_BURST_MS = 1_500L
    private const val AUTO_TRIM_COOLDOWN_MS = 20_000L
    private const val BANNER_COOLDOWN_MS = 45_000L
    private const val BANNER_DISPLAY_MS = 3_600L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val listeners = CopyOnWriteArrayList<MemoryWarningListener>()
    private val trimCounter = AtomicInteger(0)

    private val _status = MutableStateFlow(MemoryGuardStatus())
    val status: StateFlow<MemoryGuardStatus> = _status.asStateFlow()

    // Monotonic counter observed by MainActivity to tear down idle off-screen WebViews under pressure
    private val _trimEpoch = MutableStateFlow(0)
    val trimEpoch: StateFlow<Int> = _trimEpoch.asStateFlow()

    // Transient non-intrusive warning banner shown only when automated LMKD protection trims caches
    private val _warningBanner = MutableStateFlow<String?>(null)
    val warningBanner: StateFlow<String?> = _warningBanner.asStateFlow()

    @Volatile private var initialized = false
    @Volatile private var detectedLowRamTv = false
    @Volatile private var lastTrimUptimeMs = 0L
    @Volatile private var lastTrimTier = MemoryPressureTier.NORMAL
    @Volatile private var lastAutoTrimUptimeMs = 0L
    @Volatile private var lastBannerUptimeMs = 0L
    @Volatile private var monitorJob: Job? = null
    @Volatile private var bannerClearJob: Job? = null

    // Initialize low-RAM device profile and size LRU caches conservatively on 1.5–2 GB TV boxes
    fun initialize(context: Context) {
        val appCtx = context.applicationContext
        val snapshot = readMemorySnapshot(appCtx)
        detectedLowRamTv = snapshot.isLowRamDevice
        _status.value = _status.value.copy(
            isLowRamDevice = snapshot.isLowRamDevice,
            availRamMb = snapshot.availRamMb,
            totalRamMb = snapshot.totalRamMb,
            heapUsedMb = snapshot.heapUsedMb,
            heapMaxMb = snapshot.heapMaxMb
        )
        if (!initialized) {
            initialized = true
            val ramTier = detectDeviceRamTier(appCtx)
            if (ramTier == DeviceRamTier.ULTRA_LEAN_1GB) {
                VideoThumbCache.configureForTier(ramTier)
                YourTubeHubEngine.configureForTier(ramTier)
                CrashLogger.recordEvent(
                    "MEMORY",
                    "Ultra-Lean 1GB TV profile active (total=${snapshot.totalRamMb}MB, avail=${snapshot.availRamMb}MB)"
                )
            } else if (detectedLowRamTv) {
                VideoThumbCache.configureForTier(ramTier)
                YourTubeHubEngine.configureForTier(ramTier)
                CrashLogger.recordEvent(
                    "MEMORY",
                    "Constrained TV profile active (total=${snapshot.totalRamMb}MB, avail=${snapshot.availRamMb}MB)"
                )
            }
        }
    }

    fun detectDeviceRamTier(context: Context): DeviceRamTier {
        val am = context.applicationContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        val hasMemInfo = runCatching { am?.getMemoryInfo(memInfo) }.isSuccess && am != null
        val totalMb = if (hasMemInfo) memInfo.totalMem / (1024L * 1024L) else 0L
        val memClassMb = am?.memoryClass ?: 192
        return when {
            (totalMb in 1L..1_350L) || memClassMb <= 128 || (am?.isLowRamDevice == true && (totalMb == 0L || totalMb <= 1_650L)) ->
                DeviceRamTier.ULTRA_LEAN_1GB
            (am?.isLowRamDevice == true) || (totalMb in 1_351L..LOW_RAM_TV_THRESHOLD_MB) || memClassMb <= 256 ->
                DeviceRamTier.CONSTRAINED_2GB
            else -> DeviceRamTier.STANDARD
        }
    }

    fun isUnderMemoryPressure(): Boolean = _status.value.tier >= MemoryPressureTier.LOW

    // Subscribe a component or screen to low-memory warning notifications
    fun addListener(listener: MemoryWarningListener) {
        listeners.addIfAbsent(listener)
    }

    // Unsubscribe a previously registered low-memory listener
    fun removeListener(listener: MemoryWarningListener) {
        listeners.remove(listener)
    }

    // Handle OS ComponentCallbacks2.onTrimMemory() signals from Application or Activity
    @Suppress("DEPRECATION")
    fun handleTrimMemory(context: Context, level: Int, source: String = "OS") {
        val appCtx = context.applicationContext
        val tier = when {
            level >= ComponentCallbacks2.TRIM_MEMORY_COMPLETE -> MemoryPressureTier.CRITICAL
            level >= ComponentCallbacks2.TRIM_MEMORY_MODERATE -> MemoryPressureTier.CRITICAL
            level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND -> MemoryPressureTier.LOW
            level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN -> MemoryPressureTier.LOW
            level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL -> MemoryPressureTier.CRITICAL
            level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW -> MemoryPressureTier.LOW
            level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE -> MemoryPressureTier.MODERATE
            else -> return
        }
        val keepLiveChannels = level < ComponentCallbacks2.TRIM_MEMORY_COMPLETE
        executeTrim(
            context = appCtx,
            tier = tier,
            reason = "$source:TRIM_$level",
            keepActiveLiveChannels = keepLiveChannels,
            showUserWarning = tier == MemoryPressureTier.CRITICAL && level < ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN
        )
    }

    // Handle classic ComponentCallbacks.onLowMemory() emergency signal
    fun handleLowMemory(context: Context, source: String = "OS") {
        executeTrim(
            context = context.applicationContext,
            tier = MemoryPressureTier.CRITICAL,
            reason = "$source:ON_LOW_MEMORY",
            keepActiveLiveChannels = true,
            showUserWarning = true
        )
    }

    // Proactive trim invoked on Activity ON_STOP so backgrounded TV process stays light for lmkd
    fun handleUiHidden(context: Context) {
        executeTrim(
            context = context.applicationContext,
            tier = MemoryPressureTier.LOW,
            reason = "LIFECYCLE:UI_HIDDEN",
            keepActiveLiveChannels = true,
            showUserWarning = false
        )
    }

    // Start foreground-only automated LMKD watchdog loop (stops automatically on ON_STOP)
    fun startAutoMonitor(context: Context) {
        val appCtx = context.applicationContext
        initialize(appCtx)
        if (monitorJob?.isActive == true) return

        val pollIntervalMs = if (detectedLowRamTv) 10_000L else 18_000L
        monitorJob = scope.launch {
            while (isActive) {
                delay(pollIntervalMs)
                evaluateAndAutoTrim(appCtx)
            }
        }
    }

    // Stop foreground watchdog loop when app moves off-screen
    fun stopAutoMonitor() {
        monitorJob?.cancel()
        monitorJob = null
    }

    // Inspect live ActivityManager.MemoryInfo & JVM heap to preemptively trim before lmkd kills the process
    private fun evaluateAndAutoTrim(appCtx: Context) {
        val snap = readMemorySnapshot(appCtx)
        val availPct = if (snap.totalRamMb > 0L) (snap.availRamMb * 100f / snap.totalRamMb) else 100f
        val heapPct = if (snap.heapMaxMb > 0L) (snap.heapUsedMb * 100f / snap.heapMaxMb) else 0f

        val ramTier = detectDeviceRamTier(appCtx)
        val criticalThresholdMb = when (ramTier) {
            DeviceRamTier.ULTRA_LEAN_1GB -> 64L
            DeviceRamTier.CONSTRAINED_2GB -> 120L
            DeviceRamTier.STANDARD -> 120L
        }
        val lowThresholdMb = when (ramTier) {
            DeviceRamTier.ULTRA_LEAN_1GB -> 96L
            DeviceRamTier.CONSTRAINED_2GB -> 190L
            DeviceRamTier.STANDARD -> 190L
        }
        val criticalAvailPct = if (ramTier == DeviceRamTier.ULTRA_LEAN_1GB) 6f else 8f
        val lowAvailPct = if (ramTier == DeviceRamTier.ULTRA_LEAN_1GB) 9f else 13f

        val detectedTier = when {
            snap.systemLowMemory || snap.availRamMb <= criticalThresholdMb || availPct <= criticalAvailPct || heapPct >= 88f ->
                MemoryPressureTier.CRITICAL
            snap.availRamMb <= lowThresholdMb || availPct <= lowAvailPct || heapPct >= 78f ->
                MemoryPressureTier.LOW
            heapPct >= 68f ->
                MemoryPressureTier.MODERATE
            else ->
                MemoryPressureTier.NORMAL
        }

        _status.value = _status.value.copy(
            tier = detectedTier,
            isLowRamDevice = snap.isLowRamDevice,
            availRamMb = snap.availRamMb,
            totalRamMb = snap.totalRamMb,
            heapUsedMb = snap.heapUsedMb,
            heapMaxMb = snap.heapMaxMb
        )

        if (detectedTier == MemoryPressureTier.NORMAL) return

        val now = SystemClock.elapsedRealtime()
        val cooldown = if (detectedTier == MemoryPressureTier.CRITICAL) AUTO_TRIM_COOLDOWN_MS else AUTO_TRIM_COOLDOWN_MS + 8_000L
        if (now - lastAutoTrimUptimeMs < cooldown) return
        lastAutoTrimUptimeMs = now

        executeTrim(
            context = appCtx,
            tier = detectedTier,
            reason = "LMKD_WATCHDOG(avail=${snap.availRamMb}MB,heap=${heapPct.toInt()}%)",
            keepActiveLiveChannels = true,
            showUserWarning = detectedTier == MemoryPressureTier.CRITICAL && (snap.systemLowMemory || heapPct >= 88f)
        )
    }

    // Execute graduated cache reclamation across players, bitmaps, Telegram buffers, session cache & hidden WebViews
    private fun executeTrim(
        context: Context,
        tier: MemoryPressureTier,
        reason: String,
        keepActiveLiveChannels: Boolean,
        showUserWarning: Boolean
    ) {
        val now = SystemClock.elapsedRealtime()
        // Deduplicate back-to-back Application + Activity trim bursts unless severity escalated
        if (now - lastTrimUptimeMs < DEDUP_BURST_MS && tier.ordinal <= lastTrimTier.ordinal) {
            return
        }
        lastTrimUptimeMs = now
        lastTrimTier = tier

        runCatching {
            when (tier) {
                MemoryPressureTier.NORMAL -> Unit
                MemoryPressureTier.MODERATE -> {
                    ExoPlayerPool.evictIdle()
                    VideoThumbCache.trimHalf()
                    YourTubeHubEngine.trimThumbCacheHalf()
                    WorkspaceSessionCache.pruneExpiredEpg()
                }
                MemoryPressureTier.LOW -> {
                    ExoPlayerPool.evictIdle()
                    VideoThumbCache.clear()
                    YourTubeHubEngine.clearThumbCache()
                    TelegramStreamProxy.trimBlockCaches(evictIdleEntries = false, preserveActiveStream = true)
                    WorkspaceSessionCache.evictOnLowMemory(keepActiveLiveChannels = keepActiveLiveChannels)
                    _trimEpoch.value = _trimEpoch.value + 1
                }
                MemoryPressureTier.CRITICAL -> {
                    val rt = Runtime.getRuntime()
                    val heapMax = rt.maxMemory().coerceAtLeast(1L)
                    val heapUsed = (rt.totalMemory() - rt.freeMemory()).coerceAtLeast(0L)
                    val highHeapPressure = (heapUsed * 100f / heapMax) >= 75f
                    ExoPlayerPool.evictIdle()
                    VideoThumbCache.clear()
                    YourTubeHubEngine.clearThumbCache()
                    TelegramStreamProxy.trimBlockCaches(
                        evictIdleEntries = true,
                        preserveActiveStream = !highHeapPressure
                    )
                    WorkspaceSessionCache.evictOnLowMemory(keepActiveLiveChannels = keepActiveLiveChannels)
                    _trimEpoch.value = _trimEpoch.value + 1
                    // Hint ART GC only on critical OOM / LMKD cliff so reclaimed bitmap buffers return promptly
                    Runtime.getRuntime().gc()
                }
            }
        }

        val count = trimCounter.incrementAndGet()
        val postSnap = readMemorySnapshot(context)
        CrashLogger.recordEvent(
            "MEMORY",
            "$tier trim #$count [$reason] avail=${postSnap.availRamMb}/${postSnap.totalRamMb}MB heap=${postSnap.heapUsedMb}/${postSnap.heapMaxMb}MB"
        )

        _status.value = MemoryGuardStatus(
            tier = tier,
            isLowRamDevice = postSnap.isLowRamDevice,
            availRamMb = postSnap.availRamMb,
            totalRamMb = postSnap.totalRamMb,
            heapUsedMb = postSnap.heapUsedMb,
            heapMaxMb = postSnap.heapMaxMb,
            trimCount = count,
            lastTrimReason = reason,
            lastTrimTimeMs = System.currentTimeMillis()
        )

        listeners.forEach { listener ->
            runCatching { listener.onMemoryPressure(tier, postSnap.availRamMb, reason) }
        }

        if (showUserWarning && (now - lastBannerUptimeMs >= BANNER_COOLDOWN_MS || lastBannerUptimeMs == 0L)) {
            lastBannerUptimeMs = now
            val msg = "Low TV RAM — auto-trimmed caches (${postSnap.availRamMb} MB free)"
            _warningBanner.value = msg
            bannerClearJob?.cancel()
            bannerClearJob = scope.launch {
                delay(BANNER_DISPLAY_MS)
                if (_warningBanner.value == msg) {
                    _warningBanner.value = null
                }
            }
        }
    }

    private data class MemorySnapshot(
        val isLowRamDevice: Boolean,
        val systemLowMemory: Boolean,
        val availRamMb: Long,
        val totalRamMb: Long,
        val heapUsedMb: Long,
        val heapMaxMb: Long
    )

    // Sample OS ActivityManager.MemoryInfo and ART heap counters without allocations on main thread
    private fun readMemorySnapshot(context: Context): MemorySnapshot {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        val hasMemInfo = runCatching { am?.getMemoryInfo(memInfo) }.isSuccess && am != null
        val totalMb = if (hasMemInfo) memInfo.totalMem / (1024L * 1024L) else 0L
        val availMb = if (hasMemInfo) memInfo.availMem / (1024L * 1024L) else 0L
        val isLowRam = (am?.isLowRamDevice == true) || (totalMb in 1L..LOW_RAM_TV_THRESHOLD_MB)

        val rt = Runtime.getRuntime()
        val usedHeapMb = (rt.totalMemory() - rt.freeMemory()) / (1024L * 1024L)
        val maxHeapMb = rt.maxMemory() / (1024L * 1024L)

        return MemorySnapshot(
            isLowRamDevice = isLowRam,
            systemLowMemory = hasMemInfo && memInfo.lowMemory,
            availRamMb = availMb,
            totalRamMb = totalMb,
            heapUsedMb = usedHeapMb,
            heapMaxMb = maxHeapMb
        )
    }
}
