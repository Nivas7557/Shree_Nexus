package tv.shree.nexus.ui.components

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import tv.shree.nexus.engine.EasyListEngine
import tv.shree.nexus.engine.ShieldFilterListItem
import tv.shree.nexus.engine.ShieldFilterPreset
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class ShieldModalTab(val label: String) {
    FILTER_LISTS("Hosts & Filter Lists"),
    ADD_CUSTOM("Add List URL"),
    MANUAL_RULES("Manual Rules")
}

/**
 * Glossy TV & Mobile Glass Popup Window for customizing ShreeShield Pro:
 * - Quick Balanced / Maximum / Custom preset bar
 * - 1DM/AdGuard-style open-source filter list toggles (with filter count, file size, last updated timestamp)
 * - Custom remote filter URL subscription & manual block/allow rules
 */
@Composable
fun ShreeShieldSettingsDialog(
    palette: NexusPalette,
    onPresetApplied: (ShieldFilterPreset) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val tokens = LocalNexusTokens.current
    val scope = rememberCoroutineScope()
    val shieldState by EasyListEngine.state.collectAsStateWithLifecycle()
    val closeFocus = remember { FocusRequester() }
    val filterFirstRowFocus = remember { FocusRequester() }
    val customNameFocus = remember { FocusRequester() }
    val manualRuleFocus = remember { FocusRequester() }
    val tabFocusRequesters = remember {
        ShieldModalTab.entries.associateWith { FocusRequester() }
    }

    var activeTab by remember { mutableStateOf(ShieldModalTab.FILTER_LISTS) }
    var customListName by remember { mutableStateOf("") }
    var customListUrl by remember { mutableStateOf("") }
    var manualRuleInput by remember { mutableStateOf("") }

    val numberFmt = remember { NumberFormat.getIntegerInstance(Locale.US) }
    val dateFmt = remember { SimpleDateFormat("dd MMM, hh:mm a", Locale.US) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = NexusDialogProperties
    ) {
        NexusResponsiveDialogHost {
        val safeMetrics = LocalNexusMetrics.current
        BackHandler { onDismiss() }
        // Anchor modal focus once on open so switching sub-tabs never yanks TV focus back to Close.
        TvModalFocusAnchor(focusRequester = closeFocus, enabled = true, keys = arrayOf("shieldDialog"))

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0x5C020706))
                .tvScrimDismiss { onDismiss() }
                .nexusDialogSafePadding(),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .width(safeMetrics.pctW(0.88f, 340.dp, 860.dp).coerceAtMost((safeMetrics.viewportWidth - 24.dp).coerceAtLeast(300.dp)))
                    .height(safeMetrics.dialogMaxHeight)
                    .cinemaDialogSurface(palette = palette, cornerRadius = tokens.radiusXl, borderColor = palette.accent.copy(alpha = 0.52f))
                    .tvModalSurface(onDismiss = onDismiss)
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Header: Title, Total Active Filters badge, Update All & Close buttons
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier.weight(1f).padding(end = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "ShreeShield Filter Engine",
                                color = palette.textPrimary,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "${numberFmt.format(shieldState.totalActiveFilters)} ACTIVE FILTERS",
                                color = Color.Black,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(palette.accent)
                                    .padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                        Text(
                            text = if (shieldState.isUpdating) {
                                shieldState.updateStatus.ifBlank { "Updating open-source filter lists..." }
                            } else {
                                "AdGuard HostlistsRegistry + OISD + HaGeZi + uBlock + EasyList • One-time download, 64-bit TV low-RAM binary index"
                            },
                            color = if (shieldState.isUpdating) palette.accent else palette.textMuted,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ShieldModalPill(
                            label = if (shieldState.isUpdating) "Updating..." else "Update All",
                            selected = !shieldState.isUpdating,
                            accent = palette.accent,
                            palette = palette
                        ) {
                            if (!shieldState.isUpdating) {
                                scope.launch {
                                    EasyListEngine.refreshEnabledLists(context, forceRedownload = true)
                                    Toast.makeText(context, "ShreeShield filter lists updated", Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                        ShieldModalPill(
                            label = "Close",
                            selected = false,
                            accent = palette.textPrimary,
                            palette = palette,
                            modifier = Modifier.focusRequester(closeFocus)
                        ) { onDismiss() }
                    }
                }

                if (shieldState.isUpdating) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp)
                            .clip(RoundedCornerShape(2.dp)),
                        color = palette.accent,
                        trackColor = Color(0x33FFFFFF)
                    )
                }

                // Quick Preset Selector + Modal Sub-Tabs
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(ShieldFilterPreset.BALANCED, ShieldFilterPreset.MAXIMUM).forEach { preset ->
                            val isSelected = shieldState.preset == preset
                            ShieldModalPill(
                                label = preset.label,
                                selected = isSelected,
                                accent = if (isSelected) palette.accent else palette.textSecondary,
                                palette = palette
                            ) {
                                if (!shieldState.isUpdating) {
                                    onPresetApplied(preset)
                                }
                            }
                        }
                        if (shieldState.preset == ShieldFilterPreset.CUSTOM) {
                            Text(
                                text = "Custom Mode",
                                color = palette.secondary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .align(Alignment.CenterVertically)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color(0x28FFFFFF))
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ShieldModalTab.entries.forEach { tab ->
                            val label = when (tab) {
                                ShieldModalTab.FILTER_LISTS -> "${tab.label} (${shieldState.lists.count { it.enabled }}/${shieldState.lists.size})"
                                ShieldModalTab.MANUAL_RULES -> "${tab.label} (${shieldState.manualRules.size})"
                                else -> tab.label
                            }
                            ShieldModalPill(
                                label = label,
                                selected = activeTab == tab,
                                accent = if (activeTab == tab) palette.accent else palette.textSecondary,
                                palette = palette,
                                modifier = Modifier
                                    .focusRequester(tabFocusRequesters.getValue(tab))
                                    .focusProperties {
                                        up = closeFocus
                                        down = when (activeTab) {
                                            ShieldModalTab.FILTER_LISTS -> if (shieldState.lists.isNotEmpty()) filterFirstRowFocus else FocusRequester.Default
                                            ShieldModalTab.ADD_CUSTOM -> customNameFocus
                                            ShieldModalTab.MANUAL_RULES -> manualRuleFocus
                                        }
                                    }
                            ) { activeTab = tab }
                        }
                    }
                }

                // Tab Body
                when (activeTab) {
                    ShieldModalTab.FILTER_LISTS -> {
                        LazyColumn(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color(0x2E000000))
                                .border(0.75.dp, palette.glassHairline, RoundedCornerShape(14.dp))
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(shieldState.lists.size, key = { idx -> shieldState.lists[idx].id }) { idx ->
                                val item = shieldState.lists[idx]
                                FilterListGlassRow(
                                    item = item,
                                    palette = palette,
                                    numberFmt = numberFmt,
                                    dateFmt = dateFmt,
                                    modifier = if (idx == 0) {
                                        Modifier
                                            .focusRequester(filterFirstRowFocus)
                                            .focusProperties { up = tabFocusRequesters.getValue(ShieldModalTab.FILTER_LISTS) }
                                    } else {
                                        Modifier
                                    },
                                    onToggle = {
                                        if (!shieldState.isUpdating) {
                                            scope.launch {
                                                EasyListEngine.toggleListEnabled(context, item.id, !item.enabled)
                                            }
                                        }
                                    },
                                    onRemoveCustom = if (!item.isBuiltIn) {
                                        {
                                            scope.launch {
                                                EasyListEngine.removeCustomFilterList(context, item.id)
                                                Toast.makeText(context, "Removed ${item.name}", Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    } else null
                                )
                            }
                        }
                    }

                    ShieldModalTab.ADD_CUSTOM -> {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color(0x2E000000))
                                .border(0.75.dp, palette.glassHairline, RoundedCornerShape(14.dp))
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = "Subscribe to Any Open-Source Hosts or Adblock List URL",
                                color = palette.textPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Supports AdGuard DNS lists, Hosts files (0.0.0.0), EasyList, uBlock Origin, HaGeZi, and OISD raw .txt URLs.",
                                color = palette.textMuted,
                                fontSize = 11.sp
                            )
                            TvGlassTextField(
                                value = customListName,
                                onValueChange = { customListName = it },
                                placeholder = "List Title (e.g. HaGeZi Pop-Up Ads)",
                                palette = palette,
                                fontSize = 13.sp,
                                cornerRadius = 10.dp,
                                backgroundColor = Color(0x55000000),
                                focusRequester = customNameFocus,
                                focusModifier = Modifier.focusProperties { up = tabFocusRequesters.getValue(ShieldModalTab.ADD_CUSTOM) },
                                modifier = Modifier.fillMaxWidth()
                            )
                            TvGlassTextField(
                                value = customListUrl,
                                onValueChange = { customListUrl = it },
                                placeholder = "https://raw.githubusercontent.com/.../list.txt",
                                palette = palette,
                                fontSize = 13.sp,
                                cornerRadius = 10.dp,
                                backgroundColor = Color(0x55000000),
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                ShieldModalPill(
                                    label = "Download & Enable List",
                                    selected = true,
                                    accent = palette.accent,
                                    palette = palette
                                ) {
                                    val url = customListUrl.trim()
                                    if (!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true)) {
                                        Toast.makeText(context, "Enter a valid https:// filter list URL", Toast.LENGTH_SHORT).show()
                                    } else {
                                        scope.launch {
                                            val added = EasyListEngine.addCustomFilterList(context, customListName, url)
                                            if (added) {
                                                customListName = ""
                                                customListUrl = ""
                                                activeTab = ShieldModalTab.FILTER_LISTS
                                                Toast.makeText(context, "Custom filter list added & synced", Toast.LENGTH_SHORT).show()
                                            } else {
                                                Toast.makeText(context, "List URL already exists or invalid", Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    ShieldModalTab.MANUAL_RULES -> {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color(0x2E000000))
                                .border(0.75.dp, palette.glassHairline, RoundedCornerShape(14.dp))
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "Manual Block or Allowlist Rules",
                                color = palette.textPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Block a domain: swettry.com or ||ads.example.com^   •   Allow/Unbreak a domain: @@||goodsite.com^",
                                color = palette.textMuted,
                                fontSize = 11.sp
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                TvGlassTextField(
                                    value = manualRuleInput,
                                    onValueChange = { manualRuleInput = it },
                                    placeholder = "Enter domain or rule (e.g. swettry.com)",
                                    palette = palette,
                                    fontSize = 13.sp,
                                    cornerRadius = 10.dp,
                                    backgroundColor = Color(0x55000000),
                                    focusRequester = manualRuleFocus,
                                    focusModifier = Modifier.focusProperties { up = tabFocusRequesters.getValue(ShieldModalTab.MANUAL_RULES) },
                                    modifier = Modifier.weight(1f)
                                )
                                ShieldModalPill(
                                    label = "Add Rule",
                                    selected = true,
                                    accent = palette.accent,
                                    palette = palette
                                ) {
                                    val r = manualRuleInput.trim()
                                    if (r.isNotBlank()) {
                                        scope.launch {
                                            val ok = EasyListEngine.addManualRule(context, r)
                                            if (ok) {
                                                manualRuleInput = ""
                                                Toast.makeText(context, "Rule applied: $r", Toast.LENGTH_SHORT).show()
                                            } else {
                                                Toast.makeText(context, "Rule already exists or invalid", Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    }
                                }
                            }

                            if (shieldState.manualRules.isEmpty()) {
                                Box(
                                    modifier = Modifier.weight(1f).fillMaxWidth(),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "No manual rules yet. Add any annoying ad domain above to block it permanently.",
                                        color = palette.textMuted,
                                        fontSize = 12.sp
                                    )
                                }
                            } else {
                                LazyColumn(
                                    modifier = Modifier.weight(1f).fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    itemsIndexed(shieldState.manualRules, key = { idx, rule -> "shield_rule_${idx}_$rule" }) { _, rule ->
                                        val isAllow = rule.startsWith("@@")
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(Color(0x33000000))
                                                .border(0.6.dp, palette.glassHairline, RoundedCornerShape(10.dp))
                                                .padding(horizontal = 12.dp, vertical = 8.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Row(
                                                modifier = Modifier.weight(1f).padding(end = 8.dp),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = if (isAllow) "ALLOW" else "BLOCK",
                                                    color = Color.Black,
                                                    fontSize = 9.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(5.dp))
                                                        .background(if (isAllow) palette.accent else Color(0xFFF87171))
                                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                                )
                                                Text(
                                                    text = rule,
                                                    color = palette.textPrimary,
                                                    fontSize = 12.sp,
                                                    fontFamily = FontFamily.Monospace,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            ShieldModalPill(
                                                label = "Remove",
                                                selected = false,
                                                accent = Color(0xFFF87171),
                                                palette = palette
                                            ) {
                                                scope.launch {
                                                    EasyListEngine.removeManualRule(context, rule)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        }
    }
}

@Composable
private fun FilterListGlassRow(
    item: ShieldFilterListItem,
    palette: NexusPalette,
    numberFmt: NumberFormat,
    dateFmt: SimpleDateFormat,
    modifier: Modifier = Modifier,
    onToggle: () -> Unit,
    onRemoveCustom: (() -> Unit)?
) {
    val sizeText = when {
        item.sizeBytes >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", item.sizeBytes / (1024.0 * 1024.0))
        item.sizeBytes >= 1024L -> "${item.sizeBytes / 1024L} KB"
        else -> "Not downloaded"
    }
    val updatedText = if (item.lastUpdatedMs > 0L) dateFmt.format(Date(item.lastUpdatedMs)) else "Pending sync"

    // Keep the filter toggle card and custom Delete pill as focus siblings so TV D-Pad never nests focus targets.
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = modifier
                .weight(1f)
                .tvGlassFocusable(
                    palette = palette,
                    isSelected = item.enabled,
                    cornerRadius = 12.dp,
                    onClick = onToggle
                )
                .padding(horizontal = 12.dp, vertical = 9.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f).padding(end = 10.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = item.category.uppercase(Locale.US),
                        color = Color.Black,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(if (item.enabled) palette.accent else Color(0x66FFFFFF))
                            .padding(horizontal = 6.dp, vertical = 1.dp)
                    )
                    Text(
                        text = item.name,
                        color = if (item.enabled) palette.textPrimary else palette.textSecondary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = if (item.lastError.isNotBlank()) {
                        "Sync error: ${item.lastError}"
                    } else {
                        "Filters: ${numberFmt.format(item.filterCount)}  •  Size: $sizeText  •  $updatedText"
                    },
                    color = if (item.lastError.isNotBlank()) Color(0xFFFBBF24) else palette.textMuted,
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Switch(
                checked = item.enabled,
                onCheckedChange = { onToggle() },
                modifier = Modifier.tvSkipFocus(),
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.Black,
                    checkedTrackColor = palette.accent
                )
            )
        }

        if (onRemoveCustom != null) {
            ShieldModalPill(
                label = "Delete",
                selected = false,
                accent = Color(0xFFF87171),
                palette = palette,
                onClick = onRemoveCustom
            )
        }
    }
}

@Composable
private fun ShieldModalPill(
    label: String,
    selected: Boolean,
    accent: Color,
    palette: NexusPalette,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .tvGlassFocusable(
                palette = palette,
                isSelected = selected,
                cornerRadius = 10.dp,
                onClick = onClick
            )
            .padding(horizontal = 11.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = accent,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
    }
}
