package tv.shree.nexus

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import tv.shree.nexus.data.NexusStore
import tv.shree.nexus.data.WorkspaceSessionCache
import tv.shree.nexus.engine.StreamDownloadManager
import tv.shree.nexus.model.NexusSettingsState
import tv.shree.nexus.model.NexusThemePreset
import tv.shree.nexus.model.SavedStream
import tv.shree.nexus.model.VideoSubSection
import tv.shree.nexus.model.WatchHistoryItem
import tv.shree.nexus.ui.components.ProvideNexusDesignTokens
import tv.shree.nexus.ui.components.ProvideNexusResponsiveScale
import tv.shree.nexus.ui.components.toPalette
import tv.shree.nexus.ui.screens.VideoPlayerScreen

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class VideoLibraryHubRobolectricUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `video library hub renders all four sections and switches cleanly`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val downloadManager = StreamDownloadManager(context, NexusStore(context))
        WorkspaceSessionCache.videoHasScannedOnce = true
        WorkspaceSessionCache.videoFolderCache = emptyMap()

        val sampleStreams = listOf(
            SavedStream(
                id = "s1",
                title = "Sample Cinema Stream",
                url = "https://cdn.example.com/movie/master.m3u8",
                format = "HLS",
                originPageUrl = "https://example.com/watch"
            )
        )
        val sampleHistory = listOf(
            WatchHistoryItem(
                uri = "https://cdn.example.com/episode.mp4",
                title = "Episode One",
                format = "MP4",
                positionMs = 65_000L,
                durationMs = 180_000L
            )
        )
        var currentSection by mutableStateOf(VideoSubSection.LOCAL_VIDEOS)
        val palette = NexusThemePreset.EMERALD_GARDEN.toPalette()

        try {
            composeRule.setContent {
                ProvideNexusResponsiveScale(userScaleFactor = 1.0f) {
                    ProvideNexusDesignTokens(isLeanbackMode = false) {
                        VideoPlayerScreen(
                            activeSession = null,
                            activeSubSection = currentSection,
                            onSelectSubSection = { currentSection = it },
                            isFullscreen = false,
                            isLeanbackMode = false,
                            hasStoragePermission = false,
                            onRequestStoragePermission = {},
                            savedStreams = sampleStreams,
                            watchHistory = sampleHistory,
                            settings = NexusSettingsState(),
                            palette = palette,
                            downloadManager = downloadManager,
                            onToggleAiEnhance = {},
                            onUpdateSettings = {},
                            onPlaySession = {},
                            onExitPlayback = {},
                            onToggleFullscreen = {},
                            onDeleteSavedStream = {},
                            onDeleteWatchHistoryItem = {},
                            onClearWatchHistory = {},
                            onRequestRecapture = {},
                            onProgressUpdate = { _, _, _, _, _, _, _, _ -> }
                        )
                    }
                }
            }

            composeRule.waitForIdle()
            composeRule.onNodeWithTag("video_sub_local_videos").assertIsDisplayed()
            composeRule.onNodeWithTag("video_sub_saved_streams").assertIsDisplayed()
            composeRule.onNodeWithTag("video_sub_recent").assertIsDisplayed()
            composeRule.onNodeWithTag("video_sub_cast_url").assertIsDisplayed()
            composeRule.onNodeWithText("Videos").assertIsDisplayed()

            composeRule.onNodeWithTag("video_sub_saved_streams").performClick()
            composeRule.waitForIdle()
            assertEquals(VideoSubSection.SAVED_STREAMS, currentSection)
            composeRule.onNodeWithText("Sample Cinema Stream").assertIsDisplayed()

            composeRule.onNodeWithTag("video_sub_recent").performClick()
            composeRule.waitForIdle()
            assertEquals(VideoSubSection.RECENT, currentSection)
            composeRule.onNodeWithText("Episode One").assertIsDisplayed()

            composeRule.onNodeWithTag("video_sub_cast_url").performClick()
            composeRule.waitForIdle()
            assertEquals(VideoSubSection.CAST_URL, currentSection)
            composeRule.onNodeWithText("Direct Stream URL (HLS / DASH / MKV / MP4)").assertIsDisplayed()
        } finally {
            downloadManager.shutdown()
        }
    }
}
