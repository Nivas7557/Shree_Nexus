package tv.shree.nexus.ui.components

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tv.shree.nexus.engine.QrRemoteInputMode
import tv.shree.nexus.model.BrowserBookmark
import tv.shree.nexus.model.BrowserHistoryItem
import kotlin.math.abs

private val TILE_ACCENT_POOL = listOf(
    Color(0xFF00F5D4),
    Color(0xFF38BDF8),
    Color(0xFFA78BFA),
    Color(0xFFF472B6),
    Color(0xFFFFD166),
    Color(0xFF34D399)
)

private fun tileAccentFor(seed: String): Color {
    if (seed.isBlank()) return TILE_ACCENT_POOL.first()
    return TILE_ACCENT_POOL[abs(seed.hashCode()) % TILE_ACCENT_POOL.size]
}

/**
 * Clean Desktop New-Tab Workspace for ShreeSurf:
 * - Atmospheric dark-glass header with live Shield/Radar telemetry & interactive VPN/History status chips
 * - Centered Desktop Search & URL Command Dock with Phone QR input
 * - Crisp multi-column Desktop Speed Dial tiles (click opens; Hold OK / Menu edits VPN or removes)
 * - Clean Recently Visited desktop chips strip
 *
 * Uses a single verticalScroll container with static chunked rows so TvDpadEngine traverses
 * top-to-bottom cleanly without LazyGrid scroll traps or focus halo clipping.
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
    vpnStatusSummary: String = "",
    onSearchOrNavigate: (String) -> Unit,
    onOpenBookmark: (BrowserBookmark) -> Unit,
    onToggleBookmarkVpn: (String) -> Unit,
    onOpenVpnPanel: () -> Unit,
    onOpenHistory: () -> Unit,
    onAddBookmark: (title: String, url: String, useVpn: Boolean) -> Unit,
    onRemoveBookmark: (String) -> Unit,
    onOpenQrDialog: (QrRemoteInputMode) -> Unit
) {
    val metrics = LocalNexusMetrics.current
    val scrollState = rememberScrollState()
    var query by remember { mutableStateOf("") }
    var showAddPin by remember { mutableStateOf(false) }
    var newPinTitle by remember { mutableStateOf("") }
    var newPinUrl by remember { mutableStateOf("") }
    var newPinUseVpn by remember { mutableStateOf(false) }
    var menuBookmark by remember { mutableStateOf<BrowserBookmark?>(null) }

    val estimatedMbSaved = remember(lifetimeBlocked) { "%.1f MB".format(lifetimeBlocked * 0.14f) }
    val recentHistory = remember(historyItems) { historyItems.take(4) }

    BackHandler(enabled = showAddPin || menuBookmark != null) {
        if (menuBookmark != null) {
            menuBookmark = null
        } else {
            showAddPin = false
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Transparent),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 1080.dp)
                .tvDpadScrollContainer(scrollState, isVertical = true)
                .verticalScroll(scrollState)
                .padding(horizontal = metrics.padH, vertical = metrics.padV),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // 1. Desktop Top Identity & Telemetry Bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(palette.accent.copy(alpha = 0.14f))
                            .border(1.dp, palette.accent.copy(alpha = 0.40f), RoundedCornerShape(12.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        VectorIcon("BROWSER", palette.accent, Modifier.size(20.dp))
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "ShreeSurf Desktop",
                            color = palette.textPrimary,
                            fontSize = metrics.headingSp,
                            fontWeight = FontWeight.Bold
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "$lifetimeBlocked ads blocked ($estimatedMbSaved)",
                                color = palette.accent,
                                fontSize = metrics.captionSp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text("•", color = palette.textMuted, fontSize = metrics.captionSp)
                            Text(
                                text = "$lifetimeStreams streams captured",
                                color = palette.textSecondary,
                                fontSize = metrics.captionSp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .testTag("surf_dashboard_vpn_tunnel")
                            .tvGlassFocusable(palette = palette, isSelected = isVpnActive, cornerRadius = 11.dp) {
                                onOpenVpnPanel()
                            }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(if (isVpnActive) Color(0xFF34D399) else palette.textMuted.copy(alpha = 0.5f))
                        )
                        VectorIcon("VPN", if (isVpnActive) palette.accent else palette.textSecondary, Modifier.size(14.dp))
                        Text(
                            text = if (isVpnActive) vpnStatusSummary.ifBlank { "VPN Protected" } else "ShreeVPN Off",
                            color = if (isVpnActive) palette.accent else palette.textPrimary,
                            fontSize = metrics.labelSp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                    }

                    Row(
                        modifier = Modifier
                            .testTag("surf_sd_history_btn")
                            .tvGlassFocusable(palette = palette, cornerRadius = 11.dp) {
                                onOpenHistory()
                            }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        VectorIcon("HISTORY", palette.secondary, Modifier.size(14.dp))
                        Text(
                            text = if (historyItems.isNotEmpty()) "History (${historyItems.size})" else "History",
                            color = palette.textPrimary,
                            fontSize = metrics.labelSp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                    }
                }
            }

            // 2. Centered Desktop Search & Command Dock
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(palette.cardSurfaceBase.copy(alpha = 0.86f))
                    .border(1.dp, palette.glassHairline, RoundedCornerShape(16.dp))
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                VectorIcon("SEARCH", palette.accent, Modifier.size(18.dp))
                TvGlassTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = "Search $searchEngineLabel or enter any website URL...",
                    palette = palette,
                    fontSize = 14.sp,
                    cornerRadius = 10.dp,
                    horizontalPadding = 8.dp,
                    verticalPadding = 6.dp,
                    backgroundColor = Color.Transparent,
                    imeAction = ImeAction.Search,
                    onSubmitText = { submitted ->
                        if (submitted.isNotBlank()) onSearchOrNavigate(submitted)
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("surf_hero_search_input")
                )
                Box(
                    modifier = Modifier
                        .testTag("surf_hero_go")
                        .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = 10.dp) {
                            if (query.isNotBlank()) onSearchOrNavigate(query)
                        }
                        .padding(horizontal = 18.dp, vertical = 8.dp)
                ) {
                    Text("Search", color = palette.accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                Row(
                    modifier = Modifier
                        .testTag("surf_hero_qr")
                        .tvGlassFocusable(palette = palette, cornerRadius = 10.dp) {
                            onOpenQrDialog(QrRemoteInputMode.BROWSER_URL)
                        }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    VectorIcon("QR_CODE", palette.accent, Modifier.size(14.dp))
                    Text("Phone QR", color = palette.textPrimary, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                }
            }

            // 3. Speed Dial Section Header + Quick Pin Controls
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    VectorIcon("BOOKMARK", palette.accent, Modifier.size(16.dp))
                    Text(
                        text = "Speed Dial",
                        color = palette.textPrimary,
                        fontSize = metrics.headingSp,
                        fontWeight = FontWeight.Bold
                    )
                    if (bookmarks.isNotEmpty()) {
                        Text(
                            text = "${bookmarks.size} pinned • Hold OK for VPN / Remove",
                            color = palette.textMuted,
                            fontSize = metrics.captionSp
                        )
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .testTag("surf_sd_qr_pin_btn")
                            .tvGlassFocusable(palette = palette, cornerRadius = 9.dp) {
                                onOpenQrDialog(QrRemoteInputMode.BROWSER_QUICK_SITE)
                            }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        VectorIcon("QR_CODE", palette.accent, Modifier.size(13.dp))
                        Text("QR Pin", color = palette.accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }

                    Row(
                        modifier = Modifier
                            .testTag("surf_sd_add_site_btn")
                            .tvGlassFocusable(palette = palette, isSelected = showAddPin, cornerRadius = 9.dp) {
                                showAddPin = !showAddPin
                            }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        VectorIcon("PLUS", palette.accent, Modifier.size(13.dp))
                        Text(
                            text = if (showAddPin) "Cancel" else "Pin Site",
                            color = palette.textPrimary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            // Optional Inline Pin Site Form
            if (showAddPin) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(13.dp))
                        .background(palette.cardSurfaceBase.copy(alpha = 0.90f))
                        .border(1.dp, palette.accent.copy(alpha = 0.40f), RoundedCornerShape(13.dp))
                        .padding(horizontal = 10.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    StartInlineField(
                        value = newPinTitle,
                        placeholder = "Site Name (e.g. News)",
                        palette = palette,
                        modifier = Modifier
                            .weight(0.28f)
                            .testTag("surf_add_site_title")
                    ) { newPinTitle = it }
                    StartInlineField(
                        value = newPinUrl,
                        placeholder = "Address (e.g. example.com)",
                        palette = palette,
                        modifier = Modifier
                            .weight(0.46f)
                            .testTag("surf_add_site_url")
                    ) { newPinUrl = it }
                    Row(
                        modifier = Modifier
                            .testTag("surf_add_site_vpn_toggle")
                            .tvGlassFocusable(palette = palette, isSelected = newPinUseVpn, cornerRadius = 9.dp) {
                                newPinUseVpn = !newPinUseVpn
                            }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        VectorIcon("VPN", if (newPinUseVpn) palette.accent else palette.textMuted, Modifier.size(13.dp))
                        Text(
                            text = if (newPinUseVpn) "VPN" else "Direct",
                            color = if (newPinUseVpn) palette.accent else palette.textMuted,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Box(
                        modifier = Modifier
                            .testTag("surf_add_site_pin_btn")
                            .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = 9.dp) {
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
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                    ) {
                        Text("Pin", color = palette.accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            // 4. Desktop Speed Dial Tiles Grid (chunked Rows for flawless D-Pad row-by-row traversal)
            if (bookmarks.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(148.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(palette.cardSurfaceBase.copy(alpha = 0.56f))
                        .border(0.8.dp, palette.glassHairline, RoundedCornerShape(16.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        VectorIcon("BOOKMARK", palette.textMuted, Modifier.size(26.dp))
                        Text("No pinned shortcuts yet", color = palette.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        Text("Click 'Pin Site', 'QR Pin', or star any webpage in the address bar.", color = palette.textMuted, fontSize = 11.5.sp)
                    }
                }
            } else {
                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                    val dialCols = metrics.gridColumnsFor(maxWidth, targetCardWidth = 205.dp, minCols = 2, maxCols = 4)
                    val rows = remember(bookmarks, dialCols) { bookmarks.chunked(dialCols) }
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        rows.forEachIndexed { rowIdx, rowItems ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                rowItems.forEachIndexed { colIdx, bm ->
                                    val bmIdx = rowIdx * dialCols + colIdx
                                    val cleanDomain = remember(bm.url) {
                                        runCatching { Uri.parse(bm.url).host.orEmpty().removePrefix("www.") }
                                            .getOrDefault(bm.url.removePrefix("https://").removePrefix("http://"))
                                    }
                                    val tileColor = remember(cleanDomain) { tileAccentFor(cleanDomain) }
                                    Row(
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("surf_speed_dial_card_$bmIdx")
                                            .tvGlassFocusable(
                                                palette = palette,
                                                isSelected = bm.useVpn,
                                                cornerRadius = 14.dp,
                                                onLongClick = { menuBookmark = bm }
                                            ) { onOpenBookmark(bm) }
                                            .padding(horizontal = 13.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(11.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(36.dp)
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(tileColor.copy(alpha = 0.16f))
                                                .border(0.9.dp, tileColor.copy(alpha = 0.42f), RoundedCornerShape(10.dp)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = bm.title.firstOrNull()?.uppercaseChar()?.toString() ?: "S",
                                                color = tileColor,
                                                fontSize = 15.sp,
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
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = cleanDomain,
                                                color = palette.textMuted,
                                                fontSize = 10.5.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        if (bm.useVpn) {
                                            Text(
                                                text = "VPN",
                                                color = Color.Black,
                                                fontSize = 9.sp,
                                                fontWeight = FontWeight.ExtraBold,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(5.dp))
                                                    .background(palette.accent)
                                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                }
                                repeat(dialCols - rowItems.size) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }

            // 5. Recent Visited Strip
            if (recentHistory.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            VectorIcon("CLOCK", palette.secondary, Modifier.size(14.dp))
                            Text(
                                text = "Recently Visited",
                                color = palette.textSecondary,
                                fontSize = metrics.labelSp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Box(
                            modifier = Modifier
                                .testTag("surf_history_view_all_btn")
                                .tvGlassFocusable(palette = palette, cornerRadius = 8.dp, borderlessWhenIdle = true) {
                                    onOpenHistory()
                                }
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        ) {
                            Text(
                                text = "View All / Clear",
                                color = palette.accent,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        recentHistory.forEachIndexed { histIdx, item ->
                            val host = remember(item.url) {
                                runCatching { Uri.parse(item.url).host.orEmpty().removePrefix("www.") }.getOrDefault(item.url)
                            }
                            val initial = host.firstOrNull()?.uppercaseChar()?.toString() ?: "W"
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("surf_history_card_$histIdx")
                                    .tvGlassFocusable(palette = palette, cornerRadius = 11.dp) {
                                        onSearchOrNavigate(item.url)
                                    }
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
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
    }

    // Hold-OK Action Menu for Speed Dial Pins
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
