package tv.shree.nexus

import android.app.ActivityManager
import android.content.Context
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import tv.shree.nexus.data.NexusStore
import tv.shree.nexus.data.WorkspaceSessionCache
import tv.shree.nexus.engine.DeviceRamTier
import tv.shree.nexus.engine.ExoPlayerPool
import tv.shree.nexus.engine.LivePlayerPoolConfig
import tv.shree.nexus.engine.LiveTvEngine
import tv.shree.nexus.engine.MemoryGuardEngine
import tv.shree.nexus.engine.MemoryPressureTier
import tv.shree.nexus.engine.VideoPlayerEngine
import tv.shree.nexus.model.ActiveMediaSession
import tv.shree.nexus.model.AiEnhanceMode
import tv.shree.nexus.model.DecoderPriority
import tv.shree.nexus.model.IptvPlaylistSource
import tv.shree.nexus.model.IptvSourceType
import tv.shree.nexus.model.LiveTvBufferProfile
import tv.shree.nexus.model.LiveTvChannel
import tv.shree.nexus.model.LiveTvUiMode
import tv.shree.nexus.model.NexusSettingsState
import tv.shree.nexus.model.NexusThemePreset
import tv.shree.nexus.model.WatchHistoryItem
import tv.shree.nexus.ui.components.AiEnhanceVideoView
import tv.shree.nexus.ui.components.ProvideNexusDesignTokens
import tv.shree.nexus.ui.components.ProvideNexusResponsiveScale
import tv.shree.nexus.ui.components.toPalette
import tv.shree.nexus.ui.screens.LiveTvScreen
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.system.measureTimeMillis

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LowRamTvStreamVerificationTest {

    @get:Rule
    val composeRule = createComposeRule()

    @After
    fun tearDown() {
        ExoPlayerPool.evictAll()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    private fun configureLowRam900MbTv(context: Context, freeMb: Long = 300L, systemLowMem: Boolean = false) {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val shadowAm = Shadows.shadowOf(am)
        shadowAm.setIsLowRamDevice(true)
        shadowAm.setMemoryInfo(
            ActivityManager.MemoryInfo().apply {
                totalMem = 900L * 1024L * 1024L
                availMem = freeMb * 1024L * 1024L
                threshold = 120L * 1024L * 1024L
                lowMemory = systemLowMem
            }
        )
    }

    @Test
    fun `900MB TV with 300MB free detects UltraLean1GB tier, caps buffers, and trims safely under pressure`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        configureLowRam900MbTv(context, freeMb = 300L, systemLowMem = false)

        assertEquals(DeviceRamTier.ULTRA_LEAN_1GB, MemoryGuardEngine.detectDeviceRamTier(context))
        assertEquals(10 * 1024 * 1024, ExoPlayerPool.computeLiveBufferCapBytes(context, timeshiftMinutes = 0))
        assertEquals(14 * 1024 * 1024, ExoPlayerPool.computeLiveBufferCapBytes(context, timeshiftMinutes = 5))

        MemoryGuardEngine.initialize(context)
        val initStatus = MemoryGuardEngine.status.value
        assertTrue(initStatus.isLowRamDevice)
        assertEquals(900L, initStatus.totalRamMb)
        assertEquals(300L, initStatus.availRamMb)

        // Simulate free RAM dropping to 90 MB while browsing/streaming and verify OS trim reclamation
        configureLowRam900MbTv(context, freeMb = 90L, systemLowMem = true)
        val beforeEpoch = MemoryGuardEngine.trimEpoch.value
        val beforeCount = MemoryGuardEngine.status.value.trimCount
        @Suppress("DEPRECATION")
        MemoryGuardEngine.handleTrimMemory(
            context = context,
            level = android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL,
            source = "TEST_900MB_TV"
        )

        val postStatus = MemoryGuardEngine.status.value
        assertEquals(MemoryPressureTier.CRITICAL, postStatus.tier)
        assertTrue(postStatus.trimCount > beforeCount)
        assertTrue(MemoryGuardEngine.trimEpoch.value > beforeEpoch)
    }

    @Test
    fun `sample live M3U and HTTP TS stream runs end-to-end through LiveTvEngine, ExoPlayerPool, and VideoPlayerEngine on 900MB TV`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        configureLowRam900MbTv(context, freeMb = 300L)

        // Build valid 188-byte MPEG-TS null packets so Media3 extractor receives well-formed transport bytes
        val tsPayload = ByteArray(188 * 16)
        for (pkt in 0 until 16) {
            val base = pkt * 188
            tsPayload[base] = 0x47
            tsPayload[base + 1] = 0x1F
            tsPayload[base + 2] = 0xFF.toByte()
            tsPayload[base + 3] = 0x10
        }

        val server = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
        val port = server.localPort
        val streamHits = AtomicInteger(0)

        val serverThread = Thread {
            while (!server.isClosed) {
                val sock = runCatching { server.accept() }.getOrNull() ?: break
                try {
                    val reader = BufferedReader(InputStreamReader(sock.getInputStream()))
                    val requestLine = reader.readLine().orEmpty()
                    while (true) {
                        val h = reader.readLine() ?: break
                        if (h.isEmpty()) break
                    }
                    val out = sock.getOutputStream()
                    if (requestLine.contains("/sample.m3u")) {
                        val m3uBody = """
                            #EXTM3U url-tvg="http://127.0.0.1:$port/epg.xml"
                            #EXTINF:-1 tvg-id="sample.hd" group-title="Movies",Sample Cinema HD
                            http://127.0.0.1:$port/sample.ts|User-Agent=ShreeTestTV/1.0&Referer=http://127.0.0.1:$port/
                            #EXTINF:-1 tvg-id="sample.news" group-title="News",Sample News 24
                            http://127.0.0.1:$port/sample2.ts
                        """.trimIndent().toByteArray(Charsets.UTF_8)
                        val hdr = "HTTP/1.1 200 OK\r\nContent-Type: audio/mpegurl\r\nContent-Length: ${m3uBody.size}\r\nConnection: close\r\n\r\n"
                        out.write(hdr.toByteArray(Charsets.US_ASCII))
                        out.write(m3uBody)
                        out.flush()
                    } else {
                        streamHits.incrementAndGet()
                        val hdr = "HTTP/1.1 200 OK\r\nContent-Type: video/mp2t\r\nContent-Length: ${tsPayload.size}\r\nAccept-Ranges: bytes\r\nConnection: close\r\n\r\n"
                        out.write(hdr.toByteArray(Charsets.US_ASCII))
                        out.write(tsPayload)
                        out.flush()
                    }
                } finally {
                    runCatching { sock.close() }
                }
            }
        }.apply {
            isDaemon = true
            start()
        }

        try {
            val source = IptvPlaylistSource(
                id = "sample_src",
                name = "Sample Loopback IPTV",
                typeId = IptvSourceType.M3U_URL.id,
                url = "http://127.0.0.1:$port/sample.m3u"
            )
            val parsed = runBlocking { LiveTvEngine.loadChannels(source) }
            assertEquals("http://127.0.0.1:$port/epg.xml", parsed.discoveredEpgUrl)
            assertEquals(2, parsed.channels.size)
            val ch = parsed.channels[0]
            assertEquals("Sample Cinema HD", ch.name)
            assertEquals("ShreeTestTV/1.0", ch.headers["User-Agent"])

            // 1. Live TV pooled ExoPlayer acquisition & prepare with sample stream
            val poolConfig = LivePlayerPoolConfig.from(
                profile = LiveTvBufferProfile.ULTRA_FAST,
                timeshiftMinutes = 0,
                decoderPriority = DecoderPriority.HW_FIRST
            )
            ExoPlayerPool.updateLiveHeaders(ch.headers)
            val livePlayer = ExoPlayerPool.acquireLivePlayer(context, poolConfig)
            assertTrue(ExoPlayerPool.liveStreamActive.value)
            livePlayer.setMediaItem(MediaItem.fromUri(ch.streamUrl))
            livePlayer.prepare()
            livePlayer.playWhenReady = true
            Shadows.shadowOf(Looper.getMainLooper()).idle()

            // Return to pool (parked) and ensure VOD playback evicts it cleanly to prevent codec contention on 900MB TV
            ExoPlayerPool.releaseOrParkLivePlayer(livePlayer, keepWarm = true)
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertFalse(ExoPlayerPool.liveStreamActive.value)

            val builtVod = VideoPlayerEngine.createPlaybackSession(
                context = context,
                session = ActiveMediaSession(
                    uri = ch.streamUrl,
                    title = ch.name,
                    format = "TS",
                    headers = ch.headers
                ),
                effectiveStreamUri = ch.streamUrl,
                settings = NexusSettingsState(),
                isNetworkStream = true,
                isTelegramLiveProxy = false,
                isTelegramProgressiveOnly = false,
                isDeadLocalProxy = false,
                useCloudTranscoder = false,
                initialResumeMs = 0L
            )
            assertNotNull(builtVod.player)
            assertEquals(C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF, builtVod.player.videoChangeFrameRateStrategy)
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            VideoPlayerEngine.releaseSafely(builtVod.player)
        } finally {
            runCatching { server.close() }
            serverThread.interrupt()
        }
    }

    @Test
    fun `AiEnhanceVideoView releases non-blockingly and NexusStore stays thread-safe under concurrent playback saves`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        configureLowRam900MbTv(context, freeMb = 300L)

        // Verify AiEnhanceVideoView direct SurfaceView path mounts/detaches non-blockingly on low-RAM TV
        val videoView = AiEnhanceVideoView(context, initialMode = AiEnhanceMode.OFF)
        videoView.updateVideoDimensions(1280, 720)
        videoView.setEnhanceStrength(1.0f)
        videoView.setSplitCompare(false)
        val releaseMs = measureTimeMillis {
            videoView.dispatchWindowVisibilityChanged(android.view.View.GONE)
            videoView.attachPlayer(null)
            Shadows.shadowOf(Looper.getMainLooper()).idle()
        }
        assertTrue("Expected non-blocking detach/release without main-thread stall, took ${releaseMs}ms", releaseMs < 200L)

        // Verify concurrent watch-history writes and reads across threads via NexusStore
        val store = NexusStore(context)
        val pool = Executors.newFixedThreadPool(4)
        val latch = CountDownLatch(12)
        for (i in 0 until 12) {
            pool.execute {
                try {
                    val items = (0..i).map { idx ->
                        WatchHistoryItem(
                            uri = "http://127.0.0.1/stream_$idx.m3u8",
                            title = "Stream $idx",
                            format = "HLS",
                            positionMs = (idx + 1) * 5_000L,
                            durationMs = 120_000L
                        )
                    }
                    store.saveWatchHistory(items)
                    assertNotNull(store.loadWatchHistory())
                } finally {
                    latch.countDown()
                }
            }
        }
        assertTrue(latch.await(5, TimeUnit.SECONDS))
        pool.shutdown()
        store.flushPendingWritesForTest()
        assertTrue(store.loadWatchHistory().isNotEmpty())
    }

    @Test
    fun `LiveTvScreen handles duplicate channel entries and fullscreen toggle without duplicate-key or surface recreation crash`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        configureLowRam900MbTv(context, freeMb = 300L)
        val store = NexusStore(context)
        val src = IptvPlaylistSource(
            id = "dup_src",
            name = "Sample IPTV",
            typeId = IptvSourceType.M3U_URL.id,
            url = "http://127.0.0.1/sample.m3u"
        )
        store.saveIptvSources(listOf(src))
        val ch1 = LiveTvChannel(
            id = "ch_1",
            name = "Sample Movie Channel",
            streamUrl = "http://127.0.0.1/movie.m3u8",
            groupTitle = "Movies",
            sourceId = src.id,
            channelNumber = 1
        )
        val ch2 = LiveTvChannel(
            id = "ch_2",
            name = "Sample News 24",
            streamUrl = "http://127.0.0.1/news.m3u8",
            groupTitle = "News",
            sourceId = src.id,
            channelNumber = 2
        )
        // Intentionally supply a duplicate channel entry to verify deduplicated stable Lazy keys prevent crashes
        val duplicateList = listOf(ch1, ch1, ch2)
        WorkspaceSessionCache.liveSourceId = src.id
        WorkspaceSessionCache.liveChannels = duplicateList
        WorkspaceSessionCache.liveLastSyncedAtMs = System.currentTimeMillis()
        WorkspaceSessionCache.liveActiveChannel = ch1

        var isFullscreen by mutableStateOf(false)
        var currentSettings by mutableStateOf(
            NexusSettingsState(
                liveTvUiModeId = LiveTvUiMode.CLASSIC_SPLIT.id,
                liveTvMiniPreviewEnabled = false,
                aiEnhanceEnabled = false,
                aiEnhanceModeId = AiEnhanceMode.OFF.id
            )
        )
        val palette = NexusThemePreset.EMERALD_GARDEN.toPalette()

        composeRule.setContent {
            ProvideNexusResponsiveScale(userScaleFactor = 1.0f) {
                ProvideNexusDesignTokens(isLeanbackMode = true) {
                    LiveTvScreen(
                        isScreenActive = true,
                        isFullscreen = isFullscreen,
                        supportsSystemPip = false,
                        settings = currentSettings,
                        palette = palette,
                        store = store,
                        onToggleAiEnhance = {},
                        onUpdateSettings = { currentSettings = it },
                        onToggleFullscreen = { isFullscreen = it }
                    )
                }
            }
        }

        composeRule.waitForIdle()
        // Active stage banner + 1 deduplicated channel row = 2 nodes (never 3!)
        composeRule.onAllNodesWithText("Sample Movie Channel").assertCountEquals(2)
        composeRule.onNodeWithText("Sample News 24").assertIsDisplayed()

        // Toggle fullscreen on and back off cleanly
        isFullscreen = true
        composeRule.waitForIdle()
        isFullscreen = false
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText("Sample Movie Channel").onFirst().assertIsDisplayed()

        // Switch UI layout modes (Classic -> Zen -> Cinema Stage) without crash and zap channel
        currentSettings = currentSettings.copy(liveTvUiModeId = LiveTvUiMode.ZEN_TWO_PANE.id)
        composeRule.waitForIdle()
        currentSettings = currentSettings.copy(liveTvUiModeId = LiveTvUiMode.CINEMA_STAGE.id)
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText("Sample News 24").onLast().performClick()
        composeRule.waitForIdle()
    }

    @Test
    fun `StorageHygieneEngine and MediaSnifferEngine prevent 1GB WebView App Data bloat while keeping Telegram logins safe`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = NexusStore(context)
        val dataDir = context.filesDir.parentFile!!

        val swCache = java.io.File(dataDir, "app_webview/Default/Service Worker/CacheStorage/cachedFiles.bin").apply {
            parentFile?.mkdirs()
            writeBytes(ByteArray(4096) { 1 })
        }
        val opfsFile = java.io.File(dataDir, "app_webview/Default/File System/stream_chunk.bin").apply {
            parentFile?.mkdirs()
            writeBytes(ByteArray(2048) { 2 })
        }
        val blobFile = java.io.File(dataDir, "app_webview/Default/blob_storage/tmp.blob").apply {
            parentFile?.mkdirs()
            writeBytes(ByteArray(1024) { 3 })
        }
        val tgTempFile = java.io.File(context.cacheDir, "tg_live_cache/stale_movie.bin").apply {
            parentFile?.mkdirs()
            writeBytes(ByteArray(4096) { 4 })
        }

        // Login-critical stores must NEVER be deleted
        val cookiesFile = java.io.File(dataDir, "app_webview/Default/Cookies").apply {
            parentFile?.mkdirs()
            writeText("tg_cookie=keep")
        }
        val localStorageFile = java.io.File(dataDir, "app_webview/Default/Local Storage/leveldb/CURRENT").apply {
            parentFile?.mkdirs()
            writeText("MANIFEST-000001")
        }
        val idbFile = java.io.File(dataDir, "app_webview/Default/IndexedDB/https_web.telegram.org_0.indexeddb.leveldb/CURRENT").apply {
            parentFile?.mkdirs()
            writeText("MANIFEST-000002")
        }

        val result = runBlocking {
            tv.shree.nexus.engine.StorageHygieneEngine.runSafeAutoHygiene(
                context = context,
                store = store,
                clearWebViewDiskCache = true,
                activeDownloadUrls = emptySet(),
                activeTelegramFiles = emptySet()
            )
        }

        assertTrue(result.bytesFreed >= 4096L + 2048L + 1024L + 4096L)
        assertFalse(swCache.exists())
        assertFalse(opfsFile.exists())
        assertFalse(blobFile.exists())
        assertFalse(tgTempFile.exists())
        assertTrue(cookiesFile.exists())
        assertTrue(localStorageFile.exists())
        assertTrue(idbFile.exists())

        val snifferJs = tv.shree.nexus.engine.MediaSnifferEngine.getDocumentStartSnifferJs()
        assertTrue(snifferJs.contains("window.__shreePruneTgMediaCache"))
        assertTrue(snifferJs.contains("cache: 'no-store'"))
    }

    @Test
    fun `default enhancers are OFF, decoder is AUTO without forced overrides, and HardwareCapabilities reports safely`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        configureLowRam900MbTv(context, freeMb = 300L)

        val defaults = NexusSettingsState()
        assertFalse(defaults.aiEnhanceEnabled)
        assertEquals(AiEnhanceMode.OFF, defaults.effectiveAiEnhanceMode)
        assertEquals(tv.shree.nexus.model.AudioEnhanceMode.OFF, defaults.audioEnhanceMode)
        assertFalse(defaults.audioLoudnessNormEnabled)
        assertEquals(DecoderPriority.AUTO, defaults.decoderPriority)
        assertEquals(DecoderPriority.AUTO, defaults.liveTvDecoderPriority)

        val snapshot = tv.shree.nexus.engine.DeviceHardwareCapabilities.inspect(context)
        assertTrue(snapshot.capabilitySummary.isNotBlank())
        assertTrue(snapshot.recommendationHint.isNotBlank())

        // Verify EasyListEngine enforces compact limits on 917MB ARMv7a devices
        tv.shree.nexus.engine.EasyListEngine.configureForTier(DeviceRamTier.ULTRA_LEAN_1GB)
        assertTrue(tv.shree.nexus.engine.EasyListEngine.maxUniqueDomains <= 180_000)
        assertTrue(tv.shree.nexus.engine.EasyListEngine.maxCosmeticHosts <= 400)
        assertFalse(tv.shree.nexus.model.CrystalQualityMode.VIVID.subtitle.contains("blur", ignoreCase = true))
    }

    @Test
    fun `Telegram Virtual-RAM rolling disk ring evicts watched blocks and cleans to 0 bytes on idle cleanup`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        tv.shree.nexus.engine.TelegramStreamProxy.configureForTier(DeviceRamTier.ULTRA_LEAN_1GB)
        val ringDir = java.io.File(context.cacheDir, "tg_live_cache/ring_test123").apply { mkdirs() }
        val fakeWv = android.webkit.WebView(context)
        val entry = tv.shree.nexus.engine.TelegramStreamProxy.StreamEntry(
            id = "test123",
            sourceUrl = "https://web.telegram.org/k/stream/test123",
            fileName = "Sample.mkv",
            mimeType = "video/x-matroska",
            knownSize = 100L * 1024L * 1024L,
            isProgressiveDownload = false,
            webViewRef = java.lang.ref.WeakReference(fakeWv),
            ringDir = ringDir
        )

        val payload = ByteArray(1024) { 7 }
        for (blk in 0L..9L) {
            entry.writeDiskRingBlock(blk, payload)
        }
        assertNotNull(entry.readDiskRingBlock(0L))
        // Advancing cursor past block 8 should auto-evict old watched blocks (< 8 - 4 = 4)
        entry.trimBehindCursor(8L)
        assertEquals(null, entry.readDiskRingBlock(0L))
        assertEquals(null, entry.readDiskRingBlock(3L))
        assertNotNull(entry.readDiskRingBlock(8L))

        entry.releaseResources(deleteTempFile = true)
        tv.shree.nexus.engine.TelegramStreamProxy.cleanupIdleCache(context)
        assertFalse(ringDir.exists())
        fakeWv.destroy()
    }

    // Verify non-forced HW policies: FFmpeg SW extension never OFF, SW codecs promoted on fallback, WebView layer NONE, and 64ms D-pad gate
    @Test
    fun `non-forced hardware policies keep automatic SW fallback, WebView NONE layer, and 64ms D-pad gate`() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        // Extension renderer mode must never disable SW fallback, and must prefer SW when fallback is triggered
        assertEquals(
            androidx.media3.exoplayer.DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON,
            tv.shree.nexus.engine.DeviceHardwareCapabilities.resolveExtensionRendererMode(DecoderPriority.AUTO, forceSoftwareFallback = false)
        )
        assertEquals(
            androidx.media3.exoplayer.DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON,
            tv.shree.nexus.engine.DeviceHardwareCapabilities.resolveExtensionRendererMode(DecoderPriority.HW_FIRST, forceSoftwareFallback = false)
        )
        assertEquals(
            androidx.media3.exoplayer.DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER,
            tv.shree.nexus.engine.DeviceHardwareCapabilities.resolveExtensionRendererMode(DecoderPriority.HW_FIRST, forceSoftwareFallback = true)
        )
        assertEquals(
            androidx.media3.exoplayer.DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER,
            tv.shree.nexus.engine.DeviceHardwareCapabilities.resolveExtensionRendererMode(DecoderPriority.SW_FALLBACK, forceSoftwareFallback = false)
        )

        // Ordering decoder candidates puts SW codecs first when requested while preserving HW fallbacks
        val rawCodecs = listOf("OMX.amlogic.hevc.decoder", "c2.android.hevc.decoder", "OMX.google.hevc.decoder")
        val reordered = tv.shree.nexus.engine.DeviceHardwareCapabilities.orderMediaCodecCandidates(
            candidates = rawCodecs,
            preferSoftware = true
        ) { name -> tv.shree.nexus.engine.DeviceHardwareCapabilities.isSoftwareCodecName(name) }
        assertEquals(
            listOf("c2.android.hevc.decoder", "OMX.google.hevc.decoder", "OMX.amlogic.hevc.decoder"),
            reordered
        )

        // Decoder & GL video-processing errors trigger SW fallback, whereas network drops do not
        val decoderErr = androidx.media3.common.PlaybackException(
            "Decoder init failed",
            null,
            androidx.media3.common.PlaybackException.ERROR_CODE_DECODER_INIT_FAILED
        )
        val glErr = androidx.media3.common.PlaybackException(
            "VideoFrameProcessor failed",
            null,
            androidx.media3.common.PlaybackException.ERROR_CODE_VIDEO_FRAME_PROCESSING_FAILED
        )
        val networkErr = androidx.media3.common.PlaybackException(
            "Network timeout",
            null,
            androidx.media3.common.PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED
        )
        assertTrue(tv.shree.nexus.engine.DeviceHardwareCapabilities.isDecoderOrVideoProcessingError(decoderErr))
        assertFalse(tv.shree.nexus.engine.DeviceHardwareCapabilities.isVideoProcessingError(decoderErr))
        assertTrue(tv.shree.nexus.engine.DeviceHardwareCapabilities.isDecoderOrVideoProcessingError(glErr))
        assertTrue(tv.shree.nexus.engine.DeviceHardwareCapabilities.isVideoProcessingError(glErr))
        assertFalse(tv.shree.nexus.engine.DeviceHardwareCapabilities.isDecoderOrVideoProcessingError(networkErr))

        // WebView never forces LAYER_TYPE_HARDWARE
        assertEquals(
            android.view.View.LAYER_TYPE_NONE,
            tv.shree.nexus.engine.DeviceHardwareCapabilities.resolveWebViewLayerType(context)
        )

        // 64ms D-pad repeat gate allows 60fps scroll-ahead animations (56ms) to finish cleanly without jitter
        assertTrue(tv.shree.nexus.ui.components.shouldThrottleRepeatDpadKey(repeatCount = 1, nowMs = 1056L, lastDispatchMs = 1000L))
        assertFalse(tv.shree.nexus.ui.components.shouldThrottleRepeatDpadKey(repeatCount = 1, nowMs = 1064L, lastDispatchMs = 1000L))
    }

    @Test
    fun `nested modal stack pauses covered layers and restores multi-pane focus cleanly`() {
        val testScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Unconfined)
        val director = tv.shree.nexus.ui.components.TvDpadDirector()
        val workspace = tv.shree.nexus.ui.components.TvDpadLayer("workspace", testScope, 12f)
        val vpnRoot = tv.shree.nexus.ui.components.TvDpadLayer("vpn_modal_root", testScope, 12f)
        val vpnControl = tv.shree.nexus.ui.components.TvDpadLayer("vpn_control", testScope, 12f)
        val vpnBody = tv.shree.nexus.ui.components.TvDpadLayer("vpn_body", testScope, 12f)
        val sortMenuModal = tv.shree.nexus.ui.components.TvDpadLayer("vpn_sort_menu", testScope, 12f)

        vpnRoot.linkSubLayer(vpnControl)
        vpnRoot.linkSubLayer(vpnBody)
        vpnRoot.preferredInitialLayer = vpnControl

        // Workspace starts active until a modal is pushed above it
        director.setActiveWorkspace(workspace)
        assertTrue(workspace.isActive)
        assertFalse(director.hasOpenModal())

        // Opening VPN Manager pauses workspace and activates VPN root + linked sub-panes
        director.pushModalLayer(vpnRoot)
        assertFalse(workspace.isActive)
        assertTrue(vpnRoot.isActive)
        assertTrue(vpnControl.isActive)
        assertTrue(vpnBody.isActive)
        assertTrue(director.isTopOrDescendantOfTopModal(vpnBody))

        // Record focus inside the VPN body pane (e.g., Sort button) before opening nested Sort menu
        val sortBtnNode = tv.shree.nexus.ui.components.TvDpadNodeEntry(requester = androidx.compose.ui.focus.FocusRequester()).apply {
            bounds = androidx.compose.ui.geometry.Rect(420f, 120f, 560f, 168f)
            isVisible = true
            isEnabled = true
        }
        vpnBody.registerNode(sortBtnNode)
        vpnBody.onNodeFocusChanged(sortBtnNode, true)
        assertTrue(vpnRoot.hasFocusedNode())
        assertTrue(director.topModalHasFocusedNode())

        // Opening nested Sort menu pauses VPN root and all linked sub-panes immediately
        director.pushModalLayer(sortMenuModal)
        assertFalse(workspace.isActive)
        assertFalse(vpnRoot.isActive)
        assertFalse(vpnControl.isActive)
        assertFalse(vpnBody.isActive)
        assertTrue(sortMenuModal.isActive)
        assertFalse(director.isTopOrDescendantOfTopModal(vpnBody))
        assertTrue(director.isTopOrDescendantOfTopModal(sortMenuModal))

        // Closing nested Sort menu reactivates VPN root + linked panes while keeping workspace paused
        director.popModalLayer(sortMenuModal, restoreUnderlyingFocus = false)
        assertFalse(workspace.isActive)
        assertTrue(vpnRoot.isActive)
        assertTrue(vpnControl.isActive)
        assertTrue(vpnBody.isActive)
        assertFalse(sortMenuModal.isActive)

        // Closing VPN Manager reactivates workspace cleanly
        director.popModalLayer(vpnRoot, restoreUnderlyingFocus = false)
        assertTrue(workspace.isActive)
        assertFalse(vpnRoot.isActive)
        assertFalse(vpnControl.isActive)
        assertFalse(vpnBody.isActive)
        assertFalse(director.hasOpenModal())

        // Parent link cleanup clears root ownership and last-active sub-pane pointers
        vpnRoot.unlinkSubLayer(vpnBody)
        assertEquals(vpnBody, vpnBody.rootLayer())
    }
}

