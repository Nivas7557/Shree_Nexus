package tv.shree.nexus.model

import java.util.UUID

enum class NavDestination(val title: String, val iconType: String) {
    VIDEO("Video Player", "VIDEO"),
    FILES("File Manager", "FILES"),
    BROWSER("ShreeSurf", "BROWSER"),
    SETTINGS("Settings", "SETTINGS")
}

enum class VideoSubSection(val label: String, val iconType: String) {
    LOCAL_VIDEOS("Videos", "FOLDER"),
    SAVED_STREAMS("Saved Streams", "STREAM"),
    RECENT("Continue Watching", "HISTORY"),
    CAST_URL("Cast & Stream", "CAST")
}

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
    val hardwareAccelerationPreferred: Boolean = true
) {
    val theme: NexusThemePreset get() = NexusThemePreset.fromId(themePresetId)
    val searchEngine: SearchEnginePreset get() = SearchEnginePreset.fromId(searchEngineId)
}

data class BrowserBookmark(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val url: String
)

data class BrowserTab(
    val id: String = UUID.randomUUID().toString(),
    val title: String = "ShreeSurf Start",
    val url: String = START_PAGE_URL
) {
    companion object {
        const val START_PAGE_URL = "shreesurf://start"
    }
}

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
