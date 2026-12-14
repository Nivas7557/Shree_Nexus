package tv.shree.nexus.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tv.shree.nexus.BuildConfig
import tv.shree.nexus.model.NavDestination

/**
 * Zero-Rebuild Left Navigation Rail:
 * - Uses ONE permanent stable Row focus node per nav item across both expanded and collapsed states.
 * - NEVER unmounts/destroys the focused node when Leanback rail collapses/expands, eliminating the
 *   classic Android TV focus-drop trap when pressing Left/Right between Sidebar and Content!
 * - Zero forced focus stealing — lets pure native 2D D-Pad navigation flow effortlessly.
 */
@Composable
fun NexusSidebar(
    modifier: Modifier = Modifier,
    currentDestination: NavDestination,
    palette: NexusPalette,
    savedStreamsCount: Int,
    isCollapsed: Boolean = false,
    animateLogo: Boolean = false,
    externalFocusRequester: FocusRequester? = null,
    onFocusWithinChanged: (Boolean) -> Unit = {},
    onSelect: (NavDestination) -> Unit
) {
    val tokens = LocalNexusTokens.current
    val navRequesters = remember {
        NavDestination.entries.associateWith { FocusRequester() }
    }

    BoxWithConstraints(
        modifier = modifier
            .onFocusChanged { state -> onFocusWithinChanged(state.hasFocus) }
    ) {
        // Use an 88.dp threshold so narrow expanded rails do not flicker into compact mode mid-animation
        val compactRail = isCollapsed || maxWidth < 88.dp

        val padH = if (compactRail) tokens.spaceSm else (maxWidth * 0.055f).coerceIn(7.dp, 16.dp)
        val padV = (maxHeight * 0.032f).coerceIn(10.dp, 20.dp)
        val navGap = (maxHeight * 0.018f).coerceIn(5.dp, 12.dp)
        val itemPadH = if (compactRail) 0.dp else (maxWidth * 0.052f).coerceIn(7.dp, 14.dp)
        val iconSize = if (compactRail) 20.dp else (maxWidth * 0.105f).coerceIn(15.dp, 22.dp)
        val itemSpacing = (maxWidth * 0.048f).coerceIn(6.dp, 12.dp)
        val labelSp = (maxWidth.value * 0.068f).coerceIn(10.5f, 14.5f).sp
        val versionSp = (maxWidth.value * 0.052f).coerceIn(8.5f, 11f).sp

        Row(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .tvFocusMemory()
                    .padding(horizontal = padH, vertical = padV),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = if (compactRail) Alignment.CenterHorizontally else Alignment.Start
            ) {
                // Header: Compact glowing "S" monogram when collapsed, or full Srinivas Signature Logo when expanded
                if (compactRail) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(tokens.radiusMd))
                            .background(
                                Brush.linearGradient(
                                    listOf(palette.accent.copy(alpha = 0.24f), palette.secondary.copy(alpha = 0.16f))
                                )
                            )
                            .border(1.dp, palette.accent.copy(alpha = 0.55f), RoundedCornerShape(tokens.radiusMd)),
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
                        animate = animateLogo,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                // Primary Workspace Modules — permanent non-rebuilding focus nodes!
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(navGap),
                    horizontalAlignment = if (compactRail) Alignment.CenterHorizontally else Alignment.Start
                ) {
                    listOf(
                        NavDestination.LIVE_TV,
                        NavDestination.VIDEO,
                        NavDestination.YOUTUBE,
                        NavDestination.FILES,
                        NavDestination.BROWSER
                    ).forEach { dest ->
                        val isSelected = currentDestination == dest
                        val itemRequester = if (isSelected && externalFocusRequester != null) {
                            externalFocusRequester
                        } else {
                            navRequesters.getValue(dest)
                        }
                        SidebarNavItem(
                            destination = dest,
                            isSelected = isSelected,
                            compactRail = compactRail,
                            palette = palette,
                            badge = if (dest == NavDestination.VIDEO && savedStreamsCount > 0) savedStreamsCount.toString() else null,
                            itemHeight = tokens.sidebarItemHeight,
                            padH = itemPadH,
                            iconSize = iconSize,
                            itemSpacing = itemSpacing,
                            labelSp = labelSp,
                            focusRequester = itemRequester,
                            onClick = { onSelect(dest) }
                        )
                    }
                }

                // Footer: Settings + Dynamic Version Tag
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(navGap),
                    horizontalAlignment = if (compactRail) Alignment.CenterHorizontally else Alignment.Start
                ) {
                    val isSettingsSelected = currentDestination == NavDestination.SETTINGS
                    val settingsRequester = if (isSettingsSelected && externalFocusRequester != null) {
                        externalFocusRequester
                    } else {
                        navRequesters.getValue(NavDestination.SETTINGS)
                    }
                    SidebarNavItem(
                        destination = NavDestination.SETTINGS,
                        isSelected = isSettingsSelected,
                        compactRail = compactRail,
                        palette = palette,
                        badge = null,
                        itemHeight = tokens.sidebarItemHeight,
                        padH = itemPadH,
                        iconSize = iconSize,
                        itemSpacing = itemSpacing,
                        labelSp = labelSp,
                        focusRequester = settingsRequester,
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

            // Whisper-thin fading light divider between rail and active screen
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

/**
 * Single permanent Row focus node — NEVER swaps between Box and Row on collapse/expand!
 * Guarantees 100% continuous D-Pad focus stability across rail animations.
 */
@Composable
private fun SidebarNavItem(
    destination: NavDestination,
    isSelected: Boolean,
    compactRail: Boolean,
    palette: NexusPalette,
    badge: String?,
    itemHeight: Dp,
    padH: Dp,
    iconSize: Dp,
    itemSpacing: Dp,
    labelSp: TextUnit,
    focusRequester: FocusRequester,
    onClick: () -> Unit
) {
    val tokens = LocalNexusTokens.current
    val focusManager = LocalFocusManager.current
    var isFocused by remember { mutableStateOf(false) }

    val slideX by animateDpAsState(
        targetValue = when {
            compactRail -> 0.dp
            isFocused -> 6.dp
            isSelected -> 3.dp
            else -> 0.dp
        },
        animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMedium),
        label = "sidebarItemSlide"
    )
    val indicatorHeight by animateDpAsState(
        targetValue = when {
            isFocused -> iconSize + 4.dp
            isSelected -> iconSize
            else -> 0.dp
        },
        animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMedium),
        label = "sidebarBarHeight"
    )

    fun enterActiveContent(): Boolean = focusManager.moveFocus(FocusDirection.Right)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(itemHeight)
            .graphicsLayer {
                translationX = slideX.toPx()
            }
            .focusRequester(focusRequester)
            .tvGlassFocusable(
                palette = palette,
                isSelected = isSelected,
                cornerRadius = tokens.radiusLg,
                borderlessWhenIdle = !isSelected,
                onFocusStateChanged = { isFocused = it },
                onClick = {
                    if (isSelected) {
                        // Move focus directly into active content; fall back to onClick on touch or empty panes
                        if (!enterActiveContent()) {
                            onClick()
                        }
                    } else {
                        onClick()
                    }
                }
            )
            .padding(horizontal = padH),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = if (compactRail) Arrangement.Center else Arrangement.spacedBy(itemSpacing)
    ) {
        if (!compactRail && (isSelected || isFocused)) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(indicatorHeight)
                    .clip(RoundedCornerShape(99.dp))
                    .background(
                        Brush.verticalGradient(listOf(Color.White, palette.accent, palette.secondary))
                    )
            )
        }
        Box(contentAlignment = Alignment.Center) {
            VectorIcon(
                type = destination.iconType,
                tint = if (isSelected || isFocused) palette.accent else palette.textSecondary,
                modifier = Modifier.size(iconSize)
            )
            if (compactRail && badge != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = 3.dp, y = (-3).dp)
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
