package tv.shree.nexus.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tv.shree.nexus.BuildConfig
import tv.shree.nexus.model.NavDestination

// Frameless, percentage-scaled left navigation rail with transparent glossy shining-rim buttons.
// Supports Android TV Leanback auto-collapse: smoothly shrinks to a sleek icon rail when content has D-Pad focus
// and expands instantaneously whenever D-Pad returns Left or TV Menu key is pressed!
@Composable
fun NexusSidebar(
    modifier: Modifier = Modifier,
    currentDestination: NavDestination,
    palette: NexusPalette,
    savedStreamsCount: Int,
    isCollapsed: Boolean = false,
    externalFocusRequester: FocusRequester? = null,
    onFocusWithinChanged: (Boolean) -> Unit = {},
    onMoveRightToContent: () -> Unit = {},
    onSelect: (NavDestination) -> Unit
) {
    // Dedicated FocusRequester per nav destination so returning Left from content always lands on the active tab
    val navRequesters = remember {
        NavDestination.entries.associateWith { FocusRequester() }
    }
    val activeRequester = navRequesters[currentDestination] ?: remember { FocusRequester() }

    // Set gentle initial focus on the active tab once AFTER the composition has mounted
    var didInitialFocus by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!didInitialFocus) {
            withFrameNanos { }
            withFrameNanos { }
            if (runCatching { activeRequester.requestFocus() }.isFailure) {
                withFrameNanos { }
                runCatching { activeRequester.requestFocus() }
            }
            didInitialFocus = true
        }
    }

    @OptIn(ExperimentalComposeUiApi::class)
    BoxWithConstraints(
        modifier = modifier
            .then(if (externalFocusRequester != null) Modifier.focusRequester(externalFocusRequester) else Modifier)
            .onFocusChanged { state -> onFocusWithinChanged(state.hasFocus) }
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionRight) {
                    onMoveRightToContent()
                    true
                } else {
                    false
                }
            }
            .focusProperties {
                enter = { activeRequester }
            }
            .tvFocusSection(fallbackRequester = { activeRequester })
    ) {
        // Auto-detect narrow collapsed state cleanly during smooth animated width transitions
        val compactRail = isCollapsed || maxWidth < 96.dp

        // Dynamic percentage-derived spacing & typography so items never clip across phones, tablets, or Android TVs
        val padH = if (compactRail) 8.dp else (maxWidth * 0.055f).coerceIn(7.dp, 16.dp)
        val padV = (maxHeight * 0.032f).coerceIn(10.dp, 20.dp)
        val navGap = (maxHeight * 0.018f).coerceIn(5.dp, 12.dp)
        val itemPadH = if (compactRail) 8.dp else (maxWidth * 0.052f).coerceIn(7.dp, 14.dp)
        val itemPadV = (maxHeight * 0.022f).coerceIn(7.dp, 13.dp)
        val iconSize = if (compactRail) 20.dp else (maxWidth * 0.105f).coerceIn(15.dp, 22.dp)
        val itemSpacing = (maxWidth * 0.048f).coerceIn(6.dp, 12.dp)
        val labelSp = (maxWidth.value * 0.068f).coerceIn(10.5f, 14.5f).sp
        val versionSp = (maxWidth.value * 0.052f).coerceIn(8.5f, 11f).sp

        Row(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .padding(horizontal = padH, vertical = padV),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = if (compactRail) Alignment.CenterHorizontally else Alignment.Start
            ) {
                // Header: Compact glowing "S" monogram in collapsed Leanback rail, or full Srinivas Signature Logo when expanded
                if (compactRail) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                Brush.linearGradient(
                                    listOf(palette.accent.copy(alpha = 0.24f), palette.secondary.copy(alpha = 0.16f))
                                )
                            )
                            .border(1.dp, palette.accent.copy(alpha = 0.55f), RoundedCornerShape(12.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "S",
                            color = palette.accent,
                            fontSize = 19.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                } else {
                    SrinivasSignatureLogo(
                        palette = palette,
                        subtitle = "TV WORKSPACE",
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                // Primary Workspace Modules with glossy shining-rim floating glass buttons (no heavy background!)
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(navGap),
                    horizontalAlignment = if (compactRail) Alignment.CenterHorizontally else Alignment.Start
                ) {
                    SidebarNavItem(
                        destination = NavDestination.LIVE_TV,
                        isSelected = currentDestination == NavDestination.LIVE_TV,
                        compactRail = compactRail,
                        palette = palette,
                        badge = null,
                        padH = itemPadH,
                        padV = itemPadV,
                        iconSize = iconSize,
                        itemSpacing = itemSpacing,
                        labelSp = labelSp,
                        focusRequester = navRequesters.getValue(NavDestination.LIVE_TV),
                        onClick = { onSelect(NavDestination.LIVE_TV) }
                    )
                    SidebarNavItem(
                        destination = NavDestination.VIDEO,
                        isSelected = currentDestination == NavDestination.VIDEO,
                        compactRail = compactRail,
                        palette = palette,
                        badge = if (savedStreamsCount > 0) savedStreamsCount.toString() else null,
                        padH = itemPadH,
                        padV = itemPadV,
                        iconSize = iconSize,
                        itemSpacing = itemSpacing,
                        labelSp = labelSp,
                        focusRequester = navRequesters.getValue(NavDestination.VIDEO),
                        onClick = { onSelect(NavDestination.VIDEO) }
                    )
                    SidebarNavItem(
                        destination = NavDestination.FILES,
                        isSelected = currentDestination == NavDestination.FILES,
                        compactRail = compactRail,
                        palette = palette,
                        badge = null,
                        padH = itemPadH,
                        padV = itemPadV,
                        iconSize = iconSize,
                        itemSpacing = itemSpacing,
                        labelSp = labelSp,
                        focusRequester = navRequesters.getValue(NavDestination.FILES),
                        onClick = { onSelect(NavDestination.FILES) }
                    )
                    SidebarNavItem(
                        destination = NavDestination.BROWSER,
                        isSelected = currentDestination == NavDestination.BROWSER,
                        compactRail = compactRail,
                        palette = palette,
                        badge = null,
                        padH = itemPadH,
                        padV = itemPadV,
                        iconSize = iconSize,
                        itemSpacing = itemSpacing,
                        labelSp = labelSp,
                        focusRequester = navRequesters.getValue(NavDestination.BROWSER),
                        onClick = { onSelect(NavDestination.BROWSER) }
                    )
                }

                // Footer: Settings + Dynamic Version Tag
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(navGap),
                    horizontalAlignment = if (compactRail) Alignment.CenterHorizontally else Alignment.Start
                ) {
                    SidebarNavItem(
                        destination = NavDestination.SETTINGS,
                        isSelected = currentDestination == NavDestination.SETTINGS,
                        compactRail = compactRail,
                        palette = palette,
                        badge = null,
                        padH = itemPadH,
                        padV = itemPadV,
                        iconSize = iconSize,
                        itemSpacing = itemSpacing,
                        labelSp = labelSp,
                        focusRequester = navRequesters.getValue(NavDestination.SETTINGS),
                        onClick = { onSelect(NavDestination.SETTINGS) }
                    )
                    if (!compactRail) {
                        Text(
                            text = "v${BuildConfig.VERSION_NAME}  •  Build ${BuildConfig.VERSION_CODE}",
                            color = palette.textMuted,
                            fontSize = versionSp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(start = itemPadH)
                        )
                    }
                }
            }

            // Whisper-thin fading light thread separating navigation rail & workspace (no harsh solid line)
            Box(
                modifier = Modifier
                    .width(0.75.dp)
                    .fillMaxHeight()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Transparent,
                                Color.White.copy(alpha = 0.16f),
                                palette.accent.copy(alpha = 0.22f),
                                Color.White.copy(alpha = 0.12f),
                                Color.Transparent
                            )
                        )
                    )
            )
        }
    }
}

