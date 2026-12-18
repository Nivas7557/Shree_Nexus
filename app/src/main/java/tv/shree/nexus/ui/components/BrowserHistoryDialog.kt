package tv.shree.nexus.ui.components

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import tv.shree.nexus.model.BrowserHistoryItem
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// Full-featured Browsing History modal for ShreeSurf:
// supports live search filter, 1-click reopen, single-item delete, and Clear All History with D-pad focus safety.
@Composable
fun BrowserHistoryDialog(
    palette: NexusPalette,
    historyItems: List<BrowserHistoryItem>,
    onSelectUrl: (String) -> Unit,
    onDeleteItem: (String) -> Unit,
    onClearAll: () -> Unit,
    onDismiss: () -> Unit
) {
    val tokens = LocalNexusTokens.current
    var searchQuery by remember { mutableStateOf("") }
    var confirmClearAll by remember { mutableStateOf(false) }
    val closeFocusRequester = remember { FocusRequester() }
    // Unified dismiss handler that backs out of the Clear-All confirmation state before closing the modal.
    val handleBackOrDismiss: () -> Unit = {
        if (confirmClearAll) confirmClearAll = false else onDismiss()
    }

    val filtered = remember(historyItems, searchQuery) {
        if (searchQuery.isBlank()) {
            historyItems
        } else {
            val q = searchQuery.trim().lowercase(Locale.US)
            historyItems.filter {
                it.title.lowercase(Locale.US).contains(q) ||
                    it.url.lowercase(Locale.US).contains(q)
            }
        }
    }

    val timeFormatter = remember { SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault()) }

    Dialog(
        onDismissRequest = handleBackOrDismiss,
        properties = NexusDialogProperties
    ) {
        NexusResponsiveDialogHost {
        val safeMetrics = LocalNexusMetrics.current
        BackHandler(enabled = true) { handleBackOrDismiss() }
        TvModalFocusAnchor(
            focusRequester = closeFocusRequester,
            enabled = true,
            keys = arrayOf("historyDialog")
        )

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xD9000000))
                .tvScrimDismiss { handleBackOrDismiss() }
                .nexusDialogSafePadding(),
            contentAlignment = Alignment.Center
        ) {
        Column(
            modifier = Modifier
                .width(safeMetrics.dialogWidthWide)
                .heightIn(min = safeMetrics.pctH(0.55f, 260.dp, 400.dp), max = safeMetrics.dialogMaxHeight)
                .cinemaDialogSurface(palette = palette, cornerRadius = tokens.radiusXl)
                .tvModalSurface(onDismiss = handleBackOrDismiss)
                .padding(safeMetrics.dialogInnerPad),
            verticalArrangement = Arrangement.spacedBy(tokens.spaceMd)
        ) {
            // Header: Title + Item Count + Clear All & Close controls
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(tokens.spaceSm)
                ) {
                    VectorIcon("HISTORY", palette.accent, Modifier.size(safeMetrics.iconMd))
                    Text(
                        text = "Browsing History",
                        color = palette.textPrimary,
                        fontSize = safeMetrics.titleSp,
                        fontWeight = FontWeight.Bold
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(tokens.radiusSm))
                            .background(palette.accent.copy(alpha = 0.16f))
                            .padding(horizontal = tokens.spaceSm, vertical = tokens.spaceXs * 0.5f)
                    ) {
                        Text(
                            text = "${historyItems.size}",
                            color = palette.accent,
                            fontSize = safeMetrics.captionSp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(tokens.spaceSm),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (historyItems.isNotEmpty()) {
                        if (confirmClearAll) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(tokens.spaceXs),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = tokens.radiusSm) {
                                            confirmClearAll = false
                                            onClearAll()
                                        }
                                        .padding(horizontal = tokens.spaceMd, vertical = tokens.spaceXs)
                                ) {
                                    Text(
                                        text = "Confirm Clear All",
                                        color = palette.danger,
                                        fontSize = safeMetrics.labelSp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .tvGlassFocusable(palette = palette, cornerRadius = tokens.radiusSm, borderlessWhenIdle = true) {
                                            confirmClearAll = false
                                        }
                                        .padding(horizontal = tokens.spaceSm, vertical = tokens.spaceXs)
                                ) {
                                    Text(
                                        text = "Cancel",
                                        color = palette.textSecondary,
                                        fontSize = safeMetrics.labelSp
                                    )
                                }
                            }
                        } else {
                            Row(
                                modifier = Modifier
                                    .tvGlassFocusable(palette = palette, cornerRadius = tokens.radiusSm) {
                                        confirmClearAll = true
                                    }
                                    .padding(horizontal = tokens.spaceMd, vertical = tokens.spaceXs),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(tokens.spaceXs)
                            ) {
                                VectorIcon("TRASH", palette.danger, Modifier.size(safeMetrics.iconSm))
                                Text(
                                    text = "Clear All History",
                                    color = palette.danger,
                                    fontSize = safeMetrics.labelSp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .size(safeMetrics.toolbarBtnHeight)
                            .focusRequester(closeFocusRequester)
                            .tvGlassFocusable(palette = palette, cornerRadius = tokens.radiusSm, borderlessWhenIdle = true) {
                                onDismiss()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        VectorIcon("CLOSE", palette.textSecondary, Modifier.size(safeMetrics.iconSm))
                    }
                }
            }

            // Live Search Filter Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(tokens.radiusMd))
                    .background(Color(0x38000000))
                    .border(safeMetrics.hairlineWidth, palette.glossyBorderBrush(false, false), RoundedCornerShape(tokens.radiusMd))
                    .padding(horizontal = tokens.spaceMd, vertical = tokens.spaceXs),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(tokens.spaceSm)
            ) {
                VectorIcon("SEARCH", palette.accent, Modifier.size(safeMetrics.iconSm))
                TvGlassTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = "Search history by site name or URL...",
                    palette = palette,
                    fontSize = safeMetrics.bodySp,
                    cornerRadius = tokens.radiusSm,
                    horizontalPadding = tokens.spaceXs,
                    verticalPadding = tokens.spaceXs * 0.7f,
                    backgroundColor = Color.Transparent,
                    imeAction = ImeAction.Search,
                    onSubmitText = {},
                    modifier = Modifier.weight(1f)
                )
                if (searchQuery.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .size(safeMetrics.browserControlHeight)
                            .tvGlassFocusable(palette = palette, cornerRadius = tokens.radiusSm, borderlessWhenIdle = true) {
                                searchQuery = ""
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        VectorIcon("CLOSE", palette.textMuted, Modifier.size(safeMetrics.iconXs))
                    }
                }
            }

            // History Records List or Empty State
            if (filtered.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .clip(RoundedCornerShape(tokens.radiusLg))
                        .background(Color(0x16FFFFFF)),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(tokens.spaceXs)
                    ) {
                        VectorIcon("HISTORY", palette.textMuted, Modifier.size(safeMetrics.iconLg))
                        Text(
                            text = if (searchQuery.isNotBlank()) "No matching history entries" else "Browsing history is empty",
                            color = palette.textPrimary,
                            fontSize = safeMetrics.bodySp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Sites you visit in ShreeSurf appear here for 1-click access and easy clearing.",
                            color = palette.textMuted,
                            fontSize = safeMetrics.captionSp
                        )
                    }
                }
            } else {
                val historyListState = rememberLazyListState()
                LazyColumn(
                    state = historyListState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .tvDpadScrollContainer(historyListState, isVertical = true),
                    verticalArrangement = Arrangement.spacedBy(safeMetrics.gapSm)
                ) {
                    itemsIndexed(filtered, key = { idx, item -> "hist_${item.id.ifBlank { item.url }}_${item.timestamp}_$idx" }) { _, item ->
                        HistoryRowItem(
                            item = item,
                            formattedTime = timeFormatter.format(Date(item.timestamp)),
                            palette = palette,
                            onOpen = { onSelectUrl(item.url) },
                            onDelete = { onDeleteItem(item.id) }
                        )
                    }
                }
            }
        }
        }
        }
    }
}

