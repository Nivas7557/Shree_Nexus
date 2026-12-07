package tv.shree.nexus.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tv.shree.nexus.BuildConfig
import tv.shree.nexus.model.NexusSettingsState
import tv.shree.nexus.model.NexusThemePreset
import tv.shree.nexus.model.SearchEnginePreset
import tv.shree.nexus.ui.components.NexusPalette
import tv.shree.nexus.ui.components.tvGlassFocusable

// Dynamic Settings screen controlling themes, split ratio, AI+ video enhance, search engine, and ShreeShield
@Composable
fun SettingsScreen(
    settings: NexusSettingsState,
    palette: NexusPalette,
    onUpdateSettings: (NexusSettingsState) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        // Header + Dynamic Incremental Build Badge
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Settings",
                    color = palette.textPrimary,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Dynamic appearance, hardware decoding, ShreeSurf & ShreeShield controls",
                    color = palette.textSecondary,
                    fontSize = 12.sp
                )
            }
            Text(
                text = "v${BuildConfig.VERSION_NAME}  •  Build #${BuildConfig.VERSION_CODE}",
                color = palette.accent,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(palette.accent.copy(alpha = 0.14f))
                    .border(0.75.dp, palette.accent.copy(alpha = 0.4f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            )
        }

        // 1. Dynamic Glossy Gradient Themes (Eye-Friendly Low Strain)
        SettingsGroupHeader("1. Glossy Gradient Theme (Low Eye Strain)", palette)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(NexusThemePreset.entries) { preset ->
                val isSelected = settings.themePresetId == preset.id
                Row(
                    modifier = Modifier
                        .tvGlassFocusable(
                            palette = palette,
                            isSelected = isSelected,
                            cornerRadius = 12.dp
                        ) { onUpdateSettings(settings.copy(themePresetId = preset.id)) }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(9.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(22.dp)
                            .clip(CircleShape)
                            .background(
                                Brush.linearGradient(
                                    listOf(Color(preset.bgTopHex), Color(preset.accentHex))
                                )
                            )
                            .border(1.dp, Color(0x55FFFFFF), CircleShape)
                    )
                    Text(
                        text = preset.label,
                        color = if (isSelected) palette.accent else palette.textPrimary,
                        fontSize = 12.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                    )
                }
            }
        }

        // 2. Left Banner Split Ratio
        SettingsGroupHeader("2. Workspace Split Ratio", palette)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            listOf(
                0.18f to "18 : 82 (Wide)",
                0.21f to "21 : 79 (Balanced)",
                0.25f to "25 : 75 (Classic)",
                0.30f to "30 : 70 (Large)"
            ).forEach { (ratio, label) ->
                val selected = kotlin.math.abs(settings.sidebarRatio - ratio) < 0.015f
                GlassOptionPill(label, selected, palette) {
                    onUpdateSettings(settings.copy(sidebarRatio = ratio))
                }
            }
        }

        // 3. Cinema Video Player & AI+ Quality Enhance
        SettingsGroupHeader("3. Video Player & AI+ Quality Enhance", palette)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            GlassToggleRow(
                label = "AI+ Quality Enhance (Vivid Contrast & Clarity)",
                subtitle = "GPU real-time picture boost for sharper, brighter video — toggleable anytime in player",
                checked = settings.aiEnhanceEnabled,
                palette = palette
            ) { onUpdateSettings(settings.copy(aiEnhanceEnabled = it)) }

            GlassToggleRow(
                label = "Hide Left Banner in Fullscreen Cinema Mode",
                subtitle = "Automatically expands video to 100% full TV screen",
                checked = settings.autoHideSidebarInFullscreen,
                palette = palette
            ) { onUpdateSettings(settings.copy(autoHideSidebarInFullscreen = it)) }
        }

        // 4. ShreeSurf Browser, Dynamic Search Engine & ShreeShield
        SettingsGroupHeader("4. ShreeSurf & ShreeShield", palette)
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Search Engine:", color = palette.textSecondary, fontSize = 12.sp)
            SearchEnginePreset.entries.forEach { engine ->
                GlassOptionPill(engine.label, settings.searchEngineId == engine.id, palette) {
                    onUpdateSettings(settings.copy(searchEngineId = engine.id))
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            GlassToggleRow(
                label = "ShreeShield Ad & Tracker Protection",
                subtitle = "Blocks ad networks and trackers with cached O(1) filter list",
                checked = settings.shieldEnabled,
                palette = palette
            ) { onUpdateSettings(settings.copy(shieldEnabled = it)) }

            GlassToggleRow(
                label = "Block Spam Popups & Redirect Tabs",
                subtitle = "Prevents streaming sites from hijacking focus with popup windows",
                checked = settings.popupBlockEnabled,
                palette = palette
            ) { onUpdateSettings(settings.copy(popupBlockEnabled = it)) }

            GlassToggleRow(
                label = "TV Remote Virtual Mouse Cursor",
                subtitle = "Smooth accelerated pointer for clicking web links & video players",
                checked = settings.virtualCursorEnabled,
                palette = palette
            ) { onUpdateSettings(settings.copy(virtualCursorEnabled = it)) }
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Cursor Speed:", color = palette.textSecondary, fontSize = 12.sp)
            GlassOptionPill("Gentle", settings.cursorSpeed <= 15f, palette) {
                onUpdateSettings(settings.copy(cursorSpeed = 14f))
            }
            GlassOptionPill("Balanced", settings.cursorSpeed in 16f..21f, palette) {
                onUpdateSettings(settings.copy(cursorSpeed = 18f))
            }
            GlassOptionPill("Fast", settings.cursorSpeed >= 22f, palette) {
                onUpdateSettings(settings.copy(cursorSpeed = 26f))
            }
        }
    }
}

// Styled section header label for Settings groups
@Composable
private fun SettingsGroupHeader(title: String, palette: NexusPalette) {
    Text(
        text = title,
        color = palette.accent,
        fontSize = 13.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.5.sp
    )
}

// Reusable glossy selectable option pill for Settings choices
@Composable
private fun GlassOptionPill(
    label: String,
    isSelected: Boolean,
    palette: NexusPalette,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .tvGlassFocusable(
                palette = palette,
                isSelected = isSelected,
                cornerRadius = 10.dp,
                onClick = onClick
            )
            .padding(horizontal = 13.dp, vertical = 8.dp)
    ) {
        Text(
            text = label,
            color = if (isSelected) palette.accent else palette.textPrimary,
            fontSize = 12.sp,
            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
        )
    }
}

// Reusable D-Pad focusable toggle row with title, subtitle, and Material3 Switch
@Composable
private fun GlassToggleRow(
    label: String,
    subtitle: String,
    checked: Boolean,
    palette: NexusPalette,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .tvGlassFocusable(palette = palette, cornerRadius = 12.dp) {
                onCheckedChange(!checked)
            }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(text = label, color = palette.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            Text(text = subtitle, color = palette.textMuted, fontSize = 11.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.Black,
                checkedTrackColor = palette.accent
            )
        )
    }
}