// Single D-Pad focusable glossy shining-rim navigation button (transparent fill + luminous crystal rim)
@Composable
private fun SidebarNavItem(
    destination: NavDestination,
    isSelected: Boolean,
    compactRail: Boolean,
    palette: NexusPalette,
    badge: String?,
    padH: Dp,
    padV: Dp,
    iconSize: Dp,
    itemSpacing: Dp,
    labelSp: TextUnit,
    focusRequester: FocusRequester,
    onClick: () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .then(if (compactRail) Modifier.size(44.dp) else Modifier.fillMaxWidth())
            .focusRequester(focusRequester)
            .tvGlassFocusable(
                palette = palette,
                isSelected = isSelected,
                cornerRadius = if (compactRail) 12.dp else 13.dp,
                borderlessWhenIdle = compactRail && !isSelected,
                onFocusStateChanged = { isFocused = it },
                onClick = onClick
            )
            .then(
                if (compactRail) Modifier.padding(4.dp)
                else Modifier.padding(horizontal = padH, vertical = padV)
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = if (compactRail) Arrangement.Center else Arrangement.spacedBy(itemSpacing)
    ) {
        if (!compactRail && (isSelected || isFocused)) {
            Box(
                modifier = Modifier
                    .width(2.5.dp)
                    .height(iconSize)
                    .clip(RoundedCornerShape(4.dp))
                    .background(
                        Brush.verticalGradient(listOf(Color.White, palette.accent, palette.secondary))
                    )
            )
        }
        Box(contentAlignment = Alignment.TopEnd) {
            VectorIcon(
                type = destination.iconType,
                tint = if (isSelected || isFocused) palette.accent else palette.textSecondary,
                modifier = Modifier.size(iconSize)
            )
            if (compactRail && badge != null) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(palette.accent)
                )
            }
        }
        if (!compactRail) {
            Text(
                text = destination.title,
                color = if (isSelected || isFocused) palette.textPrimary else palette.textSecondary,
                fontSize = labelSp,
                fontWeight = if (isSelected || isFocused) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (badge != null) {
                Text(
                    text = badge,
                    color = Color.Black,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .background(palette.accent, RoundedCornerShape(10.dp))
                        .padding(horizontal = 5.dp, vertical = 1.5.dp)
                )
            }
        }
    }
}
