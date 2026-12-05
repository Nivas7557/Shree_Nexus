package tv.shree.nexus.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tv.shree.nexus.model.NexusSettingsState

@Composable
fun SettingsScreen(
    settings: NexusSettingsState,
    onUpdateSettings: (NexusSettingsState) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text("ShreeNexus Settings", color = settings.accentColor, fontSize = 22.sp, fontWeight = FontWeight.Bold)

        // 1. UI & Layout Ratio Settings
        SettingsSectionTitle("1. Main UI & Split Ratio")
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            RatioChip("25 : 75", settings.sidebarRatio == 0.25f, settings.accentColor) {
                onUpdateSettings(settings.copy(sidebarRatio = 0.25f))
            }
            RatioChip("30 : 70", settings.sidebarRatio == 0.30f, settings.accentColor) {
                onUpdateSettings(settings.copy(sidebarRatio = 0.30f))
            }
            RatioChip("20 : 80", settings.sidebarRatio == 0.20f, settings.accentColor) {
                onUpdateSettings(settings.copy(sidebarRatio = 0.20f))
            }
        }

        // Accent Color Picker
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val colors = listOf(Color(0xFF00E5FF), Color(0xFFFF5722), Color(0xFF76FF03), Color(0xFFE040FB))
            colors.forEach { color ->
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .background(color, RoundedCornerShape(8.dp))
                        .clickable { onUpdateSettings(settings.copy(accentColor = color)) }
                )
            }
        }

        // 2. Browser Individual Settings
        SettingsSectionTitle("2. Brave-Style Browser Settings")
        ToggleSettingRow("Built-in Ad & Tracker Blocker", settings.adBlockEnabled) {
            onUpdateSettings(settings.copy(adBlockEnabled = it))
        }
        ToggleSettingRow("Interactive Element Blocker Mode", settings.elementBlockMode) {
            onUpdateSettings(settings.copy(elementBlockMode = it))
        }

        // 3. Video Player Individual Settings
        SettingsSectionTitle("3. Video Player Settings")
        ToggleSettingRow("Auto-Hide Sidebar in Fullscreen", settings.autoHideSidebarInFullscreen) {
            onUpdateSettings(settings.copy(autoHideSidebarInFullscreen = it))
        }
    }
}

@Composable
private fun SettingsSectionTitle(title: String) {
    Text(text = title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
}

@Composable
private fun RatioChip(label: String, isSelected: Boolean, accentColor: Color, onClick: () -> Unit) {
    Text(
        text = label,
        color = if (isSelected) Color.Black else Color.White,
        modifier = Modifier
            .focusable()
            .background(if (isSelected) accentColor else Color(0xFF21262D), RoundedCornerShape(8.dp))
            .clickable { onClick() }
            .padding(horizontal = 16.dp, vertical = 8.dp)
    )
}

@Composable
private fun ToggleSettingRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFF21262D), RoundedCornerShape(8.dp))
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = label, color = Color.White, fontSize = 14.sp)
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
