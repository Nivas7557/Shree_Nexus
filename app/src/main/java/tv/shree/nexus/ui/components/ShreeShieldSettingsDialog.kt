package tv.shree.nexus.ui.components

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
        val safeTokens = LocalNexusTokens.current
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
                    .width(safeMetrics.pctW(0.88f, safeMetrics.scaledDp(340f, 280f, 380f), safeMetrics.scaledDp(860f, 680f, 960f)).coerceAtMost((safeMetrics.viewportWidth - safeMetrics.padH).coerceAtLeast(safeMetrics.scaledDp(300f, 260f, 340f))))
                    .height(safeMetrics.dialogMaxHeight)
                    .cinemaDialogSurface(palette = palette, cornerRadius = tokens.radiusXl, borderColor = palette.glassHairline)
                    .tvModalSurface(onDismiss = onDismiss)
                    .padding(safeMetrics.dialogInnerPad),
                verticalArrangement = Arrangement.spacedBy(safeMetrics.gapLg)
            ) {
                // Header: Title, Total Active Filters badge, Update All & Close buttons
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier.weight(1f).padding(end = safeMetrics.gapMd),
                        verticalArrangement = Arrangement.spacedBy(safeTokens.spaceXs * 0.75f)
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(safeMetrics.gapSm),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "ShreeShield Filter Engine",
                                color = palette.textPrimary,
                                fontSize = safeMetrics.titleSp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "${numberFmt.format(shieldState.totalActiveFilters)} ACTIVE FILTERS",
                                color = Color.Black,
                                fontSize = safeMetrics.labelSp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(safeTokens.radiusSm))
                                    .background(palette.accent)
                                    .padding(horizontal = safeMetrics.gapSm, vertical = safeTokens.spaceXs * 0.5f)
                            )
                        }
                        Text(
                            text = if (shieldState.isUpdating) {
                                shieldState.updateStatus.ifBlank { "Updating open-source filter lists..." }
                            } else {
                                "AdGuard HostlistsRegistry + OISD + HaGeZi + uBlock + EasyList • One-time download, 64-bit TV low-RAM binary index"
                            },
                            color = if (shieldState.isUpdating) palette.accent else palette.textMuted,
                            fontSize = safeMetrics.labelSp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(safeMetrics.gapSm)) {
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
                            .height(safeMetrics.progressBarHeight)
                            .clip(RoundedCornerShape(safeTokens.radiusSm)),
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
                    Row(horizontalArrangement = Arrangement.spacedBy(safeMetrics.gapSm)) {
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
                                fontSize = safeMetrics.labelSp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .align(Alignment.CenterVertically)
                                    .clip(RoundedCornerShape(safeTokens.radiusSm))
                                    .background(Color(0x28FFFFFF))
                                    .padding(horizontal = safeMetrics.gapSm, vertical = safeMetrics.gapXs)
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(safeMetrics.gapSm)) {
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
                                    .tvFocusDirections(
                                        up = closeFocus,
                                        down = when (activeTab) {
                                            ShieldModalTab.FILTER_LISTS -> if (shieldState.lists.isNotEmpty()) filterFirstRowFocus else FocusRequester.Default
                                            ShieldModalTab.ADD_CUSTOM -> customNameFocus
                                            ShieldModalTab.MANUAL_RULES -> manualRuleFocus
                                        }
                                    )
                            ) { activeTab = tab }
                        }
                    }
                }

                // Tab Body
                when (activeTab) {
                    ShieldModalTab.FILTER_LISTS -> {
                        val filterListState = rememberLazyListState()
                        LazyColumn(
                            state = filterListState,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(safeTokens.radiusLg))
                                .background(Color.White.copy(alpha = 0.03f))
                                .tvDpadScrollContainer(filterListState, isVertical = true),
                            contentPadding = PaddingValues(safeMetrics.gapMd),
                            verticalArrangement = Arrangement.spacedBy(safeMetrics.gapSm)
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
                                            .tvFocusDirections(up = tabFocusRequesters.getValue(ShieldModalTab.FILTER_LISTS))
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
                                .clip(RoundedCornerShape(safeTokens.radiusLg))
                                .background(Color.White.copy(alpha = 0.03f))
                                .padding(safeMetrics.dialogInnerPad),
                            verticalArrangement = Arrangement.spacedBy(safeMetrics.gapLg)
                        ) {
                            Text(
                                text = "Subscribe to Any Open-Source Hosts or Adblock List URL",
                                color = palette.textPrimary,
                                fontSize = safeMetrics.headingSp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Supports AdGuard DNS lists, Hosts files (0.0.0.0), EasyList, uBlock Origin, HaGeZi, and OISD raw .txt URLs.",
                                color = palette.textMuted,
                                fontSize = safeMetrics.labelSp
                            )
                            TvGlassTextField(
                                value = customListName,
                                onValueChange = { customListName = it },
                                placeholder = "List Title (e.g. HaGeZi Pop-Up Ads)",
                                palette = palette,
                                fontSize = safeMetrics.bodySp,
                                cornerRadius = safeTokens.radiusMd,
                                backgroundColor = Color(0x55000000),
                                focusRequester = customNameFocus,
                                focusModifier = Modifier.tvFocusDirections(up = tabFocusRequesters.getValue(ShieldModalTab.ADD_CUSTOM)),
                                modifier = Modifier.fillMaxWidth()
                            )
                            TvGlassTextField(
                                value = customListUrl,
                                onValueChange = { customListUrl = it },
                                placeholder = "https://raw.githubusercontent.com/.../list.txt",
                                palette = palette,
                                fontSize = safeMetrics.bodySp,
                                cornerRadius = safeTokens.radiusMd,
                                backgroundColor = Color(0x55000000),
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(safeMetrics.gapMd)) {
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
                                .clip(RoundedCornerShape(safeTokens.radiusLg))
                                .background(Color.White.copy(alpha = 0.03f))
                                .padding(safeMetrics.dialogInnerPad),
                            verticalArrangement = Arrangement.spacedBy(safeMetrics.gapLg)
                        ) {
                            Text(
                                text = "Manual Block or Allowlist Rules",
                                color = palette.textPrimary,
                                fontSize = safeMetrics.headingSp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Block a domain: swettry.com or ||ads.example.com^   •   Allow/Unbreak a domain: @@||goodsite.com^",
                                color = palette.textMuted,
                                fontSize = safeMetrics.labelSp
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(safeMetrics.gapSm),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                TvGlassTextField(
                                    value = manualRuleInput,
                                    onValueChange = { manualRuleInput = it },
                                    placeholder = "Enter domain or rule (e.g. swettry.com)",
                                    palette = palette,
                                    fontSize = safeMetrics.bodySp,
                                    cornerRadius = safeTokens.radiusMd,
                                    backgroundColor = Color(0x55000000),
                                    focusRequester = manualRuleFocus,
                                    focusModifier = Modifier.tvFocusDirections(up = tabFocusRequesters.getValue(ShieldModalTab.MANUAL_RULES)),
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
                                        fontSize = safeMetrics.bodySp
                                    )
                                }
                            } else {
                                val stableManualRules = remember(shieldState.manualRules) {
                                    shieldState.manualRules.distinct()
                                }
                                val manualRulesState = rememberLazyListState()
                                LazyColumn(
                                    state = manualRulesState,
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxWidth()
                                        .tvDpadScrollContainer(manualRulesState, isVertical = true),
                                    verticalArrangement = Arrangement.spacedBy(safeMetrics.gapSm)
                                ) {
                                    itemsIndexed(stableManualRules, key = { _, rule -> "shield_rule_$rule" }) { _, rule ->
                                        val isAllow = rule.startsWith("@@")
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(safeTokens.radiusMd))
                                                .background(Color.White.copy(alpha = 0.04f))
                                                .padding(horizontal = safeMetrics.gapLg, vertical = safeMetrics.gapMd),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Row(
                                                modifier = Modifier.weight(1f).padding(end = safeMetrics.gapSm),
                                                horizontalArrangement = Arrangement.spacedBy(safeMetrics.gapSm),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = if (isAllow) "ALLOW" else "BLOCK",
                                                    color = Color.Black,
                                                    fontSize = safeMetrics.microSp,
                                                    fontWeight = FontWeight.Bold,
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(safeTokens.radiusSm))
                                                        .background(if (isAllow) palette.accent else Color(0xFFF87171))
                                                        .padding(horizontal = safeMetrics.gapSm, vertical = safeTokens.spaceXs * 0.5f)
                                                )
                                                Text(
                                                    text = rule,
                                                    color = palette.textPrimary,
                                                    fontSize = safeMetrics.bodySp,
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
    val metrics = LocalNexusMetrics.current
    val tokens = LocalNexusTokens.current
    val sizeText = when {
        item.sizeBytes >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", item.sizeBytes / (1024.0 * 1024.0))
        item.sizeBytes >= 1024L -> "${item.sizeBytes / 1024L} KB"
        else -> "Not downloaded"
    }
    val updatedText = if (item.lastUpdatedMs > 0L) dateFmt.format(Date(item.lastUpdatedMs)) else "Pending sync"

    // Keep the filter toggle card and custom Delete pill as focus siblings so TV D-Pad never nests focus targets.
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(metrics.gapSm),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = modifier
                .weight(1f)
                .tvGlassFocusable(
                    palette = palette,
                    isSelected = item.enabled,
                    cornerRadius = tokens.radiusMd,
                    onClick = onToggle
                )
                .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f).padding(end = metrics.gapMd),
                verticalArrangement = Arrangement.spacedBy(tokens.spaceXs * 0.75f)
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(metrics.gapSm),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = item.category.uppercase(Locale.US),
                        color = Color.Black,
                        fontSize = metrics.microSp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(tokens.radiusSm))
                            .background(if (item.enabled) palette.accent else Color(0x66FFFFFF))
                            .padding(horizontal = metrics.gapSm, vertical = tokens.spaceXs * 0.25f)
                    )
                    Text(
                        text = item.name,
                        color = if (item.enabled) palette.textPrimary else palette.textSecondary,
                        fontSize = metrics.bodySp,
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
                    fontSize = metrics.labelSp,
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
    val metrics = LocalNexusMetrics.current
    val tokens = LocalNexusTokens.current
    Box(
        modifier = modifier
            .tvGlassFocusable(
                palette = palette,
                isSelected = selected,
                cornerRadius = tokens.radiusMd,
                onClick = onClick
            )
            .padding(horizontal = metrics.gapMd, vertical = metrics.gapXs),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = accent,
            fontSize = metrics.labelSp,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
    }
}
