package tv.shree.nexus.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import tv.shree.nexus.engine.NexusFormatters
import tv.shree.nexus.model.EpgProgram
import tv.shree.nexus.model.IptvPlaylistSource
import tv.shree.nexus.model.LiveTvChannel
import tv.shree.nexus.model.LiveTvUiMode
import tv.shree.nexus.model.NexusSettingsState
import java.util.Locale
import kotlin.math.abs

// Deterministic jewel-tone channel emblem badge derived from channel name initials (zero external logo loading lag!)
@Composable
fun ChannelMonogramBadge(
    channelName: String,
    size: Dp = 32.dp,
    isActive: Boolean = false,
    accent: Color
) {
    val initials = remember(channelName) {
        val parts = channelName.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        when {
            parts.size >= 2 -> "${parts[0].first()}${parts[1].first()}".uppercase(Locale.US)
            parts.size == 1 -> parts[0].take(2).uppercase(Locale.US)
            else -> "TV"
        }
    }
    val gradientColors = remember(channelName) {
        val swatches = listOf(
            listOf(Color(0xFF00C9A7), Color(0xFF0081CF)),
            listOf(Color(0xFF845EC2), Color(0xFFD65DB1)),
            listOf(Color(0xFFFF6F91), Color(0xFFFF9671)),
            listOf(Color(0xFF2C73D2), Color(0xFF008F7A)),
            listOf(Color(0xFF00B4D8), Color(0xFF7209B7)),
            listOf(Color(0xFFF59E0B), Color(0xFFEF4444)),
            listOf(Color(0xFF10B981), Color(0xFF3B82F6))
        )
        swatches[(channelName.hashCode() and 0x7FFFFFFF) % swatches.size]
    }
    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(size * 0.28f))
            .background(Brush.linearGradient(gradientColors))
            .border(
                width = if (isActive) 1.4.dp else 0.6.dp,
                color = if (isActive) accent else Color(0x44FFFFFF),
                shape = RoundedCornerShape(size * 0.28f)
            ),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = initials,
            color = Color.White,
            fontSize = (size.value * 0.34f).sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = 0.5.sp
        )
    }
}

// Formats epoch millis into a short local clock label for EPG cards via shared ThreadLocal formatter.
private fun formatEpgClock(epochMs: Long): String = NexusFormatters.formatClockHm(epochMs)

