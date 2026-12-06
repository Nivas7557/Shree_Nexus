package tv.shree.nexus.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tv.shree.nexus.model.DetectedMedia
import tv.shree.nexus.model.NexusSettingsState

@Composable
fun BraveRightDrawer(
    settings: NexusSettingsState,
    blockedCount: Int,
    detectedMediaList: List<DetectedMedia>,
    onToggleAdBlock: () -> Unit,
    onToggleElementBlock: () -> Unit,
    onPlayStream: (DetectedMedia) -> Unit,
    onBookmarkStream: (DetectedMedia) -> Unit,
    onDownloadStream: (DetectedMedia) -> Unit,
    onClose: () -> Unit
) {
    Column(
        modifier = Modifier
            .width(310.dp)
            .fillMaxHeight()
            .background(Color(0xFF11151C))
            .border(1.dp, Color(0xFF2D333B))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("🦁 Brave Shields & Sniffer", color = Color(0xFFFF5500), fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Text("✕", color = Color.Gray, fontSize = 16.sp, modifier = Modifier.clickable { onClose() }.padding(4.dp))
        }

        // Brave Shield Controls
        Column(
            modifier = Modifier.fillMaxWidth().background(Color(0xFF1C2128), RoundedCornerShape(10.dp)).padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("Ads & Trackers Blocked: $blockedCount", color = Color(0xFF00E5FF), fontSize = 13.sp, fontWeight = FontWeight.Bold)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Shields Up (EasyList)", color = Color.White, fontSize = 13.sp)
                Switch(checked = settings.adBlockEnabled, onCheckedChange = { onToggleAdBlock() })
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Element Blocker Mode", color = Color.White, fontSize = 13.sp)
                Switch(checked = settings.elementBlockMode, onCheckedChange = { onToggleElementBlock() })
            }
        }

        // IDM-style Detected Videos Section
        Text("🎬 Detected Media Streams (${detectedMediaList.size})", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)

        if (detectedMediaList.isEmpty()) {
            Text(
                "Play any video on the page to capture stream links automatically.",
                color = Color.Gray,
                fontSize = 12.sp
            )
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(detectedMediaList) { media ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFF1C2128), RoundedCornerShape(8.dp))
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(media.title, color = Color.White, fontSize = 12.sp, maxLines = 1)
                        Text(media.url.take(45) + "...", color = Color.Gray, fontSize = 10.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            ActionPill("▶ Play", Color(0xFF00E5FF)) { onPlayStream(media) }
                            ActionPill("★ Bookmark", Color(0xFFFFB300)) { onBookmarkStream(media) }
                            ActionPill("⬇ Save", Color(0xFF76FF03)) { onDownloadStream(media) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ActionPill(label: String, color: Color, onClick: () -> Unit) {
    Text(
        text = label,
        color = Color.Black,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier
            .background(color, RoundedCornerShape(6.dp))
            .clickable { onClick() }
            .padding(horizontal = 8.dp, vertical = 4.dp)
    )
}
