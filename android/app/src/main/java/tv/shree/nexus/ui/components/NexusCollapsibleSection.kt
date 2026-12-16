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
    val tokens = LocalNexusTokens.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(metrics.radiusMd))
            .background(if (expanded) Color(0x30000000) else Color(0x1E000000))
            .border(
                width = metrics.hairlineWidth,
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
                .padding(horizontal = metrics.gapMd, vertical = metrics.gapMd),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
        ) {
            Text(
                text = title,
                color = if (expanded) palette.accent else palette.textPrimary,
                fontSize = metrics.bodySp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (summary.isNotBlank()) {
                Text(
                    text = summary,
                    color = if (expanded) palette.accent else palette.textSecondary,
                    fontSize = metrics.labelSp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .clip(RoundedCornerShape(tokens.radiusSm))
                        .background(if (expanded) palette.accent.copy(alpha = 0.16f) else Color(0x28FFFFFF))
                        .padding(horizontal = metrics.gapSm, vertical = metrics.scaledDp(2f, 1.5f, 3f))
                )
            }
            Text(
                text = if (expanded) "\u25B4" else "\u25BE",
                color = if (expanded) palette.accent else palette.textMuted,
                fontSize = metrics.bodySp,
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
                    .padding(start = metrics.gapMd, end = metrics.gapMd, top = metrics.scaledDp(2f, 1.5f, 3f), bottom = metrics.gapMd),
                verticalArrangement = Arrangement.spacedBy(metrics.gapSm),
                content = content
            )
        }
    }
}
