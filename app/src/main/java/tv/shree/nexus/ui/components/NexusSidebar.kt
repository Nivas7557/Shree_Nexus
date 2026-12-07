package tv.shree.nexus.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tv.shree.nexus.BuildConfig
import tv.shree.nexus.model.NavDestination

@Composable
fun NexusSidebar(
    modifier: Modifier = Modifier,
    currentDestination: NavDestination,
    accentColor: Color,
    savedStreamsCount: Int,
    onSelect: (NavDestination) -> Unit
) {
    Column(
        modifier = modifier
            .background(NexusColors.BgRail)
            .padding(horizontal = 12.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.SpaceBetween,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Brand Header
        Column(
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .background(accentColor, RoundedCornerShape(3.dp))
                )
                Text(
                    text = "ShreeNexus",
                    color = NexusColors.TextPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = "TV SUITE",
                color = accentColor,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 2.sp
            )
        }

        // Primary Workspace Modules
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            SidebarItem(
                destination = NavDestination.VIDEO,
                isSelected = currentDestination == NavDestination.VIDEO,
                accentColor = accentColor,
                badge = if (savedStreamsCount > 0) savedStreamsCount.toString() else null,
                onClick = { onSelect(NavDestination.VIDEO) }
            )
            SidebarItem(
                destination = NavDestination.FILES,
                isSelected = currentDestination == NavDestination.FILES,
                accentColor = accentColor,
                badge = null,
                onClick = { onSelect(NavDestination.FILES) }
            )
            SidebarItem(
                destination = NavDestination.BROWSER,
                isSelected = currentDestination == NavDestination.BROWSER,
                accentColor = accentColor,
                badge = null,
                onClick = { onSelect(NavDestination.BROWSER) }
            )
        }

        // Footer: Settings + Incremental Build Version Badge
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            SidebarItem(
                destination = NavDestination.SETTINGS,
                isSelected = currentDestination == NavDestination.SETTINGS,
                accentColor = accentColor,
                badge = null,
                onClick = { onSelect(NavDestination.SETTINGS) }
            )
            Text(
                text = "v${BuildConfig.VERSION_NAME} (#${BuildConfig.VERSION_CODE})",
                color = NexusColors.TextMuted,
                fontSize = 10.sp,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

@Composable
private fun SidebarItem(
    destination: NavDestination,
    isSelected: Boolean,
    accentColor: Color,
    badge: String?,
    onClick: () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .tvFocusable(
                accentColor = accentColor,
                isSelected = isSelected,
                cornerRadius = 10.dp,
                onFocusStateChanged = { isFocused = it },
                onClick = onClick
            )
            .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .height(22.dp)
                .background(
                    if (isSelected || isFocused) accentColor else Color.Transparent,
                    RoundedCornerShape(2.dp)
                )
        )
        VectorIcon(
            type = destination.iconType,
            tint = if (isSelected || isFocused) accentColor else NexusColors.TextSecondary,
            modifier = Modifier.size(20.dp)
        )
        Text(
            text = destination.title,
            color = if (isSelected || isFocused) NexusColors.TextPrimary else NexusColors.TextSecondary,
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
                    .background(accentColor, RoundedCornerShape(6.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }
    }
}
