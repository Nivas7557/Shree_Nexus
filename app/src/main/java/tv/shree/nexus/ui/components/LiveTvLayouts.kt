package tv.shree.nexus.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.zIndex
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
    size: Dp = Dp.Unspecified,
    isActive: Boolean = false,
    accent: Color
) {
    // Resolve viewport-scaled square size dynamically whenever callers omit an explicit size
    val metrics = LocalNexusMetrics.current
    val resolvedSize = if (size == Dp.Unspecified) metrics.badgeSquareSize else size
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
            .size(resolvedSize)
            .clip(RoundedCornerShape(resolvedSize * 0.28f))
            .background(Brush.linearGradient(gradientColors))
            .border(
                width = if (isActive) metrics.scaledDp(1.4f) else metrics.hairlineWidth,
                color = if (isActive) accent else Color(0x44FFFFFF),
                shape = RoundedCornerShape(resolvedSize * 0.28f)
            ),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = initials,
            color = Color.White,
            fontSize = metrics.scaledSp(resolvedSize.value * 0.34f, min = 8f, max = 22f),
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = metrics.scaledSp(0.5f, min = 0.2f, max = 1.2f)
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
    channelLatencyMs: Map<String, Int> = emptyMap(),
    isBuffering: Boolean,
    isMuted: Boolean,
    streamTechBadge: String,
    sleepTimerMinutes: Int = 0,
    sleepRemainingMin: Int,
    settings: NexusSettingsState,
    palette: NexusPalette,
    resolveNowNext: (LiveTvChannel?) -> Pair<EpgProgram?, EpgProgram?>,
    onSelectSource: (String) -> Unit,
    onRefreshSource: () -> Unit,
    onOpenVpn: () -> Unit = {},
    onOpenSettings: () -> Unit,
    onOpenSources: () -> Unit,
    onSearchChange: (String) -> Unit,
    onSelectCategory: (String) -> Unit,
    onToggleFavoritesOnly: () -> Unit,
    onSelectChannel: (LiveTvChannel, Boolean) -> Unit,
    onToggleFavorite: (LiveTvChannel) -> Unit,
    onToggleMute: () -> Unit,
    onSelectSleepTimerMin: (Int) -> Unit,
    onEnterFullscreen: () -> Unit,
    videoSurface: @Composable (Modifier) -> Unit
) {
    // Bind viewport-scaled responsive metrics so stage vignette, ribbon cards, and typography adapt smoothly
    val metrics = LocalNexusMetrics.current
    val ch = activeChannel
    val (nowProg, nextProg) = resolveNowNext(ch)
    var showRecentFilter by remember { mutableStateOf(false) }
    var showStageSleepMenu by remember { mutableStateOf(false) }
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
            .padding(horizontal = metrics.padH, vertical = metrics.padV),
        verticalArrangement = Arrangement.spacedBy(metrics.gapMd)
    ) {
        // Unified Cinema Obsidian Top Command Bar (Live Identity + Search + Playlist Chips + Actions)
        CinemaCommandBar(
            palette = palette,
            cornerRadius = metrics.radiusLg,
            verticalPadding = metrics.gapSm,
            modifier = Modifier.focusGroup()
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
            ) {
                Box(
                    modifier = Modifier
                        .size(metrics.badgeSquareSize)
                        .clip(RoundedCornerShape(metrics.radiusSm))
                        .background(palette.accent.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    VectorIcon("LIVE_TV", palette.accent, Modifier.size(metrics.iconMd))
                }
                Column(verticalArrangement = Arrangement.spacedBy(Dp(0f))) {
                    Text(
                        text = "Live TV",
                        color = palette.textPrimary,
                        fontSize = metrics.headingSp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = activeSource?.let { "${it.name} • ${allChannels.size} ch" } ?: "Cinema Stage",
                        color = palette.textMuted,
                        fontSize = metrics.microSp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            // Sleek Obsidian Search Bar
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(metrics.radiusMd))
                    .background(Color(0x66000000))
                    .border(metrics.hairlineWidth, palette.glassHairline, RoundedCornerShape(metrics.radiusMd))
                    .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
            ) {
                VectorIcon("SEARCH", palette.accent, Modifier.size(metrics.iconSm))
                TvGlassTextField(
                    value = searchQuery,
                    onValueChange = onSearchChange,
                    placeholder = "Search channels or categories...",
                    palette = palette,
                    fontSize = metrics.bodySp,
                    cornerRadius = metrics.radiusSm,
                    horizontalPadding = metrics.gapXs,
                    verticalPadding = metrics.scaledDp(2f),
                    backgroundColor = Color.Transparent,
                    imeAction = ImeAction.Search,
                    modifier = Modifier.weight(1f)
                )
                if (hasClear) {
                    Box(
                        modifier = Modifier
                            .tvGlassFocusable(palette = palette, cornerRadius = metrics.radiusSm, borderlessWhenIdle = true) {
                                onSearchChange("")
                            }
                            .padding(metrics.scaledDp(3f))
                    ) {
                        VectorIcon("CLOSE", palette.textSecondary, Modifier.size(metrics.iconXs))
                    }
                }
            }

            if (hasSources) {
                LazyRow(
                    state = sourceRowState,
                    modifier = Modifier
                        .widthIn(max = metrics.pctW(0.20f, min = metrics.scaledDp(140f), max = metrics.scaledDp(230f)))
                        .tvDpadScrollContainer(sourceRowState, isVertical = false),
                    horizontalArrangement = Arrangement.spacedBy(metrics.gapXs)
                ) {
                    itemsIndexed(sources, key = { idx, src -> "stage_src_${src.id}_$idx" }) { _, src ->
                        val selected = src.id == activeSource?.id
                        Box(
                            modifier = Modifier
                                .tvGlassFocusable(palette = palette, isSelected = selected, cornerRadius = metrics.radiusSm) {
                                    onSelectSource(src.id)
                                }
                                .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm)
                        ) {
                            Text(
                                text = src.name,
                                color = if (selected) palette.accent else palette.textPrimary,
                                fontSize = metrics.captionSp,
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
                        .tvGlassFocusable(palette = palette, cornerRadius = metrics.radiusSm) { onRefreshSource() }
                        .padding(metrics.gapSm)
                ) {
                    VectorIcon("REFRESH", palette.accent, Modifier.size(metrics.iconSm))
                }
            }
            ShreeVpnTriggerPill(
                settings = settings,
                palette = palette,
                modifier = Modifier.testTag("livetv_stage_vpn_btn")
            ) { onOpenVpn() }
            Box(
                modifier = Modifier
                    .tvGlassFocusable(palette = palette, cornerRadius = metrics.radiusSm) { onOpenSettings() }
                    .padding(metrics.gapSm)
            ) {
                VectorIcon("GEAR", palette.accent, Modifier.size(metrics.iconSm))
            }
            Row(
                modifier = Modifier
                    .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = metrics.radiusSm) { onOpenSources() }
                    .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(metrics.gapXs)
            ) {
                VectorIcon("PLUS", palette.accent, Modifier.size(metrics.iconXs))
                Text("Playlists", color = palette.accent, fontSize = metrics.labelSp, fontWeight = FontWeight.Bold)
            }
        }

        // TOP 58%: WIDE FRAMELESS LIVE CINEMA STAGE
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(0.58f)
                .clip(RoundedCornerShape(metrics.radiusXl))
                .background(Color(0xFF04080C))
                .border(
                    width = metrics.hairlineWidth,
                    brush = Brush.linearGradient(
                        listOf(
                            palette.accent.copy(alpha = 0.48f),
                            palette.glassHairline,
                            palette.secondary.copy(alpha = 0.34f)
                        )
                    ),
                    shape = RoundedCornerShape(metrics.radiusXl)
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
                        verticalArrangement = Arrangement.spacedBy(metrics.gapXs)
                    ) {
                        ChannelMonogramBadge(ch.name, size = metrics.playerControlSize, isActive = true, accent = palette.accent)
                        Text("Mini-Preview Paused (Data Saver)", color = palette.textPrimary, fontSize = metrics.bodySp, fontWeight = FontWeight.Bold)
                        Text("Press OK to watch ${ch.name} in Fullscreen", color = palette.textSecondary, fontSize = metrics.labelSp)
                    }
                } else {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(metrics.gapSm)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(metrics.playerControlSize)
                                .clip(RoundedCornerShape(metrics.radiusLg))
                                .background(palette.accent.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center
                        ) {
                            VectorIcon("LIVE_TV", palette.accent, Modifier.size(metrics.iconLg))
                        }
                        Text("Cinema Stage Ready", color = palette.textPrimary, fontSize = metrics.headingSp, fontWeight = FontWeight.Bold)
                        Text("Pick any channel from the ribbon below to begin live playback", color = palette.textSecondary, fontSize = metrics.labelSp)
                    }
                }
            }

            // Soft bottom theater scrim blending live video smoothly into HUD
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(metrics.pctH(0.20f, min = metrics.scaledDp(84f), max = metrics.scaledDp(132f)))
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
                        .padding(metrics.gapMd),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(metrics.radiusSm))
                            .background(Color(0xD8DC2626))
                            .padding(horizontal = metrics.gapSm, vertical = metrics.scaledDp(3.5f)),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(metrics.gapXs)
                    ) {
                        Box(modifier = Modifier.size(metrics.statusDotSize).clip(CircleShape).background(Color.White))
                        Text("LIVE", color = Color.White, fontSize = metrics.microSp, fontWeight = FontWeight.ExtraBold)
                    }
                    if (streamTechBadge.isNotBlank()) {
                        Text(
                            text = streamTechBadge,
                            color = Color.White,
                            fontSize = metrics.microSp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(metrics.radiusSm))
                                .background(Color(0x96000000))
                                .border(metrics.hairlineWidth, Color(0x33FFFFFF), RoundedCornerShape(metrics.radiusSm))
                                .padding(horizontal = metrics.gapSm, vertical = metrics.scaledDp(3.5f))
                        )
                    }
                    if (isBuffering) {
                        Text(
                            text = "Tuning...",
                            color = palette.accent,
                            fontSize = metrics.microSp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(metrics.radiusSm))
                                .background(Color(0xA6000000))
                                .padding(horizontal = metrics.gapSm, vertical = metrics.scaledDp(3.5f))
                        )
                    }
                }

                // Top-Right Floating Stage Controls (Sleep Roll-Down • Mute • Fullscreen)
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(metrics.gapMd),
                    horizontalArrangement = Arrangement.spacedBy(metrics.gapSm),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(metrics.radiusSm))
                            .background(Color(0x96000000))
                            .tvGlassFocusable(palette = palette, isSelected = sleepRemainingMin > 0 || showStageSleepMenu, cornerRadius = metrics.radiusSm) {
                                showStageSleepMenu = !showStageSleepMenu
                            }
                            .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(metrics.gapXs)
                    ) {
                        VectorIcon("CLOCK", if (sleepRemainingMin > 0 || showStageSleepMenu) palette.accent else Color.White, Modifier.size(metrics.iconXs))
                        Text(
                            text = if (sleepRemainingMin > 0) "${sleepRemainingMin}m" else "Sleep",
                            color = if (sleepRemainingMin > 0 || showStageSleepMenu) palette.accent else Color.White,
                            fontSize = metrics.captionSp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(metrics.radiusSm))
                            .background(Color(0x96000000))
                            .tvGlassFocusable(palette = palette, isSelected = isMuted, cornerRadius = metrics.radiusSm) { onToggleMute() }
                            .padding(metrics.gapSm)
                    ) {
                        VectorIcon(if (isMuted) "MUTE" else "VOLUME", Color.White, Modifier.size(metrics.iconSm))
                    }
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(metrics.radiusSm))
                            .background(Color(0xB8000000))
                            .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = metrics.radiusSm) { onEnterFullscreen() }
                            .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(metrics.gapXs)
                    ) {
                        VectorIcon("FULLSCREEN", palette.accent, Modifier.size(metrics.iconSm))
                        Text("Fullscreen", color = Color.White, fontSize = metrics.captionSp, fontWeight = FontWeight.Bold)
                    }
                }

                // Animated Roll-Down Sleep Timer Menu inside Stage Preview
                androidx.compose.animation.AnimatedVisibility(
                    visible = showStageSleepMenu,
                    enter = expandVertically(tween(180), expandFrom = Alignment.Top) + fadeIn(tween(140)),
                    exit = shrinkVertically(tween(140), shrinkTowards = Alignment.Top) + fadeOut(tween(100)),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = metrics.scaledDp(52f), end = metrics.gapMd)
                        .zIndex(20f)
                ) {
                    val stageSleepFocus = remember { FocusRequester() }
                    TvModalFocusAnchor(focusRequester = stageSleepFocus, enabled = true, keys = arrayOf("stageSleepRollDown"))
                    val sleepChoices = remember { listOf(0 to "Off", 15 to "15m", 30 to "30m", 60 to "60m", 90 to "90m") }
                    Column(
                        modifier = Modifier
                            .width(metrics.scaledDp(156f))
                            .clip(RoundedCornerShape(metrics.radiusMd))
                            .background(Color(0xF0071116))
                            .border(metrics.hairlineWidth, palette.accent.copy(alpha = 0.45f), RoundedCornerShape(metrics.radiusMd))
                            .tvModalSurface(onDismiss = { showStageSleepMenu = false }, lockFocusExit = true)
                            .padding(metrics.gapXs),
                        verticalArrangement = Arrangement.spacedBy(metrics.gapXs)
                    ) {
                        sleepChoices.forEachIndexed { idx, (mins, label) ->
                            val selected = if (mins == 0) sleepRemainingMin <= 0 else sleepTimerMinutes == mins && sleepRemainingMin > 0
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .then(if (idx == 0) Modifier.focusRequester(stageSleepFocus) else Modifier)
                                    .tvGlassFocusable(palette = palette, isSelected = selected, cornerRadius = metrics.radiusSm) {
                                        onSelectSleepTimerMin(mins)
                                        showStageSleepMenu = false
                                    }
                                    .padding(horizontal = metrics.gapSm, vertical = metrics.gapXs),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = label,
                                    color = if (selected) palette.accent else Color.White,
                                    fontSize = metrics.captionSp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                )
                                if (selected) {
                                    VectorIcon("CHECK", palette.accent, Modifier.size(metrics.iconXs))
                                }
                            }
                        }
                    }
                }

                // Bottom-Left Stage Identity + EPG Hairline (D-Pad OK launches Fullscreen without overlapping top controls)
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .padding(horizontal = metrics.gapMd, vertical = metrics.gapMd)
                        .clip(RoundedCornerShape(metrics.radiusLg))
                        .tvGlassFocusable(
                            palette = palette,
                            cornerRadius = metrics.radiusLg,
                            borderlessWhenIdle = true,
                            scaleOnFocus = 1.028f
                        ) { onEnterFullscreen() }
                        .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm),
                    verticalArrangement = Arrangement.spacedBy(metrics.gapXs)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(metrics.gapMd)
                    ) {
                        ChannelMonogramBadge(ch.name, size = metrics.badgeSquareSize, isActive = true, accent = palette.accent)
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(metrics.scaledDp(1f))) {
                            Text(
                                text = if (settings.liveTvShowChannelNumbers) {
                                    "${ch.channelNumber.toString().padStart(3, '0')}  •  ${ch.name}"
                                } else ch.name,
                                color = Color.White,
                                fontSize = metrics.headingSp,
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
                                fontSize = metrics.labelSp,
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
                                .height(metrics.progressBarHeight)
                                .clip(RoundedCornerShape(metrics.radiusSm))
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
            verticalArrangement = Arrangement.spacedBy(metrics.gapSm)
        ) {
            // Single sleek Category & Quick Filter Strip
            LazyRow(
                state = catRowState,
                modifier = Modifier
                    .fillMaxWidth()
                    .tvDpadScrollContainer(catRowState, isVertical = false),
                horizontalArrangement = Arrangement.spacedBy(metrics.gapSm),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (hasRecentCat) {
                    item(key = "cat_recent") {
                        Row(
                            modifier = Modifier
                                .tvGlassFocusable(
                                    palette = palette,
                                    isSelected = showRecentFilter,
                                    cornerRadius = metrics.radiusMd,
                                    borderlessWhenIdle = !showRecentFilter
                                ) {
                                    showRecentFilter = !showRecentFilter
                                }
                                .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(metrics.gapXs)
                        ) {
                            VectorIcon("HISTORY", if (showRecentFilter) palette.accent else palette.textSecondary, Modifier.size(metrics.iconXs))
                            Text(
                                text = "Recent (${recentChannels.size})",
                                color = if (showRecentFilter) palette.accent else palette.textPrimary,
                                fontSize = metrics.labelSp,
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
                                cornerRadius = metrics.radiusMd,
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
                            .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(metrics.gapXs)
                    ) {
                        if (isFavCat) {
                            VectorIcon("STAR_FILLED", Color(0xFFF5D687), Modifier.size(metrics.iconXs))
                        }
                        Text(
                            text = cat,
                            color = when {
                                isSelected && isFavCat -> Color(0xFFF5D687)
                                isSelected -> palette.accent
                                else -> palette.textPrimary
                            },
                            fontSize = metrics.labelSp,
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
                        .clip(RoundedCornerShape(metrics.radiusLg))
                        .background(palette.glossyCardBrush(false, false)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (selectedCategory == "Favorites") "Hold OK on any channel to pin to Favorites" else "No channels match your filter",
                        color = palette.textSecondary,
                        fontSize = metrics.bodySp
                    )
                }
            } else {
                LazyRow(
                    state = ribbonRowState,
                    modifier = Modifier
                        .fillMaxSize()
                        .tvDpadScrollContainer(ribbonRowState, isVertical = false),
                    contentPadding = PaddingValues(horizontal = metrics.gapMd, vertical = metrics.gapSm),
                    horizontalArrangement = Arrangement.spacedBy(metrics.gapMd),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    itemsIndexed(displayChannels, key = { idx, item -> "ribbon_${item.id}_$idx" }) { _, item ->
                        val isCurrent = activeChannel?.id == item.id
                        val isFav = item.streamUrl in favorites
                        val isDead = item.streamUrl in deadChannelUrls
                        val (itemNow, _) = resolveNowNext(item)

                        Column(
                            modifier = Modifier
                                .width(metrics.liveChannelCardWidth)
                                .fillMaxHeight()
                                .tvGlassFocusable(
                                    palette = palette,
                                    isSelected = isCurrent,
                                    cornerRadius = metrics.radiusLg,
                                    onLongClick = { onToggleFavorite(item) }
                                ) {
                                    onSelectChannel(item, isCurrent)
                                }
                                .padding(metrics.gapMd),
                            verticalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
                                ) {
                                    ChannelMonogramBadge(item.name, size = metrics.badgeSquareSize, isActive = isCurrent, accent = palette.accent)
                                    if (settings.liveTvShowChannelNumbers) {
                                        Text(
                                            text = item.channelNumber.toString().padStart(3, '0'),
                                            color = if (isCurrent) palette.accent else palette.textMuted,
                                            fontSize = metrics.labelSp,
                                            fontWeight = FontWeight.ExtraBold
                                        )
                                    }
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(metrics.gapXs)
                                ) {
                                    val latencyMs = channelLatencyMs[item.streamUrl]
                                    if (isDead) {
                                        Text(
                                            text = "OFF",
                                            color = Color(0xFFFF8A80),
                                            fontSize = metrics.microSp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier
                                                .background(Color(0x28FF5252), RoundedCornerShape(metrics.radiusSm))
                                                .padding(horizontal = metrics.gapXs, vertical = metrics.scaledDp(1f))
                                        )
                                    } else if (latencyMs != null) {
                                        Text(
                                            text = "${latencyMs}ms",
                                            color = Color(0xFF81E6D9),
                                            fontSize = metrics.microSp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier
                                                .background(Color(0x2200D4AA), RoundedCornerShape(metrics.radiusSm))
                                                .padding(horizontal = metrics.gapXs, vertical = metrics.scaledDp(1f))
                                        )
                                    }
                                    if (isCurrent) {
                                        Box(
                                            modifier = Modifier
                                                .size(metrics.statusDotSize)
                                                .clip(CircleShape)
                                                .background(palette.accent)
                                        )
                                    }
                                    if (isFav) {
                                        VectorIcon("STAR_FILLED", Color(0xFFF5D687), Modifier.size(metrics.iconSm))
                                    }
                                }
                            }

                            Column(verticalArrangement = Arrangement.spacedBy(metrics.scaledDp(3f))) {
                                Text(
                                    text = item.name,
                                    color = if (isCurrent) palette.accent else palette.textPrimary,
                                    fontSize = metrics.bodySp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = itemNow?.title ?: item.groupTitle,
                                    color = palette.textMuted,
                                    fontSize = metrics.captionSp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                LinearProgressIndicator(
                                    progress = { itemNow?.progressFraction() ?: if (isCurrent) 1f else 0f },
                                    color = if (isCurrent) palette.accent else palette.secondary,
                                    trackColor = Color(0x22FFFFFF),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(metrics.progressBarHeight)
                                        .clip(RoundedCornerShape(metrics.radiusSm))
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
    channelLatencyMs: Map<String, Int> = emptyMap(),
    isBuffering: Boolean,
    isMuted: Boolean,
    streamTechBadge: String,
    settings: NexusSettingsState,
    palette: NexusPalette,
    resolveNowNext: (LiveTvChannel?) -> Pair<EpgProgram?, EpgProgram?>,
    onRefreshSource: () -> Unit,
    onOpenVpn: () -> Unit = {},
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
    // Bind viewport-scaled responsive metrics so curtain width, text tiers, and floating cards adapt cleanly
    val metrics = LocalNexusMetrics.current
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
                    modifier = if (curtainVisible) Modifier.padding(start = metrics.liveSidePanelWidth) else Modifier,
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(metrics.gapSm)
                ) {
                    VectorIcon("LIVE_TV", palette.accent, Modifier.size(metrics.iconLg))
                    Text(
                        text = ch?.name ?: "Ambient Glass Curtain",
                        color = palette.textPrimary,
                        fontSize = metrics.titleSp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (ch != null) "Mini-Preview Paused • Tap Fullscreen to watch" else "Pick a channel from the floating curtain to start",
                        color = palette.textSecondary,
                        fontSize = metrics.bodySp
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
                .padding(metrics.gapLg)
        ) {
            Row(
                modifier = Modifier
                    .focusRequester(summonPillRequester)
                    .clip(RoundedCornerShape(metrics.radiusMd))
                    .background(Color(0xB8061015))
                    .border(metrics.hairlineWidth, palette.accent.copy(alpha = 0.5f), RoundedCornerShape(metrics.radiusMd))
                    .tvGlassFocusable(palette = palette, cornerRadius = metrics.radiusMd, borderlessWhenIdle = true) {
                        lastInteractionMs = System.currentTimeMillis()
                        curtainVisible = true
                    }
                    .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(metrics.gapXs)
            ) {
                Box(modifier = Modifier.size(metrics.statusDotSize).clip(CircleShape).background(Color(0xFFEF4444)))
                Text(
                    text = ch?.name ?: "Channels",
                    color = Color.White,
                    fontSize = metrics.labelSp,
                    fontWeight = FontWeight.Bold
                )
                Text("•  OK Channels", color = palette.accent, fontSize = metrics.captionSp, fontWeight = FontWeight.SemiBold)
            }
        }

        // 2. FLOATING FROSTED GLASS LEFT CURTAIN (dynamic viewport-scaled width)
        AnimatedVisibility(
            visible = curtainVisible,
            enter = slideInHorizontally(tween(220)) { -it } + fadeIn(tween(180)),
            exit = slideOutHorizontally(tween(220)) { -it } + fadeOut(tween(180)),
            modifier = Modifier
                .align(Alignment.CenterStart)
                .fillMaxHeight()
                .width(metrics.liveSidePanelWidth)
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
                    .border(metrics.hairlineWidth, palette.glassHairline)
                    .onPreviewKeyEvent { ev ->
                        if (ev.type == KeyEventType.KeyDown) {
                            lastInteractionMs = System.currentTimeMillis()
                        }
                        false
                    }
                    .pointerInput(Unit) {
                        detectTapGestures { lastInteractionMs = System.currentTimeMillis() }
                    }
                    .padding(horizontal = metrics.gapMd, vertical = metrics.padV),
                verticalArrangement = Arrangement.spacedBy(metrics.gapMd)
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
                        Text("Live TV", color = Color.White, fontSize = metrics.headingSp, fontWeight = FontWeight.Bold)
                        Text(
                            text = activeSource?.let { "${it.name} • ${allChannels.size} ch" } ?: "Ambient Curtain",
                            color = palette.textSecondary,
                            fontSize = metrics.captionSp
                        )
                    }
                    Row(
                        modifier = Modifier.tvFocusMemory(),
                        horizontalArrangement = Arrangement.spacedBy(metrics.gapXs)
                    ) {
                        if (activeSource != null) {
                            Box(
                                modifier = Modifier
                                    .tvGlassFocusable(palette = palette, cornerRadius = metrics.radiusSm) {
                                        lastInteractionMs = System.currentTimeMillis()
                                        onRefreshSource()
                                    }
                                    .padding(metrics.gapSm)
                            ) {
                                VectorIcon("REFRESH", palette.accent, Modifier.size(metrics.iconSm))
                            }
                        }
                        ShreeVpnTriggerPill(
                            settings = settings,
                            palette = palette,
                            compactLabel = true,
                            modifier = Modifier.testTag("livetv_curtain_vpn_btn")
                        ) {
                            lastInteractionMs = System.currentTimeMillis()
                            onOpenVpn()
                        }
                        Box(
                            modifier = Modifier
                                .focusRequester(curtainFocusRequester)
                                .tvGlassFocusable(palette = palette, cornerRadius = metrics.radiusSm) {
                                    lastInteractionMs = System.currentTimeMillis()
                                    onOpenSettings()
                                }
                                .padding(metrics.gapSm)
                        ) {
                            VectorIcon("GEAR", palette.accent, Modifier.size(metrics.iconSm))
                        }
                        Box(
                            modifier = Modifier
                                .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = metrics.radiusSm) {
                                    lastInteractionMs = System.currentTimeMillis()
                                    onOpenSources()
                                }
                                .padding(metrics.gapSm)
                        ) {
                            VectorIcon("PLUS", palette.accent, Modifier.size(metrics.iconSm))
                        }
                    }
                }

                // Inline Search Box
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(metrics.radiusMd))
                        .background(Color(0x52000000))
                        .border(metrics.hairlineWidth, palette.glassHairline, RoundedCornerShape(metrics.radiusMd))
                        .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(metrics.gapXs)
                ) {
                    VectorIcon("SEARCH", palette.accent, Modifier.size(metrics.iconSm))
                    TvGlassTextField(
                        value = searchQuery,
                        onValueChange = {
                            lastInteractionMs = System.currentTimeMillis()
                            onSearchChange(it)
                        },
                        placeholder = "Find channel...",
                        palette = palette,
                        fontSize = metrics.bodySp,
                        cornerRadius = metrics.radiusSm,
                        horizontalPadding = metrics.gapXs,
                        verticalPadding = metrics.scaledDp(2f),
                        backgroundColor = Color.Transparent,
                        imeAction = ImeAction.Search,
                        modifier = Modifier.weight(1f)
                    )
                    if (searchQuery.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .tvGlassFocusable(palette = palette, cornerRadius = metrics.radiusSm, borderlessWhenIdle = true) {
                                    onSearchChange("")
                                }
                                .padding(metrics.scaledDp(3f))
                        ) {
                            VectorIcon("CLOSE", palette.textSecondary, Modifier.size(metrics.iconXs))
                        }
                    }
                }

                // Horizontal Category Chips docked right inside the Curtain
                LazyRow(
                    state = curtainCatRowState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .tvDpadScrollContainer(curtainCatRowState, isVertical = false),
                    horizontalArrangement = Arrangement.spacedBy(metrics.gapXs)
                ) {
                    itemsIndexed(categories, key = { idx, cat -> "curtain_cat_${cat}_$idx" }) { _, cat ->
                        val isSel = (cat == "Favorites" && (favoritesOnlyTab || selectedCategory == "Favorites")) ||
                            (!favoritesOnlyTab && selectedCategory == cat)
                        Box(
                            modifier = Modifier
                                .tvGlassFocusable(
                                    palette = palette,
                                    isSelected = isSel,
                                    cornerRadius = metrics.radiusSm,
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
                                .padding(horizontal = metrics.gapMd, vertical = metrics.gapXs)
                        ) {
                            Text(
                                text = cat,
                                color = if (isSel) palette.accent else palette.textPrimary,
                                fontSize = metrics.captionSp,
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
                        horizontalArrangement = Arrangement.spacedBy(metrics.gapXs)
                    ) {
                        itemsIndexed(recentChannels, key = { idx, rec -> "curtain_rec_${rec.id}_$idx" }) { _, rec ->
                            val isCur = activeChannel?.id == rec.id
                            Box(
                                modifier = Modifier
                                    .tvGlassFocusable(palette = palette, isSelected = isCur, cornerRadius = metrics.radiusSm) {
                                        lastInteractionMs = System.currentTimeMillis()
                                        onSelectChannel(rec, isCur)
                                    }
                                    .padding(horizontal = metrics.gapSm, vertical = metrics.gapXs)
                            ) {
                                Text(
                                    text = rec.name,
                                    color = if (isCur) palette.accent else palette.textSecondary,
                                    fontSize = metrics.captionSp,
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
                    verticalArrangement = Arrangement.spacedBy(metrics.gapXs)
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
                                    cornerRadius = metrics.radiusMd,
                                    borderlessWhenIdle = !isCurrent,
                                    onLongClick = {
                                        lastInteractionMs = System.currentTimeMillis()
                                        onToggleFavorite(item)
                                    }
                                ) {
                                    lastInteractionMs = System.currentTimeMillis()
                                    onSelectChannel(item, isCurrent)
                                }
                                .padding(horizontal = metrics.gapSm, vertical = metrics.gapSm),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
                        ) {
                            ChannelMonogramBadge(
                                item.name,
                                size = metrics.scaledDp(26f, min = 22f, max = 34f),
                                isActive = isCurrent,
                                accent = palette.accent
                            )
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(metrics.scaledDp(1f))) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(metrics.gapXs)
                                ) {
                                    if (settings.liveTvShowChannelNumbers) {
                                        Text(
                                            text = item.channelNumber.toString().padStart(3, '0'),
                                            color = palette.accent,
                                            fontSize = metrics.microSp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    Text(
                                        text = item.name,
                                        color = if (isCurrent) palette.accent else Color.White,
                                        fontSize = metrics.bodySp,
                                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    val latencyMs = channelLatencyMs[item.streamUrl]
                                    if (isDead) {
                                        Text("OFF", color = Color(0xFFFF8A80), fontSize = metrics.microSp, fontWeight = FontWeight.Bold)
                                    } else if (latencyMs != null) {
                                        Text("${latencyMs}ms", color = Color(0xFF81E6D9), fontSize = metrics.microSp, fontWeight = FontWeight.Bold)
                                    }
                                }
                                Text(
                                    text = itemNow?.title ?: item.groupTitle,
                                    color = palette.textMuted,
                                    fontSize = metrics.microSp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (isFav) {
                                VectorIcon("STAR_FILLED", Color(0xFFF5D687), Modifier.size(metrics.iconXs))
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
                .padding(metrics.gapLg)
        ) {
            if (ch != null) {
                Column(
                    modifier = Modifier
                        .width(metrics.drawerWidthMedium)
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
                        .clip(RoundedCornerShape(metrics.radiusLg))
                        .background(Color(0xD0061015))
                        .border(metrics.hairlineWidth, palette.accent.copy(alpha = 0.45f), RoundedCornerShape(metrics.radiusLg))
                        .padding(metrics.dialogInnerPad),
                    verticalArrangement = Arrangement.spacedBy(metrics.gapSm)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(metrics.gapXs)
                        ) {
                            Box(modifier = Modifier.size(metrics.statusDotSize).clip(CircleShape).background(Color(0xFFEF4444)))
                            Text(
                                text = ch.name,
                                color = Color.White,
                                fontSize = metrics.bodySp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (streamTechBadge.isNotBlank()) {
                            Text(streamTechBadge, color = palette.accent, fontSize = metrics.microSp, fontWeight = FontWeight.Bold)
                        }
                    }
                    if (nowProg != null) {
                        Text(
                            text = "NOW: ${nowProg.title}",
                            color = palette.textPrimary,
                            fontSize = metrics.labelSp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        LinearProgressIndicator(
                            progress = { nowProg.progressFraction() },
                            color = palette.accent,
                            trackColor = Color(0x28FFFFFF),
                            modifier = Modifier.fillMaxWidth().height(metrics.progressBarHeight).clip(RoundedCornerShape(metrics.radiusSm))
                        )
                        if (nextProg != null) {
                            Text("NEXT: ${nextProg.title}", color = palette.textMuted, fontSize = metrics.captionSp, maxLines = 1)
                        }
                    } else if (isBuffering) {
                        Text("Buffering live broadcast...", color = palette.accent, fontSize = metrics.captionSp)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)) {
                        Box(
                            modifier = Modifier
                                .tvGlassFocusable(palette = palette, isSelected = isMuted, cornerRadius = metrics.radiusSm) {
                                    lastInteractionMs = System.currentTimeMillis()
                                    onToggleMute()
                                }
                                .padding(metrics.gapSm)
                        ) {
                            VectorIcon(if (isMuted) "MUTE" else "VOLUME", Color.White, Modifier.size(metrics.iconSm))
                        }
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = metrics.radiusSm) {
                                    onEnterFullscreen()
                                }
                                .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            VectorIcon("FULLSCREEN", palette.accent, Modifier.size(metrics.iconSm))
                            Spacer(Modifier.width(metrics.gapXs))
                            Text("Full Cinema", color = Color.White, fontSize = metrics.labelSp, fontWeight = FontWeight.Bold)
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
    channelLatencyMs: Map<String, Int> = emptyMap(),
    isBuffering: Boolean,
    isMuted: Boolean,
    streamTechBadge: String,
    settings: NexusSettingsState,
    palette: NexusPalette,
    resolveNowNext: (LiveTvChannel?) -> Pair<EpgProgram?, EpgProgram?>,
    onSelectSource: (String) -> Unit,
    onRefreshSource: () -> Unit,
    onOpenVpn: () -> Unit = {},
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
    // Bind viewport-scaled responsive metrics so Zen 2-pane typography, spacings, and channel cards adapt automatically
    val metrics = LocalNexusMetrics.current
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
            .padding(horizontal = metrics.padH, vertical = metrics.padV),
        verticalArrangement = Arrangement.spacedBy(metrics.gapMd)
    ) {
        // Unified Cinema Command Bar for Zen Theater mode
        CinemaCommandBar(
            palette = palette,
            cornerRadius = metrics.radiusLg,
            verticalPadding = metrics.gapSm,
            modifier = Modifier.focusGroup()
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
            ) {
                Box(
                    modifier = Modifier
                        .size(metrics.badgeSquareSize)
                        .clip(RoundedCornerShape(metrics.radiusSm))
                        .background(palette.accent.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    VectorIcon("LIVE_TV", palette.accent, Modifier.size(metrics.iconMd))
                }
                Column {
                    Text("Live TV", color = palette.textPrimary, fontSize = metrics.headingSp, fontWeight = FontWeight.Bold)
                    Text(
                        text = activeSource?.let { "${it.name} • ${allChannels.size} ch" } ?: "Zen Theater",
                        color = palette.textMuted,
                        fontSize = metrics.microSp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(metrics.radiusMd))
                    .background(Color(0x66000000))
                    .border(metrics.hairlineWidth, palette.glassHairline, RoundedCornerShape(metrics.radiusMd))
                    .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
            ) {
                VectorIcon("SEARCH", palette.accent, Modifier.size(metrics.iconSm))
                TvGlassTextField(
                    value = searchQuery,
                    onValueChange = onSearchChange,
                    placeholder = "Search channels...",
                    palette = palette,
                    fontSize = metrics.bodySp,
                    cornerRadius = metrics.radiusSm,
                    horizontalPadding = metrics.gapXs,
                    verticalPadding = metrics.scaledDp(2f),
                    backgroundColor = Color.Transparent,
                    imeAction = ImeAction.Search,
                    modifier = Modifier.weight(1f)
                )
                if (hasClear) {
                    Box(
                        modifier = Modifier
                            .tvGlassFocusable(palette = palette, cornerRadius = metrics.radiusSm, borderlessWhenIdle = true) {
                                onSearchChange("")
                            }
                            .padding(metrics.scaledDp(3f))
                    ) {
                        VectorIcon("CLOSE", palette.textSecondary, Modifier.size(metrics.iconXs))
                    }
                }
            }
            if (hasSources) {
                LazyRow(
                    state = sourceRowState,
                    modifier = Modifier
                        .widthIn(max = metrics.pctW(0.18f, min = metrics.scaledDp(130f), max = metrics.scaledDp(210f)))
                        .tvDpadScrollContainer(sourceRowState, isVertical = false),
                    horizontalArrangement = Arrangement.spacedBy(metrics.gapXs)
                ) {
                    itemsIndexed(sources, key = { idx, src -> "zen_src_${src.id}_$idx" }) { _, src ->
                        val selected = src.id == activeSource?.id
                        Box(
                            modifier = Modifier
                                .tvGlassFocusable(palette = palette, isSelected = selected, cornerRadius = metrics.radiusSm) {
                                    onSelectSource(src.id)
                                }
                                .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm)
                        ) {
                            Text(
                                src.name,
                                color = if (selected) palette.accent else palette.textPrimary,
                                fontSize = metrics.captionSp,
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
                        .tvGlassFocusable(palette = palette, cornerRadius = metrics.radiusSm) { onRefreshSource() }
                        .padding(metrics.gapSm)
                ) { VectorIcon("REFRESH", palette.accent, Modifier.size(metrics.iconSm)) }
            }
            ShreeVpnTriggerPill(
                settings = settings,
                palette = palette,
                modifier = Modifier.testTag("livetv_zen_vpn_btn")
            ) { onOpenVpn() }
            Box(
                modifier = Modifier
                    .tvGlassFocusable(palette = palette, cornerRadius = metrics.radiusSm) { onOpenSettings() }
                    .padding(metrics.gapSm)
            ) { VectorIcon("GEAR", palette.accent, Modifier.size(metrics.iconSm)) }
            Row(
                modifier = Modifier
                    .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = metrics.radiusSm) { onOpenSources() }
                    .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(metrics.gapXs)
            ) {
                VectorIcon("PLUS", palette.accent, Modifier.size(metrics.iconXs))
                Text("Playlists", color = palette.accent, fontSize = metrics.labelSp, fontWeight = FontWeight.Bold)
            }
        }

        // Precompute O(1) category counts once per playlist/favorites update for smooth scrolling
        val zenCategoryCounts = remember(allChannels, favorites) {
            val counts = HashMap<String, Int>(64)
            var favCount = 0
            for (chItem in allChannels) {
                if (chItem.streamUrl in favorites) favCount++
                val groupKey = chItem.groupTitle.trim().ifBlank { "General" }.lowercase(Locale.US)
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
            horizontalArrangement = Arrangement.spacedBy(metrics.gapSm),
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
                            cornerRadius = metrics.radiusMd,
                            borderlessWhenIdle = !isSelected
                        ) {
                            if (cat == "Favorites") {
                                onSelectCategory("Favorites")
                            } else {
                                if (favoritesOnlyTab) onToggleFavoritesOnly()
                                onSelectCategory(cat)
                            }
                        }
                        .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(metrics.gapXs)
                ) {
                    if (cat == "Favorites") VectorIcon("STAR_FILLED", Color(0xFFF5D687), Modifier.size(metrics.iconXs))
                    Text(
                        text = cat,
                        color = if (isSelected) palette.accent else palette.textPrimary,
                        fontSize = metrics.labelSp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                    )
                    Text(
                        text = "$count",
                        color = palette.textMuted,
                        fontSize = metrics.captionSp
                    )
                }
            }
        }

        // CALM 2-PANE ZEN WORKSPACE: Left 42% Spacious Channel Stack | Right 58% Ambient Glow Theater Card
        Row(
            modifier = Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.spacedBy(metrics.gapLg)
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
                verticalArrangement = Arrangement.spacedBy(metrics.gapSm)
            ) {
                if (recentTop5.isNotEmpty()) {
                    LazyRow(
                        state = recentRowState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .tvDpadScrollContainer(recentRowState, isVertical = false),
                        horizontalArrangement = Arrangement.spacedBy(metrics.gapXs)
                    ) {
                        itemsIndexed(recentTop5, key = { idx, rec -> "zen_rec_${rec.id}_$idx" }) { _, rec ->
                            val isCur = activeChannel?.id == rec.id
                            Box(
                                modifier = Modifier
                                    .tvGlassFocusable(palette = palette, isSelected = isCur, cornerRadius = metrics.radiusSm) {
                                        onSelectChannel(rec, isCur)
                                    }
                                    .padding(horizontal = metrics.gapMd, vertical = metrics.gapXs)
                            ) {
                                Text(
                                    text = "↺ ${rec.name}",
                                    color = if (isCur) palette.accent else palette.textSecondary,
                                    fontSize = metrics.captionSp,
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
                    verticalArrangement = Arrangement.spacedBy(metrics.gapSm)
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
                                    cornerRadius = metrics.radiusLg,
                                    onLongClick = { onToggleFavorite(item) }
                                ) {
                                    onSelectChannel(item, isCurrent)
                                }
                                .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(metrics.gapMd)
                        ) {
                            // Glowing vertical accent bar for active channel
                            Box(
                                modifier = Modifier
                                    .width(metrics.scaledDp(3f))
                                    .height(metrics.badgeSquareSize)
                                    .clip(RoundedCornerShape(metrics.radiusXl))
                                    .background(if (isCurrent) palette.accent else Color.Transparent)
                            )
                            ChannelMonogramBadge(item.name, size = metrics.badgeSquareSize, isActive = isCurrent, accent = palette.accent)
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(metrics.scaledDp(1f))) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(metrics.gapXs)
                                ) {
                                    if (settings.liveTvShowChannelNumbers) {
                                        Text(
                                            text = item.channelNumber.toString().padStart(3, '0'),
                                            color = if (isCurrent) palette.accent else palette.textMuted,
                                            fontSize = metrics.captionSp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    Text(
                                        text = item.name,
                                        color = if (isCurrent) palette.accent else palette.textPrimary,
                                        fontSize = metrics.bodySp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    val latencyMs = channelLatencyMs[item.streamUrl]
                                    if (isDead) {
                                        Text("OFF", color = Color(0xFFFF8A80), fontSize = metrics.microSp, fontWeight = FontWeight.Bold)
                                    } else if (latencyMs != null) {
                                        Text("${latencyMs}ms", color = Color(0xFF81E6D9), fontSize = metrics.microSp, fontWeight = FontWeight.Bold)
                                    }
                                }
                                Text(
                                    text = itemNow?.title ?: item.groupTitle,
                                    color = palette.textMuted,
                                    fontSize = metrics.captionSp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (isFav) {
                                VectorIcon(
                                    type = "STAR_FILLED",
                                    tint = Color(0xFFF5D687),
                                    modifier = Modifier.size(metrics.iconSm)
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
                    .clip(RoundedCornerShape(metrics.radiusXl))
                    .background(palette.cardSurfaceBase.copy(alpha = 0.94f))
                    .border(
                        width = metrics.hairlineWidth,
                        brush = palette.glossyBorderBrush(focused = false, selected = true),
                        shape = RoundedCornerShape(metrics.radiusXl)
                    )
                    .padding(metrics.gapLg),
                verticalArrangement = Arrangement.spacedBy(metrics.gapMd)
            ) {
                // Big Ambient Theater Preview Viewport
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .clip(RoundedCornerShape(metrics.radiusLg))
                        .background(Color.Black)
                        .tvGlassFocusable(
                            palette = palette,
                            cornerRadius = metrics.radiusLg,
                            borderlessWhenIdle = true,
                            scaleOnFocus = 1.028f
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
                                .padding(metrics.gapMd),
                            horizontalArrangement = Arrangement.spacedBy(metrics.gapXs)
                        ) {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(metrics.radiusSm))
                                    .background(Color(0xD6DC2626))
                                    .padding(horizontal = metrics.gapSm, vertical = metrics.scaledDp(3f)),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(metrics.gapXs)
                            ) {
                                Box(modifier = Modifier.size(metrics.statusDotSize).clip(CircleShape).background(Color.White))
                                Text("LIVE", color = Color.White, fontSize = metrics.microSp, fontWeight = FontWeight.ExtraBold)
                            }
                            if (streamTechBadge.isNotBlank()) {
                                Text(
                                    text = streamTechBadge,
                                    color = Color.White,
                                    fontSize = metrics.microSp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(metrics.radiusSm))
                                        .background(Color(0x96000000))
                                        .padding(horizontal = metrics.gapSm, vertical = metrics.scaledDp(3f))
                                )
                            }
                        }
                        if (isBuffering) {
                            Text(
                                text = "Buffering live stream...",
                                color = palette.accent,
                                fontSize = metrics.labelSp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .background(Color(0xA6000000), RoundedCornerShape(metrics.radiusLg))
                                    .padding(horizontal = metrics.gapMd, vertical = metrics.gapXs)
                            )
                        }
                    } else if (ch != null) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(metrics.gapXs)) {
                            ChannelMonogramBadge(ch.name, size = metrics.playerControlSize, isActive = true, accent = palette.accent)
                            Text("Mini-Preview Paused", color = palette.textPrimary, fontSize = metrics.bodySp, fontWeight = FontWeight.Bold)
                            Text("Press OK to watch ${ch.name} in Fullscreen", color = palette.textMuted, fontSize = metrics.labelSp)
                        }
                    } else {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(metrics.gapXs)) {
                            VectorIcon("LIVE_TV", palette.textMuted, Modifier.size(metrics.iconLg))
                            Text("Select a channel to preview", color = palette.textMuted, fontSize = metrics.bodySp)
                        }
                    }
                }

                // Bottom EPG & Quick Action Bar
                if (ch != null) {
                    Column(verticalArrangement = Arrangement.spacedBy(metrics.gapSm)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(ch.name, color = palette.textPrimary, fontSize = metrics.headingSp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${ch.groupTitle} • CH ${ch.channelNumber.toString().padStart(3, '0')}", color = palette.textSecondary, fontSize = metrics.labelSp)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)) {
                                Box(
                                    modifier = Modifier
                                        .tvGlassFocusable(palette = palette, cornerRadius = metrics.radiusSm) { onToggleMute() }
                                        .padding(metrics.gapSm)
                                ) { VectorIcon(if (isMuted) "MUTE" else "VOLUME", palette.accent, Modifier.size(metrics.iconSm)) }
                                Row(
                                    modifier = Modifier
                                        .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = metrics.radiusSm) { onEnterFullscreen() }
                                        .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(metrics.gapXs)
                                ) {
                                    VectorIcon("FULLSCREEN", palette.accent, Modifier.size(metrics.iconSm))
                                    Text("Watch Fullscreen", color = palette.textPrimary, fontSize = metrics.labelSp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }

                        if (nowProg != null) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(metrics.radiusMd))
                                    .background(Color(0x36000000))
                                    .padding(metrics.gapMd),
                                verticalArrangement = Arrangement.spacedBy(metrics.gapXs)
                            ) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("NOW: ${nowProg.title}", color = palette.accent, fontSize = metrics.labelSp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                    Text("${formatEpgClock(nowProg.startMs)} - ${formatEpgClock(nowProg.endMs)}", color = palette.textMuted, fontSize = metrics.captionSp)
                                }
                                LinearProgressIndicator(
                                    progress = { nowProg.progressFraction() },
                                    color = palette.accent,
                                    trackColor = Color(0x28FFFFFF),
                                    modifier = Modifier.fillMaxWidth().height(metrics.progressBarHeight).clip(RoundedCornerShape(metrics.radiusSm))
                                )
                                if (nextProg != null) {
                                    Text("NEXT: ${nextProg.title}", color = palette.textSecondary, fontSize = metrics.captionSp, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
    val metrics = LocalNexusMetrics.current
    val activeFill = if (isSelected) palette.accent.copy(alpha = 0.42f) else Color(0x38FFFFFF)
    val mutedFill = if (isSelected) palette.secondary.copy(alpha = 0.25f) else Color(0x20FFFFFF)
    val borderCol = if (isSelected) palette.accent else Color(0x40FFFFFF)
    val thumbGap = metrics.scaledDp(3f)
    val tinyRadius = metrics.scaledDp(3f)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(metrics.playerControlSize)
            .clip(RoundedCornerShape(metrics.radiusSm))
            .background(Color(0x55040A0E))
            .border(metrics.hairlineWidth, borderCol, RoundedCornerShape(metrics.radiusSm))
            .padding(metrics.gapXs)
    ) {
        when (mode) {
            LiveTvUiMode.CINEMA_STAGE -> {
                Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(thumbGap)) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(0.62f)
                            .clip(RoundedCornerShape(tinyRadius))
                            .background(activeFill)
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().weight(0.38f),
                        horizontalArrangement = Arrangement.spacedBy(thumbGap)
                    ) {
                        repeat(4) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(tinyRadius))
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
                            .clip(RoundedCornerShape(tinyRadius))
                            .background(activeFill.copy(alpha = 0.26f))
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(0.40f)
                            .clip(RoundedCornerShape(tinyRadius))
                            .background(Color(0xAA08151B))
                            .padding(thumbGap),
                        verticalArrangement = Arrangement.spacedBy(metrics.scaledDp(2f))
                    ) {
                        repeat(3) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f)
                                    .clip(RoundedCornerShape(metrics.scaledDp(2f)))
                                    .background(activeFill)
                            )
                        }
                    }
                }
            }
            LiveTvUiMode.ZEN_TWO_PANE -> {
                Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(thumbGap)) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(metrics.scaledDp(6f))
                            .clip(RoundedCornerShape(metrics.scaledDp(2f)))
                            .background(mutedFill)
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(thumbGap)
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(0.42f)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(tinyRadius))
                                .background(mutedFill)
                        )
                        Box(
                            modifier = Modifier
                                .weight(0.58f)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(tinyRadius))
                                .background(activeFill)
                        )
                    }
                }
            }
            LiveTvUiMode.CLASSIC_SPLIT -> {
                Row(
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.spacedBy(thumbGap)
                ) {
                    Box(modifier = Modifier.weight(0.24f).fillMaxHeight().clip(RoundedCornerShape(tinyRadius)).background(mutedFill))
                    Box(modifier = Modifier.weight(0.36f).fillMaxHeight().clip(RoundedCornerShape(tinyRadius)).background(mutedFill))
                    Box(modifier = Modifier.weight(0.40f).fillMaxHeight().clip(RoundedCornerShape(tinyRadius)).background(activeFill))
                }
            }
        }
    }
}
