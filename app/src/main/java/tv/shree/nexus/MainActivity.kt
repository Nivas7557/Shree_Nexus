package tv.shree.nexus

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import tv.shree.nexus.data.NexusStore
import tv.shree.nexus.model.ActiveMediaSession
import tv.shree.nexus.model.NavDestination
import tv.shree.nexus.model.SavedStream
import tv.shree.nexus.model.WatchHistoryItem
import tv.shree.nexus.ui.components.NexusColors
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
    val context = LocalContext.current
    val store = remember { NexusStore(context) }

    var currentDestination by remember { mutableStateOf(NavDestination.VIDEO) }
    var settings by remember { mutableStateOf(store.loadSettings()) }
    var savedStreams by remember { mutableStateOf(store.loadSavedStreams()) }
    var watchHistory by remember { mutableStateOf(store.loadWatchHistory()) }
    var activeSession by remember { mutableStateOf<ActiveMediaSession?>(null) }
    var isVideoFullscreen by remember { mutableStateOf(false) }

    val requiredPermissions = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            arrayOf(Manifest.permission.READ_MEDIA_VIDEO)
        } else {
            arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
    }

    var hasStoragePermission by remember {
        mutableStateOf(
            requiredPermissions.all {
                ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
            }
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        hasStoragePermission = result.values.all { it }
    }

    // TV Remote Back Key handling: Fullscreen -> Normal Video -> Library
    BackHandler(enabled = currentDestination == NavDestination.VIDEO && activeSession != null) {
        if (isVideoFullscreen) {
            isVideoFullscreen = false
        } else {
            activeSession = null
        }
    }

    fun updateSettings(newSettings: tv.shree.nexus.model.NexusSettingsState) {
        settings = newSettings
        store.saveSettings(newSettings)
    }

    fun launchInUnifiedPlayer(session: ActiveMediaSession) {
        val resumeMs = if (session.resumePositionMs > 0L) {
            session.resumePositionMs
        } else {
            watchHistory.find { it.uri == session.uri }?.positionMs ?: 0L
        }
        activeSession = session.copy(resumePositionMs = resumeMs)
        isVideoFullscreen = false // Always starts in clean Normal Pane mode; user clicks Fullscreen for full TV
        currentDestination = NavDestination.VIDEO
    }

    val showSidebar = !(currentDestination == NavDestination.VIDEO &&
        activeSession != null &&
        isVideoFullscreen &&
        settings.autoHideSidebarInFullscreen)

    BoxWithConstraints(modifier = Modifier.fillMaxSize().background(NexusColors.BgRoot)) {
        val sidebarWidth = maxWidth * settings.sidebarRatio
        Row(modifier = Modifier.fillMaxSize()) {
            AnimatedVisibility(
                visible = showSidebar,
                enter = expandHorizontally(tween(200)),
                exit = shrinkHorizontally(tween(180))
            ) {
                NexusSidebar(
                    modifier = Modifier
                        .width(sidebarWidth)
                        .fillMaxHeight(),
                    currentDestination = currentDestination,
                    accentColor = settings.accentColor,
                    savedStreamsCount = savedStreams.size,
                    onSelect = { dest ->
                        if (dest != NavDestination.VIDEO) {
                            isVideoFullscreen = false
                        }
                        currentDestination = dest
                    }
                )
            }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .background(NexusColors.BgWorkspace)
        ) {
            when (currentDestination) {
                NavDestination.VIDEO -> VideoPlayerScreen(
                    activeSession = activeSession,
                    isFullscreen = isVideoFullscreen,
                    savedStreams = savedStreams,
                    watchHistory = watchHistory,
                    settings = settings,
                    onPlaySession = { session -> launchInUnifiedPlayer(session) },
                    onExitPlayback = {
                        isVideoFullscreen = false
                        activeSession = null
                    },
                    onToggleFullscreen = {
                        isVideoFullscreen = !isVideoFullscreen
                    },
                    onDeleteSavedStream = { streamId ->
                        val updated = savedStreams.filterNot { it.id == streamId }
                        savedStreams = updated
                        store.saveSavedStreams(updated)
                    },
                    onProgressUpdate = { uri, title, format, headers, posMs, durMs ->
                        val entry = WatchHistoryItem(
                            uri = uri,
                            title = title,
                            format = format,
                            headers = headers,
                            positionMs = posMs,
                            durationMs = durMs,
                            updatedAt = System.currentTimeMillis()
                        )
                        val updated = (listOf(entry) + watchHistory.filterNot { it.uri == uri }).take(40)
                        watchHistory = updated
                        store.saveWatchHistory(updated)
                    }
                )

                NavDestination.FILES -> FileManagerScreen(
                    accentColor = settings.accentColor,
                    hasStoragePermission = hasStoragePermission,
                    onRequestStoragePermission = { permissionLauncher.launch(requiredPermissions) },
                    onPlayVideo = { uri, title ->
                        launchInUnifiedPlayer(
                            ActiveMediaSession(
                                uri = uri,
                                title = title,
                                format = "LOCAL"
                            )
                        )
                    }
                )

                NavDestination.BROWSER -> BrowserScreen(
                    settings = settings,
                    store = store,
                    onToggleAdBlock = { updateSettings(settings.copy(adBlockEnabled = !settings.adBlockEnabled)) },
                    onTogglePopupBlock = { updateSettings(settings.copy(popupBlockEnabled = !settings.popupBlockEnabled)) },
                    onToggleElementBlock = { updateSettings(settings.copy(elementBlockMode = !settings.elementBlockMode)) },
                    onToggleCursor = { updateSettings(settings.copy(virtualCursorEnabled = !settings.virtualCursorEnabled)) },
                    onPlayStreamInPlayer = { media ->
                        launchInUnifiedPlayer(
                            ActiveMediaSession(
                                uri = media.url,
                                title = media.title,
                                format = media.format,
                                headers = media.headers
                            )
                        )
                    },
                    onSaveStreamToPlayer = { media ->
                        if (savedStreams.none { it.url == media.url }) {
                            val updated = listOf(
                                SavedStream(
                                    title = media.title,
                                    url = media.url,
                                    format = media.format,
                                    headers = media.headers
                                )
                            ) + savedStreams
                            savedStreams = updated
                            store.saveSavedStreams(updated)
                        }
                    }
                )

                NavDestination.SETTINGS -> SettingsScreen(
                    settings = settings,
                    onUpdateSettings = { updateSettings(it) }
                )
            }
        }
    }
    }
}
