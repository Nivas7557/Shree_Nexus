package tv.shree.nexus.ui.screens

import android.content.Intent
import androidx.compose.ui.unit.dp
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.zIndex
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tv.shree.nexus.engine.NexusFormatters
import tv.shree.nexus.engine.StorageHygieneEngine
import tv.shree.nexus.engine.SystemMemorySnapshot
import tv.shree.nexus.ui.components.CinemaCommandBar
import tv.shree.nexus.ui.components.CinemaEmptyStateCard
import tv.shree.nexus.ui.components.CinemaShimmerGrid
import tv.shree.nexus.ui.components.CinemaTelemetryPill
import tv.shree.nexus.ui.components.LocalNexusMetrics
import tv.shree.nexus.ui.components.NexusDisplayFont
import tv.shree.nexus.ui.components.NexusMonoFont
import tv.shree.nexus.ui.components.NexusPalette
import tv.shree.nexus.ui.components.TvActionMenuItem
import tv.shree.nexus.ui.components.TvConfirmDeleteDialog
import tv.shree.nexus.ui.components.TvItemActionMenuDialog
import tv.shree.nexus.ui.components.TvItemInfoDialog
import tv.shree.nexus.ui.components.TvModalFocusAnchor
import tv.shree.nexus.ui.components.TvRenameItemDialog
import tv.shree.nexus.ui.components.VectorIcon
import tv.shree.nexus.ui.components.tvDpadScrollContainer
import tv.shree.nexus.ui.components.tvDpadWorkspaceLayer
import tv.shree.nexus.ui.components.tvGlassFocusable
import tv.shree.nexus.ui.components.tvModalSurface
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// Supported local video extensions routed directly into the unified Video Player
private val videoExtensions = setOf("mp4", "mkv", "avi", "webm", "mov", "m3u8", "ts")

// Reused thread-local date formatter for File Info dialogs & bottom inspector (avoids repeated allocations)
private val fileModifiedFormatter = ThreadLocal.withInitial {
    SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault())
}

// Sorting options for directory listings
enum class FileSortMode(val label: String) {
    NAME("Name"),
    SIZE("Size"),
    DATE("Newest")
}

// Precomputed immutable UI snapshot of a File so Compose never performs disk I/O during layout/draw
@Immutable
data class FileEntryUi(
    val file: File,
    val path: String,
    val name: String,
    val isDirectory: Boolean,
    val extension: String,
    val sizeBytes: Long,
    val lastModified: Long
)

/**
 * Cinema Obsidian File Manager — 100% async off-main-thread storage explorer built for Android TV D-Pad:
 * - Unified Cinema Command Bar with drive switcher & compact Storage/RAM telemetry pills
 * - Single-strip filter/sort/view controls with live breadcrumb pill
 * - Pulsing obsidian shimmer skeleton during folder scans + smooth Grid/List Crossfade
 * - Color-coded media medallions + fixed-height bottom focused item inspector bar (zero layout jump)
 */
