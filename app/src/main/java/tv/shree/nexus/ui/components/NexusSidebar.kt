package tv.shree.nexus.ui.components

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.material3.LocalTextStyle
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import tv.shree.nexus.BuildConfig
import tv.shree.nexus.model.NavDestination

/**
 * Zero-Rebuild Cinema Left Navigation Rail:
 * - Uses ONE permanent stable Row focus node per nav item across expanded/collapsed states.
 * - Deterministic D-Pad Up/Down traversal across all 6 tabs (including across the Settings footer gap).
 * - Pressing OK/Center/Enter on ANY sidebar tab activates that tab and naturally moves focus
 *   to the first usable child of the active workspace screen. Right arrow never auto-enters.
 * - Displays a crisp 60fps GPU spring scale, subtle slide glide, and specular focus ring without edge clipping.
 * - Focus only returns here from a screen via Back (workspace directional exits are locked).
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun NexusSidebar(
    modifier: Modifier = Modifier,
    currentDestination: NavDestination,
    palette: NexusPalette,
    savedStreamsCount: Int,
    isCollapsed: Boolean = false,
    animateLogo: Boolean = false,
    externalFocusRequester: FocusRequester? = null,
    focusGate: TvWorkspaceFocusGate? = null,
    onFocusWithinChanged: (Boolean) -> Unit = {},
    onSelect: (NavDestination) -> Unit,
    onEnterWorkspace: (NavDestination) -> Unit = onSelect
) {
    val tokens = LocalNexusTokens.current
    val metrics = LocalNexusMetrics.current
    var sidebarHasFocus by remember { mutableStateOf(false) }
    val navRequesters = remember {
        NavDestination.entries.associateWith { FocusRequester() }
    }
    val orderedDestinations = remember {
        listOf(
            NavDestination.LIVE_TV,
            NavDestination.VIDEO,
            NavDestination.YOUTUBE,
            NavDestination.FILES,
            NavDestination.BROWSER,
            NavDestination.SETTINGS
        )
    }
    fun resolveRequester(dest: NavDestination): FocusRequester {
        return if (currentDestination == dest && externalFocusRequester != null) {
            externalFocusRequester
        } else {
            navRequesters.getValue(dest)
        }
    }
    // Always resolve the active destination's FocusRequester for deterministic Back-to-Sidebar return
    val activeItemRequester = resolveRequester(currentDestination)

    BoxWithConstraints(
        modifier = modifier
            .tvDpadIsolate()
            // Smoked-crystal frosted navigation rail melting cleanly into the atmospheric canvas
            .background(
                Brush.horizontalGradient(
                    colors = listOf(
                        if (palette.oledBlackMode) Color.Black.copy(alpha = 0.92f) else palette.cardSurfaceBase.copy(alpha = 0.84f),
                        if (palette.oledBlackMode) Color.Black.copy(alpha = 0.64f) else palette.bgMid.copy(alpha = 0.56f),
                        Color.Transparent
                    )
                )
            )
            .onFocusChanged { state ->
                sidebarHasFocus = state.hasFocus
                onFocusWithinChanged(state.hasFocus)
            }
    ) {
        val compactRail = isCollapsed || maxWidth < metrics.scaledDp(88f, 72f, 108f)

        val padH = if (compactRail) tokens.spaceSm else (maxWidth * 0.068f).coerceIn(metrics.scaledDp(10f, 8f, 14f), metrics.scaledDp(20f, 14f, 26f))
        val padEndExtra = if (compactRail) 0.dp else metrics.gapXs
        val padV = (maxHeight * 0.032f).coerceIn(metrics.scaledDp(10f, 8f, 14f), metrics.scaledDp(20f, 16f, 26f))
        val navGap = (maxHeight * 0.016f).coerceIn(metrics.scaledDp(5f, 3f, 7f), metrics.scaledDp(11f, 8f, 15f))
        val itemPadH = if (compactRail) 0.dp else (maxWidth * 0.052f).coerceIn(metrics.scaledDp(8f, 6f, 12f), metrics.scaledDp(14f, 10f, 18f))
        val iconSize = if (compactRail) metrics.iconMd else (maxWidth * 0.105f).coerceIn(metrics.iconSm, metrics.scaledDp(22f, 18f, 28f))
        val itemSpacing = (maxWidth * 0.048f).coerceIn(metrics.gapSm, metrics.gapMd)
        val labelSp = metrics.scaledSp((maxWidth.value * 0.068f).coerceIn(10.5f, 14.5f), min = 9.5f, max = 16.5f)
        val versionSp = metrics.scaledSp((maxWidth.value * 0.052f).coerceIn(8.5f, 11f), min = 7.5f, max = 12.5f)

        Row(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    // Deterministic TV entry: Back from workspace lands cleanly on the active tab; reject accidental workspace leaks
                    .focusProperties {
                        enter = {
                            if (focusGate == null || sidebarHasFocus || focusGate.allowSidebarExitOnce) {
                                activeItemRequester
                            } else {
                                FocusRequester.Cancel
                            }
                        }
                        left = FocusRequester.Cancel
                        right = FocusRequester.Cancel
                    }
                    .tvFocusMemory()
                    .padding(start = padH, end = padH + padEndExtra, top = padV, bottom = padV),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = if (compactRail) Alignment.CenterHorizontally else Alignment.Start
            ) {
                // Header: Compact glowing "S" monogram when collapsed, or full Srinivas Signature Logo when expanded
                if (compactRail) {
                    Box(
                        modifier = Modifier
                            .size(metrics.scaledDp(40f, 34f, 48f))
                            .clip(RoundedCornerShape(tokens.radiusMd))
                            .background(
                                Brush.linearGradient(
                                    listOf(palette.accent.copy(alpha = 0.24f), palette.secondary.copy(alpha = 0.14f))
                                )
                            )
                            .border(metrics.hairlineWidth, palette.accent.copy(alpha = 0.55f), RoundedCornerShape(tokens.radiusMd)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "S",
                            color = palette.accent,
                            fontFamily = NexusDisplayFont,
                            fontSize = metrics.titleSp,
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

                // Primary Workspace Modules — permanent non-rebuilding focus nodes
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(navGap),
                    horizontalAlignment = if (compactRail) Alignment.CenterHorizontally else Alignment.Start
                ) {
                    orderedDestinations.take(5).forEachIndexed { idx, dest ->
                        val isSelected = currentDestination == dest
                        val upReq = orderedDestinations.getOrNull(idx - 1)?.let { resolveRequester(it) }
                        val downReq = orderedDestinations.getOrNull(idx + 1)?.let { resolveRequester(it) }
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
                            focusRequester = resolveRequester(dest),
                            upRequester = upReq,
                            downRequester = downReq,
                            onEnterWorkspace = { onEnterWorkspace(dest) }
                        )
                    }
                }

                // Footer: Settings + Dynamic Version Tag
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(navGap),
                    horizontalAlignment = if (compactRail) Alignment.CenterHorizontally else Alignment.Start
                ) {
                    val settingsIdx = orderedDestinations.lastIndex
                    val settingsDest = orderedDestinations[settingsIdx]
                    val isSettingsSelected = currentDestination == settingsDest
                    SidebarNavItem(
                        destination = settingsDest,
                        isSelected = isSettingsSelected,
                        compactRail = compactRail,
                        palette = palette,
                        badge = null,
                        itemHeight = tokens.sidebarItemHeight,
                        padH = itemPadH,
                        iconSize = iconSize,
                        itemSpacing = itemSpacing,
                        labelSp = labelSp,
                        focusRequester = resolveRequester(settingsDest),
                        upRequester = orderedDestinations.getOrNull(settingsIdx - 1)?.let { resolveRequester(it) },
                        downRequester = null,
                        onEnterWorkspace = { onEnterWorkspace(settingsDest) }
                    )
                    if (!compactRail) {
                        Text(
                            text = "v${BuildConfig.VERSION_NAME}  •  Build ${BuildConfig.VERSION_CODE}",
                            color = palette.textMuted,
                            fontFamily = NexusMonoFont,
                            fontSize = versionSp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(start = itemPadH)
                        )
                    }
                }
            }

            // Crisp vertical crystal Fresnel light refraction seam between rail and workspace canvas
            Box(
                modifier = Modifier
                    .width(metrics.hairlineWidth)
                    .fillMaxHeight()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Transparent,
                                Color.White.copy(alpha = 0.30f),
                                palette.accent.copy(alpha = 0.28f),
                                Color.White.copy(alpha = 0.24f),
                                Color.Transparent
                            )
                        )
                    )
            )
        }
    }
}

/**
 * Single permanent Row focus node — NEVER swaps between Box and Row on collapse/expand.
 * D-Pad Up/Down moves sequentially across all 6 tabs; only OK/Center/Enter activates and
 * moves focus naturally to the first usable child inside the target screen.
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
    upRequester: FocusRequester?,
    downRequester: FocusRequester?,
    onEnterWorkspace: () -> Unit
) {
    val tokens = LocalNexusTokens.current
    val metrics = LocalNexusMetrics.current
    var isFocused by remember { mutableStateOf(false) }

    // Keep animation State handles so focus slide and bar-scale stay inside graphicsLayer with zero recomposition
    val slideXState = animateDpAsState(
        targetValue = when {
            compactRail -> 0.dp
            isFocused -> metrics.gapXs * 0.85f
            isSelected -> metrics.gapXs * 0.35f
            else -> 0.dp
        },
        animationSpec = spring(dampingRatio = 1.0f, stiffness = 540f),
        label = "sidebarItemSlide"
    )
    val maxIndicatorHeight = iconSize + metrics.gapXs
    val indicatorScaleYState = animateFloatAsState(
        targetValue = when {
            isFocused -> 1.0f
            isSelected -> 0.85f
            else -> 0f
        },
        animationSpec = spring(dampingRatio = 1.0f, stiffness = 540f),
        label = "sidebarBarScale"
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(itemHeight)
            .graphicsLayer {
                translationX = slideXState.value.toPx()
            }
            .focusProperties {
                up = upRequester ?: FocusRequester.Cancel
                down = downRequester ?: FocusRequester.Cancel
                left = FocusRequester.Cancel
                right = FocusRequester.Cancel
            }
            .onPreviewKeyEvent { event ->
                when (event.key) {
                    Key.DirectionUp -> {
                        if (event.type == KeyEventType.KeyDown && upRequester != null) {
                            runCatching { upRequester.requestFocus() }
                        }
                        true
                    }
                    Key.DirectionDown -> {
                        if (event.type == KeyEventType.KeyDown && downRequester != null) {
                            runCatching { downRequester.requestFocus() }
                        }
                        true
                    }
                    // Consume Left/Right cleanly on the sidebar; only OK/Center/Enter opens the focused screen
                    Key.DirectionRight, Key.DirectionLeft -> true
                    else -> false
                }
            }
            .focusRequester(focusRequester)
            .tvGlassFocusable(
                palette = palette,
                isSelected = isSelected,
                cornerRadius = tokens.radiusLg,
                scaleOnFocus = if (compactRail) 1.04f else 1.032f,
                borderlessWhenIdle = true,
                onFocusStateChanged = { isFocused = it },
                onClick = { onEnterWorkspace() }
            )
            // Crisp horizontal light wash fading gently across the active or focused navigation row
            .then(
                if (!compactRail && (isSelected || isFocused)) {
                    Modifier.background(
                        brush = Brush.horizontalGradient(
                            colors = listOf(
                                palette.accent.copy(alpha = if (isFocused) 0.28f else 0.16f),
                                palette.secondary.copy(alpha = if (isFocused) 0.12f else 0.05f),
                                Color.Transparent
                            )
                        ),
                        shape = RoundedCornerShape(tokens.radiusLg)
                    )
                } else {
                    Modifier
                }
            )
            .padding(horizontal = padH),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = if (compactRail) Arrangement.Center else Arrangement.spacedBy(itemSpacing)
    ) {
        // Scale active/focused sidebar accent bar via GPU transform instead of relayouting DP height
        if (!compactRail && (isSelected || isFocused)) {
            Box(
                modifier = Modifier
                    .width(if (isFocused) metrics.scaledDp(4f, 3f, 5f) else metrics.scaledDp(3.2f, 2.5f, 4f))
                    .height(maxIndicatorHeight)
                    .graphicsLayer { scaleY = indicatorScaleYState.value }
                    .background(
                        brush = Brush.verticalGradient(
                            if (isFocused) {
                                listOf(Color.White, palette.accent, palette.secondary)
                            } else {
                                listOf(palette.accent, palette.secondary.copy(alpha = 0.85f))
                            }
                        ),
                        shape = RoundedCornerShape(tokens.radiusPill)
                    )
            )
        }
        Box(contentAlignment = Alignment.Center) {
            VectorIcon(
                type = destination.iconType,
                tint = when {
                    isFocused -> Color.White
                    isSelected -> palette.accent
                    else -> palette.textSecondary
                },
                modifier = Modifier.size(iconSize)
            )
            if (compactRail && badge != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = metrics.scaledDp(3f, 2f, 4f), y = -metrics.scaledDp(3f, 2f, 4f))
                        .size(metrics.statusDotSize)
                        .clip(CircleShape)
                        .background(palette.accent)
                )
            }
        }
        if (!compactRail) {
            Text(
                text = destination.title,
                color = when {
                    isFocused -> Color.White
                    isSelected -> palette.accent
                    else -> palette.textPrimary.copy(alpha = 0.92f)
                },
                fontFamily = NexusDisplayFont,
                fontSize = labelSp,
                fontWeight = when {
                    isFocused -> FontWeight.Bold
                    isSelected -> FontWeight.SemiBold
                    else -> FontWeight.Medium
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (badge != null) {
                Text(
                    text = badge,
                    color = Color.Black,
                    style = LocalTextStyle.current.copy(shadow = Shadow.None),
                    fontFamily = NexusMonoFont,
                    fontSize = metrics.microSp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .background(palette.accent, RoundedCornerShape(tokens.radiusPill))
                        .padding(horizontal = metrics.gapXs * 1.4f, vertical = metrics.scaledDp(1.5f, 1f, 2.5f))
                )
            }
        }
    }
}

/**
 * Compact-Phone Material 3 Glass Bottom Navigation Bar with WindowInsets.navigationBars safe padding,
 * 48.dp+ touch targets, dynamic LocalNexusMetrics spacing, and zero horizontal width overhead.
 */
