package tv.shree.nexus.ui.screens

import android.os.Environment
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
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
    onPlayVideo: (String) -> Unit
) {
    var currentDir by remember { mutableStateOf(Environment.getExternalStorageDirectory()) }
    val files = remember(currentDir) {
        currentDir.listFiles()?.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() })) ?: emptyList()
    }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (currentDir.parentFile != null) {
                Text(
                    text = "⬅ Back",
                    color = accentColor,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clickable { currentDir = currentDir.parentFile!! }
                        .padding(end = 12.dp)
                )
            }
            Text(
                text = "Storage: ${currentDir.absolutePath}",
                color = Color.White,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(files) { file ->
                val isVideo = file.extension.lowercase() in listOf("mp4", "mkv", "avi", "webm")
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusable()
                        .background(Color(0xFF21262D), RoundedCornerShape(8.dp))
                        .clickable {
                            if (file.isDirectory) {
                                currentDir = file
                            } else if (isVideo) {
                                onPlayVideo(file.toURI().toString())
                            }
                        }
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = when {
                            file.isDirectory -> "📁"
                            isVideo -> "🎬"
                            else -> "📄"
                        },
                        fontSize = 20.sp
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = file.name,
                        color = if (file.isDirectory) accentColor else Color.White,
                        fontSize = 14.sp,
                        modifier = Modifier.weight(1f)
                    )
                    if (!file.isDirectory) {
                        Text(
                            text = "${file.length() / (1024 * 1024)} MB",
                            color = Color.Gray,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        }
    }
}
