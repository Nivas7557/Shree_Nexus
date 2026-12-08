package tv.shree.nexus.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tv.shree.nexus.BuildConfig
import tv.shree.nexus.model.NavDestination

// Persistent left navigation rail displaying brand header, main module tabs, settings, and build badge
@Composable
fun NexusSidebar(
    modifier: Modifier = Modifier,
    currentDestination: NavDestination,
    palette: NexusPalette,
    savedStreamsCount: Int,
    onSelect: (NavDestination) -> Unit
) {
    Row(modifier = modifier.background(palette.railGradient)) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .padding(horizontal = 14.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = Alignment.Start
        ) {
            // Glossy Brand Header (Zero status-bar overlap thanks to immersive cutouts)
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(9.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(11.dp)
                            .clip(CircleShape)
                            .background(
                                Brush.linearGradient(listOf(palette.accent, palette.secondary))
                            )
                    )
                    Text(
                        text = "ShreeNexus",
                        color = palette.textPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = "TV WORKSPACE",
                    color = palette.accent.copy(alpha = 0.85f),
                    fontSize = 9.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 2.2.sp,
                    modifier = Modifier.padding(start = 20.dp)
                )
            }

            // Primary Workspace Modules (Live TV leads above Video Player, File Manager & ShreeSurf)
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SidebarNavItem(
                    destination = NavDestination.LIVE_TV,
                    isSelected = currentDestination == NavDestination.LIVE_TV,
                    palette = palette,
                    badge = null,
                    onClick = { onSelect(NavDestination.LIVE_TV) }
                )
                SidebarNavItem(
                    destination = NavDestination.VIDEO,
                    isSelected = currentDestination == NavDestination.VIDEO,
                    palette = palette,
                    badge = if (savedStreamsCount > 0) savedStreamsCount.toString() else null,
                    onClick = { onSelect(NavDestination.VIDEO) }
                )
                SidebarNavItem(
                    destination = NavDestination.FILES,
                    isSelected = currentDestination == NavDestination.FILES,
                    palette = palette,
                    badge = null,
                    onClick = { onSelect(NavDestination.FILES) }
                )
                SidebarNavItem(
                    destination = NavDestination.BROWSER,
                    isSelected = currentDestination == NavDestination.BROWSER,
                    palette = palette,
                    badge = null,
                    onClick = { onSelect(NavDestination.BROWSER) }
                )
            }

            // Footer: Settings + Incremental Version Badge
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                SidebarNavItem(
                    destination = NavDestination.SETTINGS,
                    isSelected = currentDestination == NavDestination.SETTINGS,
                    palette = palette,
                    badge = null,
                    onClick = { onSelect(NavDestination.SETTINGS) }
                )
                Text(
                    text = "v${BuildConfig.VERSION_NAME}  •  Build ${BuildConfig.VERSION_CODE}",
                    color = palette.textMuted,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(start = 10.dp)
                )
            }
        }

        // Ultra-subtle glass right hairline divider
        Box(
            modifier = Modifier
                .width(0.75.dp)
                .fillMaxHeight()
                .background(palette.glassHairline)
        )
    }
}

// Single D-Pad focusable navigation item with active left accent indicator and optional badge count
@Composable
private fun SidebarNavItem(
    destination: NavDestination,
    isSelected: Boolean,
    palette: NexusPalette,
    badge: String?,
    onClick: () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .tvGlassFocusable(
                palette = palette,
                isSelected = isSelected,
                cornerRadius = 12.dp,
                borderlessWhenIdle = true,
                onFocusStateChanged = { isFocused = it },
                onClick = onClick
            )
            .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(11.dp)
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .height(20.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(if (isSelected || isFocused) palette.accent else Color.Transparent)
        )
        VectorIcon(
            type = destination.iconType,
            tint = if (isSelected || isFocused) palette.accent else palette.textSecondary,
            modifier = Modifier.size(19.dp)
        )
        Text(
            text = destination.title,
            color = if (isSelected || isFocused) palette.textPrimary else palette.textSecondary,
            fontSize = 13.sp,
            fontWeight = if (isSelected || isFocused) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (badge != null) {
            Text(
                text = badge,
                color = Color.Black,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .background(palette.accent, RoundedCornerShape(10.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }
    }
}
