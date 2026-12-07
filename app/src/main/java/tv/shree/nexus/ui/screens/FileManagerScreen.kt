package tv.shree.nexus.ui.screens

import android.content.Intent
import android.os.Environment
import android.os.StatFs
import android.widget.Toast
import androidx.compose.foundation.background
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import tv.shree.nexus.ui.components.NexusColors
import tv.shree.nexus.ui.components.VectorIcon
import tv.shree.nexus.ui.components.tvFocusable
import java.io.File

private val videoExtensions = setOf("mp4", "mkv", "avi", "webm", "mov", "m3u8", "ts")

@Composable
fun FileManagerScreen(
    accentColor: Color,
    hasStoragePermission: Boolean,
    onRequestStoragePermission: () -> Unit,
    onPlayVideo: (uri: String, title: String) -> Unit
) {
    val context = LocalContext.current
    val internalRoot = remember { Environment.getExternalStorageDirectory() }
    var currentDir by remember { mutableStateOf(internalRoot) }
    var selectedCategory by remember { mutableStateOf("ALL") } // ALL, VIDEOS, DOWNLOADS, APKS
    var isGridView by remember { mutableStateOf(false) }
    var refreshTrigger by remember { mutableIntStateOf(0) }
    var pendingDeleteFile by remember { mutableStateOf<File?>(null) }

    // Detect mounted USB / external storage drives alongside Internal Storage
    val storageRoots = remember(refreshTrigger) {
        buildList {
            add("Internal" to internalRoot)
            val storageParent = File("/storage")
            storageParent.listFiles()?.forEach { volume ->
                if (volume.isDirectory && volume.canRead() &&
                    volume.name != "emulated" && volume.name != "self"
                ) {
                    add("USB (${volume.name})" to volume)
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

    val files = remember(currentDir, selectedCategory, refreshTrigger) {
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
        }
        filtered
            .filter { !it.name.startsWith(".") }
            .sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))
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
                Toast.makeText(context, "Selected: ${file.name}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Storage Permission Banner if not granted
        if (!hasStoragePermission) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(accentColor.copy(alpha = 0.16f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Grant media/storage access to browse local folders and USB drives.",
                    color = NexusColors.TextPrimary,
                    fontSize = 12.sp,
                    modifier = Modifier.weight(1f)
                )
                Box(
                    modifier = Modifier
                        .tvFocusable(accentColor = accentColor, isSelected = true, cornerRadius = 8.dp) {
                            onRequestStoragePermission()
                        }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text("Grant Access", color = NexusColors.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        // Storage Dashboard Card + Drive Selector (Internal + USB)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(NexusColors.BgCard, RoundedCornerShape(10.dp))
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(storageRoots) { (label, rootFile) ->
                        val active = currentDir.absolutePath.startsWith(rootFile.absolutePath)
                        Row(
                            modifier = Modifier
                                .tvFocusable(
                                    accentColor = accentColor,
                                    isSelected = active,
                                    cornerRadius = 8.dp
                                ) {
                                    selectedCategory = "ALL"
                                    currentDir = rootFile
                                }
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            VectorIcon(if (label.startsWith("USB")) "USB" else "FOLDER", accentColor, Modifier.size(14.dp))
                            Text(label, color = NexusColors.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
                Text(
                    text = "%.1f GB / %.1f GB".format(storageStats.first, storageStats.second),
                    color = accentColor,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
            LinearProgressIndicator(
                progress = { storageStats.third },
                color = accentColor,
                trackColor = NexusColors.BgRoot,
                modifier = Modifier.fillMaxWidth().height(5.dp)
            )
        }

        // Category Filter & View Mode Bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            listOf("ALL" to "All Files", "VIDEOS" to "Videos", "DOWNLOADS" to "Downloads", "APKS" to "APKs").forEach { (key, label) ->
                Box(
                    modifier = Modifier
                        .tvFocusable(
                            accentColor = accentColor,
                            isSelected = selectedCategory == key,
                            cornerRadius = 8.dp
                        ) { selectedCategory = key }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = label,
                        color = if (selectedCategory == key) accentColor else NexusColors.TextPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            Box(
                modifier = Modifier
                    .tvFocusable(accentColor = accentColor, cornerRadius = 8.dp) {
                        isGridView = !isGridView
                    }
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Text(
                    text = if (isGridView) "List View" else "Grid View",
                    color = accentColor,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        // Breadcrumb Navigation Bar
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val canGoUp = selectedCategory != "DOWNLOADS" &&
                currentDir.parentFile != null &&
                currentDir.absolutePath != internalRoot.absolutePath
            if (canGoUp) {
                Row(
                    modifier = Modifier
                        .tvFocusable(accentColor = accentColor, cornerRadius = 7.dp) {
                            currentDir.parentFile?.let { currentDir = it }
                        }
                        .padding(horizontal = 9.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    VectorIcon("BACK", accentColor, Modifier.size(13.dp))
                    Text("Up", color = accentColor, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
            Text(
                text = if (selectedCategory == "DOWNLOADS") "Downloads" else currentDir.absolutePath,
                color = NexusColors.TextMuted,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        // Safe Delete Confirmation Banner
        pendingDeleteFile?.let { fileToDelete ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(NexusColors.DangerAccent.copy(alpha = 0.16f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Delete '${fileToDelete.name}'?",
                    color = NexusColors.TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        modifier = Modifier
                            .tvFocusable(accentColor = NexusColors.TextSecondary, cornerRadius = 7.dp) {
                                pendingDeleteFile = null
                            }
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Text("Cancel", color = NexusColors.TextPrimary, fontSize = 12.sp)
                    }
                    Box(
                        modifier = Modifier
                            .tvFocusable(
                                accentColor = NexusColors.DangerAccent,
                                isSelected = true,
                                cornerRadius = 7.dp
                            ) {
                                fileToDelete.delete()
                                pendingDeleteFile = null
                                refreshTrigger++
                            }
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Text("Delete", color = NexusColors.DangerAccent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // File List / Grid
        if (files.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(NexusColors.BgCard, RoundedCornerShape(10.dp))
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Text("This folder is empty.", color = NexusColors.TextSecondary, fontSize = 13.sp)
            }
        } else if (isGridView) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(files, key = { it.absolutePath }) { file ->
                    FileItemCard(
                        file = file,
                        accentColor = accentColor,
                        onOpen = { openFile(file) },
                        onRequestDelete = { pendingDeleteFile = file }
                    )
                }
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(files, key = { it.absolutePath }) { file ->
                    FileItemCard(
                        file = file,
                        accentColor = accentColor,
                        onOpen = { openFile(file) },
                        onRequestDelete = { pendingDeleteFile = file }
                    )
                }
            }
        }
    }
}

@Composable
private fun FileItemCard(
    file: File,
    accentColor: Color,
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
    val iconTint = when {
        file.isDirectory -> accentColor
        isVideo -> NexusColors.CyanAccent
        isApk -> NexusColors.GreenAccent
        else -> NexusColors.TextSecondary
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .tvFocusable(accentColor = accentColor, cornerRadius = 9.dp, onClick = onOpen)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        VectorIcon(iconType, iconTint, Modifier.size(20.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = file.name,
                color = if (file.isDirectory) accentColor else NexusColors.TextPrimary,
                fontSize = 13.sp,
                fontWeight = if (file.isDirectory) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!file.isDirectory) {
                Text(
                    text = formatFileSize(file.length()),
                    color = NexusColors.TextMuted,
                    fontSize = 11.sp
                )
            }
        }
        if (!file.isDirectory) {
            Box(
                modifier = Modifier
                    .tvFocusable(accentColor = NexusColors.DangerAccent, cornerRadius = 6.dp) {
                        onRequestDelete()
                    }
                    .padding(6.dp)
            ) {
                VectorIcon("TRASH", NexusColors.DangerAccent, Modifier.size(14.dp))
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
