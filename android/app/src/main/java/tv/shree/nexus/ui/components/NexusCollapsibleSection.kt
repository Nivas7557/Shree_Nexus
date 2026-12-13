package tv.shree.nexus.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Clean, smooth collapsible accordion section for side drawers (Live TV Settings, VPN Panel, etc.).
 * Defaults collapsed showing a compact title + active summary badge, expanding gently on click/OK.
 */
@Composable
fun NexusCollapsibleSection(
    title: String,
    summary: String,
    expanded: Boolean,
    palette: NexusPalette,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val metrics = LocalNexusMetrics.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(metrics.radiusMd))
            .background(if (expanded) Color(0x30000000) else Color(0x1E000000))
            .border(
                width = if (expanded) 0.9.dp else 0.65.dp,
                color = if (expanded) palette.accent.copy(alpha = 0.45f) else palette.glassHairline,
                shape = RoundedCornerShape(metrics.radiusMd)
            )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .tvGlassFocusable(
                    palette = palette,
                    isSelected = expanded,
                    cornerRadius = metrics.radiusMd,
                    borderlessWhenIdle = true,
                    onClick = onToggle
                )
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = title,
                color = if (expanded) palette.accent else palette.textPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (summary.isNotBlank()) {
                Text(
                    text = summary,
                    color = if (expanded) palette.accent else palette.textSecondary,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (expanded) palette.accent.copy(alpha = 0.16f) else Color(0x28FFFFFF))
                        .padding(horizontal = 7.dp, vertical = 2.dp)
                )
            }
            Text(
                text = if (expanded) "\u25B4" else "\u25BE",
                color = if (expanded) palette.accent else palette.textMuted,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold
            )
        }

        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(animationSpec = tween(190)) + fadeIn(animationSpec = tween(150)),
            exit = shrinkVertically(animationSpec = tween(160)) + fadeOut(animationSpec = tween(120))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 10.dp, end = 10.dp, top = 2.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp),
                content = content
            )
        }
    }
}