@Composable
fun NexusPhoneBottomNav(
    currentDestination: NavDestination,
    palette: NexusPalette,
    savedStreamsCount: Int,
    onSelect: (NavDestination) -> Unit,
    modifier: Modifier = Modifier
) {
    val metrics = LocalNexusMetrics.current
    val tokens = LocalNexusTokens.current

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    listOf(
                        palette.cardSurfaceBase.copy(alpha = 0.90f),
                        palette.solidBg.copy(alpha = 0.97f)
                    )
                )
            )
            .navigationBarsPadding()
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(metrics.hairlineWidth)
                .background(
                    Brush.horizontalGradient(
                        listOf(
                            Color.Transparent,
                            Color.White.copy(alpha = 0.42f),
                            palette.accent.copy(alpha = 0.36f),
                            Color.White.copy(alpha = 0.36f),
                            Color.Transparent
                        )
                    )
                )
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = metrics.gapXs, vertical = metrics.gapXs),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            NavDestination.entries.forEach { dest ->
                val isSelected = currentDestination == dest
                val shortLabel = when (dest) {
                    NavDestination.LIVE_TV -> "Live"
                    NavDestination.VIDEO -> "Video"
                    NavDestination.YOUTUBE -> "Tube"
                    NavDestination.FILES -> "Files"
                    NavDestination.BROWSER -> "Surf"
                    NavDestination.SETTINGS -> "Setup"
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .testTag("phone_nav_${dest.name.lowercase()}")
                        .clip(RoundedCornerShape(tokens.radiusMd))
                        .background(
                            brush = if (isSelected) {
                                Brush.verticalGradient(
                                    listOf(
                                        palette.accent.copy(alpha = 0.24f),
                                        palette.secondary.copy(alpha = 0.12f)
                                    )
                                )
                            } else {
                                Brush.verticalGradient(listOf(Color.Transparent, Color.Transparent))
                            }
                        )
                        .tvInteractive(onClick = { onSelect(dest) })
                        .padding(vertical = metrics.gapXs),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(metrics.scaledDp(2f, 1.5f, 3f))
                ) {
                    Box(contentAlignment = Alignment.TopEnd) {
                        VectorIcon(
                            type = dest.iconType,
                            tint = if (isSelected) palette.accent else palette.textSecondary,
                            modifier = Modifier.size(metrics.iconSm)
                        )
                        if (dest == NavDestination.VIDEO && savedStreamsCount > 0) {
                            Box(
                                modifier = Modifier
                                    .size(metrics.statusDotSize)
                                    .clip(CircleShape)
                                    .background(palette.accent)
                            )
                        }
                    }
                    Text(
                        text = shortLabel,
                        color = if (isSelected) palette.accent else palette.textSecondary,
                        fontFamily = NexusBodyFont,
                        fontSize = metrics.microSp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    // Subtle accent glow pill beneath active phone dock tab
                    Box(
                        modifier = Modifier
                            .width(if (isSelected) metrics.scaledDp(14f, 10f, 18f) else 0.dp)
                            .height(metrics.scaledDp(2f, 1.5f, 2.5f))
                            .clip(CircleShape)
                            .background(palette.accent)
                    )
                }
            }
        }
    }
}

