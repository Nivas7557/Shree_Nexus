package tv.shree.nexus.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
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
        modifier = modifier.background(Color(0xFF090C10)).padding(14.dp),
        verticalArrangement = Arrangement.SpaceBetween,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "ShreeNexus",
            color = accentColor,
            fontSize = 19.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(vertical = 6.dp)
        )

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SidebarItem("VIDEO", NavDestination.VIDEO.title, currentDestination == NavDestination.VIDEO, accentColor) {
                onSelect(NavDestination.VIDEO)
            }
            SidebarItem("FILES", NavDestination.FILES.title, currentDestination == NavDestination.FILES, accentColor) {
                onSelect(NavDestination.FILES)
            }
            SidebarItem("BROWSER", NavDestination.BROWSER.title, currentDestination == NavDestination.BROWSER, accentColor) {
                onSelect(NavDestination.BROWSER)
            }
        }

        SidebarItem("SETTINGS", NavDestination.SETTINGS.title, currentDestination == NavDestination.SETTINGS, accentColor) {
            onSelect(NavDestination.SETTINGS)
        }
    }
}

@Composable
private fun SidebarItem(
    iconType: String,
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
                shape = RoundedCornerShape(10.dp)
            )
            .border(
                width = if (isFocused) 2.dp else 1.dp,
                color = if (isFocused) accentColor else Color.Transparent,
                shape = RoundedCornerShape(10.dp)
            )
            .padding(vertical = 10.dp, horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        VectorIcon(
            type = iconType,
            tint = if (isSelected || isFocused) accentColor else Color.White,
            modifier = Modifier.size(26.dp)
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = label,
            color = if (isSelected || isFocused) Color.White else Color.Gray,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium
        )
    }
}
