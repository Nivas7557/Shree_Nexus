package tv.shree.nexus.model

import androidx.compose.ui.graphics.Color
import java.util.UUID

enum class NavDestination(val title: String, val iconType: String) {
    VIDEO("Video Player", "VIDEO"),
    FILES("File Manager", "FILES"),
    BROWSER("Browser", "BROWSER"),
    SETTINGS("Settings", "SETTINGS")
}

enum class VideoSubSection(val label: String, val iconType: String) {
    LOCAL_VIDEOS("Videos", "FOLDER"),
    SAVED_STREAMS("Saved Streams", "STREAM"),
    RECENT("Continue Watching", "HISTORY"),
    CAST_URL("Cast & URL", "CAST")
}

data class NexusSettingsState(
    val sidebarRatio: Float = 0.22f,
    val autoHideSidebarInFullscreen: Boolean = true,
    val accentColor: Color = Color(0xFFFF5A1F),
    val adBlockEnabled: Boolean = true,
    val popupBlockEnabled: Boolean = true,
    val elementBlockMode: Boolean = false,
    val virtualCursorEnabled: Boolean = true,
    val cursorSpeed: Float = 18f
)

data class BrowserTab(
    val id: String = UUID.randomUUID().toString(),
    val title: String = "New Tab",
    val url: String = "https://search.brave.com"
)

data class DetectedMedia(
    val url: String,
    val title: String,
    val format: String,
    val headers: Map<String, String> = emptyMap(),
    val host: String = "",
    val detectedAt: Long = System.currentTimeMillis()
)

data class SavedStream(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val url: String,
    val format: String = "STREAM",
    val headers: Map<String, String> = emptyMap(),
    val savedAt: Long = System.currentTimeMillis()
)

data class WatchHistoryItem(
    val uri: String,
    val title: String,
    val format: String = "VIDEO",
    val headers: Map<String, String> = emptyMap(),
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val updatedAt: Long = System.currentTimeMillis()
)

data class ActiveMediaSession(
    val uri: String,
    val title: String,
    val format: String = "VIDEO",
    val headers: Map<String, String> = emptyMap(),
    val resumePositionMs: Long = 0L
)
