package tv.shree.nexus.ui.screens

import android.content.Intent
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.activity.compose.BackHandler
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import tv.shree.nexus.engine.StorageHygieneEngine
import tv.shree.nexus.engine.SystemMemorySnapshot
import tv.shree.nexus.ui.components.LocalNexusMetrics
import tv.shree.nexus.ui.components.NexusPalette
import tv.shree.nexus.ui.components.TvActionMenuItem
import tv.shree.nexus.ui.components.TvConfirmDeleteDialog
import tv.shree.nexus.ui.components.TvItemActionMenuDialog
import tv.shree.nexus.ui.components.TvItemInfoDialog
import tv.shree.nexus.ui.components.TvRenameItemDialog
import tv.shree.nexus.ui.components.VectorIcon
import tv.shree.nexus.ui.components.tvGlassFocusable
import tv.shree.nexus.ui.components.tvLazyFocusMemory
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// Supported local video extensions routed directly into the unified Video Player
private val videoExtensions = setOf("mp4", "mkv", "avi", "webm", "mov", "m3u8", "ts")

// Reused thread-local date formatter for File Info dialogs (avoids repeated allocations)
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

// 100% Async Glossy File Manager — ZERO disk I/O on Main UI thread for instant screen transitions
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

    // Async folder listing + sorting strictly off Main thread (instant restore from session cache on tab switch!)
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

    // Responsive percentage-scaled workspace layout (adapts cleanly across phones, tablets, and Android TVs)
    val metrics = LocalNexusMetrics.current
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val padH = (maxWidth * 0.028f).coerceIn(12.dp, 24.dp)
        val padV = (maxHeight * 0.032f).coerceIn(10.dp, 20.dp)
        val storageBarWidth = (maxWidth * 0.24f).coerceIn(120.dp, 210.dp)
        val isWideHeader = maxWidth >= 620.dp
        val gridCols = when {
            maxWidth >= 820.dp -> 4
            maxWidth >= 500.dp -> 3
            else -> 2
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = padH, vertical = padV),
            verticalArrangement = Arrangement.spacedBy(metrics.gapMd)
        ) {
            // 1. Clean Top Header: Title + Dynamic Storage Volumes + Inline Storage & RAM Gauges
            val activeVolumeLabel = if (currentDir.absolutePath.startsWith(internalRoot.absolutePath)) "Storage" else "Drive"
            val mem = systemMemory
            val ramColor = if ((mem?.ramUsedRatio ?: 0f) > 0.85f) palette.danger else palette.secondary
            val ramReadout = if (mem != null && mem.totalRamBytes > 0L) {
                val usedGb = mem.usedRamBytes / (1024f * 1024f * 1024f)
                val totalGb = mem.totalRamBytes / (1024f * 1024f * 1024f)
                "RAM  %.1f / %.1f GB".format(usedGb, totalGb)
            } else {
                "RAM  ..."
            }
            val storageReadout = "$activeVolumeLabel  %.1f / %.1f GB".format(storageStats.first, storageStats.second)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = "Files",
                        color = palette.textPrimary,
                        fontSize = metrics.titleSp,
                        fontWeight = FontWeight.Bold
                    )
                    LazyRow(
                        modifier = Modifier.tvLazyFocusMemory(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(storageRoots) { (label, rootFile) ->
                            val active = currentDir.absolutePath.startsWith(rootFile.absolutePath)
                            Row(
                                modifier = Modifier
                                    .tvGlassFocusable(
                                        palette = palette,
                                        isSelected = active,
                                        cornerRadius = 10.dp
                                    ) {
                                        selectedCategory = "ALL"
                                        currentDir = rootFile
                                    }
                                    .padding(horizontal = 11.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                VectorIcon(if (label.startsWith("USB")) "USB" else "FOLDER", palette.accent, Modifier.size(14.dp))
                                Text(label, color = palette.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                }

                if (isWideHeader) {
                    val meterWidth = (storageBarWidth * 0.80f).coerceIn(124.dp, 168.dp)
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier.width(meterWidth),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            horizontalAlignment = Alignment.End
                        ) {
                            Text(
                                text = storageReadout,
                                color = palette.textSecondary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1
                            )
                            LinearProgressIndicator(
                                progress = { storageStats.third },
                                color = palette.accent,
                                trackColor = Color(0x22FFFFFF),
                                modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp))
                            )
                        }
                        Column(
                            modifier = Modifier.width(meterWidth),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            horizontalAlignment = Alignment.End
                        ) {
                            Text(
                                text = ramReadout,
                                color = palette.textSecondary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1
                            )
                            LinearProgressIndicator(
                                progress = { mem?.ramUsedRatio ?: 0f },
                                color = ramColor,
                                trackColor = Color(0x22FFFFFF),
                                modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp))
                            )
                        }
                    }
                }
            }

            if (!isWideHeader) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = storageReadout,
                            color = palette.textSecondary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1
                        )
                        LinearProgressIndicator(
                            progress = { storageStats.third },
                            color = palette.accent,
                            trackColor = Color(0x22FFFFFF),
                            modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp))
                        )
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = ramReadout,
                            color = palette.textSecondary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1
                        )
                        LinearProgressIndicator(
                            progress = { mem?.ramUsedRatio ?: 0f },
                            color = ramColor,
                            trackColor = Color(0x22FFFFFF),
                            modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp))
                        )
                    }
                }
            }

        val needsAllFilesGrant = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !hasAllFilesAccess
        if (!hasStoragePermission) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(palette.accent.copy(alpha = 0.14f))
                    .border(0.75.dp, palette.accent.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Allow storage access to browse folders, play videos, and delete or rename files.",
                    color = palette.textPrimary,
                    fontSize = 12.sp,
                    modifier = Modifier.weight(1f)
                )
                if (needsAllFilesGrant) {
                    Box(
                        modifier = Modifier
                            .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = 8.dp) {
                                onRequestAllFilesAccess()
                            }
                            .padding(horizontal = 14.dp, vertical = 6.dp)
                    ) {
                        Text("All Files Access", color = palette.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
                Box(
                    modifier = Modifier
                        .tvGlassFocusable(palette = palette, isSelected = !needsAllFilesGrant, cornerRadius = 8.dp) {
                            onRequestStoragePermission()
                        }
                        .padding(horizontal = 14.dp, vertical = 6.dp)
                ) {
                    Text("Allow Access", color = palette.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        } else if (needsAllFilesGrant) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(palette.accent.copy(alpha = 0.12f))
                    .border(0.75.dp, palette.accent.copy(alpha = 0.36f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 14.dp, vertical = 9.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Enable All Files Access to delete, rename, and manage files across internal & USB storage.",
                    color = palette.textPrimary,
                    fontSize = 12.sp,
                    modifier = Modifier.weight(1f)
                )
                Box(
                    modifier = Modifier
                        .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = 8.dp) {
                            onRequestAllFilesAccess()
                        }
                        .padding(horizontal = 14.dp, vertical = 6.dp)
                ) {
                    Text("Enable All Files Access", color = palette.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        // 2. Slim Filter, Up, Sort & View Controls
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val canGoUp = selectedCategory != "DOWNLOADS" &&
                currentDir.parentFile != null &&
                currentDir.absolutePath != internalRoot.absolutePath

            if (canGoUp) {
                Row(
                    modifier = Modifier
                        .tvGlassFocusable(palette = palette, cornerRadius = 9.dp) {
                            currentDir.parentFile?.let { currentDir = it }
                        }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    VectorIcon("BACK", palette.accent, Modifier.size(13.dp))
                    Text("Up", color = palette.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }

            listOf("ALL" to "All", "VIDEOS" to "Videos", "DOWNLOADS" to "Downloads", "APKS" to "APKs").forEachIndexed { idx, (key, label) ->
                Box(
                    modifier = Modifier
                        .tvGlassFocusable(
                            palette = palette,
                            isSelected = selectedCategory == key,
                            cornerRadius = 9.dp,
                            borderlessWhenIdle = false
                        ) { selectedCategory = key }
                        .padding(horizontal = 11.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = label,
                        color = if (selectedCategory == key) palette.accent else palette.textSecondary,
                        fontSize = 12.sp,
                        fontWeight = if (selectedCategory == key) FontWeight.SemiBold else FontWeight.Medium
                    )
                }
            }

            Spacer(Modifier.weight(1f))

            Box(
                modifier = Modifier
                    .tvGlassFocusable(palette = palette, cornerRadius = 9.dp, borderlessWhenIdle = true) {
                        val all = FileSortMode.entries
                        sortMode = all[(all.indexOf(sortMode) + 1) % all.size]
                    }
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Text("Sort: ${sortMode.label}", color = palette.textSecondary, fontSize = 11.sp, fontWeight = FontWeight.Medium)
            }

            Box(
                modifier = Modifier
                    .tvGlassFocusable(palette = palette, cornerRadius = 9.dp) {
                        isGridView = !isGridView
                    }
                    .padding(7.dp)
            ) {
                VectorIcon(if (isGridView) "LIST" else "GRID", palette.accent, Modifier.size(16.dp))
            }
        }

        Text(
            text = if (selectedCategory == "DOWNLOADS") {
                "Internal  ›  Downloads"
            } else {
                currentDir.absolutePath.replace(internalRoot.absolutePath, "Internal").replace("/", "  ›  ")
            },
            color = palette.textMuted,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        // 3. Airy Glossy Grid / Clean Hairline List (Zero UI-Thread Disk Calls!)
        if (isLoading && files.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(palette.glossyCardBrush(false, false))
                    .padding(28.dp),
                contentAlignment = Alignment.Center
            ) {
                Text("Loading folder...", color = palette.textSecondary, fontSize = 13.sp)
            }
        } else if (files.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(palette.glossyCardBrush(false, false))
                    .padding(28.dp),
                contentAlignment = Alignment.Center
            ) {
                Text("No items in this folder.", color = palette.textSecondary, fontSize = 13.sp)
            }
        } else if (isGridView) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(gridCols),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .tvLazyFocusMemory()
            ) {
                itemsIndexed(files, key = { _, entry -> "fm_grid_${entry.path}" }) { _, entry ->
                    GlossyFileGridCard(
                        entry = entry,
                        palette = palette,
                        onOpen = { openEntry(entry) },
                        onOpenMenu = { actionMenuEntry = entry }
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .tvLazyFocusMemory()
            ) {
                itemsIndexed(files, key = { _, entry -> "fm_list_${entry.path}" }) { _, entry ->
                    GlossyFileListRow(
                        entry = entry,
                        palette = palette,
                        onOpen = { openEntry(entry) },
                        onOpenMenu = { actionMenuEntry = entry }
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(0.5.dp)
                            .background(palette.glassHairline)
                    )
                }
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
                    // Perform filesystem rename on Dispatchers.IO to keep TV UI smooth and ANR-free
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
                // Run deleteRecursively() off the Main Thread so deleting large directories never triggers ANR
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

// Glossy grid tile for a single directory or file entry (single clean D-Pad stop: OK Open, Hold OK Menu)
@Composable
private fun GlossyFileGridCard(
    entry: FileEntryUi,
    palette: NexusPalette,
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
        isApk -> Color(0xFF81C784)
        else -> palette.textSecondary
    }

    val cardMetrics = LocalNexusMetrics.current

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .tvGlassFocusable(
                palette = palette,
                cornerRadius = 14.dp,
                onLongClick = onOpenMenu,
                onClick = onOpen
            )
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(10.dp))
                .border(0.85.dp, palette.glossyBorderBrush(false, false), RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center
        ) {
            VectorIcon(iconType, tint, Modifier.size(19.dp))
        }

        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = entry.name,
                color = palette.textPrimary,
                fontSize = cardMetrics.bodySp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = if (entry.isDirectory) "Folder" else "${entry.extension.uppercase().ifBlank { "FILE" }}  •  ${formatFileSize(entry.sizeBytes)}",
                color = palette.textMuted,
                fontSize = cardMetrics.microSp,
                maxLines = 1
            )
        }
    }
}

// Clean compact list row for a single directory or file entry (OK Open, Hold OK Rename/Info/Delete)
@Composable
private fun GlossyFileListRow(
    entry: FileEntryUi,
    palette: NexusPalette,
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
        isApk -> Color(0xFF81C784)
        else -> palette.textSecondary
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .tvGlassFocusable(
                palette = palette,
                cornerRadius = 10.dp,
                borderlessWhenIdle = true,
                onLongClick = onOpenMenu,
                onClick = onOpen
            )
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(tint.copy(alpha = 0.15f)),
            contentAlignment = Alignment.Center
        ) {
            VectorIcon(iconType, tint, Modifier.size(16.dp))
        }
        Text(
            text = entry.name,
            color = palette.textPrimary,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = if (entry.isDirectory) "Folder" else formatFileSize(entry.sizeBytes),
            color = palette.textMuted,
            fontSize = 11.sp
        )
    }
}

// Format raw byte size into human-readable B / KB / MB / GB string
private fun formatFileSize(bytes: Long): String {
    val kb = bytes / 1024.0
    val mb = kb / 1024.0
    val gb = mb / 1024.0
    return when {
        gb >= 1.0 -> "%.2f GB".format(gb)
        mb >= 1.0 -> "%.1f MB".format(mb)
        kb >= 1.0 -> "%.0f KB".format(kb)
        else -> "$bytes B"
    }
}
