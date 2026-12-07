package tv.shree.nexus.model

import java.util.UUID

// Primary top-level modules shown in the left navigation rail
enum class NavDestination(val title: String, val iconType: String) {
    VIDEO("Video Player", "VIDEO"),
    FILES("File Manager", "FILES"),
    BROWSER("ShreeSurf", "BROWSER"),
    SETTINGS("Settings", "SETTINGS")
}

// Floating sub-sections inside the Video Player module
enum class VideoSubSection(val label: String, val iconType: String) {
    LOCAL_VIDEOS("Videos", "FOLDER"),
    SAVED_STREAMS("Saved Streams", "STREAM"),
    RECENT("Continue Watching", "HISTORY"),
    CAST_URL("Cast & Stream", "CAST")
}

// Low-strain glossy glass theme presets selectable dynamically in Settings
enum class NexusThemePreset(
    val id: String,
    val label: String,
    val bgTopHex: Long,
    val bgMidHex: Long,
    val bgBottomHex: Long,
    val glowHex: Long,
    val accentHex: Long,
    val secondaryHex: Long
) {
    EMERALD_GARDEN(
        id = "emerald_garden",
        label = "Emerald Garden",
        bgTopHex = 0xFF071613,
        bgMidHex = 0xFF0B1E1B,
        bgBottomHex = 0xFF060E0D,
        glowHex = 0xFF19B37A,
        accentHex = 0xFF2EE58D,
        secondaryHex = 0xFF56E0C8
    ),
    OCEAN_GLASS(
        id = "ocean_glass",
        label = "Ocean Glass",
        bgTopHex = 0xFF07131E,
        bgMidHex = 0xFF0B1C2B,
        bgBottomHex = 0xFF050B12,
        glowHex = 0xFF1D9BF0,
        accentHex = 0xFF38C6FF,
        secondaryHex = 0xFF5EEAD4
    ),
    AURORA_SLATE(
        id = "aurora_slate",
        label = "Aurora Slate",
        bgTopHex = 0xFF0E1220,
        bgMidHex = 0xFF141B2E,
        bgBottomHex = 0xFF080A12,
        glowHex = 0xFF6366F1,
        accentHex = 0xFF818CF8,
        secondaryHex = 0xFF38BDF8
    ),
    TWILIGHT_AMBER(
        id = "twilight_amber",
        label = "Twilight Amber",
        bgTopHex = 0xFF17110C,
        bgMidHex = 0xFF1F1610,
        bgBottomHex = 0xFF0D0A08,
        glowHex = 0xFFE67E22,
        accentHex = 0xFFFF9248,
        secondaryHex = 0xFFFFCA6B
    ),
    BOTANICAL_JADE(
        id = "botanical_jade",
        label = "Botanical Moss",
        bgTopHex = 0xFF0B1510,
        bgMidHex = 0xFF112119,
        bgBottomHex = 0xFF070C09,
        glowHex = 0xFF4ADE80,
        accentHex = 0xFF5EE88E,
        secondaryHex = 0xFFA3E635
    );

    companion object {
        fun fromId(id: String?): NexusThemePreset =
            entries.find { it.id == id } ?: EMERALD_GARDEN
    }
}

// Dynamic search engine options used when typing non-URL queries in ShreeSurf
enum class SearchEnginePreset(val id: String, val label: String, val searchUrlPrefix: String) {
    DUCKDUCKGO("ddg", "DuckDuckGo", "https://duckduckgo.com/?q="),
    GOOGLE("google", "Google", "https://www.google.com/search?q="),
    STARTPAGE("startpage", "Startpage", "https://www.startpage.com/do/search?q="),
    BING("bing", "Bing", "https://www.bing.com/search?q=");

    companion object {
        fun fromId(id: String?): SearchEnginePreset =
            entries.find { it.id == id } ?: DUCKDUCKGO
    }
}

// Persisted user configuration across layout, theme, shield, cursor, and AI+ video enhancement
data class NexusSettingsState(
    val sidebarRatio: Float = 0.21f,
    val autoHideSidebarInFullscreen: Boolean = true,
    val themePresetId: String = NexusThemePreset.EMERALD_GARDEN.id,
    val searchEngineId: String = SearchEnginePreset.DUCKDUCKGO.id,
    val shieldEnabled: Boolean = true,
    val aggressiveAdBlock: Boolean = false,
    val popupBlockEnabled: Boolean = true,
    val elementBlockMode: Boolean = false,
    val virtualCursorEnabled: Boolean = true,
    val cursorSpeed: Float = 18f,
    val aiEnhanceEnabled: Boolean = true,
    val desktopUserAgent: Boolean = false
) {
    val theme: NexusThemePreset get() = NexusThemePreset.fromId(themePresetId)
    val searchEngine: SearchEnginePreset get() = SearchEnginePreset.fromId(searchEngineId)
}

// User-saved Speed Dial bookmark item for the ShreeSurf start dashboard
data class BrowserBookmark(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val url: String
)

// Represents a single browser tab state inside ShreeSurf
data class BrowserTab(
    val id: String = UUID.randomUUID().toString(),
    val title: String = "ShreeSurf Start",
    val url: String = START_PAGE_URL
) {
    companion object {
        const val START_PAGE_URL = "shreesurf://start"
    }
}

// Valid playable stream captured in real time by StreamRadar
data class DetectedMedia(
    val url: String,
    val title: String,
    val format: String,
    val headers: Map<String, String> = emptyMap(),
    val host: String = "",
    val sizeLabel: String = "",
    val detectedAt: Long = System.currentTimeMillis()
)

// Stream bookmarked from ShreeSurf into the Video Player's Saved Streams queue
data class SavedStream(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val url: String,
    val format: String = "STREAM",
    val headers: Map<String, String> = emptyMap(),
    val savedAt: Long = System.currentTimeMillis()
)

// Playback resume record saved for Continue Watching
data class WatchHistoryItem(
    val uri: String,
    val title: String,
    val format: String = "VIDEO",
    val headers: Map<String, String> = emptyMap(),
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val updatedAt: Long = System.currentTimeMillis()
)

// Active playback session handed to the unified ExoPlayer (local file, saved stream, or live URL)
data class ActiveMediaSession(
    val uri: String,
    val title: String,
    val format: String = "VIDEO",
    val headers: Map<String, String> = emptyMap(),
    val resumePositionMs: Long = 0L
)
