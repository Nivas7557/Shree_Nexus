package tv.shree.nexus.ui.components

import androidx.compose.animation.core.animateDpAsState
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Calendar
import java.util.Locale
import kotlinx.coroutines.delay
import tv.shree.nexus.BuildConfig
import tv.shree.nexus.model.AppUiStyleMode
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
    onFocusWithinChanged: (Boolean) -> Unit = {},
    onSelect: (NavDestination) -> Unit,
    onEnterWorkspace: (NavDestination) -> Unit = onSelect
) {
    val tokens = LocalNexusTokens.current
    val metrics = LocalNexusMetrics.current
    val uiStyle = LocalAppUiStyle.current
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

    val railAlphaStart = when (uiStyle) {
        AppUiStyleMode.OPEN_CANVAS, AppUiStyleMode.TOP_DOCK -> if (palette.oledBlackMode) 0.72f else 0.30f
        AppUiStyleMode.CINEMA_CLASSIC -> if (palette.oledBlackMode) 0.90f else 0.78f
    }
    val railAlphaMid = when (uiStyle) {
        AppUiStyleMode.OPEN_CANVAS, AppUiStyleMode.TOP_DOCK -> if (palette.oledBlackMode) 0.32f else 0.10f
        AppUiStyleMode.CINEMA_CLASSIC -> if (palette.oledBlackMode) 0.56f else 0.42f
    }

    BoxWithConstraints(
        modifier = modifier
            .tvDpadIsolate()
            // Atmospheric rail dissolving cleanly into the open canvas (adapts to UI Layout Mode)
            .background(
                Brush.horizontalGradient(
                    colors = listOf(
                        if (palette.oledBlackMode) Color.Black.copy(alpha = railAlphaStart) else palette.solidBg.copy(alpha = railAlphaStart),
                        if (palette.oledBlackMode) Color.Black.copy(alpha = railAlphaMid) else palette.bgMid.copy(alpha = railAlphaMid),
                        Color.Transparent
                    )
                )
            )
            .onFocusChanged { state -> onFocusWithinChanged(state.hasFocus) }
    ) {
        val compactRail = isCollapsed || maxWidth < metrics.scaledDp(88f, 72f, 108f)
        val railWidth = maxWidth
        val headerGap = (maxHeight * 0.016f).coerceIn(metrics.gapXs, metrics.gapMd)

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
                    // Deterministic TV entry: Back from workspace lands cleanly on the active tab
                    .focusProperties {
                        enter = { activeItemRequester }
                        left = FocusRequester.Cancel
                        right = FocusRequester.Cancel
                    }
                    .tvFocusMemory()
                    .padding(start = padH, end = padH + padEndExtra, top = padV, bottom = padV),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = if (compactRail) Alignment.CenterHorizontally else Alignment.Start
            ) {
                // Header: Signature Logo + Large Digital Clock (HH:MM with ½-size superscript AM/PM)
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(
                        if (compactRail) metrics.gapSm else headerGap
                    )
                ) {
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
                                .then(
                                    if (uiStyle == AppUiStyleMode.CINEMA_CLASSIC) {
                                        Modifier.border(metrics.hairlineWidth, palette.accent.copy(alpha = 0.55f), RoundedCornerShape(tokens.radiusMd))
                                    } else {
                                        Modifier
                                    }
                                ),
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

                    SidebarDigitalClock(
                        palette = palette,
                        compactRail = compactRail,
                        railWidth = railWidth,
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

            // Whisper-thin vertical edge light dissolve between rail and workspace canvas
            Box(
                modifier = Modifier
                    .width(metrics.hairlineWidth)
                    .fillMaxHeight()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Transparent,
                                Color.White.copy(alpha = 0.08f),
                                palette.accent.copy(alpha = 0.16f),
                                Color.White.copy(alpha = 0.06f),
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
    val uiStyle = LocalAppUiStyle.current
    var isFocused by remember { mutableStateOf(false) }

    val navCorner = if (uiStyle == AppUiStyleMode.CINEMA_CLASSIC) tokens.radiusLg else tokens.radiusMd

    val slideX by animateDpAsState(
        targetValue = when {
            compactRail -> 0.dp
            isFocused -> metrics.gapXs * 0.85f
            isSelected -> metrics.gapXs * 0.35f
            else -> 0.dp
        },
        animationSpec = spring(dampingRatio = 1.0f, stiffness = 380f),
        label = "sidebarItemSlide"
    )
    val indicatorHeight by animateDpAsState(
        targetValue = when {
            isFocused -> iconSize + metrics.gapXs
            isSelected -> iconSize
            else -> 0.dp
        },
        animationSpec = spring(dampingRatio = 1.0f, stiffness = 380f),
        label = "sidebarBarHeight"
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(itemHeight)
            .graphicsLayer {
                translationX = slideX.toPx()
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
                cornerRadius = navCorner,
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
                        shape = RoundedCornerShape(navCorner)
                    )
                } else {
                    Modifier
                }
            )
            .padding(horizontal = padH),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = if (compactRail) Arrangement.Center else Arrangement.spacedBy(itemSpacing)
    ) {
        if (!compactRail && (isSelected || isFocused)) {
            Box(
                modifier = Modifier
                    .width(if (isFocused) metrics.scaledDp(4f, 3f, 5f) else metrics.scaledDp(3.2f, 2.5f, 4f))
                    .height(indicatorHeight)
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
                        palette.solidBg.copy(alpha = 0.88f),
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
                            palette.accent.copy(alpha = 0.32f),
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

/**
 * Large, crisp 12-hour digital clock anchored beneath the Srinivas signature logo and above the nav tabs.
 * Renders HH:MM with AM/PM as a superscript at exact 50% (½) of the main time font size.
 * Uses a lightweight minute-aligned coroutine ticker (zero per-second CPU wakeups on low-RAM TVs).
 */
@Composable
private fun SidebarDigitalClock(
    palette: NexusPalette,
    compactRail: Boolean,
    railWidth: Dp,
    modifier: Modifier = Modifier
) {
    val metrics = LocalNexusMetrics.current
    var clockPair by remember { mutableStateOf(formatCurrentClock12Hour()) }

    LaunchedEffect(Unit) {
        while (true) {
            clockPair = formatCurrentClock12Hour()
            val nowMs = System.currentTimeMillis()
            val msUntilNextMinute = (60_000L - (nowMs % 60_000L)).coerceIn(250L, 60_000L) + 120L
            delay(msUntilNextMinute)
        }
    }

    val (timeText, amPmText) = clockPair

    if (compactRail) {
        val compactTimeSp = metrics.scaledSp(12.5f, min = 10.5f, max = 15f)
        val compactAmPmSp = compactTimeSp * 0.5f
        Column(
            modifier = modifier
                .testTag("sidebar_digital_clock")
                .padding(vertical = metrics.gapXs * 0.5f),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(1.dp)
        ) {
            Text(
                text = timeText,
                color = palette.textPrimary,
                style = TextStyle(
                    fontFamily = NexusDisplayFont,
                    fontSize = compactTimeSp,
                    fontWeight = FontWeight.Bold,
                    fontFeatureSettings = "tnum"
                ),
                maxLines = 1,
                softWrap = false
            )
            Text(
                text = amPmText,
                color = palette.accent.copy(alpha = 0.92f),
                style = TextStyle(
                    fontFamily = NexusDisplayFont,
                    fontSize = compactAmPmSp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.6.sp
                ),
                maxLines = 1,
                softWrap = false
            )
        }
    } else {
        // Bold, prominent time scaled dynamically to sidebar width with exact ½-size superscript AM/PM
        val timeSp = metrics.scaledSp(
            (railWidth.value * 0.165f).coerceIn(24f, 36f),
            min = 21f,
            max = 40f
        )
        val amPmSp = timeSp * 0.5f
        val clockAnnotated = remember(timeText, amPmText, timeSp, amPmSp, palette.accent, palette.textPrimary) {
            buildAnnotatedString {
                withStyle(
                    SpanStyle(
                        color = palette.textPrimary,
                        fontFamily = NexusDisplayFont,
                        fontSize = timeSp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.4.sp
                    )
                ) {
                    append(timeText)
                }
                withStyle(SpanStyle(fontSize = timeSp * 0.18f)) {
                    append(" ")
                }
                withStyle(
                    SpanStyle(
                        color = palette.accent.copy(alpha = 0.92f),
                        fontFamily = NexusDisplayFont,
                        fontSize = amPmSp,
                        fontWeight = FontWeight.SemiBold,
                        baselineShift = BaselineShift.Superscript,
                        letterSpacing = 0.8.sp
                    )
                ) {
                    append(amPmText)
                }
            }
        }
        Column(
            modifier = modifier
                .testTag("sidebar_digital_clock")
                .padding(top = metrics.gapXs * 0.5f, bottom = metrics.gapXs),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(metrics.gapXs)
        ) {
            Text(
                text = clockAnnotated,
                style = TextStyle(
                    fontFamily = NexusDisplayFont,
                    fontSize = timeSp,
                    fontFeatureSettings = "tnum"
                ),
                maxLines = 1,
                softWrap = false
            )
            // Delicate fading divider separating clock from the workspace navigation tabs
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.76f)
                    .height(metrics.hairlineWidth)
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(
                                Color.Transparent,
                                Color.White.copy(alpha = 0.16f),
                                palette.accent.copy(alpha = 0.34f),
                                Color.White.copy(alpha = 0.16f),
                                Color.Transparent
                            )
                        )
                    )
            )
        }
    }
}

private fun formatCurrentClock12Hour(): Pair<String, String> {
    val cal = Calendar.getInstance()
    val hour24 = cal.get(Calendar.HOUR_OF_DAY)
    val minute = cal.get(Calendar.MINUTE)
    val hour12 = when (val h = hour24 % 12) {
        0 -> 12
        else -> h
    }
    val amPm = if (hour24 < 12) "AM" else "PM"
    return String.format(Locale.US, "%02d:%02d", hour12, minute) to amPm
}

/**
 * Full-Width Floating Top Navigation Bar for [AppUiStyleMode.TOP_DOCK] (tvOS / Google TV inspired).
 * Frees 100% of screen width for media, Live TV, browser, and unboxed workspace screens.
 * - Left: Compact frameless Srinivas signature mark
 * - Center: Pure borderless horizontal typography tabs with sliding luminous underline (zero boxes!)
 * - Right: Prominent HH:MM digital clock with exact ½-size superscript AM/PM
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun NexusTopBar(
    currentDestination: NavDestination,
    palette: NexusPalette,
    savedStreamsCount: Int,
    animateLogo: Boolean = false,
    externalFocusRequester: FocusRequester? = null,
    onFocusWithinChanged: (Boolean) -> Unit = {},
    onEnterWorkspace: (NavDestination) -> Unit,
    modifier: Modifier = Modifier
) {
    val metrics = LocalNexusMetrics.current
    val tokens = LocalNexusTokens.current
    val navRequesters = remember { NavDestination.entries.associateWith { FocusRequester() } }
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
    fun resolveReq(dest: NavDestination): FocusRequester =
        if (currentDestination == dest && externalFocusRequester != null) externalFocusRequester else navRequesters.getValue(dest)
    val activeReq = resolveReq(currentDestination)

    var clockPair by remember { mutableStateOf(formatCurrentClock12Hour()) }
    LaunchedEffect(Unit) {
        while (true) {
            clockPair = formatCurrentClock12Hour()
            val nowMs = System.currentTimeMillis()
            delay((60_000L - (nowMs % 60_000L)).coerceIn(250L, 60_000L) + 120L)
        }
    }
    val (timeText, amPmText) = clockPair

    Column(
        modifier = modifier
            .fillMaxWidth()
            .tvDpadIsolate()
            .background(
                Brush.verticalGradient(
                    listOf(
                        if (palette.oledBlackMode) Color.Black.copy(alpha = 0.88f) else palette.solidBg.copy(alpha = 0.72f),
                        if (palette.oledBlackMode) Color.Black.copy(alpha = 0.44f) else palette.bgMid.copy(alpha = 0.24f),
                        Color.Transparent
                    )
                )
            )
            .onFocusChanged { onFocusWithinChanged(it.hasFocus) }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(metrics.scaledDp(62f, min = 52f, max = 72f))
                .padding(horizontal = metrics.padH),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(metrics.gapLg)
        ) {
            // Left: Compact frameless Srinivas signature mark
            SrinivasSignatureLogo(
                palette = palette,
                subtitle = "",
                animate = animateLogo,
                modifier = Modifier.width(metrics.scaledDp(118f, min = 88f, max = 148f))
            )

            // Center: Open floating typography navigation tabs (zero boxes, zero pills)
            Row(
                modifier = Modifier
                    .weight(1f)
                    .focusProperties {
                        enter = { activeReq }
                        up = FocusRequester.Cancel
                        down = FocusRequester.Cancel
                    }
                    .tvFocusMemory(),
                horizontalArrangement = Arrangement.spacedBy(metrics.gapLg, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically
            ) {
                orderedDestinations.forEachIndexed { idx, dest ->
                    val isSelected = currentDestination == dest
                    val leftReq = orderedDestinations.getOrNull(idx - 1)?.let { resolveReq(it) }
                    val rightReq = orderedDestinations.getOrNull(idx + 1)?.let { resolveReq(it) }
                    var isFocused by remember { mutableStateOf(false) }

                    val shortTitle = when (dest) {
                        NavDestination.LIVE_TV -> "Live TV"
                        NavDestination.VIDEO -> "Videos"
                        NavDestination.YOUTUBE -> "YourTube"
                        NavDestination.FILES -> "Files"
                        NavDestination.BROWSER -> "ShreeSurf"
                        NavDestination.SETTINGS -> "Settings"
                    }
                    val underlineWidth by animateDpAsState(
                        targetValue = when {
                            isFocused -> metrics.scaledDp(36f, 26f, 48f)
                            isSelected -> metrics.scaledDp(24f, 18f, 32f)
                            else -> 0.dp
                        },
                        animationSpec = spring(dampingRatio = 1.0f, stiffness = 400f),
                        label = "topBarTabUnderline"
                    )

                    Column(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("top_nav_${dest.name.lowercase()}")
                            .focusProperties {
                                left = leftReq ?: FocusRequester.Cancel
                                right = rightReq ?: FocusRequester.Cancel
                                up = FocusRequester.Cancel
                                down = FocusRequester.Cancel
                            }
                            .onPreviewKeyEvent { event ->
                                when (event.key) {
                                    Key.DirectionLeft -> {
                                        if (event.type == KeyEventType.KeyDown && leftReq != null) {
                                            runCatching { leftReq.requestFocus() }
                                        }
                                        true
                                    }
                                    Key.DirectionRight -> {
                                        if (event.type == KeyEventType.KeyDown && rightReq != null) {
                                            runCatching { rightReq.requestFocus() }
                                        }
                                        true
                                    }
                                    Key.DirectionUp, Key.DirectionDown -> true
                                    else -> false
                                }
                            }
                            .focusRequester(resolveReq(dest))
                            .tvInteractive(
                                onFocusStateChanged = { isFocused = it },
                                onClick = { onEnterWorkspace(dest) }
                            )
                            .padding(horizontal = metrics.gapSm, vertical = metrics.gapXs),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(metrics.scaledDp(4f, 2.5f, 5.5f))
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(metrics.gapXs)
                        ) {
                            Text(
                                text = shortTitle,
                                color = when {
                                    isFocused -> Color.White
                                    isSelected -> palette.accent
                                    else -> palette.textSecondary.copy(alpha = 0.86f)
                                },
                                fontFamily = NexusDisplayFont,
                                fontSize = if (isFocused) metrics.headingSp else metrics.bodySp,
                                fontWeight = if (isFocused || isSelected) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1,
                                softWrap = false
                            )
                            if (dest == NavDestination.VIDEO && savedStreamsCount > 0) {
                                Text(
                                    text = "$savedStreamsCount",
                                    color = palette.accent,
                                    fontFamily = NexusMonoFont,
                                    fontSize = metrics.microSp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                        Box(
                            modifier = Modifier
                                .width(underlineWidth)
                                .height(metrics.scaledDp(2.5f, 2f, 3.5f))
                                .clip(RoundedCornerShape(tokens.radiusPill))
                                .background(
                                    Brush.horizontalGradient(
                                        if (isFocused) listOf(Color.White, palette.accent) else listOf(palette.accent, palette.secondary)
                                    )
                                )
                        )
                    }
                }
            }

            // Right: Bold HH:MM digital clock with exact ½-size superscript AM/PM
            val timeSp = metrics.scaledSp(26f, min = 20f, max = 34f)
            val amPmSp = timeSp * 0.5f
            val clockAnnotated = remember(timeText, amPmText, timeSp, amPmSp, palette.accent, palette.textPrimary) {
                buildAnnotatedString {
                    withStyle(
                        SpanStyle(
                            color = palette.textPrimary,
                            fontFamily = NexusDisplayFont,
                            fontSize = timeSp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.4.sp
                        )
                    ) { append(timeText) }
                    withStyle(SpanStyle(fontSize = timeSp * 0.16f)) { append(" ") }
                    withStyle(
                        SpanStyle(
                            color = palette.accent.copy(alpha = 0.92f),
                            fontFamily = NexusDisplayFont,
                            fontSize = amPmSp,
                            fontWeight = FontWeight.SemiBold,
                            baselineShift = BaselineShift.Superscript,
                            letterSpacing = 0.7.sp
                        )
                    ) { append(amPmText) }
                }
            }
            Text(
                text = clockAnnotated,
                style = TextStyle(
                    fontFamily = NexusDisplayFont,
                    fontSize = timeSp,
                    fontFeatureSettings = "tnum"
                ),
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.testTag("topbar_digital_clock")
            )
        }

        // Whisper-thin luminous horizon line beneath the floating top navigation bar
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(metrics.hairlineWidth)
                .background(
                    Brush.horizontalGradient(
                        listOf(
                            Color.Transparent,
                            Color.White.copy(alpha = 0.14f),
                            palette.accent.copy(alpha = 0.36f),
                            Color.White.copy(alpha = 0.14f),
                            Color.Transparent
                        )
                    )
                )
        )
    }
}



