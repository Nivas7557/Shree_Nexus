package tv.shree.nexus.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog

data class TvActionMenuItem(
    val icon: String,
    val label: String,
    val isHighlighted: Boolean = false,
    val isDanger: Boolean = false,
    val onClick: () -> Unit
)

/**
 * Clean Glass Long-Press Action Menu Dialog for Android TV D-Pad & Touch
 * (Play/Open, Rename, Info, Delete — shared across Video Player & File Manager).
 */
@Composable
fun TvItemActionMenuDialog(
    title: String,
    subtitle: String,
    palette: NexusPalette,
    actions: List<TvActionMenuItem>,
    onDismiss: () -> Unit
) {
    val tokens = LocalNexusTokens.current
    val firstActionFocus = remember { FocusRequester() }

    Dialog(
        onDismissRequest = onDismiss,
        properties = NexusDialogProperties
    ) {
        NexusResponsiveDialogHost {
        val safeMetrics = LocalNexusMetrics.current
        // Anchor TV focus and Back handling strictly inside the Dialog window so focus never races outer composition.
        BackHandler { onDismiss() }
        TvModalFocusAnchor(focusRequester = firstActionFocus, enabled = true, keys = arrayOf(title, actions.size))
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0x5C020706))
                .tvScrimDismiss(onDismiss)
                .nexusDialogSafePadding(),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .width(safeMetrics.dialogWidthCompact)
                    .heightIn(max = safeMetrics.dialogMaxHeight)
                    .clip(RoundedCornerShape(tokens.radiusXl))
                    .background(Color(0xF6071512))
                    .border(1.1.dp, palette.accent.copy(alpha = 0.50f), RoundedCornerShape(tokens.radiusXl))
                    .tvModalSurface(onDismiss = onDismiss)
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = title,
                    color = palette.textPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (subtitle.isNotBlank()) {
                    Text(
                        text = subtitle,
                        color = palette.textMuted,
                        fontSize = 11.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.height(2.dp))

                actions.forEachIndexed { idx, action ->
                    val tint = when {
                        action.isDanger -> palette.danger
                        action.isHighlighted -> palette.accent
                        else -> palette.textSecondary
                    }
                    val textColor = when {
                        action.isDanger -> palette.danger
                        action.isHighlighted -> palette.accent
                        else -> palette.textPrimary
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(if (idx == 0) Modifier.focusRequester(firstActionFocus) else Modifier)
                            .tvGlassFocusable(
                                palette = palette,
                                isSelected = action.isHighlighted,
                                cornerRadius = tokens.radiusMd,
                                borderlessWhenIdle = !action.isHighlighted
                            ) {
                                action.onClick()
                            }
                            .padding(horizontal = 13.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(11.dp)
                    ) {
                        VectorIcon(action.icon, tint, Modifier.size(16.dp))
                        Text(
                            text = action.label,
                            color = textColor,
                            fontSize = 13.sp,
                            fontWeight = if (action.isHighlighted || action.isDanger) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .tvGlassFocusable(
                            palette = palette,
                            cornerRadius = tokens.radiusMd,
                            borderlessWhenIdle = true
                        ) { onDismiss() }
                        .padding(horizontal = 13.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(11.dp)
                ) {
                    VectorIcon("CLOSE", palette.textMuted, Modifier.size(15.dp))
                    Text("Cancel", color = palette.textSecondary, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
        }
    }
}

/**
 * TV-Friendly Rename Dialog with built-in TvGlassTextField (opens TV Remote Keypad on OK).
 */
@Composable
fun TvRenameItemDialog(
    title: String,
    initialName: String,
    palette: NexusPalette,
    onConfirmRename: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val tokens = LocalNexusTokens.current
    var nameDraft by remember(initialName) { mutableStateOf(initialName) }
    val inputFocus = remember { FocusRequester() }

    Dialog(
        onDismissRequest = onDismiss,
        properties = NexusDialogProperties
    ) {
        NexusResponsiveDialogHost {
        val safeMetrics = LocalNexusMetrics.current
        // Anchor focus inside the real Dialog window so the rename field receives immediate D-Pad focus.
        BackHandler { onDismiss() }
        TvModalFocusAnchor(focusRequester = inputFocus, enabled = true, keys = arrayOf(initialName))
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0x5C020706))
                .tvScrimDismiss(onDismiss)
                .nexusDialogSafePadding(),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .width(safeMetrics.dialogWidthMedium)
                    .heightIn(max = safeMetrics.dialogMaxHeight)
                    .clip(RoundedCornerShape(tokens.radiusXl))
                    .background(Color(0xF6071512))
                    .border(1.1.dp, palette.accent.copy(alpha = 0.55f), RoundedCornerShape(tokens.radiusXl))
                    .tvModalSurface(onDismiss = onDismiss)
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(title, color = palette.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Text(
                    text = "Press OK on the field below to type",
                    color = palette.textSecondary,
                    fontSize = 11.5.sp
                )
                TvGlassTextField(
                    value = nameDraft,
                    onValueChange = { nameDraft = it },
                    placeholder = "Enter new name...",
                    palette = palette,
                    fontSize = 13.5.sp,
                    imeAction = ImeAction.Done,
                    focusRequester = inputFocus,
                    onSubmitText = { submitted ->
                        val clean = submitted.trim()
                        if (clean.isNotEmpty()) onConfirmRename(clean)
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)
                ) {
                    Box(
                        modifier = Modifier
                            .tvGlassFocusable(palette = palette, cornerRadius = tokens.radiusSm) { onDismiss() }
                            .padding(horizontal = 16.dp, vertical = 9.dp)
                    ) {
                        Text("Cancel", color = palette.textSecondary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Box(
                        modifier = Modifier
                            .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = tokens.radiusSm) {
                                val clean = nameDraft.trim()
                                if (clean.isNotEmpty()) onConfirmRename(clean)
                            }
                            .padding(horizontal = 18.dp, vertical = 9.dp)
                    ) {
                        Text("Save Name", color = palette.accent, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        }
    }
}

/**
 * Clean Glass Item Info / Properties Dialog for Files & Videos.
 */
@Composable
fun TvItemInfoDialog(
    title: String,
    infoRows: List<Pair<String, String>>,
    palette: NexusPalette,
    onDismiss: () -> Unit
) {
    val tokens = LocalNexusTokens.current
    val closeFocus = remember { FocusRequester() }

    Dialog(
        onDismissRequest = onDismiss,
        properties = NexusDialogProperties
    ) {
        NexusResponsiveDialogHost {
        val safeMetrics = LocalNexusMetrics.current
        // Anchor focus inside the real Dialog window for reliable TV Close button focus.
        BackHandler { onDismiss() }
        TvModalFocusAnchor(focusRequester = closeFocus, enabled = true, keys = arrayOf(title))
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0x5C020706))
                .tvScrimDismiss(onDismiss)
                .nexusDialogSafePadding(),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .width(safeMetrics.dialogWidthMedium)
                    .heightIn(max = safeMetrics.dialogMaxHeight)
                    .clip(RoundedCornerShape(tokens.radiusXl))
                    .background(Color(0xF6071512))
                    .border(1.1.dp, palette.accent.copy(alpha = 0.50f), RoundedCornerShape(tokens.radiusXl))
                    .tvModalSurface(onDismiss = onDismiss)
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(title, color = palette.accent, fontSize = 15.5.sp, fontWeight = FontWeight.Bold)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(tokens.radiusMd))
                        .background(Color(0x45000000))
                        .border(0.75.dp, palette.glassHairline, RoundedCornerShape(tokens.radiusMd))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    infoRows.forEach { (label, value) ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Text(
                                text = label,
                                color = palette.textMuted,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.width(86.dp)
                            )
                            Text(
                                text = value,
                                color = palette.textPrimary,
                                fontSize = 12.sp,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    Box(
                        modifier = Modifier
                            .focusRequester(closeFocus)
                            .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = tokens.radiusSm) {
                                onDismiss()
                            }
                            .padding(horizontal = 20.dp, vertical = 9.dp)
                    ) {
                        Text("Close", color = palette.accent, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        }
    }
}

/**
 * Glass Delete Confirmation Dialog (focus starts safely on Cancel so accidental double-OK never deletes).
 */
@Composable
fun TvConfirmDeleteDialog(
    title: String,
    message: String,
    palette: NexusPalette,
    confirmLabel: String = "Delete",
    onConfirmDelete: () -> Unit,
    onDismiss: () -> Unit
) {
    val tokens = LocalNexusTokens.current
    val cancelFocus = remember { FocusRequester() }

    Dialog(
        onDismissRequest = onDismiss,
        properties = NexusDialogProperties
    ) {
        NexusResponsiveDialogHost {
        val safeMetrics = LocalNexusMetrics.current
        // Focus Cancel inside the Dialog window so accidental double-OK never triggers deletion.
        BackHandler { onDismiss() }
        TvModalFocusAnchor(focusRequester = cancelFocus, enabled = true, keys = arrayOf(title, message))
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0x5C020706))
                .tvScrimDismiss(onDismiss)
                .nexusDialogSafePadding(),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .width(safeMetrics.dialogWidthCompact)
                    .heightIn(max = safeMetrics.dialogMaxHeight)
                    .clip(RoundedCornerShape(tokens.radiusXl))
                    .background(Color(0xF6071512))
                    .border(1.1.dp, palette.danger.copy(alpha = 0.55f), RoundedCornerShape(tokens.radiusXl))
                    .tvModalSurface(onDismiss = onDismiss)
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(title, color = palette.danger, fontSize = 15.5.sp, fontWeight = FontWeight.Bold)
                Text(message, color = palette.textPrimary, fontSize = 12.5.sp)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)
                ) {
                    Box(
                        modifier = Modifier
                            .focusRequester(cancelFocus)
                            .tvGlassFocusable(palette = palette, cornerRadius = tokens.radiusSm) { onDismiss() }
                            .padding(horizontal = 16.dp, vertical = 9.dp)
                    ) {
                        Text("Cancel", color = palette.textSecondary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Box(
                        modifier = Modifier
                            .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = tokens.radiusSm) {
                                onConfirmDelete()
                            }
                            .padding(horizontal = 18.dp, vertical = 9.dp)
                    ) {
                        Text(confirmLabel, color = palette.danger, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        }
    }
}
