package tv.shree.nexus.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tv.shree.nexus.BuildConfig
import tv.shree.nexus.model.NexusSettingsState
import tv.shree.nexus.ui.components.NexusColors
import tv.shree.nexus.ui.components.tvFocusable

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
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "ShreeNexus Settings",
                color = settings.accentColor,
                fontSize = 21.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "Version ${BuildConfig.VERSION_NAME} (Build #${BuildConfig.VERSION_CODE})",
                color = NexusColors.TextSecondary,
                fontSize = 12.sp,
                modifier = Modifier
                    .background(NexusColors.BgCard, RoundedCornerShape(8.dp))
                    .padding(horizontal = 10.dp, vertical = 5.dp)
            )
        }

        // 1. Main UI & Left Banner Split Ratio
        SettingsSectionTitle("1. Left Banner & Split Ratio")
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OptionChip("20 : 80", settings.sidebarRatio <= 0.21f, settings.accentColor) {
                onUpdateSettings(settings.copy(sidebarRatio = 0.20f))
            }
            OptionChip("25 : 75", settings.sidebarRatio in 0.22f..0.27f, settings.accentColor) {
                onUpdateSettings(settings.copy(sidebarRatio = 0.25f))
            }
            OptionChip("30 : 70", settings.sidebarRatio >= 0.28f, settings.accentColor) {
                onUpdateSettings(settings.copy(sidebarRatio = 0.30f))
            }
        }

        // Accent Theme Color Picker
        SettingsSectionTitle("Accent Theme")
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val colors = listOf(
                Color(0xFFFF5A1F), // Brave Orange
                Color(0xFF00D8FF), // Nexus Cyan
                Color(0xFF2EE59D), // Emerald Green
                Color(0xFFE040FB)  // Neon Violet
            )
            colors.forEach { color ->
                val isSelected = settings.accentColor == color
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .tvFocusable(
                            accentColor = color,
                            isSelected = isSelected,
                            cornerRadius = 10.dp,
                            normalBg = color,
                            selectedBg = color,
                            focusedBg = color
                        ) { onUpdateSettings(settings.copy(accentColor = color)) }
                        .border(
                            width = if (isSelected) 3.dp else 1.dp,
                            color = if (isSelected) Color.White else Color.Transparent,
                            shape = RoundedCornerShape(10.dp)
                        )
                )
            }
        }

        // 2. Browser, Shields & Virtual Cursor
        SettingsSectionTitle("2. Browser & Video Sniffer")
        ToggleSettingRow(
            label = "Brave-Style Ad & Tracker Blocker (EasyList)",
            checked = settings.adBlockEnabled,
            accentColor = settings.accentColor
        ) { onUpdateSettings(settings.copy(adBlockEnabled = it)) }

        ToggleSettingRow(
            label = "Block Spam Popups & Auto-Redirects",
            checked = settings.popupBlockEnabled,
            accentColor = settings.accentColor
        ) { onUpdateSettings(settings.copy(popupBlockEnabled = it)) }

        ToggleSettingRow(
            label = "Interactive Element Blocker Mode (Per-Domain)",
            checked = settings.elementBlockMode,
            accentColor = settings.accentColor
        ) { onUpdateSettings(settings.copy(elementBlockMode = it)) }

        ToggleSettingRow(
            label = "TV Remote Virtual Mouse Cursor",
            checked = settings.virtualCursorEnabled,
            accentColor = settings.accentColor
        ) { onUpdateSettings(settings.copy(virtualCursorEnabled = it)) }

        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Cursor Speed:", color = NexusColors.TextSecondary, fontSize = 13.sp)
            OptionChip("Smooth (14)", settings.cursorSpeed <= 15f, settings.accentColor) {
                onUpdateSettings(settings.copy(cursorSpeed = 14f))
            }
            OptionChip("Balanced (18)", settings.cursorSpeed in 16f..21f, settings.accentColor) {
                onUpdateSettings(settings.copy(cursorSpeed = 18f))
            }
            OptionChip("Fast (26)", settings.cursorSpeed >= 22f, settings.accentColor) {
                onUpdateSettings(settings.copy(cursorSpeed = 26f))
            }
        }

        // 3. Video Player Settings
        SettingsSectionTitle("3. Video Player")
        ToggleSettingRow(
            label = "Hide Left Banner in Fullscreen Video",
            checked = settings.autoHideSidebarInFullscreen,
            accentColor = settings.accentColor
        ) { onUpdateSettings(settings.copy(autoHideSidebarInFullscreen = it)) }
    }
}

@Composable
private fun SettingsSectionTitle(title: String) {
    Text(
        text = title,
        color = NexusColors.TextPrimary,
        fontSize = 15.sp,
        fontWeight = FontWeight.SemiBold
    )
}

@Composable
private fun OptionChip(
    label: String,
    isSelected: Boolean,
    accentColor: Color,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .tvFocusable(
                accentColor = accentColor,
                isSelected = isSelected,
                cornerRadius = 9.dp,
                onClick = onClick
            )
            .padding(horizontal = 14.dp, vertical = 8.dp)
    ) {
        Text(
            text = label,
            color = if (isSelected) accentColor else NexusColors.TextPrimary,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun ToggleSettingRow(
    label: String,
    checked: Boolean,
    accentColor: Color,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .tvFocusable(
                accentColor = accentColor,
                cornerRadius = 10.dp
            ) { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = label, color = NexusColors.TextPrimary, fontSize = 13.sp)
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.Black,
                checkedTrackColor = accentColor
            )
        )
    }
}