@Composable
fun FileManagerScreen(
    isScreenActive: Boolean = true,
    palette: NexusPalette,
    hasStoragePermission: Boolean,
    hasAllFilesAccess: Boolean = true,
    onRequestStoragePermission: () -> Unit,
    onRequestAllFilesAccess: () -> Unit = {},
    onPlayVideo: (uri: String, title: String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val internalRoot = remember { Environment.getExternalStorageDirectory() }
    var currentDir by remember {
        mutableStateOf(
            tv.shree.nexus.data.WorkspaceSessionCache.fmCurrentDirPath
                ?.let { File(it) }
                ?.takeIf { it.exists() && it.isDirectory }
                ?: internalRoot
        )
    }
    var selectedCategory by remember { mutableStateOf(tv.shree.nexus.data.WorkspaceSessionCache.fmSelectedCategory) }
    var sortMode by remember { mutableStateOf(tv.shree.nexus.data.WorkspaceSessionCache.fmSortMode) }
    var isGridView by remember { mutableStateOf(tv.shree.nexus.data.WorkspaceSessionCache.fmIsGridView) }
    var refreshTrigger by remember { mutableIntStateOf(0) }
    var focusedEntry by remember { mutableStateOf<FileEntryUi?>(null) }
    var actionMenuEntry by remember { mutableStateOf<FileEntryUi?>(null) }
    var renameEntry by remember { mutableStateOf<FileEntryUi?>(null) }
    var infoEntry by remember { mutableStateOf<FileEntryUi?>(null) }
    var pendingDeleteFile by remember { mutableStateOf<FileEntryUi?>(null) }

    val hasActiveDialog = actionMenuEntry != null || renameEntry != null || infoEntry != null || pendingDeleteFile != null
    val canNavigateBack = hasActiveDialog ||
        selectedCategory == "DOWNLOADS" ||
        (currentDir.parentFile != null && currentDir.absolutePath != internalRoot.absolutePath)

    // Natural TV remote Back navigation: dismiss modal dialog -> exit Downloads -> go up to parent folder
    BackHandler(enabled = isScreenActive && canNavigateBack) {
        when {
            pendingDeleteFile != null -> pendingDeleteFile = null
            renameEntry != null -> renameEntry = null
            infoEntry != null -> infoEntry = null
            actionMenuEntry != null -> actionMenuEntry = null
            selectedCategory == "DOWNLOADS" -> selectedCategory = "ALL"
            currentDir.parentFile != null && currentDir.absolutePath != internalRoot.absolutePath -> {
                currentDir.parentFile?.let { currentDir = it }
            }
        }
    }

    var storageRoots by remember {
        mutableStateOf(
            tv.shree.nexus.data.WorkspaceSessionCache.fmStorageRoots.ifEmpty { listOf("Internal" to internalRoot) }
        )
    }
    var storageStats by remember { mutableStateOf(tv.shree.nexus.data.WorkspaceSessionCache.fmStorageStats) }
    var systemMemory by remember { mutableStateOf<SystemMemorySnapshot?>(null) }
    val initialCacheKey = "${currentDir.absolutePath}|$selectedCategory|${sortMode.name}|$hasStoragePermission|$hasAllFilesAccess"
    var files by remember {
        mutableStateOf(
            if (tv.shree.nexus.data.WorkspaceSessionCache.fmCachedKey == initialCacheKey) {
                tv.shree.nexus.data.WorkspaceSessionCache.fmCachedFiles
            } else {
                emptyList()
            }
        )
    }
    var isLoading by remember { mutableStateOf(files.isEmpty()) }

    // Async discovery of mounted drives + storage stats + live RAM on IO dispatcher
    LaunchedEffect(isScreenActive, currentDir, refreshTrigger, hasStoragePermission, hasAllFilesAccess) {
        tv.shree.nexus.data.WorkspaceSessionCache.fmCurrentDirPath = currentDir.absolutePath
        val (roots, stats) = withContext(Dispatchers.IO) {
            val foundRoots = buildList {
                add("Internal" to internalRoot)
                runCatching {
                    File("/storage").listFiles()?.forEach { volume ->
                        if (volume.isDirectory && volume.canRead() &&
                            volume.name != "emulated" && volume.name != "self"
                        ) {
                            add("USB ${volume.name}" to volume)
                        }
                    }
                }
            }
            val statTriple = runCatching {
                val stat = StatFs(currentDir.path)
                val totalGb = (stat.blockCountLong * stat.blockSizeLong) / (1024f * 1024f * 1024f)
                val freeGb = (stat.availableBlocksLong * stat.blockSizeLong) / (1024f * 1024f * 1024f)
                val usedGb = (totalGb - freeGb).coerceAtLeast(0f)
                val ratio = if (totalGb > 0f) (usedGb / totalGb).coerceIn(0f, 1f) else 0f
                Triple(usedGb, totalGb, ratio)
            }.getOrDefault(Triple(0f, 0f, 0f))
            foundRoots to statTriple
        }
        val memSnapshot = StorageHygieneEngine.inspectSystemMemory(context)
        storageRoots = roots
        storageStats = stats
        systemMemory = memSnapshot
        tv.shree.nexus.data.WorkspaceSessionCache.fmStorageRoots = roots
        tv.shree.nexus.data.WorkspaceSessionCache.fmStorageStats = stats
    }

    LaunchedEffect(isGridView) {
        tv.shree.nexus.data.WorkspaceSessionCache.fmIsGridView = isGridView
    }

    // Async folder listing + sorting strictly off Main thread (instant restore from session cache on tab switch)
    LaunchedEffect(currentDir, selectedCategory, sortMode, refreshTrigger, hasStoragePermission, hasAllFilesAccess) {
        tv.shree.nexus.data.WorkspaceSessionCache.fmSelectedCategory = selectedCategory
        tv.shree.nexus.data.WorkspaceSessionCache.fmSortMode = sortMode
        val cacheKey = "${currentDir.absolutePath}|$selectedCategory|${sortMode.name}|$hasStoragePermission|$hasAllFilesAccess"
        if (refreshTrigger == 0 && tv.shree.nexus.data.WorkspaceSessionCache.fmCachedKey == cacheKey && files.isNotEmpty()) {
            isLoading = false
            return@LaunchedEffect
        }
        isLoading = files.isEmpty()
        val loaded = withContext(Dispatchers.IO) {
            val targetDir = if (selectedCategory == "DOWNLOADS") {
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            } else {
                currentDir
            }
            val raw = runCatching { targetDir.listFiles()?.toList() }.getOrNull() ?: emptyList()
            val mapped = raw.asSequence()
                .filter { !it.name.startsWith(".") }
                .map { f ->
                    FileEntryUi(
                        file = f,
                        path = f.absolutePath,
                        name = f.name,
                        isDirectory = f.isDirectory,
                        extension = f.extension.lowercase(),
                        sizeBytes = if (f.isDirectory) 0L else f.length(),
                        lastModified = f.lastModified()
                    )
                }
                .filter { entry ->
                    when (selectedCategory) {
                        "VIDEOS" -> entry.isDirectory || entry.extension in videoExtensions
                        "APKS" -> entry.isDirectory || entry.extension == "apk"
                        else -> true
                    }
                }
                .toList()

            when (sortMode) {
                FileSortMode.NAME -> mapped.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))
                FileSortMode.SIZE -> mapped.sortedWith(compareBy({ !it.isDirectory }, { -it.sizeBytes }))
                FileSortMode.DATE -> mapped.sortedWith(compareBy({ !it.isDirectory }, { -it.lastModified }))
            }
        }
        files = loaded
        focusedEntry = loaded.firstOrNull()
        tv.shree.nexus.data.WorkspaceSessionCache.fmCachedKey = cacheKey
        tv.shree.nexus.data.WorkspaceSessionCache.fmCachedFiles = loaded
        isLoading = false
    }

    // Handle click on a folder, playable video file, sideloadable APK, or generic file
    fun openEntry(entry: FileEntryUi) {
        when {
            entry.isDirectory -> {
                selectedCategory = "ALL"
                currentDir = entry.file
            }
            entry.extension in videoExtensions -> {
                onPlayVideo(entry.file.toURI().toString(), entry.name)
            }
            entry.extension == "apk" -> {
                runCatching {
                    val apkUri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", entry.file)
                    val intent = Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(apkUri, "application/vnd.android.package-archive")
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(intent)
                }.onFailure {
                    Toast.makeText(context, "Enable 'Install Unknown Apps' in TV Settings", Toast.LENGTH_SHORT).show()
                }
            }
            else -> {
                Toast.makeText(context, "${entry.name} (${formatFileSize(entry.sizeBytes)})", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val metrics = LocalNexusMetrics.current
    val driveRowState = rememberLazyListState()
    val fileGridState = rememberLazyGridState()
    val fileListState = rememberLazyListState()

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .tvDpadWorkspaceLayer(
                layerId = "file_manager_workspace",
                isScreenActive = isScreenActive && !hasActiveDialog,
                entryEnabled = !hasActiveDialog
            )
    ) {
        // Compute responsive spacing, header mode, and column count dynamically from active viewport bounds
        val padH = metrics.pctW(0.024f, min = metrics.scaledDp(12f), max = metrics.scaledDp(22f))
        val padV = metrics.pctH(0.026f, min = metrics.scaledDp(10f), max = metrics.scaledDp(18f))
        val isWideHeader = maxWidth >= metrics.scaledDp(660f)
        val gridCols = when {
            maxWidth >= metrics.scaledDp(860f) -> 4
            maxWidth >= metrics.scaledDp(520f) -> 3
            else -> 2
        }
        val needsAllFilesGrant = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !hasAllFilesAccess
        val canGoUp = selectedCategory != "DOWNLOADS" &&
            currentDir.parentFile != null &&
            currentDir.absolutePath != internalRoot.absolutePath

        val activeVolumeLabel = if (currentDir.absolutePath.startsWith(internalRoot.absolutePath)) "Storage" else "Drive"
        val mem = systemMemory
        val ramColor = if ((mem?.ramUsedRatio ?: 0f) > 0.85f) palette.danger else palette.secondary
        val ramVal = if (mem != null && mem.totalRamBytes > 0L) {
            "%.1f/%.1fG".format(mem.usedRamBytes / (1024f * 1024f * 1024f), mem.totalRamBytes / (1024f * 1024f * 1024f))
        } else "..."
        val storageVal = "%.1f/%.1fG".format(storageStats.first, storageStats.second)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = padH, vertical = padV),
            verticalArrangement = Arrangement.spacedBy(metrics.gapMd)
        ) {
            // 1. Unified Cinema Top Command Bar: Title + Drives + Live Storage & RAM Telemetry
            CinemaCommandBar(palette = palette, modifier = Modifier.focusGroup()) {
                // Luminous orbital folder emblem + Outfit heading & monospace item telemetry
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
                ) {
                    Box(
                        modifier = Modifier
                            .size(metrics.badgeSquareSize)
                            .clip(CircleShape)
                            .background(palette.accent.copy(alpha = 0.18f)),
                        contentAlignment = Alignment.Center
                    ) {
                        VectorIcon("FOLDER", palette.accent, Modifier.size(metrics.iconMd))
                    }
                    Column {
                        Text(
                            text = "Files",
                            color = palette.textPrimary,
                            fontFamily = NexusDisplayFont,
                            fontSize = metrics.headingSp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                        Text(
                            text = "${files.size} items",
                            color = palette.textMuted,
                            fontFamily = NexusMonoFont,
                            fontSize = metrics.microSp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }

                // Frosted pill switcher for connected internal & USB storage volumes
                val stableStorageRoots = remember(storageRoots) {
                    storageRoots.distinctBy { it.second.absolutePath }
                }
                LazyRow(
                    state = driveRowState,
                    modifier = Modifier
                        .weight(1f)
                        .tvDpadScrollContainer(driveRowState, isVertical = false),
                    contentPadding = PaddingValues(horizontal = metrics.gapMd, vertical = metrics.gapSm),
                    horizontalArrangement = Arrangement.spacedBy(metrics.gapSm),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    itemsIndexed(stableStorageRoots, key = { _, (_, f) -> "fm_drive_${f.absolutePath}" }) { _, (label, rootFile) ->
                        val active = currentDir.absolutePath.startsWith(rootFile.absolutePath)
                        Row(
                            modifier = Modifier
                                .tvGlassFocusable(
                                    palette = palette,
                                    isSelected = active,
                                    cornerRadius = metrics.radiusPill,
                                    borderlessWhenIdle = !active
                                ) {
                                    selectedCategory = "ALL"
                                    currentDir = rootFile
                                }
                                .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
                        ) {
                            VectorIcon(if (label.startsWith("USB")) "USB" else "FOLDER", if (active) palette.accent else palette.textSecondary, Modifier.size(metrics.iconSm))
                            Text(
                                text = label,
                                color = if (active) palette.accent else palette.textPrimary,
                                fontSize = metrics.labelSp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
                            )
                        }
                    }
                }

                if (isWideHeader) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(metrics.gapSm),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CinemaTelemetryPill(
                            label = activeVolumeLabel,
                            value = storageVal,
                            accentColor = palette.accent,
                            palette = palette,
                            progress = storageStats.third,
                            modifier = Modifier.width(metrics.scaledDp(138f))
                        )
                        CinemaTelemetryPill(
                            label = "RAM",
                            value = ramVal,
                            accentColor = ramColor,
                            palette = palette,
                            progress = mem?.ramUsedRatio ?: 0f,
                            modifier = Modifier.width(metrics.scaledDp(130f))
                        )
                    }
                }
            }

            // Frosted smoked-glass storage permission callout with rounded pill actions
            if (!hasStoragePermission || needsAllFilesGrant) {
                val fmUiStyle = tv.shree.nexus.ui.components.LocalAppUiStyle.current
                val isOpenFm = fmUiStyle != tv.shree.nexus.model.AppUiStyleMode.CINEMA_CLASSIC
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (isOpenFm) {
                                Modifier.background(
                                    Brush.horizontalGradient(
                                        listOf(palette.accent.copy(alpha = 0.10f), Color.Transparent)
                                    )
                                )
                            } else {
                                Modifier
                                    .clip(RoundedCornerShape(metrics.radiusLg))
                                    .background(palette.cardSurfaceBase.copy(alpha = 0.62f))
                            }
                        )
                        .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm)
                        .focusGroup(),
                    horizontalArrangement = Arrangement.spacedBy(metrics.gapMd),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (!hasStoragePermission) {
                            "Allow storage access to browse folders, play videos, and manage files."
                        } else {
                            "Enable All Files Access to rename and delete files across internal & USB storage."
                        },
                        color = palette.textPrimary,
                        fontSize = metrics.labelSp,
                        modifier = Modifier.weight(1f)
                    )
                    if (needsAllFilesGrant) {
                        Box(
                            modifier = Modifier
                                .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = metrics.radiusPill) {
                                    onRequestAllFilesAccess()
                                }
                                .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm)
                        ) {
                            Text("All Files Access", color = palette.accent, fontSize = metrics.labelSp, fontWeight = FontWeight.Bold)
                        }
                    }
                    if (!hasStoragePermission) {
                        Box(
                            modifier = Modifier
                                .tvGlassFocusable(palette = palette, isSelected = !needsAllFilesGrant, cornerRadius = metrics.radiusPill) {
                                    onRequestStoragePermission()
                                }
                                .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm)
                        ) {
                            Text("Allow Access", color = palette.textPrimary, fontSize = metrics.labelSp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            // 2. Slim Filter, Breadcrumb, Sort & View Strip with floating pill chips
            var showSortMenu by remember { mutableStateOf(false) }
            BackHandler(enabled = isScreenActive && showSortMenu) { showSortMenu = false }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .focusGroup(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
            ) {
                if (canGoUp) {
                    Row(
                        modifier = Modifier
                            .tvGlassFocusable(palette = palette, cornerRadius = metrics.radiusPill) {
                                currentDir.parentFile?.let { currentDir = it }
                            }
                            .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(metrics.gapXs)
                    ) {
                        VectorIcon("BACK", palette.accent, Modifier.size(metrics.iconSm))
                        Text("Up", color = palette.accent, fontSize = metrics.labelSp, fontWeight = FontWeight.Bold)
                    }
                }

                listOf("ALL" to "All", "VIDEOS" to "Videos", "DOWNLOADS" to "Downloads", "APKS" to "APKs").forEach { (key, label) ->
                    val isActive = selectedCategory == key
                    Box(
                        modifier = Modifier
                            .tvGlassFocusable(
                                palette = palette,
                                isSelected = isActive,
                                cornerRadius = metrics.radiusPill,
                                borderlessWhenIdle = !isActive
                            ) { selectedCategory = key }
                            .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm)
                    ) {
                        Text(
                            text = label,
                            color = if (isActive) palette.accent else palette.textSecondary,
                            fontSize = metrics.labelSp,
                            fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium
                        )
                    }
                }

                // Inline Breadcrumb Path in clean monospace tone
                Text(
                    text = if (selectedCategory == "DOWNLOADS") {
                        "Internal › Downloads"
                    } else {
                        currentDir.absolutePath.replace(internalRoot.absolutePath, "Internal").replace("/", " › ")
                    },
                    color = palette.textMuted,
                    fontFamily = NexusMonoFont,
                    fontSize = metrics.captionSp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = metrics.gapSm)
                )

                Box(
                    modifier = Modifier
                        .tvGlassFocusable(palette = palette, isSelected = showSortMenu, cornerRadius = metrics.radiusPill, borderlessWhenIdle = !showSortMenu) {
                            showSortMenu = !showSortMenu
                        }
                        .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm)
                ) {
                    Text(
                        text = if (showSortMenu) "Sort: ${sortMode.label} ▾" else "Sort: ${sortMode.label}",
                        color = if (showSortMenu) palette.accent else palette.textSecondary,
                        fontSize = metrics.labelSp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                Box(
                    modifier = Modifier
                        .tvGlassFocusable(palette = palette, cornerRadius = metrics.radiusPill) {
                            isGridView = !isGridView
                        }
                        .padding(metrics.gapSm)
                ) {
                    VectorIcon(if (isGridView) "LIST" else "GRID", palette.accent, Modifier.size(metrics.iconSm))
                }
            }

            // 3. Main Content Canvas (Pulsing Shimmer / Empty State / Smooth Grid-List Crossfade)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                when {
                    isLoading && files.isEmpty() -> {
                        CinemaShimmerGrid(
                            columns = gridCols,
                            itemCount = gridCols * 3,
                            cardHeight = metrics.scaledDp(96f),
                            palette = palette,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    files.isEmpty() -> {
                        CinemaEmptyStateCard(
                            iconType = "FOLDER",
                            title = "Empty Folder",
                            subtitle = "No matching items inside this location.",
                            palette = palette,
                            modifier = Modifier.align(Alignment.Center)
                        )
                    }
                    else -> {
                        val stableFiles = remember(files) { files.distinctBy { it.path } }
                        Crossfade(
                            targetState = isGridView,
                            animationSpec = tween(durationMillis = 150),
                            label = "fm_view_crossfade"
                        ) { gridMode ->
                            if (gridMode) {
                                LazyVerticalGrid(
                                    state = fileGridState,
                                    columns = GridCells.Fixed(gridCols),
                                    horizontalArrangement = Arrangement.spacedBy(metrics.gapMd),
                                    verticalArrangement = Arrangement.spacedBy(metrics.gapMd),
                                    contentPadding = PaddingValues(start = metrics.gapMd, end = metrics.gapMd, top = metrics.gapMd, bottom = metrics.gapLg),
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .tvDpadScrollContainer(fileGridState)
                                ) {
                                    itemsIndexed(stableFiles, key = { _, entry -> "fm_grid_${entry.path}" }) { _, entry ->
                                        CinemaFileGridCard(
                                            entry = entry,
                                            palette = palette,
                                            onFocused = { focusedEntry = entry },
                                            onOpen = { openEntry(entry) },
                                            onOpenMenu = { actionMenuEntry = entry }
                                        )
                                    }
                                }
                            } else {
                                LazyColumn(
                                    state = fileListState,
                                    verticalArrangement = Arrangement.spacedBy(metrics.gapSm),
                                    contentPadding = PaddingValues(start = metrics.gapMd, end = metrics.gapMd, top = metrics.gapSm, bottom = metrics.gapLg),
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .tvDpadScrollContainer(fileListState, isVertical = true)
                                ) {
                                    itemsIndexed(stableFiles, key = { _, entry -> "fm_list_${entry.path}" }) { _, entry ->
                                        CinemaFileListRow(
                                            entry = entry,
                                            palette = palette,
                                            onFocused = { focusedEntry = entry },
                                            onOpen = { openEntry(entry) },
                                            onOpenMenu = { actionMenuEntry = entry }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Smooth top-right floating Sort Selector anchored beneath Sort pill (full-height layout on frame 0 for instant D-Pad entry).
                androidx.compose.animation.AnimatedVisibility(
                    visible = showSortMenu,
                    enter = androidx.compose.animation.slideInVertically(tween(145)) { -it / 5 } + fadeIn(tween(115)),
                    exit = androidx.compose.animation.slideOutVertically(tween(110)) { -it / 5 } + fadeOut(tween(90)),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = metrics.gapXs, end = metrics.gapMd)
                        .zIndex(20f)
                ) {
                    val sortFocus = remember { FocusRequester() }
                    TvModalFocusAnchor(focusRequester = sortFocus, enabled = showSortMenu, keys = arrayOf("fmSortRollDown"))
                    Column(
                        modifier = Modifier
                            .width(metrics.scaledDp(196f))
                            .clip(RoundedCornerShape(metrics.radiusLg))
                            .background(palette.cardSurfaceBase.copy(alpha = 0.96f))
                            .tvModalSurface(onDismiss = { showSortMenu = false }, lockFocusExit = true)
                            .padding(metrics.gapSm),
                        verticalArrangement = Arrangement.spacedBy(metrics.gapXs)
                    ) {
                        Text(
                            text = "Sort Files By",
                            color = palette.accent,
                            fontSize = metrics.captionSp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = metrics.gapSm, vertical = metrics.gapXs)
                        )
                        FileSortMode.entries.forEachIndexed { idx, mode ->
                            val selected = sortMode == mode
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .then(if (idx == 0) Modifier.focusRequester(sortFocus) else Modifier)
                                    .tvGlassFocusable(
                                        palette = palette,
                                        isSelected = selected,
                                        cornerRadius = metrics.radiusSm,
                                        borderlessWhenIdle = true
                                    ) {
                                        sortMode = mode
                                        showSortMenu = false
                                    }
                                    .padding(horizontal = metrics.gapSm, vertical = metrics.gapSm),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = mode.label,
                                    color = if (selected) palette.accent else palette.textPrimary,
                                    fontSize = metrics.labelSp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                )
                                if (selected) {
                                    VectorIcon("CHECK", palette.accent, Modifier.size(metrics.iconXs))
                                }
                            }
                        }
                    }
                }
            }

            // 4. Fixed-Height Live Focused Item Inspector Strip (zero layout shift on focus change)
            val inspected = focusedEntry
            val inspectedDate = remember(inspected?.lastModified) {
                val ts = inspected?.lastModified ?: 0L
                if (ts > 0L) fileModifiedFormatter.get()?.format(Date(ts)).orEmpty() else ""
            }
            val isOpenInspector = tv.shree.nexus.ui.components.LocalAppUiStyle.current != tv.shree.nexus.model.AppUiStyleMode.CINEMA_CLASSIC
            Column(modifier = Modifier.fillMaxWidth()) {
                if (isOpenInspector) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(metrics.hairlineWidth)
                            .background(Color.White.copy(alpha = 0.14f))
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(metrics.rowHeightCompact)
                        .then(
                            if (isOpenInspector) {
                                Modifier.padding(horizontal = metrics.gapXs)
                            } else {
                                Modifier
                                    .clip(RoundedCornerShape(metrics.radiusPill))
                                    .background(palette.cardSurfaceBase.copy(alpha = 0.76f))
                                    .padding(horizontal = metrics.gapMd)
                            }
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                Text(
                    text = if (inspected != null) {
                        val meta = if (inspected.isDirectory) "Folder" else "${inspected.extension.uppercase().ifBlank { "FILE" }} • ${formatFileSize(inspected.sizeBytes)}"
                        val datePart = if (inspectedDate.isNotBlank()) " • $inspectedDate" else ""
                        "${inspected.name}   ($meta$datePart)"
                    } else {
                        "Browse storage drives & USB folders"
                    },
                    color = palette.textSecondary,
                    fontSize = metrics.captionSp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(end = metrics.gapMd)
                )
                Text(
                    text = "OK Open  •  Hold OK Menu  •  Back Up",
                    color = palette.accent,
                    fontSize = metrics.captionSp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
            }
            }
        }
    }

    // Long-Press (Hold OK) Context Action Menu: Open/Play, Rename, Info, Delete
    actionMenuEntry?.let { entry ->
        val openLabel = when {
            entry.isDirectory -> "Open Folder"
            entry.extension in videoExtensions -> "Play Video"
            entry.extension == "apk" -> "Install APK"
            else -> "Open File"
        }
        val openIcon = when {
            entry.isDirectory -> "FOLDER"
            entry.extension in videoExtensions -> "PLAY"
            entry.extension == "apk" -> "APK"
            else -> "FILE"
        }
        val subtitle = if (entry.isDirectory) {
            "Folder  •  ${entry.path}"
        } else {
            "${entry.extension.uppercase().ifBlank { "FILE" }}  •  ${formatFileSize(entry.sizeBytes)}"
        }
        TvItemActionMenuDialog(
            title = entry.name,
            subtitle = subtitle,
            palette = palette,
            actions = listOf(
                TvActionMenuItem(icon = openIcon, label = openLabel, isHighlighted = true) {
                    actionMenuEntry = null
                    openEntry(entry)
                },
                TvActionMenuItem(icon = "EDIT", label = "Rename") {
                    actionMenuEntry = null
                    renameEntry = entry
                },
                TvActionMenuItem(icon = "INFO", label = "Info / Details") {
                    actionMenuEntry = null
                    infoEntry = entry
                },
                TvActionMenuItem(icon = "TRASH", label = if (entry.isDirectory) "Delete Folder" else "Delete File", isDanger = true) {
                    actionMenuEntry = null
                    pendingDeleteFile = entry
                }
            ),
            onDismiss = { actionMenuEntry = null }
        )
    }

    // Rename Dialog (works with TV Remote Keypad via TvGlassTextField)
    renameEntry?.let { entry ->
        TvRenameItemDialog(
            title = if (entry.isDirectory) "Rename Folder" else "Rename File",
            initialName = entry.name,
            palette = palette,
            onConfirmRename = { newName ->
                val safeName = newName.replace("/", "").replace("\\", "").trim()
                renameEntry = null
                if (safeName.isNotEmpty() && safeName != entry.name) {
                    scope.launch(Dispatchers.IO) {
                        val parent = entry.file.parentFile
                        val targetFile = if (parent != null) File(parent, safeName) else null
                        val missingAllFiles = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                            !Environment.isExternalStorageManager()
                        val renamed = if (missingAllFiles) {
                            false
                        } else {
                            runCatching {
                                targetFile != null && !targetFile.exists() && entry.file.renameTo(targetFile)
                            }.getOrDefault(false)
                        }
                        withContext(Dispatchers.Main) {
                            if (renamed) {
                                Toast.makeText(context, "Renamed to $safeName", Toast.LENGTH_SHORT).show()
                                refreshTrigger++
                            } else if (missingAllFiles) {
                                Toast.makeText(context, "Enable 'All files access' for ShreeNexus to rename files", Toast.LENGTH_LONG).show()
                                onRequestAllFilesAccess()
                            } else {
                                Toast.makeText(context, "Could not rename (name exists or read-only storage)", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                }
            },
            onDismiss = { renameEntry = null }
        )
    }

    // Properties / Info Dialog
    infoEntry?.let { entry ->
        val dateText = remember(entry.lastModified) {
            if (entry.lastModified > 0L) {
                fileModifiedFormatter.get()?.format(Date(entry.lastModified)).orEmpty()
            } else {
                "Unknown"
            }
        }
        val rows = listOf(
            "Name" to entry.name,
            "Type" to if (entry.isDirectory) "Folder" else "${entry.extension.uppercase().ifBlank { "FILE" }} File",
            "Size" to if (entry.isDirectory) "Directory" else formatFileSize(entry.sizeBytes),
            "Modified" to dateText,
            "Path" to entry.path
        )
        TvItemInfoDialog(
            title = if (entry.isDirectory) "Folder Info" else "File Info",
            infoRows = rows,
            palette = palette,
            onDismiss = { infoEntry = null }
        )
    }

    // Delete Confirmation Dialog (focus starts safely on Cancel)
    pendingDeleteFile?.let { target ->
        TvConfirmDeleteDialog(
            title = if (target.isDirectory) "Delete Folder?" else "Delete File?",
            message = if (target.isDirectory) {
                "Permanently delete folder '${target.name}' and all files inside it?"
            } else {
                "Permanently delete '${target.name}' (${formatFileSize(target.sizeBytes)}) from storage?"
            },
            palette = palette,
            confirmLabel = "Delete",
            onConfirmDelete = {
                pendingDeleteFile = null
                scope.launch(Dispatchers.IO) {
                    val missingAllFiles = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                        !Environment.isExternalStorageManager()
                    val deleted = if (missingAllFiles) {
                        false
                    } else {
                        runCatching {
                            if (target.isDirectory) target.file.deleteRecursively() else target.file.delete()
                        }.getOrDefault(false)
                    }
                    withContext(Dispatchers.Main) {
                        if (deleted) {
                            Toast.makeText(context, "Deleted '${target.name}'", Toast.LENGTH_SHORT).show()
                            refreshTrigger++
                        } else if (missingAllFiles) {
                            Toast.makeText(context, "Enable 'All files access' for ShreeNexus to delete files", Toast.LENGTH_LONG).show()
                            onRequestAllFilesAccess()
                        } else {
                            Toast.makeText(context, "Could not delete '${target.name}' (storage permission or read-only)", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            },
            onDismiss = { pendingDeleteFile = null }
        )
    }
}

// Cinema obsidian grid tile for a single directory or file entry (single D-Pad stop: OK Open, Hold OK Menu)
@Composable
private fun CinemaFileGridCard(
    entry: FileEntryUi,
    palette: NexusPalette,
    modifier: Modifier = Modifier,
    onFocused: () -> Unit,
    onOpen: () -> Unit,
    onOpenMenu: () -> Unit
) {
    val metrics = LocalNexusMetrics.current
    val isVideo = !entry.isDirectory && entry.extension in videoExtensions
    val isApk = !entry.isDirectory && entry.extension == "apk"
    val iconType = when {
        entry.isDirectory -> "FOLDER"
        isVideo -> "VIDEO"
        isApk -> "APK"
        else -> "FILE"
    }
    val tint = when {
        entry.isDirectory -> palette.accent
        isVideo -> palette.secondary
        isApk -> Color(0xFF4ADE80)
        else -> palette.textSecondary
    }
    val badgeLabel = when {
        entry.isDirectory -> "FOLDER"
        isVideo -> entry.extension.uppercase()
        isApk -> "APK"
        else -> entry.extension.uppercase().ifBlank { "FILE" }
    }

    val isOpenTile = tv.shree.nexus.ui.components.LocalAppUiStyle.current != tv.shree.nexus.model.AppUiStyleMode.CINEMA_CLASSIC
    Column(
        modifier = modifier
            .fillMaxWidth()
            .height(metrics.scaledDp(104f))
            .tvGlassFocusable(
                palette = palette,
                cornerRadius = metrics.radiusLg,
                borderlessWhenIdle = isOpenTile,
                onFocusStateChanged = { if (it) onFocused() },
                onLongClick = onOpenMenu,
                onClick = onOpen
            )
            .padding(horizontal = if (isOpenTile) metrics.gapSm else metrics.gapMd, vertical = metrics.gapMd),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        // Borderless circular icon medallion & extension label
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(metrics.badgeSquareSize)
                    .clip(CircleShape)
                    .background(tint.copy(alpha = if (isOpenTile) 0.14f else 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                VectorIcon(iconType, tint, Modifier.size(metrics.iconMd))
            }
            Text(
                text = badgeLabel,
                color = tint,
                fontFamily = NexusMonoFont,
                fontSize = metrics.microSp,
                fontWeight = FontWeight.Bold,
                modifier = if (isOpenTile) {
                    Modifier.padding(horizontal = metrics.gapXs)
                } else {
                    Modifier
                        .clip(RoundedCornerShape(metrics.radiusPill))
                        .background(tint.copy(alpha = 0.14f))
                        .padding(horizontal = metrics.gapSm, vertical = metrics.gapXs / 2)
                }
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(metrics.gapXs / 2)) {
            Text(
                text = entry.name,
                color = palette.textPrimary,
                fontFamily = NexusDisplayFont,
                fontSize = metrics.bodySp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = if (entry.isDirectory) "Open directory" else formatFileSize(entry.sizeBytes),
                color = palette.textMuted,
                fontFamily = if (entry.isDirectory) null else NexusMonoFont,
                fontSize = metrics.captionSp,
                maxLines = 1
            )
        }
    }
}

// Cinema obsidian compact list row for a single directory or file entry (OK Open, Hold OK Menu)
@Composable
private fun CinemaFileListRow(
    entry: FileEntryUi,
    palette: NexusPalette,
    modifier: Modifier = Modifier,
    onFocused: () -> Unit,
    onOpen: () -> Unit,
    onOpenMenu: () -> Unit
) {
    val metrics = LocalNexusMetrics.current
    val isVideo = !entry.isDirectory && entry.extension in videoExtensions
    val isApk = !entry.isDirectory && entry.extension == "apk"
    val iconType = when {
        entry.isDirectory -> "FOLDER"
        isVideo -> "VIDEO"
        isApk -> "APK"
        else -> "FILE"
    }
    val tint = when {
        entry.isDirectory -> palette.accent
        isVideo -> palette.secondary
        isApk -> Color(0xFF4ADE80)
        else -> palette.textSecondary
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .tvGlassFocusable(
                palette = palette,
                cornerRadius = metrics.radiusLg,
                onFocusStateChanged = { if (it) onFocused() },
                onLongClick = onOpenMenu,
                onClick = onOpen
            )
            .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(metrics.gapMd)
    ) {
        // Soft circular medallion replacing boxed row icon stroke
        Box(
            modifier = Modifier
                .size(metrics.badgeSquareSize)
                .clip(CircleShape)
                .background(tint.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center
        ) {
            VectorIcon(iconType, tint, Modifier.size(metrics.iconMd))
        }
        Text(
            text = entry.name,
            color = palette.textPrimary,
            fontFamily = NexusDisplayFont,
            fontSize = metrics.bodySp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = if (entry.isDirectory) "FOLDER" else "${entry.extension.uppercase().ifBlank { "FILE" }}  •  ${formatFileSize(entry.sizeBytes)}",
            color = palette.textMuted,
            fontFamily = NexusMonoFont,
            fontSize = metrics.captionSp,
            fontWeight = FontWeight.Medium
        )
    }
}

// Delegate byte-size formatting to shared NexusFormatters helper
private fun formatFileSize(bytes: Long): String = NexusFormatters.formatBytes(bytes)
