package tv.shree.nexus

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import tv.shree.nexus.model.BookmarkedStream
import tv.shree.nexus.model.NavDestination
import tv.shree.nexus.model.NexusSettingsState
import tv.shree.nexus.ui.components.NexusSidebar
import tv.shree.nexus.ui.screens.BrowserScreen
import tv.shree.nexus.ui.screens.FileManagerScreen
import tv.shree.nexus.ui.screens.SettingsScreen
import tv.shree.nexus.ui.screens.VideoPlayerScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            ShreeNexusApp()
        }
    }
}

@Composable
fun ShreeNexusApp() {
    var currentDestination by remember { mutableStateOf(NavDestination.BROWSER) }
    var settings by remember { mutableStateOf(NexusSettingsState()) }
    var selectedVideoUri by remember { mutableStateOf<String?>(null) }
    var selectedVideoTitle by remember { mutableStateOf("ShreeNexus Player") }
    var isSidebarVisible by remember { mutableStateOf(true) }
    var bookmarkedStreams by remember {
        mutableStateOf(
            listOf(
                BookmarkedStream("Big Buck Bunny (1080p Test Stream)", "https://googleapis.com")
            )
        )
    }

    Row(modifier = Modifier.fillMaxSize().background(Color(0xFF0D1117))) {
        if (isSidebarVisible) {
            NexusSidebar(
                modifier = Modifier.weight(settings.sidebarRatio).fillMaxHeight(),
                currentDestination = currentDestination,
                accentColor = settings.accentColor,
                onSelect = { currentDestination = it }
            )
        }

        Box(
            modifier = Modifier
                .weight(if (isSidebarVisible) (1f - settings.sidebarRatio) else 1f)
                .fillMaxHeight()
                .background(Color(0xFF161B22))
        ) {
            when (currentDestination) {
                NavDestination.VIDEO -> VideoPlayerScreen(
                    activeVideoUri = selectedVideoUri,
                    activeVideoTitle = selectedVideoTitle,
                    bookmarkedStreams = bookmarkedStreams,
                    settings = settings,
                    onSelectVideo = { uri, title ->
                        selectedVideoUri = uri
                        selectedVideoTitle = title
                    },
                    onClearVideo = {
                        selectedVideoUri = null
                        isSidebarVisible = true
                    },
                    onToggleFullscreen = {
                        if (settings.autoHideSidebarInFullscreen) {
                            isSidebarVisible = !isSidebarVisible
                        }
                    }
                )
                NavDestination.FILES -> FileManagerScreen(
                    accentColor = settings.accentColor,
                    onPlayVideo = { uri, title ->
                        selectedVideoUri = uri
                        selectedVideoTitle = title
                        currentDestination = NavDestination.VIDEO
                    }
                )
                NavDestination.BROWSER -> BrowserScreen(
                    settings = settings,
                    onToggleAdBlock = { settings = settings.copy(adBlockEnabled = !settings.adBlockEnabled) },
                    onToggleElementBlock = { settings = settings.copy(elementBlockMode = !settings.elementBlockMode) },
                    onToggleCursor = { settings = settings.copy(virtualCursorEnabled = !settings.virtualCursorEnabled) },
                    onPlayStreamInPlayer = { url, title ->
                        selectedVideoUri = url
                        selectedVideoTitle = title
                        currentDestination = NavDestination.VIDEO
                    },
                    onBookmarkStream = { url, title ->
                        if (bookmarkedStreams.none { it.url == url }) {
                            bookmarkedStreams = listOf(BookmarkedStream(title, url)) + bookmarkedStreams
                        }
                    }
                )
                NavDestination.SETTINGS -> SettingsScreen(
                    settings = settings,
                    onUpdateSettings = { settings = it }
                )
            }
        }
    }
}
