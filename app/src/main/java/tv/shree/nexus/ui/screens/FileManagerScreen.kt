package tv.shree.nexus.ui.screens

import android.content.Intent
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
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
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
import tv.shree.nexus.ui.components.NexusPalette
import tv.shree.nexus.ui.components.VectorIcon
import tv.shree.nexus.ui.components.tvGlassFocusable
import java.io.File

private val videoExtensions = setOf("mp4", "mkv", "avi", "webm", "mov", "m3u8", "ts")

private enum class FileSortMode(val label: String) {
    NAME("Name"),
    SIZE("Size"),
    DATE("Newest")
}

@Composable
fun FileManagerScreen(
    palette: NexusPalette,
    hasStoragePermission: Boolean,
    onRequestStoragePermission: () -> Unit,
    onPlayVideo: (uri: String, title: String) -> Unit
) {
    val context = LocalContext.current
    val internalRoot = remember { Environment.getExternalStorageDirectory() }
    var currentDir by remember { mutableStateOf(internalRoot) }
    var selectedCategory by remember { mutableStateOf("ALL") }
    var sortMode by remember { mutableStateOf(FileSortMode.NAME) }
    var isGridView by remember { mutableStateOf(true) }
    var refreshTrigger by remember { mutableIntStateOf(0) }
    var pendingDeleteFile by remember { mutableStateOf<File?>(null) }

    // Dynamically discover Internal + mounted USB/SD storage volumes
    val storageRoots = remember(refreshTrigger) {
        buildList {
            add("Internal" to internalRoot)
            val storageParent = File("/storage")
            storageParent.listFiles()?.forEach { volume ->
                if (volume.isDirectory && volume.canRead() &&
                    volume.name != "emulated" && volume.name != "self"
                ) {
                    add("USB ${volume.name}" to volume)
                }
            }
        }
    }

    val storageStats = remember(currentDir, refreshTrigger) {
        runCatching {
            val stat = StatFs(currentDir.path)
            val totalGb = (stat.blockCountLong * stat.blockSizeLong) / (1024f * 1024f * 1024f)
            val freeGb = (stat.availableBlocksLong * stat.blockSizeLong) / (1024f * 1024f * 1024f)
            val usedGb = (totalGb - freeGb).coerceAtLeast(0f)
            val ratio = if (totalGb > 0f) (usedGb / totalGb).coerceIn(0f, 1f) else 0f
            Triple(usedGb, totalGb, ratio)
        }.getOrDefault(Triple(0f, 0f, 0f))
    }

    val files = remember(currentDir, selectedCategory, sortMode, refreshTrigger) {
        val targetDir = if (selectedCategory == "DOWNLOADS") {
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        } else {
            currentDir
        }
        val raw = runCatching { targetDir.listFiles()?.toList() }.getOrNull() ?: emptyList()
        val filtered = when (selectedCategory) {
            "VIDEOS" -> raw.filter { it.isDirectory || it.extension.lowercase() in videoExtensions }
            "APKS" -> raw.filter { it.isDirectory || it.extension.lowercase() == "apk" }
            else -> raw
        }.filter { !it.name.startsWith(".") }

        when (sortMode) {
            FileSortMode.NAME -> filtered.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))
            FileSortMode.SIZE -> filtered.sortedWith(compareBy({ !it.isDirectory }, { -it.length() }))
            FileSortMode.DATE -> filtered.sortedWith(compareBy({ !it.isDirectory }, { -it.lastModified() }))
        }
    }

    fun openFile(file: File) {
        when {
            file.isDirectory -> {
                selectedCategory = "ALL"
                currentDir = file
            }
            file.extension.lowercase() in videoExtensions -> {
                onPlayVideo(file.toURI().toString(), file.name)
            }
            file.extension.lowercase() == "apk" -> {
                runCatching {
                    val apkUri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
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
                Toast.makeText(context, "${file.name} (${formatFileSize(file.length())})", Toast.LENGTH_SHORT).show()
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Clean Top Header: Title + Dynamic Storage Volumes + Inline Storage Gauge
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
                    fontSize = 21.sp,
                    fontWeight = FontWeight.Bold
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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

            // Compact Glossy Storage Usage Pill
            Column(
                modifier = Modifier.width(170.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                horizontalAlignment = Alignment.End
            ) {
                Text(
                    text = "%.1f / %.1f GB".format(storageStats.first, storageStats.second),
                    color = palette.textSecondary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium
                )
                LinearProgressIndicator(
                    progress = { storageStats.third },
                    color = palette.accent,
                    trackColor = Color(0x22FFFFFF),
                    modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp))
                )
            }
        }

        // Storage Permission Callout if needed
        if (!hasStoragePermission) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(palette.accent.copy(alpha = 0.14f))
                    .border(0.75.dp, palette.accent.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Allow storage access to browse folders, videos, and USB drives.",
                    color = palette.textPrimary,
                    fontSize = 12.sp,
                    modifier = Modifier.weight(1f)
                )
                Box(
                    modifier = Modifier
                        .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = 8.dp) {
                            onRequestStoragePermission()
                        }
                        .padding(horizontal = 14.dp, vertical = 6.dp)
                ) {
                    Text("Allow Access", color = palette.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        // 2. Slim Filter, Breadcrumb, Sort & View Controls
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

            listOf("ALL" to "All", "VIDEOS" to "Videos", "DOWNLOADS" to "Downloads", "APKS" to "APKs").forEach { (key, label) ->
                Box(
                    modifier = Modifier
                        .tvGlassFocusable(
                            palette = palette,
                            isSelected = selectedCategory == key,
                            cornerRadius = 9.dp,
                            borderlessWhenIdle = true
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

            // Dynamic Sort Switcher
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

            // Grid / List Toggle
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

        // Clean Path Indicator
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

        // Safe Delete Confirmation Pill
        pendingDeleteFile?.let { target ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(palette.danger.copy(alpha = 0.16f))
                    .border(0.75.dp, palette.danger.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Delete '${target.name}'?",
                    color = palette.textPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        modifier = Modifier
                            .tvGlassFocusable(palette = palette, cornerRadius = 8.dp) { pendingDeleteFile = null }
                            .padding(horizontal = 12.dp, vertical = 5.dp)
                    ) {
                        Text("Cancel", color = palette.textPrimary, fontSize = 12.sp)
                    }
                    Box(
                        modifier = Modifier
                            .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = 8.dp) {
                                target.delete()
                                pendingDeleteFile = null
                                refreshTrigger++
                            }
                            .padding(horizontal = 12.dp, vertical = 5.dp)
                    ) {
                        Text("Delete", color = palette.danger, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // 3. Airy Glossy Grid / Clean Hairline List
        if (files.isEmpty()) {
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
                columns = GridCells.Adaptive(minSize = 190.dp),
                horizontalArrangement = Arrangement.spacedBy(11.dp),
                verticalArrangement = Arrangement.spacedBy(11.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(files, key = { it.absolutePath }) { file ->
                    GlossyFileGridCard(
                        file = file,
                        palette = palette,
                        onOpen = { openFile(file) },
                        onRequestDelete = { pendingDeleteFile = file }
                    )
                }
            }
        } else {
            LazyColumn(modifier = Modifier.fillMaxSize()) {
                items(files, key = { it.absolutePath }) { file ->
                    GlossyFileListRow(
                        file = file,
                        palette = palette,
                        onOpen = { openFile(file) },
                        onRequestDelete = { pendingDeleteFile = file }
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

@Composable
private fun GlossyFileGridCard(
    file: File,
    palette: NexusPalette,
    onOpen: () -> Unit,
    onRequestDelete: () -> Unit
) {
    val isVideo = !file.isDirectory && file.extension.lowercase() in videoExtensions
    val isApk = !file.isDirectory && file.extension.lowercase() == "apk"
    val iconType = when {
        file.isDirectory -> "FOLDER"
        isVideo -> "VIDEO"
        isApk -> "APK"
        else -> "FILE"
    }
    val tint = when {
        file.isDirectory -> palette.accent
        isVideo -> palette.secondary
        isApk -> Color(0xFF81C784)
        else -> palette.textSecondary
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .tvGlassFocusable(palette = palette, cornerRadius = 14.dp, onClick = onOpen)
            .padding(13.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(tint.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                VectorIcon(iconType, tint, Modifier.size(19.dp))
            }

            if (!file.isDirectory) {
                Box(
                    modifier = Modifier
                        .tvGlassFocusable(palette = palette, cornerRadius = 7.dp, borderlessWhenIdle = true) {
                            onRequestDelete()
                        }
                        .padding(6.dp)
                ) {
                    VectorIcon("TRASH", palette.textMuted, Modifier.size(13.dp))
                }
            } else {
                Text(
                    text = "${file.list()?.size ?: 0}",
                    color = palette.textMuted,
                    fontSize = 11.sp
                )
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = file.name,
                color = palette.textPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = if (file.isDirectory) "Folder" else "${file.extension.uppercase().ifBlank { "FILE" }}  •  ${formatFileSize(file.length())}",
                color = palette.textMuted,
                fontSize = 10.sp,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun GlossyFileListRow(
    file: File,
    palette: NexusPalette,
    onOpen: () -> Unit,
    onRequestDelete: () -> Unit
) {
    val isVideo = !file.isDirectory && file.extension.lowercase() in videoExtensions
    val isApk = !file.isDirectory && file.extension.lowercase() == "apk"
    val iconType = when {
        file.isDirectory -> "FOLDER"
        isVideo -> "VIDEO"
        isApk -> "APK"
        else -> "FILE"
    }
    val tint = when {
        file.isDirectory -> palette.accent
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
                scaleOnFocus = 1.01f,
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
            text = file.name,
            color = palette.textPrimary,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = if (file.isDirectory) "${file.list()?.size ?: 0} items" else formatFileSize(file.length()),
            color = palette.textMuted,
            fontSize = 11.sp
        )
        if (!file.isDirectory) {
            Box(
                modifier = Modifier
                    .tvGlassFocusable(palette = palette, cornerRadius = 7.dp, borderlessWhenIdle = true) {
                        onRequestDelete()
                    }
                    .padding(6.dp)
            ) {
                VectorIcon("TRASH", palette.danger.copy(alpha = 0.8f), Modifier.size(14.dp))
            }
        }
    }
}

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