// =================================================================================================
// MODE 1: CINEMA STAGE + FLOATING CHANNEL RIBBON (Default Signature ShreeNexus Live TV Experience)
// Top 58%: Wide frameless live theater stage with soft vignette & floating LIVE/EPG controls
// Bottom 42%: Single horizontal category strip + large horizontal channel ribbon cards
// =================================================================================================
@Composable
fun LiveTvCinemaStageLayout(
    isScreenActive: Boolean = true,
    activeSource: IptvPlaylistSource?,
    sources: List<IptvPlaylistSource>,
    allChannels: List<LiveTvChannel>,
    filteredChannels: List<LiveTvChannel>,
    recentChannels: List<LiveTvChannel>,
    categories: List<String>,
    selectedCategory: String,
    favoritesOnlyTab: Boolean,
    searchQuery: String,
    activeChannel: LiveTvChannel?,
    favorites: Set<String>,
    deadChannelUrls: Set<String>,
    isBuffering: Boolean,
    isMuted: Boolean,
    streamTechBadge: String,
    sleepRemainingMin: Int,
    settings: NexusSettingsState,
    palette: NexusPalette,
    resolveNowNext: (LiveTvChannel?) -> Pair<EpgProgram?, EpgProgram?>,
    onSelectSource: (String) -> Unit,
    onRefreshSource: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenSources: () -> Unit,
    onSearchChange: (String) -> Unit,
    onSelectCategory: (String) -> Unit,
    onToggleFavoritesOnly: () -> Unit,
    onSelectChannel: (LiveTvChannel, Boolean) -> Unit,
    onToggleFavorite: (LiveTvChannel) -> Unit,
    onToggleMute: () -> Unit,
    onCycleSleepTimer: () -> Unit,
    onEnterFullscreen: () -> Unit,
    videoSurface: @Composable (Modifier) -> Unit
) {
    val ch = activeChannel
    val (nowProg, nextProg) = resolveNowNext(ch)
    var showRecentFilter by remember { mutableStateOf(false) }
    val displayChannels = remember(showRecentFilter, recentChannels, filteredChannels) {
        if (showRecentFilter && recentChannels.isNotEmpty()) recentChannels else filteredChannels
    }

    val sourceRowState = rememberLazyListState()
    val catRowState = rememberLazyListState()
    val ribbonRowState = rememberLazyListState()

    val hasClear = searchQuery.isNotEmpty()
    val hasSources = sources.size > 1
    val hasRefresh = activeSource != null
    val hasRecentCat = recentChannels.isNotEmpty()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .tvDpadWorkspaceLayer(
                layerId = "live_cinema_stage",
                isScreenActive = isScreenActive
            )
            .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Unified Cinema Obsidian Top Command Bar (Live Identity + Search + Playlist Chips + Actions)
        CinemaCommandBar(palette = palette, modifier = Modifier.focusGroup()) {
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
                    VectorIcon("LIVE_TV", palette.accent, Modifier.size(16.dp))
                }
                Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
                    Text(
                        text = "Live TV",
                        color = palette.textPrimary,
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = activeSource?.let { "${it.name} • ${allChannels.size} ch" } ?: "Cinema Stage",
                        color = palette.textMuted,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            // Sleek Obsidian Search Bar
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0x66000000))
                    .border(0.75.dp, palette.glassHairline, RoundedCornerShape(10.dp))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                VectorIcon("SEARCH", palette.accent, Modifier.size(14.dp))
                TvGlassTextField(
                    value = searchQuery,
                    onValueChange = onSearchChange,
                    placeholder = "Search channels or categories...",
                    palette = palette,
                    fontSize = 12.sp,
                    cornerRadius = 7.dp,
                    horizontalPadding = 4.dp,
                    verticalPadding = 2.dp,
                    backgroundColor = Color.Transparent,
                    imeAction = ImeAction.Search,
                    modifier = Modifier.weight(1f)
                )
                if (hasClear) {
                    Box(
                        modifier = Modifier
                            .tvGlassFocusable(palette = palette, cornerRadius = 6.dp, borderlessWhenIdle = true) {
                                onSearchChange("")
                            }
                            .padding(3.dp)
                    ) {
                        VectorIcon("CLOSE", palette.textSecondary, Modifier.size(11.dp))
                    }
                }
            }

            if (hasSources) {
                LazyRow(
                    state = sourceRowState,
                    modifier = Modifier
                        .widthIn(max = 200.dp)
                        .tvDpadScrollContainer(sourceRowState, isVertical = false),
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    itemsIndexed(sources, key = { idx, src -> "stage_src_${src.id}_$idx" }) { _, src ->
                        val selected = src.id == activeSource?.id
                        Box(
                            modifier = Modifier
                                .tvGlassFocusable(palette = palette, isSelected = selected, cornerRadius = 8.dp) {
                                    onSelectSource(src.id)
                                }
                                .padding(horizontal = 9.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = src.name,
                                color = if (selected) palette.accent else palette.textPrimary,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            if (hasRefresh) {
                Box(
                    modifier = Modifier
                        .tvGlassFocusable(palette = palette, cornerRadius = 9.dp) { onRefreshSource() }
                        .padding(8.dp)
                ) {
                    VectorIcon("REFRESH", palette.accent, Modifier.size(14.dp))
                }
            }
            Box(
                modifier = Modifier
                    .tvGlassFocusable(palette = palette, cornerRadius = 9.dp) { onOpenSettings() }
                    .padding(8.dp)
            ) {
                VectorIcon("GEAR", palette.accent, Modifier.size(15.dp))
            }
            Row(
                modifier = Modifier
                    .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = 9.dp) { onOpenSources() }
                    .padding(horizontal = 11.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                VectorIcon("PLUS", palette.accent, Modifier.size(13.dp))
                Text("Playlists", color = palette.accent, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
            }
        }

        // TOP 58%: WIDE FRAMELESS LIVE CINEMA STAGE
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(0.58f)
                .clip(RoundedCornerShape(20.dp))
                .background(Color(0xFF04080C))
                .border(
                    width = 1.dp,
                    brush = Brush.linearGradient(
                        listOf(
                            palette.accent.copy(alpha = 0.48f),
                            palette.glassHairline,
                            palette.secondary.copy(alpha = 0.34f)
                        )
                    ),
                    shape = RoundedCornerShape(20.dp)
                )
        ) {
            // Live video viewport (touch tap -> Fullscreen; D-Pad focuses non-overlapping bottom stage bar or top-right pills)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(ch?.id) {
                        detectTapGestures { if (ch != null) onEnterFullscreen() }
                    },
                contentAlignment = Alignment.Center
            ) {
                if (ch != null && settings.liveTvMiniPreviewEnabled) {
                    videoSurface(Modifier.fillMaxSize())
                } else if (ch != null) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ChannelMonogramBadge(ch.name, size = 48.dp, isActive = true, accent = palette.accent)
                        Text("Mini-Preview Paused (Data Saver)", color = palette.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        Text("Press OK to watch ${ch.name} in Fullscreen", color = palette.textSecondary, fontSize = 11.sp)
                    }
                } else {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(50.dp)
                                .clip(RoundedCornerShape(15.dp))
                                .background(palette.accent.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center
                        ) {
                            VectorIcon("LIVE_TV", palette.accent, Modifier.size(26.dp))
                        }
                        Text("Cinema Stage Ready", color = palette.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        Text("Pick any channel from the ribbon below to begin live playback", color = palette.textSecondary, fontSize = 11.5.sp)
                    }
                }
            }

            // Soft bottom theater scrim blending live video smoothly into HUD
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(112.dp)
                    .align(Alignment.BottomCenter)
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color(0xAA050A0E), Color(0xEA050A0E))
                        )
                    )
            )

            // Top-Left LIVE Pill + Stream Tech Badge
            if (ch != null) {
                Row(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(7.dp))
                            .background(Color(0xD8DC2626))
                            .padding(horizontal = 8.dp, vertical = 3.5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Box(modifier = Modifier.size(5.5.dp).clip(CircleShape).background(Color.White))
                        Text("LIVE", color = Color.White, fontSize = 9.5.sp, fontWeight = FontWeight.ExtraBold)
                    }
                    if (streamTechBadge.isNotBlank()) {
                        Text(
                            text = streamTechBadge,
                            color = Color.White,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(7.dp))
                                .background(Color(0x96000000))
                                .border(0.6.dp, Color(0x33FFFFFF), RoundedCornerShape(7.dp))
                                .padding(horizontal = 8.dp, vertical = 3.5.dp)
                        )
                    }
                    if (isBuffering) {
                        Text(
                            text = "Tuning...",
                            color = palette.accent,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(7.dp))
                                .background(Color(0xA6000000))
                                .padding(horizontal = 8.dp, vertical = 3.5.dp)
                        )
                    }
                }

                // Top-Right Floating Stage Controls (Sleep • Mute • Fullscreen)
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(9.dp))
                            .background(Color(0x96000000))
                            .tvGlassFocusable(palette = palette, isSelected = sleepRemainingMin > 0, cornerRadius = 9.dp) {
                                onCycleSleepTimer()
                            }
                            .padding(horizontal = 9.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        VectorIcon("CLOCK", if (sleepRemainingMin > 0) palette.accent else Color.White, Modifier.size(12.dp))
                        Text(
                            text = if (sleepRemainingMin > 0) "${sleepRemainingMin}m" else "Sleep",
                            color = if (sleepRemainingMin > 0) palette.accent else Color.White,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(9.dp))
                            .background(Color(0x96000000))
                            .tvGlassFocusable(palette = palette, isSelected = isMuted, cornerRadius = 9.dp) { onToggleMute() }
                            .padding(7.dp)
                    ) {
                        VectorIcon(if (isMuted) "MUTE" else "VOLUME", Color.White, Modifier.size(14.dp))
                    }
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(9.dp))
                            .background(Color(0xB8000000))
                            .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = 9.dp) { onEnterFullscreen() }
                            .padding(horizontal = 11.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        VectorIcon("FULLSCREEN", palette.accent, Modifier.size(13.dp))
                        Text("Fullscreen", color = Color.White, fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
                    }
                }

                // Bottom-Left Stage Identity + EPG Hairline (D-Pad OK launches Fullscreen without overlapping top controls)
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .tvGlassFocusable(
                            palette = palette,
                            cornerRadius = 14.dp,
                            borderlessWhenIdle = true,
                            scaleOnFocus = 1.015f
                        ) { onEnterFullscreen() }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        ChannelMonogramBadge(ch.name, size = 34.dp, isActive = true, accent = palette.accent)
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            Text(
                                text = if (settings.liveTvShowChannelNumbers) {
                                    "${ch.channelNumber.toString().padStart(3, '0')}  •  ${ch.name}"
                                } else ch.name,
                                color = Color.White,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (nowProg != null) {
                                    "NOW: ${nowProg.title}" + (nextProg?.let { "   •   NEXT: ${it.title}" } ?: "")
                                } else {
                                    "${ch.groupTitle}   •   Tap stage or press OK for Fullscreen"
                                },
                                color = palette.textSecondary,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    if (nowProg != null) {
                        LinearProgressIndicator(
                            progress = { nowProg.progressFraction() },
                            color = palette.accent,
                            trackColor = Color(0x30FFFFFF),
                            modifier = Modifier
                                .fillMaxWidth(0.55f)
                                .height(3.dp)
                                .clip(RoundedCornerShape(2.dp))
                        )
                    }
                }
            }
        }

        // BOTTOM 42%: FLOATING CATEGORY PILLS + HORIZONTAL CHANNEL RIBBON
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(0.42f),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Single sleek Category & Quick Filter Strip
            LazyRow(
                state = catRowState,
                modifier = Modifier
                    .fillMaxWidth()
                    .tvDpadScrollContainer(catRowState, isVertical = false),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (hasRecentCat) {
                    item(key = "cat_recent") {
                        Row(
                            modifier = Modifier
                                .tvGlassFocusable(
                                    palette = palette,
                                    isSelected = showRecentFilter,
                                    cornerRadius = 10.dp,
                                    borderlessWhenIdle = !showRecentFilter
                                ) {
                                    showRecentFilter = !showRecentFilter
                                }
                                .padding(horizontal = 11.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            VectorIcon("HISTORY", if (showRecentFilter) palette.accent else palette.textSecondary, Modifier.size(12.dp))
                            Text(
                                text = "Recent (${recentChannels.size})",
                                color = if (showRecentFilter) palette.accent else palette.textPrimary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
                itemsIndexed(categories, key = { _, cat -> "stage_cat_$cat" }) { _, cat ->
                    val isSelected = !showRecentFilter && (
                        (cat == "Favorites" && (favoritesOnlyTab || selectedCategory == "Favorites")) ||
                            (!favoritesOnlyTab && selectedCategory == cat)
                        )
                    val isFavCat = cat == "Favorites"
                    Row(
                        modifier = Modifier
                            .tvGlassFocusable(
                                palette = palette,
                                isSelected = isSelected,
                                cornerRadius = 10.dp,
                                borderlessWhenIdle = !isSelected
                            ) {
                                showRecentFilter = false
                                if (isFavCat) {
                                    onSelectCategory("Favorites")
                                } else {
                                    if (favoritesOnlyTab) onToggleFavoritesOnly()
                                    onSelectCategory(cat)
                                }
                            }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        if (isFavCat) {
                            VectorIcon("STAR_FILLED", Color(0xFFF5D687), Modifier.size(12.dp))
                        }
                        Text(
                            text = cat,
                            color = when {
                                isSelected && isFavCat -> Color(0xFFF5D687)
                                isSelected -> palette.accent
                                else -> palette.textPrimary
                            },
                            fontSize = 11.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1
                        )
                    }
                }
            }

            // Horizontal Floating Channel Ribbon Cards
            if (displayChannels.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(14.dp))
                        .background(palette.glossyCardBrush(false, false)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (selectedCategory == "Favorites") "Hold OK on any channel to pin to Favorites" else "No channels match your filter",
                        color = palette.textSecondary,
                        fontSize = 12.sp
                    )
                }
            } else {
                val ribbonMetrics = LocalNexusMetrics.current
                LazyRow(
                    state = ribbonRowState,
                    modifier = Modifier
                        .fillMaxSize()
                        .tvDpadScrollContainer(ribbonRowState, isVertical = false),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(ribbonMetrics.gapMd),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    itemsIndexed(displayChannels, key = { idx, item -> "ribbon_${item.id}_$idx" }) { _, item ->
                        val isCurrent = activeChannel?.id == item.id
                        val isFav = item.streamUrl in favorites
                        val isDead = item.streamUrl in deadChannelUrls
                        val (itemNow, _) = resolveNowNext(item)

                        Column(
                            modifier = Modifier
                                .width(ribbonMetrics.liveChannelCardWidth)
                                .fillMaxHeight()
                                .tvGlassFocusable(
                                    palette = palette,
                                    isSelected = isCurrent,
                                    cornerRadius = 15.dp,
                                    onLongClick = { onToggleFavorite(item) }
                                ) {
                                    onSelectChannel(item, isCurrent)
                                }
                                .padding(12.dp),
                            verticalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    ChannelMonogramBadge(item.name, size = 30.dp, isActive = isCurrent, accent = palette.accent)
                                    if (settings.liveTvShowChannelNumbers) {
                                        Text(
                                            text = item.channelNumber.toString().padStart(3, '0'),
                                            color = if (isCurrent) palette.accent else palette.textMuted,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.ExtraBold
                                        )
                                    }
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    if (isDead) {
                                        Text(
                                            text = "OFF",
                                            color = Color(0xFFFF8A80),
                                            fontSize = 8.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier
                                                .background(Color(0x28FF5252), RoundedCornerShape(4.dp))
                                                .padding(horizontal = 4.dp, vertical = 1.dp)
                                        )
                                    }
                                    if (isCurrent) {
                                        Box(
                                            modifier = Modifier
                                                .size(7.dp)
                                                .clip(CircleShape)
                                                .background(palette.accent)
                                        )
                                    }
                                    if (isFav) {
                                        VectorIcon("STAR_FILLED", Color(0xFFF5D687), Modifier.size(13.dp))
                                    }
                                }
                            }

                            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(
                                    text = item.name,
                                    color = if (isCurrent) palette.accent else palette.textPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = itemNow?.title ?: item.groupTitle,
                                    color = palette.textMuted,
                                    fontSize = 10.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                LinearProgressIndicator(
                                    progress = { itemNow?.progressFraction() ?: if (isCurrent) 1f else 0f },
                                    color = if (isCurrent) palette.accent else palette.secondary,
                                    trackColor = Color(0x22FFFFFF),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(3.dp)
                                        .clip(RoundedCornerShape(2.dp))
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

// =================================================================================================
// MODE 2: AMBIENT GLASS CURTAIN (Zero-Box Fullscreen-First Experience with Auto-Fading Left Rail)
// Background plays live channel 100% edge-to-edge; sleek frosted glass channel curtain slides over left 36%
// Auto-fades after 6.5s of inactivity when playing -> uninterrupted cinema TV!
// =================================================================================================
@Composable
fun LiveTvAmbientCurtainLayout(
    isScreenActive: Boolean = true,
    activeSource: IptvPlaylistSource?,
    allChannels: List<LiveTvChannel>,
    filteredChannels: List<LiveTvChannel>,
    recentChannels: List<LiveTvChannel>,
    categories: List<String>,
    selectedCategory: String,
    favoritesOnlyTab: Boolean,
    searchQuery: String,
    activeChannel: LiveTvChannel?,
    favorites: Set<String>,
    deadChannelUrls: Set<String>,
    isBuffering: Boolean,
    isMuted: Boolean,
    streamTechBadge: String,
    settings: NexusSettingsState,
    palette: NexusPalette,
    resolveNowNext: (LiveTvChannel?) -> Pair<EpgProgram?, EpgProgram?>,
    onRefreshSource: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenSources: () -> Unit,
    onSearchChange: (String) -> Unit,
    onSelectCategory: (String) -> Unit,
    onToggleFavoritesOnly: () -> Unit,
    onSelectChannel: (LiveTvChannel, Boolean) -> Unit,
    onToggleFavorite: (LiveTvChannel) -> Unit,
    onToggleMute: () -> Unit,
    onEnterFullscreen: () -> Unit,
    videoSurface: @Composable (Modifier) -> Unit
) {
    val ch = activeChannel
    val (nowProg, nextProg) = resolveNowNext(ch)
    var curtainVisible by remember { mutableStateOf(true) }
    var hadHiddenCurtain by remember { mutableStateOf(false) }
    var lastInteractionMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val summonPillRequester = remember { FocusRequester() }
    val curtainFocusRequester = remember { FocusRequester() }
    val curtainCatRowState = rememberLazyListState()
    val curtainRecentRowState = rememberLazyListState()
    val curtainChannelListState = rememberLazyListState()
    val curtainLeftLayer = rememberTvDpadLayer("live_curtain_left")
    val curtainRightLayer = rememberTvDpadLayer("live_curtain_right")

    TvModalFocusAnchor(
        focusRequester = summonPillRequester,
        enabled = !curtainVisible,
        keys = arrayOf(curtainVisible)
    )
    TvModalFocusAnchor(
        focusRequester = curtainFocusRequester,
        enabled = curtainVisible && hadHiddenCurtain,
        keys = arrayOf(curtainVisible, hadHiddenCurtain)
    )

    // Dismiss the floating glass curtain cleanly via Compose BackHandler (prevents KeyDown/KeyUp Back leaks).
    BackHandler(enabled = curtainVisible) {
        hadHiddenCurtain = true
        curtainVisible = false
    }

    // Auto-fade glass curtain after 6.5s of inactivity without restarting a coroutine on every D-Pad press.
    LaunchedEffect(curtainVisible, ch?.id, searchQuery, settings.liveTvMiniPreviewEnabled) {
        if (!curtainVisible || ch == null || searchQuery.isNotBlank() || !settings.liveTvMiniPreviewEnabled) {
            return@LaunchedEffect
        }
        while (curtainVisible) {
            val elapsed = System.currentTimeMillis() - lastInteractionMs
            val remaining = 6_500L - elapsed
            if (remaining <= 0L) {
                hadHiddenCurtain = true
                curtainVisible = false
                break
            }
            delay(remaining.coerceAtLeast(250L))
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .tvDpadWorkspaceLayer(
                layerId = "live_ambient_curtain",
                isScreenActive = isScreenActive,
                onEnterOverride = {
                    lastInteractionMs = System.currentTimeMillis()
                    if (curtainVisible) {
                        curtainLeftLayer.focusFirstItem()
                        true
                    } else {
                        runCatching {
                            summonPillRequester.requestFocus()
                            true
                        }.getOrDefault(false)
                    }
                }
            )
            .background(Color(0xFF03070A))
            .pointerInput(curtainVisible) {
                detectTapGestures {
                    lastInteractionMs = System.currentTimeMillis()
                    curtainVisible = !curtainVisible
                }
            }
            .onPreviewKeyEvent { ev ->
                if (ev.type == KeyEventType.KeyDown) {
                    lastInteractionMs = System.currentTimeMillis()
                    if (!curtainVisible && (ev.key == Key.DirectionLeft || ev.key == Key.DirectionCenter || ev.key == Key.Enter)) {
                        curtainVisible = true
                        return@onPreviewKeyEvent true
                    }
                }
                false
            }
    ) {
        // 1. FULL-BLEED 100% EDGE-TO-EDGE LIVE TELEVISION BACKDROP
        if (ch != null && settings.liveTvMiniPreviewEnabled) {
            videoSurface(Modifier.fillMaxSize())
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(palette.rootGradient),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    modifier = Modifier.padding(start = if (curtainVisible) 280.dp else 0.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    VectorIcon("LIVE_TV", palette.accent, Modifier.size(34.dp))
                    Text(
                        text = ch?.name ?: "Ambient Glass Curtain",
                        color = palette.textPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (ch != null) "Mini-Preview Paused • Tap Fullscreen to watch" else "Pick a channel from the floating curtain to start",
                        color = palette.textSecondary,
                        fontSize = 12.sp
                    )
                }
            }
        }

        // Subtle summon pill when curtain auto-faded away
        AnimatedVisibility(
            visible = !curtainVisible,
            enter = fadeIn(tween(220)),
            exit = fadeOut(tween(150)),
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(16.dp)
        ) {
            Row(
                modifier = Modifier
                    .focusRequester(summonPillRequester)
                    .clip(RoundedCornerShape(11.dp))
                    .background(Color(0xB8061015))
                    .border(0.8.dp, palette.accent.copy(alpha = 0.5f), RoundedCornerShape(11.dp))
                    .tvGlassFocusable(palette = palette, cornerRadius = 11.dp, borderlessWhenIdle = true) {
                        lastInteractionMs = System.currentTimeMillis()
                        curtainVisible = true
                    }
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(Color(0xFFEF4444)))
                Text(
                    text = ch?.name ?: "Channels",
                    color = Color.White,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold
                )
                Text("•  OK Channels", color = palette.accent, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
            }
        }

        // 2. FLOATING FROSTED GLASS LEFT CURTAIN (dynamic viewport-scaled width)
        val curtainMetrics = LocalNexusMetrics.current
        AnimatedVisibility(
            visible = curtainVisible,
            enter = slideInHorizontally(tween(220)) { -it } + fadeIn(tween(180)),
            exit = slideOutHorizontally(tween(220)) { -it } + fadeOut(tween(180)),
            modifier = Modifier
                .align(Alignment.CenterStart)
                .fillMaxHeight()
                .width(curtainMetrics.liveSidePanelWidth)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .tvDpadPaneLayer(
                        layer = curtainLeftLayer,
                        isActive = isScreenActive && curtainVisible,
                        exitLeftToSidebar = true,
                        wrapRightToNextRow = false,
                        onEdgeOverflow = { dir ->
                            if (dir == TvDpadDirection.RIGHT && ch != null) {
                                curtainRightLayer.focusFirstItem()
                                true
                            } else {
                                false
                            }
                        }
                    )
                    .background(
                        Brush.horizontalGradient(
                            listOf(Color(0xE8050D12), Color(0xD4061117), Color(0xA6061117))
                        )
                    )
                    .border(0.75.dp, palette.glassHairline)
                    .onPreviewKeyEvent { ev ->
                        if (ev.type == KeyEventType.KeyDown) {
                            lastInteractionMs = System.currentTimeMillis()
                        }
                        false
                    }
                    .pointerInput(Unit) {
                        detectTapGestures { lastInteractionMs = System.currentTimeMillis() }
                    }
                    .padding(horizontal = 14.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Curtain Header + Quick Icons
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .tvFocusMemory(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text("Live TV", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                        Text(
                            text = activeSource?.let { "${it.name} • ${allChannels.size} ch" } ?: "Ambient Curtain",
                            color = palette.textSecondary,
                            fontSize = 10.sp
                        )
                    }
                    Row(
                        modifier = Modifier.tvFocusMemory(),
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        if (activeSource != null) {
                            Box(
                                modifier = Modifier
                                    .tvGlassFocusable(palette = palette, cornerRadius = 8.dp) {
                                        lastInteractionMs = System.currentTimeMillis()
                                        onRefreshSource()
                                    }
                                    .padding(7.dp)
                            ) {
                                VectorIcon("REFRESH", palette.accent, Modifier.size(13.dp))
                            }
                        }
                        Box(
                            modifier = Modifier
                                .focusRequester(curtainFocusRequester)
                                .tvGlassFocusable(palette = palette, cornerRadius = 8.dp) {
                                    lastInteractionMs = System.currentTimeMillis()
                                    onOpenSettings()
                                }
                                .padding(7.dp)
                        ) {
                            VectorIcon("GEAR", palette.accent, Modifier.size(14.dp))
                        }
                        Box(
                            modifier = Modifier
                                .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = 8.dp) {
                                    lastInteractionMs = System.currentTimeMillis()
                                    onOpenSources()
                                }
                                .padding(7.dp)
                        ) {
                            VectorIcon("PLUS", palette.accent, Modifier.size(14.dp))
                        }
                    }
                }

                // Inline Search Box
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0x52000000))
                        .border(0.75.dp, palette.glassHairline, RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    VectorIcon("SEARCH", palette.accent, Modifier.size(13.dp))
                    TvGlassTextField(
                        value = searchQuery,
                        onValueChange = {
                            lastInteractionMs = System.currentTimeMillis()
                            onSearchChange(it)
                        },
                        placeholder = "Find channel...",
                        palette = palette,
                        fontSize = 12.sp,
                        cornerRadius = 6.dp,
                        horizontalPadding = 4.dp,
                        verticalPadding = 2.dp,
                        backgroundColor = Color.Transparent,
                        imeAction = ImeAction.Search,
                        modifier = Modifier.weight(1f)
                    )
                    if (searchQuery.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .tvGlassFocusable(palette = palette, cornerRadius = 6.dp, borderlessWhenIdle = true) {
                                    onSearchChange("")
                                }
                                .padding(3.dp)
                        ) {
                            VectorIcon("CLOSE", palette.textSecondary, Modifier.size(11.dp))
                        }
                    }
                }

                // Horizontal Category Chips docked right inside the Curtain
                LazyRow(
                    state = curtainCatRowState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .tvDpadScrollContainer(curtainCatRowState, isVertical = false),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    itemsIndexed(categories, key = { idx, cat -> "curtain_cat_${cat}_$idx" }) { _, cat ->
                        val isSel = (cat == "Favorites" && (favoritesOnlyTab || selectedCategory == "Favorites")) ||
                            (!favoritesOnlyTab && selectedCategory == cat)
                        Box(
                            modifier = Modifier
                                .tvGlassFocusable(
                                    palette = palette,
                                    isSelected = isSel,
                                    cornerRadius = 8.dp,
                                    borderlessWhenIdle = !isSel
                                ) {
                                    lastInteractionMs = System.currentTimeMillis()
                                    if (cat == "Favorites") {
                                        onSelectCategory("Favorites")
                                    } else {
                                        if (favoritesOnlyTab) onToggleFavoritesOnly()
                                        onSelectCategory(cat)
                                    }
                                }
                                .padding(horizontal = 9.dp, vertical = 5.dp)
                        ) {
                            Text(
                                text = cat,
                                color = if (isSel) palette.accent else palette.textPrimary,
                                fontSize = 10.5.sp,
                                fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1
                            )
                        }
                    }
                }

                // Compact Recent Strip inside Curtain
                if (recentChannels.isNotEmpty()) {
                    LazyRow(
                        state = curtainRecentRowState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .tvDpadScrollContainer(curtainRecentRowState, isVertical = false),
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        itemsIndexed(recentChannels, key = { idx, rec -> "curtain_rec_${rec.id}_$idx" }) { _, rec ->
                            val isCur = activeChannel?.id == rec.id
                            Box(
                                modifier = Modifier
                                    .tvGlassFocusable(palette = palette, isSelected = isCur, cornerRadius = 7.dp) {
                                        lastInteractionMs = System.currentTimeMillis()
                                        onSelectChannel(rec, isCur)
                                    }
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = rec.name,
                                    color = if (isCur) palette.accent else palette.textSecondary,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }

                // Vertical Channel Stack inside Curtain
                LazyColumn(
                    state = curtainChannelListState,
                    modifier = Modifier
                        .weight(1f)
                        .tvDpadScrollContainer(curtainChannelListState, isVertical = true),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    itemsIndexed(filteredChannels, key = { idx, item -> "curtain_ch_${item.id}_$idx" }) { _, item ->
                        val isCurrent = activeChannel?.id == item.id
                        val isFav = item.streamUrl in favorites
                        val isDead = item.streamUrl in deadChannelUrls
                        val (itemNow, _) = resolveNowNext(item)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .tvGlassFocusable(
                                    palette = palette,
                                    isSelected = isCurrent,
                                    cornerRadius = 10.dp,
                                    borderlessWhenIdle = !isCurrent,
                                    onLongClick = {
                                        lastInteractionMs = System.currentTimeMillis()
                                        onToggleFavorite(item)
                                    }
                                ) {
                                    lastInteractionMs = System.currentTimeMillis()
                                    onSelectChannel(item, isCurrent)
                                }
                                .padding(horizontal = 9.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(9.dp)
                        ) {
                            ChannelMonogramBadge(item.name, size = 26.dp, isActive = isCurrent, accent = palette.accent)
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    if (settings.liveTvShowChannelNumbers) {
                                        Text(
                                            text = item.channelNumber.toString().padStart(3, '0'),
                                            color = palette.accent,
                                            fontSize = 9.5.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    Text(
                                        text = item.name,
                                        color = if (isCurrent) palette.accent else Color.White,
                                        fontSize = 12.sp,
                                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    if (isDead) {
                                        Text("OFF", color = Color(0xFFFF8A80), fontSize = 8.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                                Text(
                                    text = itemNow?.title ?: item.groupTitle,
                                    color = palette.textMuted,
                                    fontSize = 9.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (isFav) {
                                VectorIcon("STAR_FILLED", Color(0xFFF5D687), Modifier.size(12.dp))
                            }
                        }
                    }
                }
            }
        }

        // 3. FLOATING BOTTOM-RIGHT NOW PLAYING + FULLSCREEN GLASS PILL (when Curtain is visible)
        AnimatedVisibility(
            visible = curtainVisible && ch != null,
            enter = fadeIn(tween(200)),
            exit = fadeOut(tween(180)),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(18.dp)
        ) {
            if (ch != null) {
                Column(
                    modifier = Modifier
                        .width(curtainMetrics.drawerWidthMedium)
                        .tvDpadPaneLayer(
                            layer = curtainRightLayer,
                            isActive = isScreenActive && curtainVisible,
                            exitLeftToSidebar = false,
                            onEdgeOverflow = { dir ->
                                if (dir == TvDpadDirection.LEFT) {
                                    curtainLeftLayer.restoreLastOrFirstFocus()
                                    true
                                } else {
                                    false
                                }
                            }
                        )
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(0xD0061015))
                        .border(0.85.dp, palette.accent.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(Color(0xFFEF4444)))
                            Text(
                                text = ch.name,
                                color = Color.White,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (streamTechBadge.isNotBlank()) {
                            Text(streamTechBadge, color = palette.accent, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    if (nowProg != null) {
                        Text(
                            text = "NOW: ${nowProg.title}",
                            color = palette.textPrimary,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        LinearProgressIndicator(
                            progress = { nowProg.progressFraction() },
                            color = palette.accent,
                            trackColor = Color(0x28FFFFFF),
                            modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp))
                        )
                        if (nextProg != null) {
                            Text("NEXT: ${nextProg.title}", color = palette.textMuted, fontSize = 10.sp, maxLines = 1)
                        }
                    } else if (isBuffering) {
                        Text("Buffering live broadcast...", color = palette.accent, fontSize = 10.5.sp)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(
                            modifier = Modifier
                                .tvGlassFocusable(palette = palette, isSelected = isMuted, cornerRadius = 8.dp) {
                                    lastInteractionMs = System.currentTimeMillis()
                                    onToggleMute()
                                }
                                .padding(7.dp)
                        ) {
                            VectorIcon(if (isMuted) "MUTE" else "VOLUME", Color.White, Modifier.size(14.dp))
                        }
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = 9.dp) {
                                    onEnterFullscreen()
                                }
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            VectorIcon("FULLSCREEN", palette.accent, Modifier.size(13.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Full Cinema", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

// =================================================================================================
// MODE 3: ZEN 2-PANE THEATER (Calm 2-Pane Evolution: Top Category Bar + Spacious Channel Stack + Ambient Glow Preview)
// =================================================================================================
@Composable
fun LiveTvZenTwoPaneLayout(
    isScreenActive: Boolean = true,
    activeSource: IptvPlaylistSource?,
    sources: List<IptvPlaylistSource>,
    allChannels: List<LiveTvChannel>,
    filteredChannels: List<LiveTvChannel>,
    recentChannels: List<LiveTvChannel>,
    categories: List<String>,
    selectedCategory: String,
    favoritesOnlyTab: Boolean,
    searchQuery: String,
    activeChannel: LiveTvChannel?,
    favorites: Set<String>,
    deadChannelUrls: Set<String>,
    isBuffering: Boolean,
    isMuted: Boolean,
    streamTechBadge: String,
    settings: NexusSettingsState,
    palette: NexusPalette,
    resolveNowNext: (LiveTvChannel?) -> Pair<EpgProgram?, EpgProgram?>,
    onSelectSource: (String) -> Unit,
    onRefreshSource: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenSources: () -> Unit,
    onSearchChange: (String) -> Unit,
    onSelectCategory: (String) -> Unit,
    onToggleFavoritesOnly: () -> Unit,
    onSelectChannel: (LiveTvChannel, Boolean) -> Unit,
    onToggleFavorite: (LiveTvChannel) -> Unit,
    onToggleMute: () -> Unit,
    onEnterFullscreen: () -> Unit,
    videoSurface: @Composable (Modifier) -> Unit
) {
    val ch = activeChannel
    val (nowProg, nextProg) = resolveNowNext(ch)
    val zenTopLayer = rememberTvDpadLayer("live_zen_top")
    val zenLeftLayer = rememberTvDpadLayer("live_zen_left")
    val zenRightLayer = rememberTvDpadLayer("live_zen_right")
    val returnToSidebar = LocalReturnToSidebar.current
    val sourceRowState = rememberLazyListState()
    val catRowState = rememberLazyListState()
    val recentRowState = rememberLazyListState()
    val channelListState = rememberLazyListState()
    val recentTop5 = remember(recentChannels) { recentChannels.take(5) }

    val hasClear = searchQuery.isNotEmpty()
    val hasSources = sources.size > 1
    val hasRefresh = activeSource != null

    Column(
        modifier = Modifier
            .fillMaxSize()
            .tvDpadWorkspaceLayer(
                layerId = "live_zen_top",
                isScreenActive = isScreenActive,
                externalLayer = zenTopLayer,
                onEdgeOverflow = { dir ->
                    if (dir == TvDpadDirection.DOWN || dir == TvDpadDirection.RIGHT) {
                        if (filteredChannels.isNotEmpty() || recentTop5.isNotEmpty()) {
                            zenLeftLayer.focusFirstItem()
                        } else {
                            zenRightLayer.focusFirstItem()
                        }
                        true
                    } else {
                        false
                    }
                }
            )
            .padding(horizontal = 18.dp, vertical = 13.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Unified Cinema Command Bar for Zen Theater mode
        CinemaCommandBar(palette = palette, modifier = Modifier.focusGroup()) {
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
                    VectorIcon("LIVE_TV", palette.accent, Modifier.size(16.dp))
                }
                Column {
                    Text("Live TV", color = palette.textPrimary, fontSize = 15.5.sp, fontWeight = FontWeight.Bold)
                    Text(
                        text = activeSource?.let { "${it.name} • ${allChannels.size} ch" } ?: "Zen Theater",
                        color = palette.textMuted,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0x66000000))
                    .border(0.75.dp, palette.glassHairline, RoundedCornerShape(10.dp))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                VectorIcon("SEARCH", palette.accent, Modifier.size(14.dp))
                TvGlassTextField(
                    value = searchQuery,
                    onValueChange = onSearchChange,
                    placeholder = "Search channels...",
                    palette = palette,
                    fontSize = 12.sp,
                    cornerRadius = 7.dp,
                    horizontalPadding = 4.dp,
                    verticalPadding = 2.dp,
                    backgroundColor = Color.Transparent,
                    imeAction = ImeAction.Search,
                    modifier = Modifier.weight(1f)
                )
                if (hasClear) {
                    Box(
                        modifier = Modifier
                            .tvGlassFocusable(palette = palette, cornerRadius = 6.dp, borderlessWhenIdle = true) {
                                onSearchChange("")
                            }
                            .padding(3.dp)
                    ) {
                        VectorIcon("CLOSE", palette.textSecondary, Modifier.size(11.dp))
                    }
                }
            }
            if (hasSources) {
                LazyRow(
                    state = sourceRowState,
                    modifier = Modifier
                        .widthIn(max = 180.dp)
                        .tvDpadScrollContainer(sourceRowState, isVertical = false),
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    itemsIndexed(sources, key = { idx, src -> "zen_src_${src.id}_$idx" }) { _, src ->
                        val selected = src.id == activeSource?.id
                        Box(
                            modifier = Modifier
                                .tvGlassFocusable(palette = palette, isSelected = selected, cornerRadius = 8.dp) {
                                    onSelectSource(src.id)
                                }
                                .padding(horizontal = 9.dp, vertical = 6.dp)
                        ) {
                            Text(src.name, color = if (selected) palette.accent else palette.textPrimary, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        }
                    }
                }
            }
            if (hasRefresh) {
                Box(
                    modifier = Modifier
                        .tvGlassFocusable(palette = palette, cornerRadius = 9.dp) { onRefreshSource() }
                        .padding(8.dp)
                ) { VectorIcon("REFRESH", palette.accent, Modifier.size(14.dp)) }
            }
            Box(
                modifier = Modifier
                    .tvGlassFocusable(palette = palette, cornerRadius = 9.dp) { onOpenSettings() }
                    .padding(8.dp)
            ) { VectorIcon("GEAR", palette.accent, Modifier.size(15.dp)) }
            Row(
                modifier = Modifier
                    .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = 9.dp) { onOpenSources() }
                    .padding(horizontal = 11.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                VectorIcon("PLUS", palette.accent, Modifier.size(13.dp))
                Text("Playlists", color = palette.accent, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
            }
        }

        // Precompute O(1) category counts once per playlist/favorites update for smooth scrolling
        val zenCategoryCounts = remember(allChannels, favorites) {
            val counts = HashMap<String, Int>(64)
            var favCount = 0
            for (ch in allChannels) {
                if (ch.streamUrl in favorites) favCount++
                val groupKey = ch.groupTitle.trim().ifBlank { "General" }.lowercase(Locale.US)
                counts[groupKey] = (counts[groupKey] ?: 0) + 1
            }
            counts["all"] = allChannels.size
            counts["favorites"] = favCount
            counts
        }

        // Top Horizontal Category Tabs (replaces cramped 3rd column!)
        LazyRow(
            state = catRowState,
            modifier = Modifier
                .fillMaxWidth()
                .tvDpadScrollContainer(catRowState, isVertical = false),
            horizontalArrangement = Arrangement.spacedBy(7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            itemsIndexed(categories, key = { idx, cat -> "zen_cat_${cat}_$idx" }) { _, cat ->
                val isSelected = (cat == "Favorites" && (favoritesOnlyTab || selectedCategory == "Favorites")) ||
                    (!favoritesOnlyTab && selectedCategory == cat)
                val count = when (cat) {
                    "All" -> zenCategoryCounts["all"] ?: 0
                    "Favorites" -> zenCategoryCounts["favorites"] ?: 0
                    else -> zenCategoryCounts[cat.trim().lowercase(Locale.US)] ?: 0
                }
                Row(
                    modifier = Modifier
                        .tvGlassFocusable(
                            palette = palette,
                            isSelected = isSelected,
                            cornerRadius = 10.dp,
                            borderlessWhenIdle = !isSelected
                        ) {
                            if (cat == "Favorites") {
                                onSelectCategory("Favorites")
                            } else {
                                if (favoritesOnlyTab) onToggleFavoritesOnly()
                                onSelectCategory(cat)
                            }
                        }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (cat == "Favorites") VectorIcon("STAR_FILLED", Color(0xFFF5D687), Modifier.size(12.dp))
                    Text(
                        text = cat,
                        color = if (isSelected) palette.accent else palette.textPrimary,
                        fontSize = 11.5.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                    )
                    Text(
                        text = "$count",
                        color = palette.textMuted,
                        fontSize = 10.sp
                    )
                }
            }
        }

        // CALM 2-PANE ZEN WORKSPACE: Left 42% Spacious Channel Stack | Right 58% Ambient Glow Theater Card
        Row(
            modifier = Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Left 42%: Spacious Channel Stack with Active Vertical Glow Indicator
            Column(
                modifier = Modifier
                    .weight(0.42f)
                    .fillMaxHeight()
                    .tvDpadPaneLayer(
                        layer = zenLeftLayer,
                        isActive = isScreenActive,
                        exitLeftToSidebar = false,
                        wrapRightToNextRow = false,
                        onEdgeOverflow = { dir ->
                            when (dir) {
                                TvDpadDirection.UP -> {
                                    zenTopLayer.restoreLastOrFirstFocus()
                                    true
                                }
                                TvDpadDirection.RIGHT -> {
                                    zenRightLayer.focusFirstItem()
                                    true
                                }
                                TvDpadDirection.LEFT -> {
                                    returnToSidebar()
                                    true
                                }
                                else -> false
                            }
                        }
                    ),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                if (recentTop5.isNotEmpty()) {
                    LazyRow(
                        state = recentRowState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .tvDpadScrollContainer(recentRowState, isVertical = false),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        itemsIndexed(recentTop5, key = { idx, rec -> "zen_rec_${rec.id}_$idx" }) { _, rec ->
                            val isCur = activeChannel?.id == rec.id
                            Box(
                                modifier = Modifier
                                    .tvGlassFocusable(palette = palette, isSelected = isCur, cornerRadius = 8.dp) {
                                        onSelectChannel(rec, isCur)
                                    }
                                    .padding(horizontal = 9.dp, vertical = 5.dp)
                            ) {
                                Text(
                                    text = "↺ ${rec.name}",
                                    color = if (isCur) palette.accent else palette.textSecondary,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }

                LazyColumn(
                    state = channelListState,
                    modifier = Modifier
                        .weight(1f)
                        .tvDpadScrollContainer(channelListState, isVertical = true),
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    itemsIndexed(filteredChannels, key = { idx, item -> "zen_ch_${item.id}_$idx" }) { _, item ->
                        val isCurrent = activeChannel?.id == item.id
                        val isFav = item.streamUrl in favorites
                        val isDead = item.streamUrl in deadChannelUrls
                        val (itemNow, _) = resolveNowNext(item)
                        // Single clean 60fps D-Pad focus stop per channel row (OK tunes/fullscreen, Right jumps to Preview, Hold OK toggles Favorite)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .tvGlassFocusable(
                                    palette = palette,
                                    isSelected = isCurrent,
                                    cornerRadius = 13.dp,
                                    onLongClick = { onToggleFavorite(item) }
                                ) {
                                    onSelectChannel(item, isCurrent)
                                }
                                .padding(horizontal = 10.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            // Glowing vertical accent bar for active channel
                            Box(
                                modifier = Modifier
                                    .width(3.dp)
                                    .height(30.dp)
                                    .clip(RoundedCornerShape(99.dp))
                                    .background(if (isCurrent) palette.accent else Color.Transparent)
                            )
                            ChannelMonogramBadge(item.name, size = 32.dp, isActive = isCurrent, accent = palette.accent)
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    if (settings.liveTvShowChannelNumbers) {
                                        Text(
                                            text = item.channelNumber.toString().padStart(3, '0'),
                                            color = if (isCurrent) palette.accent else palette.textMuted,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    Text(
                                        text = item.name,
                                        color = if (isCurrent) palette.accent else palette.textPrimary,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    if (isDead) {
                                        Text("OFF", color = Color(0xFFFF8A80), fontSize = 8.5.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                                Text(
                                    text = itemNow?.title ?: item.groupTitle,
                                    color = palette.textMuted,
                                    fontSize = 10.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (isFav) {
                                VectorIcon(
                                    type = "STAR_FILLED",
                                    tint = Color(0xFFF5D687),
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Right 58%: Obsidian Ambient-Glow Floating Theater Preview + EPG Card
            Column(
                modifier = Modifier
                    .weight(0.58f)
                    .fillMaxHeight()
                    .tvDpadPaneLayer(
                        layer = zenRightLayer,
                        isActive = isScreenActive,
                        exitLeftToSidebar = false,
                        onEdgeOverflow = { dir ->
                            when (dir) {
                                TvDpadDirection.UP -> {
                                    zenTopLayer.restoreLastOrFirstFocus()
                                    true
                                }
                                TvDpadDirection.LEFT -> {
                                    if (filteredChannels.isNotEmpty() || recentTop5.isNotEmpty()) {
                                        zenLeftLayer.restoreLastOrFirstFocus()
                                        true
                                    } else {
                                        false
                                    }
                                }
                                else -> false
                            }
                        }
                    )
                    .clip(RoundedCornerShape(18.dp))
                    .background(palette.cardSurfaceBase.copy(alpha = 0.94f))
                    .border(
                        width = 1.dp,
                        brush = palette.glossyBorderBrush(focused = false, selected = true),
                        shape = RoundedCornerShape(18.dp)
                    )
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Big Ambient Theater Preview Viewport
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color.Black)
                        .tvGlassFocusable(
                            palette = palette,
                            cornerRadius = 14.dp,
                            borderlessWhenIdle = true,
                            scaleOnFocus = 1.015f
                        ) {
                            if (ch != null) onEnterFullscreen()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    if (ch != null && settings.liveTvMiniPreviewEnabled) {
                        videoSurface(Modifier.fillMaxSize())
                        Row(
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(10.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(Color(0xD6DC2626))
                                    .padding(horizontal = 7.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Box(modifier = Modifier.size(5.dp).clip(CircleShape).background(Color.White))
                                Text("LIVE", color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.ExtraBold)
                            }
                            if (streamTechBadge.isNotBlank()) {
                                Text(
                                    text = streamTechBadge,
                                    color = Color.White,
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(Color(0x96000000))
                                        .padding(horizontal = 7.dp, vertical = 3.dp)
                                )
                            }
                        }
                        if (isBuffering) {
                            Text(
                                text = "Buffering live stream...",
                                color = palette.accent,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .background(Color(0xA6000000), RoundedCornerShape(14.dp))
                                    .padding(horizontal = 12.dp, vertical = 5.dp)
                            )
                        }
                    } else if (ch != null) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            ChannelMonogramBadge(ch.name, size = 44.dp, isActive = true, accent = palette.accent)
                            Text("Mini-Preview Paused", color = palette.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            Text("Press OK to watch ${ch.name} in Fullscreen", color = palette.textMuted, fontSize = 11.sp)
                        }
                    } else {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            VectorIcon("LIVE_TV", palette.textMuted, Modifier.size(30.dp))
                            Text("Select a channel to preview", color = palette.textMuted, fontSize = 12.5.sp)
                        }
                    }
                }

                // Bottom EPG & Quick Action Bar
                if (ch != null) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(ch.name, color = palette.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${ch.groupTitle} • CH ${ch.channelNumber.toString().padStart(3, '0')}", color = palette.textSecondary, fontSize = 11.sp)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                Box(
                                    modifier = Modifier
                                        .tvGlassFocusable(palette = palette, cornerRadius = 9.dp) { onToggleMute() }
                                        .padding(8.dp)
                                ) { VectorIcon(if (isMuted) "MUTE" else "VOLUME", palette.accent, Modifier.size(15.dp)) }
                                Row(
                                    modifier = Modifier
                                        .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = 9.dp) { onEnterFullscreen() }
                                        .padding(horizontal = 13.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    VectorIcon("FULLSCREEN", palette.accent, Modifier.size(14.dp))
                                    Text("Watch Fullscreen", color = palette.textPrimary, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }

                        if (nowProg != null) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(11.dp))
                                    .background(Color(0x36000000))
                                    .padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("NOW: ${nowProg.title}", color = palette.accent, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                    Text("${formatEpgClock(nowProg.startMs)} - ${formatEpgClock(nowProg.endMs)}", color = palette.textMuted, fontSize = 10.sp)
                                }
                                LinearProgressIndicator(
                                    progress = { nowProg.progressFraction() },
                                    color = palette.accent,
                                    trackColor = Color(0x28FFFFFF),
                                    modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp))
                                )
                                if (nextProg != null) {
                                    Text("NEXT: ${nextProg.title}", color = palette.textSecondary, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// =================================================================================================
// MINI VISUAL BLUEPRINT THUMBNAIL FOR SETTINGS -> LIVE TV UI PICKER
// =================================================================================================
@Composable
fun LiveTvUiModePreviewThumbnail(
    mode: LiveTvUiMode,
    palette: NexusPalette,
    isSelected: Boolean
) {
    val activeFill = if (isSelected) palette.accent.copy(alpha = 0.42f) else Color(0x38FFFFFF)
    val mutedFill = if (isSelected) palette.secondary.copy(alpha = 0.25f) else Color(0x20FFFFFF)
    val borderCol = if (isSelected) palette.accent else Color(0x40FFFFFF)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0x55040A0E))
            .border(0.9.dp, borderCol, RoundedCornerShape(8.dp))
            .padding(4.dp)
    ) {
        when (mode) {
            LiveTvUiMode.CINEMA_STAGE -> {
                Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(0.62f)
                            .clip(RoundedCornerShape(4.dp))
                            .background(activeFill)
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().weight(0.38f),
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        repeat(4) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(mutedFill)
                            )
                        }
                    }
                }
            }
            LiveTvUiMode.GLASS_CURTAIN -> {
                Box(modifier = Modifier.fillMaxSize()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(4.dp))
                            .background(activeFill.copy(alpha = 0.26f))
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(0.40f)
                            .clip(RoundedCornerShape(4.dp))
                            .background(Color(0xAA08151B))
                            .padding(3.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        repeat(3) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(activeFill)
                            )
                        }
                    }
                }
            }
            LiveTvUiMode.ZEN_TWO_PANE -> {
                Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(mutedFill)
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(0.42f)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(3.dp))
                                .background(mutedFill)
                        )
                        Box(
                            modifier = Modifier
                                .weight(0.58f)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(3.dp))
                                .background(activeFill)
                        )
                    }
                }
            }
            LiveTvUiMode.CLASSIC_SPLIT -> {
                Row(
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Box(modifier = Modifier.weight(0.24f).fillMaxHeight().clip(RoundedCornerShape(3.dp)).background(mutedFill))
                    Box(modifier = Modifier.weight(0.36f).fillMaxHeight().clip(RoundedCornerShape(3.dp)).background(mutedFill))
                    Box(modifier = Modifier.weight(0.40f).fillMaxHeight().clip(RoundedCornerShape(3.dp)).background(activeFill))
                }
            }
        }
    }
}
