package tv.shree.nexus

import android.content.Context
import android.os.Looper
import android.webkit.WebView
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.dp
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import tv.shree.nexus.engine.DeviceRamTier
import tv.shree.nexus.engine.ExoPlayerPool
import tv.shree.nexus.engine.StorageHygieneEngine
import tv.shree.nexus.engine.TelegramStreamProxy
import tv.shree.nexus.model.AiEnhanceMode
import tv.shree.nexus.model.AudioEnhanceMode
import tv.shree.nexus.model.BufferProfile
import tv.shree.nexus.model.CrystalQualityMode
import tv.shree.nexus.model.DecoderPriority
import tv.shree.nexus.model.LiveTvBufferProfile
import tv.shree.nexus.model.NexusSettingsState
import tv.shree.nexus.model.NexusThemePreset
import tv.shree.nexus.model.StreamQualityCap
import tv.shree.nexus.ui.components.AnchoredRollUpPopover
import tv.shree.nexus.ui.components.LocalTvDpadDirector
import tv.shree.nexus.ui.components.ProvideNexusDesignTokens
import tv.shree.nexus.ui.components.ProvideNexusResponsiveScale
import tv.shree.nexus.ui.components.ShreePlaybackOverlay
import tv.shree.nexus.ui.components.TvDpadDirector
import tv.shree.nexus.ui.components.TvDpadLayer
import tv.shree.nexus.ui.components.popoverAnchorHost
import tv.shree.nexus.ui.components.rememberPopoverAnchorRegistry
import tv.shree.nexus.ui.components.resolveCrystalQuality
import tv.shree.nexus.ui.components.shouldThrottleRepeatDpadKey
import tv.shree.nexus.ui.components.toPalette
import tv.shree.nexus.ui.components.tvFocusDirections
import tv.shree.nexus.ui.components.tvInteractive
import tv.shree.nexus.ui.components.tvModalSurface
import java.io.File
import java.lang.ref.WeakReference

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CrystalAndSafeResetTest {

    @get:Rule
    val composeRule = createComposeRule()

    @After
    fun tearDown() {
        ExoPlayerPool.evictAll()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun resolveCrystalQuality_autoAdaptsToDeviceRamTierAndRespectsExplicitOverride() {
        assertEquals(CrystalQualityMode.LITE, resolveCrystalQuality(CrystalQualityMode.AUTO, DeviceRamTier.ULTRA_LEAN_1GB))
        assertEquals(CrystalQualityMode.BALANCED, resolveCrystalQuality(CrystalQualityMode.AUTO, DeviceRamTier.CONSTRAINED_2GB))
        assertEquals(CrystalQualityMode.VIVID, resolveCrystalQuality(CrystalQualityMode.AUTO, DeviceRamTier.STANDARD))

        assertEquals(CrystalQualityMode.VIVID, resolveCrystalQuality(CrystalQualityMode.VIVID, DeviceRamTier.ULTRA_LEAN_1GB))
        assertEquals(CrystalQualityMode.LITE, resolveCrystalQuality(CrystalQualityMode.LITE, DeviceRamTier.STANDARD))
        assertEquals(CrystalQualityMode.BALANCED, resolveCrystalQuality(CrystalQualityMode.BALANCED, DeviceRamTier.ULTRA_LEAN_1GB))
    }

    @Test
    fun withSafeVideoAudioReset_resetsPlaybackEnhancementsWhilePreservingThemeAndBrowserState() {
        val customized = NexusSettingsState(
            themePresetId = NexusThemePreset.TWILIGHT_AMBER.id,
            oledBlackMode = true,
            crystalQualityModeId = CrystalQualityMode.LITE.id,
            browserAutoCleanCache = true,
            aiEnhanceEnabled = true,
            aiEnhanceModeId = AiEnhanceMode.VIVID_OLED.id,
            aiEnhanceStrength = 0.9f,
            audioEnhanceModeId = AudioEnhanceMode.CINEMA_SURROUND.id,
            dialogueBoostEnabled = true,
            audioBoostDb = 9,
            audioLoudnessNormEnabled = true,
            decoderPriorityId = DecoderPriority.SW_FALLBACK.id,
            liveTvDecoderPriorityId = DecoderPriority.HW_FIRST.id,
            liveTvBufferProfileId = LiveTvBufferProfile.ULTRA_FAST.id,
            minBufferSec = 10,
            maxBufferSec = 180,
            startBufferMs = 2400,
            rebufferMs = 4200,
            bufferSizeMb = BufferProfile.ULTRA.bufferSizeMb,
            streamQualityCapId = StreamQualityCap.P480.id
        )

        val safe = customized.withSafeVideoAudioReset()

        // Playback / decoder / enhancer settings safely reset
        assertFalse(safe.aiEnhanceEnabled)
        assertEquals(AiEnhanceMode.OFF.id, safe.aiEnhanceModeId)
        assertEquals(AudioEnhanceMode.OFF.id, safe.audioEnhanceModeId)
        assertFalse(safe.dialogueBoostEnabled)
        assertEquals(0, safe.audioBoostDb)
        assertFalse(safe.audioLoudnessNormEnabled)
        assertEquals(DecoderPriority.AUTO.id, safe.decoderPriorityId)
        assertEquals(DecoderPriority.AUTO.id, safe.liveTvDecoderPriorityId)
        assertEquals(LiveTvBufferProfile.BALANCED.id, safe.liveTvBufferProfileId)
        assertEquals(0, safe.bufferSizeMb)

        // User theme, crystal quality & browser settings preserved
        assertEquals(NexusThemePreset.TWILIGHT_AMBER.id, safe.themePresetId)
        assertTrue(safe.oledBlackMode)
        assertEquals(CrystalQualityMode.LITE.id, safe.crystalQualityModeId)
        assertTrue(safe.browserAutoCleanCache)
    }

    @Test
    fun storageHygieneSnapshot_separatesProtectedAppDataFromCleanableCache() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dataDir = context.filesDir.parentFile ?: context.filesDir
        val cookiesDir = File(dataDir, "app_webview/Default")
        val cacheDir = File(dataDir, "app_webview/Default/Cache")
        val sharedPrefsDir = File(dataDir, "shared_prefs")
        val tgCacheDir = File(context.cacheDir, "tg_live_cache")
        cookiesDir.mkdirs()
        cacheDir.mkdirs()
        sharedPrefsDir.mkdirs()
        tgCacheDir.mkdirs()

        val cookieFile = File(cookiesDir, "Cookies").apply { writeBytes(ByteArray(2048)) }
        val prefsFile = File(sharedPrefsDir, "nexus_test_prefs.xml").apply { writeBytes(ByteArray(1024)) }
        val webCacheFile = File(cacheDir, "http_cache.bin").apply { writeBytes(ByteArray(4096)) }
        val tgBlockFile = File(tgCacheDir, "tg_test.bin").apply { writeBytes(ByteArray(3072)) }

        try {
            val snap = StorageHygieneEngine.inspectStorageUsage(context)
            assertTrue("Expected protected appDataBytes >= 3072, got ${snap.appDataBytes}", snap.appDataBytes >= 3072L)
            assertTrue("Expected cleanable webViewCacheBytes >= 4096", snap.webViewCacheBytes >= 4096L)
            assertTrue("Expected cleanable telegramTempBytes >= 3072", snap.telegramTempBytes >= 3072L)
            assertTrue(
                "totalCleanableCacheBytes must exclude appDataBytes",
                snap.totalTrackedBytes >= snap.totalCleanableCacheBytes + snap.appDataBytes
            )
        } finally {
            cookieFile.delete()
            prefsFile.delete()
            webCacheFile.delete()
            tgBlockFile.delete()
        }
    }

    @Test
    fun telegramStreamEntry_evictsBlocksBehindPlaybackCursorWithoutLeakingRing() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val ringDir = File(context.cacheDir, "tg_test_ring_${System.nanoTime()}").apply { mkdirs() }
        TelegramStreamProxy.configureForTier(DeviceRamTier.ULTRA_LEAN_1GB)
        val entry = TelegramStreamProxy.StreamEntry(
            id = "test_stream",
            sourceUrl = "https://web.telegram.org/k/stream/test",
            fileName = "test.mkv",
            mimeType = "video/x-matroska",
            knownSize = 64L * 1024L * 1024L,
            isProgressiveDownload = false,
            webViewRef = WeakReference<WebView>(null),
            ringDir = ringDir
        )

        try {
            val blockPayload = ByteArray(1024) { 7 }
            for (idx in 0L..9L) {
                entry.writeDiskRingBlock(idx, blockPayload)
            }
            assertEquals(10, entry.diskRingSnapshot().first)

            // Advance playback cursor to block 8 -> rewind floor is 4, so blocks 0..3 evict automatically
            entry.trimBehindCursor(8L)
            val (remainingBlocks, remainingBytes) = entry.diskRingSnapshot()
            assertEquals(6, remainingBlocks)
            assertEquals(6L * 1024L, remainingBytes)

            entry.blockCache[8L] = blockPayload
            val (ramBlocks, ramBytes) = entry.ramBlockSnapshot()
            assertEquals(1, ramBlocks)
            assertEquals(1024L, ramBytes)
        } finally {
            entry.releaseResources(deleteTempFile = true)
            ringDir.deleteRecursively()
        }
    }

    @Test
    fun dpadRepeatThrottle_blocksFastRepeatsAndDirectorDebugStateTracksLayers() {
        assertFalse(shouldThrottleRepeatDpadKey(repeatCount = 0, nowMs = 1000L, lastDispatchMs = 995L))
        assertTrue(shouldThrottleRepeatDpadKey(repeatCount = 1, nowMs = 1040L, lastDispatchMs = 1000L))
        assertFalse(shouldThrottleRepeatDpadKey(repeatCount = 2, nowMs = 1100L, lastDispatchMs = 1000L))

        val director = TvDpadDirector()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        try {
            val layer = TvDpadLayer(layerId = "SettingsModal", scope = scope, rowTolerancePx = 24f)
            director.pushModalLayer(layer)
            val debugState = director.debugFocusState()
            assertTrue(debugState.contains("SettingsModal"))
            assertTrue(debugState.contains("modals="))
        } finally {
            scope.cancel()
        }
    }

    @androidx.annotation.OptIn(UnstableApi::class)
    @Test
    fun miniPlayerBar_showsOnlyRequestedCoreControlsAndHidesLegacyMiniExtras() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val player = ExoPlayer.Builder(context).build()
        val settings = NexusSettingsState()
        val palette = settings.theme.toPalette(vibranceMode = settings.vibranceMode, oledBlackMode = settings.oledBlackMode)

        try {
            composeRule.setContent {
                ProvideNexusResponsiveScale(userScaleFactor = 1.0f) {
                    ProvideNexusDesignTokens(isLeanbackMode = true) {
                        ShreePlaybackOverlay(
                            player = player,
                            title = "Sample Cinema Stream",
                            palette = palette,
                            settings = settings,
                            isFullscreen = false,
                            isScreenActive = true,
                            isLeanbackMode = true,
                            isNetworkStream = true,
                            isDownloadableStream = true,
                            activeDownload = null,
                            downloadedRecord = null,
                            aspectLabel = "Fit",
                            speedLabel = "1.0x",
                            onToggleAiEnhance = {},
                            onUpdateSettings = {},
                            onStartDownload = {},
                            onCancelDownload = {},
                            onUpdateDownloadValidity = { _, _ -> },
                            onDeleteDownload = {},
                            onToggleFullscreen = {},
                            onStopAndExit = {},
                            onBackToLibrary = {},
                            onOsdVisibilityChanged = {}
                        )
                    }
                }
            }

            composeRule.onNodeWithTag("mini_player_play_pause").assertIsDisplayed()
            composeRule.onNodeWithTag("mini_player_audio").assertIsDisplayed()
            composeRule.onNodeWithTag("mini_player_ai_audio").assertIsDisplayed()
            composeRule.onNodeWithTag("mini_player_ai_video").assertIsDisplayed()
            composeRule.onNodeWithTag("mini_player_download").assertIsDisplayed()
            composeRule.onNodeWithTag("mini_player_fullscreen").assertIsDisplayed()

            // Legacy cluttered mini-bar buttons must not be rendered in Mini-Mode
            composeRule.onAllNodesWithText("Pop-Up").assertCountEquals(0)
            composeRule.onAllNodesWithText("Stop").assertCountEquals(0)
            composeRule.onAllNodesWithText("Settings").assertCountEquals(0)
        } finally {
            player.release()
        }
    }

    @Test
    fun nestedModalDirector_onlyRestoresFocusWhenTopModalPops() {
        val director = TvDpadDirector()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        try {
            val baseModal = TvDpadLayer(layerId = "BaseOsd", scope = scope, rowTolerancePx = 24f)
            val topModal = TvDpadLayer(layerId = "NestedPopup", scope = scope, rowTolerancePx = 24f)

            director.pushModalLayer(baseModal)
            director.pushModalLayer(topModal)
            assertTrue(director.isTopModal(topModal))
            assertFalse(director.isTopModal(baseModal))

            // Popping an underlying layer must NOT make baseModal become top or steal focus
            director.popModalLayer(baseModal, restoreUnderlyingFocus = true)
            assertTrue(director.isTopModal(topModal))

            // Popping the top modal empties stack cleanly
            director.popModalLayer(topModal, restoreUnderlyingFocus = true)
            assertFalse(director.hasOpenModal())
        } finally {
            scope.cancel()
        }
    }

    @OptIn(ExperimentalComposeUiApi::class, ExperimentalTestApi::class)
    @Test
    fun tvFocusDirections_honorsExplicitDpadTargetsAndCancelBeforeGeometricSearch() {
        var focusedTag = ""
        val director = TvDpadDirector()

        composeRule.setContent {
            CompositionLocalProvider(LocalTvDpadDirector provides director) {
                val firstReq = remember { FocusRequester() }
                val secondReq = remember { FocusRequester() }
                val thirdReq = remember { FocusRequester() }
                androidx.compose.runtime.LaunchedEffect(Unit) {
                    firstReq.requestFocus()
                }
                Column(modifier = Modifier.fillMaxSize().tvModalSurface()) {
                    Row {
                        Box(
                            modifier = Modifier
                                .size(80.dp)
                                .testTag("btn_first")
                                .focusRequester(firstReq)
                                .tvFocusDirections(right = thirdReq, left = FocusRequester.Cancel)
                                .onFocusChanged { if (it.isFocused) focusedTag = "btn_first" }
                                .tvInteractive {}
                        )
                        Box(
                            modifier = Modifier
                                .size(80.dp)
                                .testTag("btn_second")
                                .focusRequester(secondReq)
                                .onFocusChanged { if (it.isFocused) focusedTag = "btn_second" }
                                .tvInteractive {}
                        )
                        Box(
                            modifier = Modifier
                                .size(80.dp)
                                .testTag("btn_third")
                                .focusRequester(thirdReq)
                                .tvFocusDirections(left = firstReq)
                                .onFocusChanged { if (it.isFocused) focusedTag = "btn_third" }
                                .tvInteractive {}
                        )
                    }
                }
            }
        }

        composeRule.waitForIdle()
        assertEquals("btn_first", focusedTag)

        // Left is explicitly Cancel -> focus stays locked on btn_first
        composeRule.onNodeWithTag("btn_first").performKeyInput { pressKey(Key.DirectionLeft) }
        composeRule.waitForIdle()
        assertEquals("btn_first", focusedTag)

        // Right is explicitly routed to btn_third, skipping geometric neighbor btn_second
        composeRule.onNodeWithTag("btn_first").performKeyInput { pressKey(Key.DirectionRight) }
        composeRule.waitForIdle()
        assertEquals("btn_third", focusedTag)

        // Left from btn_third explicitly returns to btn_first
        composeRule.onNodeWithTag("btn_third").performKeyInput { pressKey(Key.DirectionLeft) }
        composeRule.waitForIdle()
        assertEquals("btn_first", focusedTag)
    }

    @OptIn(ExperimentalComposeUiApi::class, ExperimentalTestApi::class)
    @Config(qualifiers = "w1280dp-h720dp")
    @Test
    fun anchoredRollUpPopover_shiftsFocusToCascadingSubmenuAndBack() {
        val director = TvDpadDirector()
        val settings = NexusSettingsState()
        val palette = settings.theme.toPalette(vibranceMode = settings.vibranceMode, oledBlackMode = settings.oledBlackMode)
        var pickedLabel = ""
        var focusedTag = ""

        composeRule.setContent {
            CompositionLocalProvider(LocalTvDpadDirector provides director) {
                ProvideNexusResponsiveScale(userScaleFactor = 1.0f) {
                    ProvideNexusDesignTokens(isLeanbackMode = true) {
                        val registry = rememberPopoverAnchorRegistry()
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .popoverAnchorHost(registry)
                        ) {
                            AnchoredRollUpPopover(
                                visible = true,
                                registry = registry,
                                anchorKey = "tools_test",
                                width = 280.dp,
                                palette = palette,
                                onDismiss = {},
                                secondaryVisible = true,
                                secondaryWidth = 280.dp,
                                secondaryContent = {
                                    Box(
                                        modifier = Modifier
                                            .size(200.dp, 48.dp)
                                            .testTag("anchored_popover_secondary_item_track_en")
                                            .onFocusChanged { if (it.isFocused) focusedTag = "secondary" }
                                            .tvInteractive(onClick = { pickedLabel = "English CC" })
                                    ) {
                                        Text("English CC")
                                    }
                                }
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(200.dp, 48.dp)
                                        .testTag("anchored_popover_item_sub_item")
                                        .onFocusChanged { if (it.isFocused) focusedTag = "primary" }
                                        .tvInteractive(onClick = { pickedLabel = "Primary" })
                                ) {
                                    Text("Online Subtitles")
                                }
                            }
                        }
                    }
                }
            }
        }

        composeRule.mainClock.advanceTimeBy(120L)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("anchored_popover_item_sub_item").assertIsDisplayed()
        composeRule.onNodeWithTag("anchored_popover_secondary_item_track_en").assertIsDisplayed()

        // Pressing D-Pad Center invokes the secondary item cleanly; D-Pad Left crosses back to primary pane
        composeRule.onNodeWithTag("anchored_popover_secondary_item_track_en").performKeyInput {
            pressKey(Key.DirectionCenter)
            pressKey(Key.DirectionLeft)
        }
        composeRule.waitForIdle()
        assertEquals("English CC", pickedLabel)
        assertEquals("primary", focusedTag)
    }
}
