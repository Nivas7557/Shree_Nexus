package tv.shree.nexus.ui.screens

import android.os.Environment
import android.os.StatFs
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File

@Composable
fun FileManagerScreen(
    accentColor: Color,
    onPlayVideo: (String, String) -> Unit
) {
    var currentDir by remember { mutableStateOf(Environment.getExternalStorageDirectory()) }
    var selectedCategory by remember { mutableStateOf("ALL") } // ALL, VIDEOS, APKS, DOWNLOADS
    var isGridView by remember { mutableStateOf(false) }
    var refreshTrigger by remember { mutableIntStateOf(0) }

    val storageStats = remember {
        val stat = StatFs(Environment.getExternalStorageDirectory().path)
        val totalGb = (stat.blockCountLong * stat.blockSizeLong) / (1024f * 1024f * 1024f)
        val freeGb = (stat.availableBlocksLong * stat.blockSizeLong) / (1024f * 1024f * 1024f)
        Triple(totalGb - freeGb, totalGb, ((totalGb - freeGb) / totalGb).coerceIn(0f, 1f))
    }

    val files = remember(currentDir, selectedCategory, refreshTrigger) {
        val targetDir = if (selectedCategory == "DOWNLOADS") {
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        } else currentDir

        val raw = targetDir.listFiles()?.toList() ?: emptyList()
        val filtered = when (selectedCategory) {
            "VIDEOS" -> raw.filter { it.isDirectory || it.extension.lowercase() in listOf("mp4", "mkv", "avi", "webm") }
            "APKS" -> raw.filter { it.isDirectory || it.extension.lowercase() == "apk" }
            else -> raw
        }
        filtered.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))
    }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // Storage Dashboard Card
        Column(modifier = Modifier.fillMaxWidth().background(Color(0xFF21262D), RoundedCornerShape(10.dp)).padding(12.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("💾 Internal Storage", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Text("%.1f GB / %.1f GB Used".format(storageStats.first, storageStats.second), color = accentColor, fontSize = 12.sp)
            }
            Spacer(Modifier.height(6.dp))
            LinearProgressIndicator(
                progress = { storageStats.third },
                color = accentColor,
                trackColor = Color(0xFF0D1117),
                modifier = Modifier.fillMaxWidth().height(6.dp)
            )
        }

        // Category & View Switcher Bar
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            listOf("ALL" to "📂 All", "VIDEOS" to "🎬 Videos", "DOWNLOADS" to "⬇ Downloads", "APKS" to "📦 APKs").forEach { (key, label) ->
                Text(label, color = if (selectedCategory == key) Color.Black else Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.focusable().background(if (selectedCategory == key) accentColor else Color(0xFF21262D), RoundedCornerShape(8.dp))
                        .clickable { selectedCategory = key }.padding(horizontal = 10.dp, vertical = 6.dp))
            }
            Spacer(Modifier.weight(1f))
            Text(if (isGridView) "☰ List" else "⊞ Grid", color = accentColor, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.clickable { isGridView = !isGridView }.padding(6.dp))
        }

        // Breadcrumb Path
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (currentDir.parentFile != null && selectedCategory != "DOWNLOADS") {
                Text("⬅ Up  ", color = accentColor, fontWeight = FontWeight.Bold, modifier = Modifier.clickable { currentDir = currentDir.parentFile!! })
            }
            Text(currentDir.absolutePath, color = Color.Gray, fontSize = 12.sp)
        }

        // File List / Grid
        if (isGridView) {
            LazyVerticalGrid(columns = GridCells.Fixed(3), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(files) { file -> FileItemCard(file, accentColor, onPlayVideo) { file.delete(); refreshTrigger++ } }
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(files) { file -> FileItemCard(file, accentColor, onPlayVideo) { file.delete(); refreshTrigger++ } }
            }
        }
    }
}

@Composable
private fun FileItemCard(file: File, accentColor: Color, onPlayVideo: (String, String) -> Unit, onDelete: () -> Unit) {
    val isVideo = file.extension.lowercase() in listOf("mp4", "mkv", "avi", "webm")
    Row(
        modifier = Modifier.fillMaxWidth().focusable().background(Color(0xFF1C2128), RoundedCornerShape(8.dp))
            .clickable {
                if (file.isDirectory) Unit // Handled via parent state in list
                else if (isVideo) onPlayVideo(file.toURI().toString(), file.name)
            }.padding(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(when { file.isDirectory -> "📁"; isVideo -> "🎬"; file.extension == "apk" -> "📦"; else -> "📄" }, fontSize = 18.sp)
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(file.name, color = if (file.isDirectory) accentColor else Color.White, fontSize = 13.sp, maxLines = 1)
            if (!file.isDirectory) Text("${file.length() / (1024 * 1024)} MB", color = Color.Gray, fontSize = 11.sp)
        }
        if (!file.isDirectory) {
            Text("🗑", fontSize = 14.sp, modifier = Modifier.clickable { onDelete() }.padding(4.dp))
        }
    }
}
