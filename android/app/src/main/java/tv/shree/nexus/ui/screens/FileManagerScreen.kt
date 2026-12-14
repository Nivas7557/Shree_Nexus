package tv.shree.nexus.ui.screens

import android.content.Intent
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import tv.shree.nexus.ui.components.NexusPalette
import tv.shree.nexus.ui.components.TvActionMenuItem
import tv.shree.nexus.ui.components.TvChannelRowSpec
import tv.shree.nexus.ui.components.TvConfirmDeleteDialog
import tv.shree.nexus.ui.components.TvItemActionMenuDialog
import tv.shree.nexus.ui.components.TvItemInfoDialog
import tv.shree.nexus.ui.components.TvRenameItemDialog
import tv.shree.nexus.ui.components.TvWorkspaceEntryFocusEffect
import tv.shree.nexus.ui.components.VectorIcon
import tv.shree.nexus.ui.components.rememberTvChannelController
import tv.shree.nexus.ui.components.tvChannelNode
import tv.shree.nexus.ui.components.tvGlassFocusable
import tv.shree.nexus.ui.components.tvLazyFocusMemory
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
    val channel = rememberTvChannelController()
    val driveRowState = rememberLazyListState()
    val fileGridState = rememberLazyGridState()
    val fileListState = rememberLazyListState()

    TvWorkspaceEntryFocusEffect(
        controller = channel,
        isScreenActive = isScreenActive,
        enabled = !hasActiveDialog
    )

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val padH = (maxWidth * 0.024f).coerceIn(12.dp, 22.dp)
        val padV = (maxHeight * 0.026f).coerceIn(10.dp, 18.dp)
        val isWideHeader = maxWidth >= 660.dp
        val gridCols = when {
            maxWidth >= 860.dp -> 4
            maxWidth >= 520.dp -> 3
            else -> 2
        }
        val needsAllFilesGrant = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !hasAllFilesAccess
        val canGoUp = selectedCategory != "DOWNLOADS" &&
            currentDir.parentFile != null &&
            currentDir.absolutePath != internalRoot.absolutePath

        // Register all File Manager logical rows with lazy scroll-ahead for instant 1-press navigation
        SideEffect {
            val specs = mutableListOf<TvChannelRowSpec>()
            if (storageRoots.isNotEmpty()) {
                specs += TvChannelRowSpec(
                    rowId = 0,
                    itemCount = storageRoots.size,
                    sectionGroup = 0,
                    scrollToItem = { col ->
                        if (driveRowState.layoutInfo.visibleItemsInfo.none { it.index == col }) {
                            driveRowState.scrollToItem(col.coerceIn(0, storageRoots.lastIndex))
                        }
                    }
                )
            }
            val permBtnCount = (if (needsAllFilesGrant) 1 else 0) + (if (!hasStoragePermission) 1 else 0)
            if (permBtnCount > 0) {
                specs += TvChannelRowSpec(rowId = 5, itemCount = permBtnCount, sectionGroup = 5)
            }
            val filterStripCount = (if (canGoUp) 1 else 0) + 4 + 2 // Up + 4 filters + Sort + Grid/List
            specs += TvChannelRowSpec(rowId = 10, itemCount = filterStripCount, sectionGroup = 10)
            if (!isLoading && files.isNotEmpty()) {
                if (isGridView) {
                    val rowCount = (files.size + gridCols - 1) / gridCols
                    for (r in 0 until rowCount) {
                        val itemsInRow = minOf(gridCols, files.size - r * gridCols)
                        specs += TvChannelRowSpec(rowId = 100 + r, itemCount = itemsInRow, sectionGroup = 100)
                    }
                } else {
                    files.forEachIndexed { idx, _ ->
                        specs += TvChannelRowSpec(rowId = 100 + idx, itemCount = 1, sectionGroup = 100)
                    }
                }
            }
            channel.setRowSpecs(
                specs = specs,
                onScrollToRow = { targetRowId, targetCol ->
                    if (targetRowId >= 100 && files.isNotEmpty()) {
                        if (isGridView) {
                            val idx = ((targetRowId - 100) * gridCols + targetCol).coerceIn(0, files.lastIndex)
                            if (fileGridState.layoutInfo.visibleItemsInfo.none { it.index == idx }) {
                                fileGridState.scrollToItem(idx)
                            }
                        } else {
                            val idx = (targetRowId - 100).coerceIn(0, files.lastIndex)
                            if (fileListState.layoutInfo.visibleItemsInfo.none { it.index == idx }) {
                                fileListState.scrollToItem(idx)
                            }
                        }
                    }
                }
            )
        }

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
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // 1. Unified Cinema Top Command Bar: Title + Drives + Live Storage & RAM Telemetry
            CinemaCommandBar(palette = palette) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .background(palette.accent.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center
                    ) {
                        VectorIcon("FOLDER", palette.accent, Modifier.size(16.dp))
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
                        Text(
                            text = "Files",
                            color = palette.textPrimary,
                            fontSize = 15.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                        Text(
                            text = "${files.size} items",
                            color = palette.textMuted,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }

                // Drive Switcher Pills
                LazyRow(
                    state = driveRowState,
                    modifier = Modifier
                        .weight(1f)
                        .tvLazyFocusMemory(),
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    itemsIndexed(storageRoots, key = { _, (_, f) -> f.absolutePath }) { driveIdx, (label, rootFile) ->
                        val active = currentDir.absolutePath.startsWith(rootFile.absolutePath)
                        Row(
                            modifier = Modifier
                                .tvChannelNode(channel, rowId = 0, colIndex = driveIdx)
                                .tvGlassFocusable(
                                    palette = palette,
                                    isSelected = active,
                                    cornerRadius = 10.dp,
                                    borderlessWhenIdle = !active
                                ) {
                                    selectedCategory = "ALL"
                                    currentDir = rootFile
                                }
                                .padding(horizontal = 11.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            VectorIcon(if (label.startsWith("USB")) "USB" else "FOLDER", if (active) palette.accent else palette.textSecondary, Modifier.size(13.dp))
                            Text(
                                text = label,
                                color = if (active) palette.accent else palette.textPrimary,
                                fontSize = 11.5.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
                            )
                        }
                    }
                }

                if (isWideHeader) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CinemaTelemetryPill(
                            label = activeVolumeLabel,
                            value = storageVal,
                            accentColor = palette.accent,
                            palette = palette,
                            progress = storageStats.third,
                            modifier = Modifier.width(138.dp)
                        )
                        CinemaTelemetryPill(
                            label = "RAM",
                            value = ramVal,
                            accentColor = ramColor,
                            palette = palette,
                            progress = mem?.ramUsedRatio ?: 0f,
                            modifier = Modifier.width(130.dp)
                        )
                    }
                }
            }

            // Storage permission banner (shown cleanly only when needed)
            if (!hasStoragePermission || needsAllFilesGrant) {
                var permCol = 0
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(palette.accent.copy(alpha = 0.13f))
                        .border(0.8.dp, palette.accent.copy(alpha = 0.40f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (!hasStoragePermission) {
                            "Allow storage access to browse folders, play videos, and manage files."
                        } else {
                            "Enable All Files Access to rename and delete files across internal & USB storage."
                        },
                        color = palette.textPrimary,
                        fontSize = 11.5.sp,
                        modifier = Modifier.weight(1f)
                    )
                    if (needsAllFilesGrant) {
                        Box(
                            modifier = Modifier
                                .tvChannelNode(channel, rowId = 5, colIndex = permCol++)
                                .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = 9.dp) {
                                    onRequestAllFilesAccess()
                                }
                                .padding(horizontal = 13.dp, vertical = 6.dp)
                        ) {
                            Text("All Files Access", color = palette.accent, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    if (!hasStoragePermission) {
                        Box(
                            modifier = Modifier
                                .tvChannelNode(channel, rowId = 5, colIndex = permCol++)
                                .tvGlassFocusable(palette = palette, isSelected = !needsAllFilesGrant, cornerRadius = 9.dp) {
                                    onRequestStoragePermission()
                                }
                                .padding(horizontal = 13.dp, vertical = 6.dp)
                        ) {
                            Text("Allow Access", color = palette.textPrimary, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            // 2. Slim Filter, Breadcrumb, Sort & View Strip
            var filterCol = 0
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                if (canGoUp) {
                    Row(
                        modifier = Modifier
                            .tvChannelNode(channel, rowId = 10, colIndex = filterCol++)
                            .tvGlassFocusable(palette = palette, cornerRadius = 9.dp) {
                                currentDir.parentFile?.let { currentDir = it }
                            }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        VectorIcon("BACK", palette.accent, Modifier.size(13.dp))
                        Text("Up", color = palette.accent, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                    }
                }

                listOf("ALL" to "All", "VIDEOS" to "Videos", "DOWNLOADS" to "Downloads", "APKS" to "APKs").forEach { (key, label) ->
                    val isActive = selectedCategory == key
                    Box(
                        modifier = Modifier
                            .tvChannelNode(channel, rowId = 10, colIndex = filterCol++)
                            .tvGlassFocusable(
                                palette = palette,
                                isSelected = isActive,
                                cornerRadius = 9.dp,
                                borderlessWhenIdle = !isActive
                            ) { selectedCategory = key }
                            .padding(horizontal = 11.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = label,
                            color = if (isActive) palette.accent else palette.textSecondary,
                            fontSize = 11.5.sp,
                            fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium
                        )
                    }
                }

                // Inline Breadcrumb Pill
                Text(
                    text = if (selectedCategory == "DOWNLOADS") {
                        "Internal › Downloads"
                    } else {
                        currentDir.absolutePath.replace(internalRoot.absolutePath, "Internal").replace("/", " › ")
                    },
                    color = palette.textMuted,
                    fontSize = 10.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 6.dp)
                )

                Box(
                    modifier = Modifier
                        .tvChannelNode(channel, rowId = 10, colIndex = filterCol++)
                        .tvGlassFocusable(palette = palette, cornerRadius = 9.dp, borderlessWhenIdle = true) {
                            val all = FileSortMode.entries
                            sortMode = all[(all.indexOf(sortMode) + 1) % all.size]
                        }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Text("Sort: ${sortMode.label}", color = palette.textSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }

                Box(
                    modifier = Modifier
                        .tvChannelNode(channel, rowId = 10, colIndex = filterCol++)
                        .tvGlassFocusable(palette = palette, cornerRadius = 9.dp) {
                            isGridView = !isGridView
                        }
                        .padding(7.dp)
                ) {
                    VectorIcon(if (isGridView) "LIST" else "GRID", palette.accent, Modifier.size(15.dp))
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
                            cardHeight = 96.dp,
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
                        Crossfade(
                            targetState = isGridView,
                            animationSpec = tween(durationMillis = 150),
                            label = "fm_view_crossfade"
                        ) { gridMode ->
                            if (gridMode) {
                                LazyVerticalGrid(
                                    state = fileGridState,
                                    columns = GridCells.Fixed(gridCols),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 18.dp),
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .tvLazyFocusMemory()
                                ) {
                                    itemsIndexed(files, key = { _, entry -> "fm_grid_${entry.path}" }) { fileIdx, entry ->
                                        val r = fileIdx / gridCols.coerceAtLeast(1)
                                        val c = fileIdx % gridCols.coerceAtLeast(1)
                                        CinemaFileGridCard(
                                            entry = entry,
                                            palette = palette,
                                            modifier = Modifier.tvChannelNode(channel, rowId = 100 + r, colIndex = c),
                                            onFocused = { focusedEntry = entry },
                                            onOpen = { openEntry(entry) },
                                            onOpenMenu = { actionMenuEntry = entry }
                                        )
                                    }
                                }
                            } else {
                                LazyColumn(
                                    state = fileListState,
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 18.dp),
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .tvLazyFocusMemory()
                                ) {
                                    itemsIndexed(files, key = { _, entry -> "fm_list_${entry.path}" }) { fileIdx, entry ->
                                        CinemaFileListRow(
                                            entry = entry,
                                            palette = palette,
                                            modifier = Modifier.tvChannelNode(channel, rowId = 100 + fileIdx, colIndex = 0),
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
            }

            // 4. Fixed-Height Live Focused Item Inspector Strip (zero layout shift on focus change)
            val inspected = focusedEntry
            val inspectedDate = remember(inspected?.lastModified) {
                val ts = inspected?.lastModified ?: 0L
                if (ts > 0L) fileModifiedFormatter.get()?.format(Date(ts)).orEmpty() else ""
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(palette.cardSurfaceBase.copy(alpha = 0.86f))
                    .border(0.75.dp, palette.glassHairline, RoundedCornerShape(10.dp))
                    .padding(horizontal = 12.dp),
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
                    fontSize = 10.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(end = 12.dp)
                )
                Text(
                    text = "OK Open  •  Hold OK Menu  •  Back Up",
                    color = palette.accent,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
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

    Column(
        modifier = modifier
            .fillMaxWidth()
            .height(104.dp)
            .tvGlassFocusable(
                palette = palette,
                cornerRadius = 14.dp,
                onFocusStateChanged = { if (it) onFocused() },
                onLongClick = onOpenMenu,
                onClick = onOpen
            )
            .padding(12.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(tint.copy(alpha = 0.16f))
                    .border(0.8.dp, tint.copy(alpha = 0.40f), RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center
            ) {
                VectorIcon(iconType, tint, Modifier.size(18.dp))
            }
            Text(
                text = badgeLabel,
                color = tint,
                fontSize = 9.sp,
                fontWeight = FontWeight.ExtraBold,
                modifier = Modifier
                    .clip(RoundedCornerShape(5.dp))
                    .background(tint.copy(alpha = 0.14f))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = entry.name,
                color = palette.textPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = if (entry.isDirectory) "Open directory" else formatFileSize(entry.sizeBytes),
                color = palette.textMuted,
                fontSize = 10.sp,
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
                cornerRadius = 11.dp,
                onFocusStateChanged = { if (it) onFocused() },
                onLongClick = onOpenMenu,
                onClick = onOpen
            )
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(tint.copy(alpha = 0.16f))
                .border(0.75.dp, tint.copy(alpha = 0.36f), RoundedCornerShape(9.dp)),
            contentAlignment = Alignment.Center
        ) {
            VectorIcon(iconType, tint, Modifier.size(16.dp))
        }
        Text(
            text = entry.name,
            color = palette.textPrimary,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = if (entry.isDirectory) "FOLDER" else "${entry.extension.uppercase().ifBlank { "FILE" }}  •  ${formatFileSize(entry.sizeBytes)}",
            color = palette.textMuted,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.Medium
        )
    }
}

// Delegate byte-size formatting to shared NexusFormatters helper
private fun formatFileSize(bytes: Long): String = NexusFormatters.formatBytes(bytes)
