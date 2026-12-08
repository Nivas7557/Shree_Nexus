package tv.shree.nexus.ui.components

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tv.shree.nexus.BuildConfig
import tv.shree.nexus.model.NavDestination

@Composable
fun NexusSidebar(modifier: Modifier = Modifier, currentDestination: NavDestination, palette: NexusPalette, savedStreamsCount: Int, onSelect: (NavDestination) -> Unit) {
    val firstItemFocus = remember { FocusRequester() }
    BoxWithConstraints(modifier = modifier.focusGroup()) {
        val padH = (maxWidth * .055f).coerceIn(7.dp, 16.dp)
        val padV = (maxHeight * .032f).coerceIn(10.dp, 20.dp)
        val navGap = (maxHeight * .018f).coerceIn(5.dp, 12.dp)
        val itemPadH = (maxWidth * .052f).coerceIn(7.dp, 14.dp)
        val itemPadV = (maxHeight * .022f).coerceIn(7.dp, 13.dp)
        val iconSize = (maxWidth * .105f).coerceIn(15.dp, 22.dp)
        val itemSpacing = (maxWidth * .048f).coerceIn(6.dp, 12.dp)
        val labelSp = (maxWidth.value * .068f).coerceIn(10.5f, 14.5f).sp
        val versionSp = (maxWidth.value * .052f).coerceIn(8.5f, 11f).sp
        Row(Modifier.fillMaxSize()) {
            Column(Modifier.weight(1f).fillMaxHeight().padding(horizontal = padH, vertical = padV), verticalArrangement = Arrangement.SpaceBetween, horizontalAlignment = Alignment.Start) {
                SrinivasSignatureLogo(palette = palette, subtitle = "TV WORKSPACE", modifier = Modifier.fillMaxWidth())
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(navGap)) {
                    SidebarNavItem(NavDestination.LIVE_TV, currentDestination == NavDestination.LIVE_TV, palette, null, itemPadH, itemPadV, iconSize, itemSpacing, labelSp, firstItemFocus) { onSelect(NavDestination.LIVE_TV) }
                    SidebarNavItem(NavDestination.VIDEO, currentDestination == NavDestination.VIDEO, palette, savedStreamsCount.takeIf { it > 0 }?.toString(), itemPadH, itemPadV, iconSize, itemSpacing, labelSp) { onSelect(NavDestination.VIDEO) }
                    SidebarNavItem(NavDestination.FILES, currentDestination == NavDestination.FILES, palette, null, itemPadH, itemPadV, iconSize, itemSpacing, labelSp) { onSelect(NavDestination.FILES) }
                    SidebarNavItem(NavDestination.BROWSER, currentDestination == NavDestination.BROWSER, palette, null, itemPadH, itemPadV, iconSize, itemSpacing, labelSp) { onSelect(NavDestination.BROWSER) }
                }
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(navGap)) {
                    SidebarNavItem(NavDestination.SETTINGS, currentDestination == NavDestination.SETTINGS, palette, null, itemPadH, itemPadV, iconSize, itemSpacing, labelSp) { onSelect(NavDestination.SETTINGS) }
                    Text("v${BuildConfig.VERSION_NAME}  •  Build ${BuildConfig.VERSION_CODE}", color = palette.textMuted, fontSize = versionSp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = itemPadH))
                }
            }
            Box(Modifier.width(.75.dp).fillMaxHeight().background(Brush.verticalGradient(listOf(Color.Transparent, Color.White.copy(alpha = .16f), palette.accent.copy(alpha = .22f), Color.White.copy(alpha = .12f), Color.Transparent))))
        }
    }
}

@Composable
private fun SidebarNavItem(destination: NavDestination, isSelected: Boolean, palette: NexusPalette, badge: String?, padH: Dp, padV: Dp, iconSize: Dp, itemSpacing: Dp, labelSp: TextUnit, focusRequester: FocusRequester? = null, onClick: () -> Unit) {
    var isFocused by remember { mutableStateOf(false) }
    Row(
        modifier = (if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .fillMaxWidth()
            .tvGlassFocusable(palette = palette, isSelected = isSelected, cornerRadius = 13.dp, borderlessWhenIdle = false, onFocusStateChanged = { isFocused = it }, onClick = onClick)
            .padding(horizontal = padH, vertical = padV),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(itemSpacing)
    ) {
        if (isSelected || isFocused) Box(Modifier.width(2.5.dp).height(iconSize).clip(RoundedCornerShape(4.dp)).background(Brush.verticalGradient(listOf(Color.White, palette.accent, palette.secondary))))
        VectorIcon(destination.iconType, if (isSelected || isFocused) palette.accent else palette.textSecondary, Modifier.size(iconSize))
        Text(destination.title, color = if (isSelected || isFocused) palette.textPrimary else palette.textSecondary, fontSize = labelSp, fontWeight = if (isSelected || isFocused) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (badge != null) Text(badge, color = Color.Black, fontSize = 9.sp, fontWeight = FontWeight.Bold, modifier = Modifier.background(palette.accent, RoundedCornerShape(10.dp)).padding(horizontal = 5.dp, vertical = 1.5.dp))
    }
}
