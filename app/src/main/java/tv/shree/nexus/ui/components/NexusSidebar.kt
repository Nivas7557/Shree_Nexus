package tv.shree.nexus.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tv.shree.nexus.model.NavDestination

@Composable
fun NexusSidebar(
    modifier: Modifier = Modifier,
    currentDestination: NavDestination,
    accentColor: Color,
    onSelect: (NavDestination) -> Unit
) {
    Column(
        modifier = modifier
            .background(Color(0xFF090C10))
            .padding(16.dp),
        verticalArrangement = Arrangement.SpaceBetween,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "ShreeNexus",
            color = accentColor,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(vertical = 8.dp)
        )

        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SidebarItem(
                icon = Icons.Default.PlayCircle,
                label = NavDestination.VIDEO.title,
                isSelected = currentDestination == NavDestination.VIDEO,
                accentColor = accentColor,
                onClick = { onSelect(NavDestination.VIDEO) }
            )
            SidebarItem(
                icon = Icons.Default.Folder,
                label = NavDestination.FILES.title,
                isSelected = currentDestination == NavDestination.FILES,
                accentColor = accentColor,
                onClick = { onSelect(NavDestination.FILES) }
            )
            SidebarItem(
                icon = Icons.Default.Language,
                label = NavDestination.BROWSER.title,
                isSelected = currentDestination == NavDestination.BROWSER,
                accentColor = accentColor,
                onClick = { onSelect(NavDestination.BROWSER) }
            )
        }

        SidebarItem(
            icon = Icons.Default.Settings,
            label = NavDestination.SETTINGS.title,
            isSelected = currentDestination == NavDestination.SETTINGS,
            accentColor = accentColor,
            onClick = { onSelect(NavDestination.SETTINGS) }
        )
    }
}

@Composable
private fun SidebarItem(
    icon: ImageVector,
    label: String,
    isSelected: Boolean,
    accentColor: Color,
    onClick: () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .onFocusChanged { isFocused = it.isFocused }
            .focusable()
            .clickable { onClick() }
            .background(
                color = if (isSelected) accentColor.copy(alpha = 0.2f) else Color(0xFF161B22),
                shape = RoundedCornerShape(12.dp)
            )
            .border(
                width = if (isFocused) 2.dp else 1.dp,
                color = if (isFocused) accentColor else Color.Transparent,
                shape = RoundedCornerShape(12.dp)
            )
            .padding(vertical = 12.dp, horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (isSelected || isFocused) accentColor else Color.White,
            modifier = Modifier.size(28.dp)
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = label,
            color = if (isSelected || isFocused) Color.White else Color.Gray,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium
        )
    }
}
