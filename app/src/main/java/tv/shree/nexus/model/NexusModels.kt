package tv.shree.nexus.model

import androidx.compose.ui.graphics.Color
import java.util.UUID

enum class NavDestination(val title: String) {
    VIDEO("Video Player"),
    FILES("File Manager"),
    BROWSER("Browser"),
    SETTINGS("Settings")
}

data class NexusSettingsState(
    val sidebarRatio: Float = 0.25f, // 25:75 default, customizable to 30:70 etc.
    val autoHideSidebarInFullscreen: Boolean = true,
    val accentColor: Color = Color(0xFF00E5FF),
    val adBlockEnabled: Boolean = true,
    val elementBlockMode: Boolean = false,
    val virtualCursorEnabled: Boolean = true,
    val cursorSpeed: Float = 18f
)

data class BrowserTab(
    val id: String = UUID.randomUUID().toString(),
    val title: String = "New Tab",
    val url: String = "https://google.com"
)
