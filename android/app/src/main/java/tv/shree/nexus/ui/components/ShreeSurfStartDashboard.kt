package tv.shree.nexus.ui.components

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tv.shree.nexus.engine.QrRemoteInputMode
import tv.shree.nexus.model.BrowserBookmark
import tv.shree.nexus.model.BrowserHistoryItem

/**
 * Redesigned Cinema Obsidian ShreeSurf Start Dashboard:
 * - Single-row header with live Privacy Telemetry pills (Ads Blocked, Bandwidth Saved, Streams) & VPN toggle
 * - Wide obsidian omnibox with Search/URL input, Go, and Phone QR
 * - Clean 1-stop Speed Dial Cinema Cards (OK opens site; Hold OK opens VPN / Delete action menu — zero micro-button focus clutter!)
 * - Sleek Recent History shelf
 */
@Composable
fun ShreeSurfStartDashboard(
    palette: NexusPalette,
    searchEngineLabel: String,
    lifetimeBlocked: Int,
    lifetimeStreams: Int,
    bookmarks: List<BrowserBookmark>,
    historyItems: List<BrowserHistoryItem>,
    isVpnActive: Boolean,
    onSearchOrNavigate: (String) -> Unit,
    onOpenBookmark: (BrowserBookmark) -> Unit,
    onToggleBookmarkVpn: (String) -> Unit,
    onOpenVpnPanel: () -> Unit,
    onOpenHistory: () -> Unit,
    onAddBookmark: (title: String, url: String, useVpn: Boolean) -> Unit,
    onRemoveBookmark: (String) -> Unit,
    onOpenQrDialog: (QrRemoteInputMode) -> Unit,
    channelController: TvChannelController = rememberTvChannelController(),
    onExitUpToToolbar: () -> Unit = {}
) {
    val metrics = LocalNexusMetrics.current
    var query by remember { mutableStateOf("") }
    var showAddPin by remember { mutableStateOf(false) }
    var newPinTitle by remember { mutableStateOf("") }
    var newPinUrl by remember { mutableStateOf("") }
    var newPinUseVpn by remember { mutableStateOf(false) }
    var menuBookmark by remember { mutableStateOf<BrowserBookmark?>(null) }
    val estimatedMbSaved = "%.1f MB".format(lifetimeBlocked * 0.14f)
    val speedDialGridState = rememberLazyGridState()
    val historyRowState = rememberLazyListState()
    var dialGridCols by remember { mutableIntStateOf(3) }
    val recentHistory = remember(historyItems) { historyItems.take(8) }

    BackHandler(enabled = showAddPin || menuBookmark != null) {
        if (menuBookmark != null) menuBookmark = null else showAddPin = false
    }

    // Keep row specs synchronized for Speed Dial grid and Recent History ribbon scroll-ahead
    SideEffect {
        val specs = mutableListOf<TvChannelRowSpec>()
        specs += TvChannelRowSpec(rowId = 0, itemCount = 1, sectionGroup = 0)
        specs += TvChannelRowSpec(rowId = 1, itemCount = 3, sectionGroup = 1)
        specs += TvChannelRowSpec(rowId = 2, itemCount = 3, sectionGroup = 2)
        if (showAddPin) {
            specs += TvChannelRowSpec(rowId = 3, itemCount = 4, sectionGroup = 3)
        }
        if (bookmarks.isNotEmpty()) {
            val cols = dialGridCols.coerceAtLeast(1)
            val rowsCount = (bookmarks.size + cols - 1) / cols
            for (r in 0 until rowsCount) {
                val itemsInRow = minOf(cols, bookmarks.size - r * cols)
                specs += TvChannelRowSpec(rowId = 100 + r, itemCount = itemsInRow, sectionGroup = 100)
            }
        }
        if (recentHistory.isNotEmpty()) {
            specs += TvChannelRowSpec(
                rowId = 500,
                itemCount = recentHistory.size + 1,
                sectionGroup = 500,
                scrollToItem = { col ->
                    if (col < recentHistory.size && historyRowState.layoutInfo.visibleItemsInfo.none { it.index == col }) {
                        historyRowState.scrollToItem(col)
                    }
                }
            )
        }
        channelController.setRowSpecs(
            specs = specs,
            onScrollToRow = { targetRowId, targetCol ->
                if (targetRowId in 100..499 && bookmarks.isNotEmpty()) {
                    val idx = ((targetRowId - 100) * dialGridCols.coerceAtLeast(1) + targetCol)
                        .coerceIn(0, bookmarks.lastIndex)
                    if (speedDialGridState.layoutInfo.visibleItemsInfo.none { it.index == idx }) {
                        speedDialGridState.scrollToItem(idx)
                    }
                }
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Transparent)
            .padding(horizontal = metrics.padH, vertical = metrics.padV),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Sleek Cinema Brand + Live Privacy Telemetry Header
        CinemaCommandBar(palette = palette) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(palette.accent.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    VectorIcon("BROWSER", palette.accent, Modifier.size(16.dp))
                }
                Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
                    Text(
                        text = "ShreeSurf",
                        color = palette.textPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                    Text(
                        text = "Shield Active",
                        color = palette.accent,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            Spacer(Modifier.weight(1f))

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CinemaTelemetryPill(
                    label = "Blocked",
                    value = lifetimeBlocked.toString(),
                    accentColor = palette.accent,
                    palette = palette,
                    iconType = "SHIELD"
                )
                CinemaTelemetryPill(
                    label = "Saved",
                    value = estimatedMbSaved,
                    accentColor = palette.secondary,
                    palette = palette
                )
                CinemaTelemetryPill(
                    label = "Streams",
                    value = lifetimeStreams.toString(),
                    accentColor = palette.textPrimary,
                    palette = palette,
                    iconType = "STREAM"
                )
                Row(
                    modifier = Modifier
                        .tvChannelNode(
                            controller = channelController,
                            rowId = 0,
                            colIndex = 0,
                            onEdgeOverride = { key ->
                                if (key == Key.DirectionUp) {
                                    onExitUpToToolbar()
                                    true
                                } else {
                                    false
                                }
                            }
                        )
                        .tvGlassFocusable(palette = palette, isSelected = isVpnActive, cornerRadius = 10.dp) {
                            onOpenVpnPanel()
                        }
                        .padding(horizontal = 11.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    VectorIcon("VPN", if (isVpnActive) palette.accent else palette.textSecondary, Modifier.size(13.dp))
                    Text(
                        text = if (isVpnActive) "VPN Active" else "VPN Tunnel",
                        color = if (isVpnActive) palette.accent else palette.textPrimary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        // 2. Hero Obsidian Search & URL Bar with Mobile QR Input
        CinemaCommandBar(palette = palette, cornerRadius = 14.dp, verticalPadding = 8.dp) {
            VectorIcon("SEARCH", palette.accent, Modifier.size(16.dp))
            TvGlassTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = "Search $searchEngineLabel or enter website URL...",
                palette = palette,
                fontSize = 13.5.sp,
                cornerRadius = 9.dp,
                horizontalPadding = 8.dp,
                verticalPadding = 5.dp,
                backgroundColor = Color.Transparent,
                imeAction = ImeAction.Search,
                onSubmitText = { submitted ->
                    if (submitted.isNotBlank()) onSearchOrNavigate(submitted)
                },
                modifier = Modifier.weight(1f),
                focusModifier = Modifier.tvChannelNode(channelController, rowId = 1, colIndex = 0)
            )
            Box(
                modifier = Modifier
                    .tvChannelNode(channelController, rowId = 1, colIndex = 1)
                    .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = 9.dp) {
                        if (query.isNotBlank()) onSearchOrNavigate(query)
                    }
                    .padding(horizontal = 16.dp, vertical = 7.dp)
            ) {
                Text("Go", color = palette.accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
            Row(
                modifier = Modifier
                    .tvChannelNode(channelController, rowId = 1, colIndex = 2)
                    .tvGlassFocusable(palette = palette, cornerRadius = 9.dp) {
                        onOpenQrDialog(QrRemoteInputMode.BROWSER_URL)
                    }
                    .padding(horizontal = 11.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                VectorIcon("QR_CODE", palette.accent, Modifier.size(14.dp))
                Text("Phone QR", color = palette.accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }

        // 3. Speed Dial Header & Quick Actions
        CinemaSectionHeader(
            title = "Speed Dial",
            countBadge = if (bookmarks.isNotEmpty()) "${bookmarks.size} pinned • Hold OK for VPN / Remove" else null,
            palette = palette,
            trailingAction = {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .tvChannelNode(channelController, rowId = 2, colIndex = 0)
                            .tvGlassFocusable(palette = palette, cornerRadius = 9.dp) {
                                onOpenHistory()
                            }
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        VectorIcon("HISTORY", palette.secondary, Modifier.size(13.dp))
                        Text(
                            text = if (historyItems.isNotEmpty()) "History (${historyItems.size})" else "History",
                            color = palette.textPrimary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Row(
                        modifier = Modifier
                            .tvChannelNode(channelController, rowId = 2, colIndex = 1)
                            .tvGlassFocusable(palette = palette, cornerRadius = 9.dp) {
                                onOpenQrDialog(QrRemoteInputMode.BROWSER_QUICK_SITE)
                            }
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        VectorIcon("QR_CODE", palette.accent, Modifier.size(12.dp))
                        Text("QR Pin", color = palette.accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                    Row(
                        modifier = Modifier
                            .tvChannelNode(channelController, rowId = 2, colIndex = 2)
                            .tvGlassFocusable(palette = palette, isSelected = showAddPin, cornerRadius = 9.dp) {
                                showAddPin = !showAddPin
                            }
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        VectorIcon("PLUS", palette.accent, Modifier.size(12.dp))
                        Text(
                            text = if (showAddPin) "Cancel" else "Add Site",
                            color = palette.textPrimary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        )

        // Inline Add Quick Site Bar
        if (showAddPin) {
            CinemaCommandBar(palette = palette, cornerRadius = 12.dp, verticalPadding = 8.dp) {
                StartInlineField(
                    value = newPinTitle,
                    placeholder = "Title (e.g. Movies)",
                    palette = palette,
                    modifier = Modifier.weight(0.28f),
                    focusModifier = Modifier.tvChannelNode(channelController, rowId = 3, colIndex = 0)
                ) { newPinTitle = it }
                StartInlineField(
                    value = newPinUrl,
                    placeholder = "URL (e.g. example.com)",
                    palette = palette,
                    modifier = Modifier.weight(0.46f),
                    focusModifier = Modifier.tvChannelNode(channelController, rowId = 3, colIndex = 1)
                ) { newPinUrl = it }
                Row(
                    modifier = Modifier
                        .tvChannelNode(channelController, rowId = 3, colIndex = 2)
                        .tvGlassFocusable(palette = palette, isSelected = newPinUseVpn, cornerRadius = 8.dp) {
                            newPinUseVpn = !newPinUseVpn
                        }
                        .padding(horizontal = 9.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    VectorIcon("VPN", if (newPinUseVpn) palette.accent else palette.textMuted, Modifier.size(12.dp))
                    Text(
                        text = if (newPinUseVpn) "VPN" else "Direct",
                        color = if (newPinUseVpn) palette.accent else palette.textMuted,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Box(
                    modifier = Modifier
                        .tvChannelNode(channelController, rowId = 3, colIndex = 3)
                        .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = 8.dp) {
                            val cleanUrl = newPinUrl.trim()
                            if (cleanUrl.isNotBlank()) {
                                val normalized = if (cleanUrl.startsWith("http://") || cleanUrl.startsWith("https://")) {
                                    cleanUrl
                                } else {
                                    "https://$cleanUrl"
                                }
                                val title = newPinTitle.trim().ifBlank {
                                    runCatching { Uri.parse(normalized).host.orEmpty() }.getOrDefault(cleanUrl)
                                }
                                onAddBookmark(title, normalized, newPinUseVpn)
                                newPinTitle = ""
                                newPinUrl = ""
                                showAddPin = false
                            }
                        }
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                ) {
                    Text("Pin", color = palette.accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        // 4. Clean 1-Focus-Stop Speed Dial Grid
        if (bookmarks.isEmpty()) {
            CinemaEmptyStateCard(
                iconType = "BOOKMARK",
                title = "Speed Dial Ready",
                subtitle = "Tap '+ Add Site', 'QR Pin', or bookmark any website from the address bar.",
                palette = palette,
                modifier = Modifier.weight(1f)
            )
        } else {
            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                val dialCols = metrics.gridColumnsFor(maxWidth, targetCardWidth = 195.dp, minCols = 2, maxCols = 4)
                SideEffect { dialGridCols = dialCols }
                LazyVerticalGrid(
                    state = speedDialGridState,
                    columns = GridCells.Fixed(dialCols),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .tvLazyFocusMemory()
                ) {
                    gridItemsIndexed(bookmarks, key = { _, bm -> bm.id }) { bmIdx, bm ->
                        val cleanDomain = remember(bm.url) {
                            runCatching { Uri.parse(bm.url).host.orEmpty().removePrefix("www.") }
                                .getOrDefault(bm.url.removePrefix("https://").removePrefix("http://"))
                        }
                        val r = bmIdx / dialCols.coerceAtLeast(1)
                        val c = bmIdx % dialCols.coerceAtLeast(1)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .tvChannelNode(channelController, rowId = 100 + r, colIndex = c)
                                .tvGlassFocusable(
                                    palette = palette,
                                    isSelected = bm.useVpn,
                                    cornerRadius = 13.dp,
                                    onLongClick = { menuBookmark = bm }
                                ) {
                                    onOpenBookmark(bm)
                                }
                                .padding(horizontal = 12.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(palette.accent.copy(alpha = 0.16f))
                                    .border(0.8.dp, palette.accent.copy(alpha = 0.36f), RoundedCornerShape(10.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = bm.title.firstOrNull()?.uppercaseChar()?.toString() ?: "S",
                                    color = palette.accent,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.ExtraBold
                                )
                            }
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = bm.title,
                                    color = palette.textPrimary,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = cleanDomain,
                                    color = palette.textMuted,
                                    fontSize = 10.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (bm.useVpn) {
                                Text(
                                    text = "VPN",
                                    color = Color.Black,
                                    fontSize = 8.5.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(palette.accent)
                                        .padding(horizontal = 5.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        // 5. Recent History Ribbon
        if (recentHistory.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                CinemaSectionHeader(
                    title = "Recent History",
                    palette = palette,
                    iconType = "HISTORY",
                    trailingAction = {
                        Box(
                            modifier = Modifier
                                .tvChannelNode(channelController, rowId = 500, colIndex = recentHistory.size)
                                .tvGlassFocusable(palette = palette, cornerRadius = 8.dp, borderlessWhenIdle = true) {
                                    onOpenHistory()
                                }
                                .padding(horizontal = 9.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = "View All / Clear",
                                color = palette.accent,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                )

                LazyRow(
                    state = historyRowState,
                    horizontalArrangement = Arrangement.spacedBy(11.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .tvLazyFocusMemory()
                ) {
                    itemsIndexed(recentHistory, key = { _, it -> it.id }) { histIdx, item ->
                        val host = remember(item.url) {
                            runCatching { Uri.parse(item.url).host.orEmpty().removePrefix("www.") }.getOrDefault(item.url)
                        }
                        val initial = host.firstOrNull()?.uppercaseChar()?.toString() ?: "W"
                        Row(
                            modifier = Modifier
                                .width(metrics.pctW(0.20f, min = 144.dp, max = 216.dp))
                                .tvChannelNode(channelController, rowId = 500, colIndex = histIdx)
                                .tvGlassFocusable(palette = palette, cornerRadius = 11.dp) {
                                    onSearchOrNavigate(item.url)
                                }
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(24.dp)
                                    .clip(CircleShape)
                                    .background(palette.secondary.copy(alpha = 0.18f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = initial,
                                    color = palette.secondary,
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.title.ifBlank { host },
                                    color = palette.textPrimary,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = host,
                                    color = palette.textMuted,
                                    fontSize = 9.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // Hold OK Action Menu for Speed Dial Pins (Open, Toggle VPN, Remove)
    menuBookmark?.let { bm ->
        TvItemActionMenuDialog(
            title = bm.title,
            subtitle = bm.url,
            palette = palette,
            actions = listOf(
                TvActionMenuItem(icon = "BROWSER", label = "Open Website", isHighlighted = true) {
                    menuBookmark = null
                    onOpenBookmark(bm)
                },
                TvActionMenuItem(
                    icon = "VPN",
                    label = if (bm.useVpn) "Disable VPN for Site" else "Always Open with VPN"
                ) {
                    menuBookmark = null
                    onToggleBookmarkVpn(bm.id)
                },
                TvActionMenuItem(icon = "TRASH", label = "Remove from Speed Dial", isDanger = true) {
                    menuBookmark = null
                    onRemoveBookmark(bm.id)
                }
            ),
            onDismiss = { menuBookmark = null }
        )
    }
}

@Composable
private fun StartInlineField(
    value: String,
    placeholder: String,
    palette: NexusPalette,
    modifier: Modifier = Modifier,
    focusModifier: Modifier = Modifier,
    onValueChange: (String) -> Unit
) {
    TvGlassTextField(
        value = value,
        onValueChange = onValueChange,
        placeholder = placeholder,
        palette = palette,
        fontSize = 12.sp,
        cornerRadius = 8.dp,
        horizontalPadding = 10.dp,
        verticalPadding = 7.dp,
        backgroundColor = Color(0x52000000),
        modifier = modifier,
        focusModifier = focusModifier
    )
}