@Composable
private fun HistoryRowItem(
    item: BrowserHistoryItem,
    formattedTime: String,
    palette: NexusPalette,
    onOpen: () -> Unit,
    onDelete: () -> Unit
) {
    val metrics = LocalNexusMetrics.current
    val tokens = LocalNexusTokens.current
    val domainLetter = remember(item.url) {
        val host = runCatching { Uri.parse(item.url).host.orEmpty().removePrefix("www.") }.getOrDefault("")
        host.firstOrNull()?.uppercaseChar()?.toString() ?: "W"
    }

    // Sibling non-nested focus targets: main row opens site, trailing trash icon deletes this entry
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(tokens.radiusMd))
            .background(Color(0x28000000))
            .border(metrics.hairlineWidth, palette.glassHairline, RoundedCornerShape(tokens.radiusMd))
            .padding(horizontal = tokens.spaceXs, vertical = tokens.spaceXs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(tokens.spaceXs)
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .tvGlassFocusable(palette = palette, cornerRadius = tokens.radiusSm, borderlessWhenIdle = true) {
                    onOpen()
                }
                .padding(horizontal = tokens.spaceXs, vertical = tokens.spaceXs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(tokens.spaceSm)
        ) {
            Box(
                modifier = Modifier
                    .size(metrics.badgeSquareSize)
                    .clip(CircleShape)
                    .background(palette.accent.copy(alpha = 0.18f))
                    .border(metrics.hairlineWidth, palette.accent.copy(alpha = 0.35f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = domainLetter,
                    color = palette.accent,
                    fontSize = metrics.bodySp,
                    fontWeight = FontWeight.Bold
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.title.ifBlank { item.url },
                    color = palette.textPrimary,
                    fontSize = metrics.bodySp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = item.url,
                    color = palette.textSecondary,
                    fontSize = metrics.captionSp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Text(
                text = formattedTime,
                color = palette.textMuted,
                fontSize = metrics.microSp
            )
        }

        Box(
            modifier = Modifier
                .size(metrics.toolbarBtnHeight)
                .tvGlassFocusable(palette = palette, cornerRadius = tokens.radiusSm, borderlessWhenIdle = true) {
                    onDelete()
                },
            contentAlignment = Alignment.Center
        ) {
            VectorIcon("TRASH", palette.textMuted, Modifier.size(metrics.iconSm))
        }
    }
}
