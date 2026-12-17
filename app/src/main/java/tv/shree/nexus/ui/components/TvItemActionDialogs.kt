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
                    .cinemaDialogSurface(palette = palette, cornerRadius = tokens.radiusXl)
                    .tvModalSurface(onDismiss = onDismiss)
                    .padding(safeMetrics.dialogInnerPad),
                verticalArrangement = Arrangement.spacedBy(tokens.spaceSm)
            ) {
                Text(
                    text = title,
                    color = palette.textPrimary,
                    fontSize = safeMetrics.headingSp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (subtitle.isNotBlank()) {
                    Text(
                        text = subtitle,
                        color = palette.textMuted,
                        fontSize = safeMetrics.captionSp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.height(tokens.spaceXs * 0.5f))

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
                            .padding(horizontal = tokens.spaceMd, vertical = tokens.spaceSm),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(tokens.spaceSm)
                    ) {
                        VectorIcon(action.icon, tint, Modifier.size(safeMetrics.iconSm))
                        Text(
                            text = action.label,
                            color = textColor,
                            fontSize = safeMetrics.bodySp,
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
                        .padding(horizontal = tokens.spaceMd, vertical = tokens.spaceSm),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(tokens.spaceSm)
                ) {
                    VectorIcon("CLOSE", palette.textMuted, Modifier.size(safeMetrics.iconSm))
                    Text("Cancel", color = palette.textSecondary, fontSize = safeMetrics.labelSp, fontWeight = FontWeight.Medium)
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
                    .cinemaDialogSurface(palette = palette, cornerRadius = tokens.radiusXl, borderColor = palette.accent.copy(alpha = 0.55f))
                    .tvModalSurface(onDismiss = onDismiss)
                    .padding(safeMetrics.dialogInnerPad),
                verticalArrangement = Arrangement.spacedBy(tokens.spaceMd)
            ) {
                Text(title, color = palette.textPrimary, fontSize = safeMetrics.titleSp, fontWeight = FontWeight.Bold)
                Text(
                    text = "Press OK to type, or use the QR button for Phone Keyboard",
                    color = palette.textSecondary,
                    fontSize = safeMetrics.captionSp
                )
                TvGlassTextField(
                    value = nameDraft,
                    onValueChange = { nameDraft = it },
                    placeholder = "Enter new name...",
                    palette = palette,
                    fontSize = safeMetrics.bodySp,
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
                    horizontalArrangement = Arrangement.spacedBy(tokens.spaceSm, Alignment.End)
                ) {
                    Box(
                        modifier = Modifier
                            .tvGlassFocusable(palette = palette, cornerRadius = tokens.radiusSm) { onDismiss() }
                            .padding(horizontal = tokens.spaceMd, vertical = tokens.spaceSm)
                    ) {
                        Text("Cancel", color = palette.textSecondary, fontSize = safeMetrics.labelSp, fontWeight = FontWeight.SemiBold)
                    }
                    Box(
                        modifier = Modifier
                            .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = tokens.radiusSm) {
                                val clean = nameDraft.trim()
                                if (clean.isNotEmpty()) onConfirmRename(clean)
                            }
                            .padding(horizontal = tokens.spaceLg, vertical = tokens.spaceSm)
                    ) {
                        Text("Save Name", color = palette.accent, fontSize = safeMetrics.labelSp, fontWeight = FontWeight.Bold)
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
                    .cinemaDialogSurface(palette = palette, cornerRadius = tokens.radiusXl)
                    .tvModalSurface(onDismiss = onDismiss)
                    .padding(safeMetrics.dialogInnerPad),
                verticalArrangement = Arrangement.spacedBy(tokens.spaceSm)
            ) {
                Text(title, color = palette.accent, fontSize = safeMetrics.headingSp, fontWeight = FontWeight.Bold)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(tokens.radiusMd))
                        .background(Color(0x45000000))
                        .border(safeMetrics.hairlineWidth, palette.glassHairline, RoundedCornerShape(tokens.radiusMd))
                        .padding(tokens.spaceMd),
                    verticalArrangement = Arrangement.spacedBy(tokens.spaceSm)
                ) {
                    infoRows.forEach { (label, value) ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(tokens.spaceMd),
                            verticalAlignment = Alignment.Top
                        ) {
                            Text(
                                text = label,
                                color = palette.textMuted,
                                fontSize = safeMetrics.captionSp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.width(safeMetrics.scaledDp(86f, 68f, 110f))
                            )
                            Text(
                                text = value,
                                color = palette.textPrimary,
                                fontSize = safeMetrics.labelSp,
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
                            .padding(horizontal = tokens.spaceLg, vertical = tokens.spaceSm)
                    ) {
                        Text("Close", color = palette.accent, fontSize = safeMetrics.labelSp, fontWeight = FontWeight.Bold)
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
                    .cinemaDialogSurface(palette = palette, cornerRadius = tokens.radiusXl, borderColor = palette.danger.copy(alpha = 0.55f))
                    .tvModalSurface(onDismiss = onDismiss)
                    .padding(safeMetrics.dialogInnerPad),
                verticalArrangement = Arrangement.spacedBy(tokens.spaceMd)
            ) {
                Text(title, color = palette.danger, fontSize = safeMetrics.headingSp, fontWeight = FontWeight.Bold)
                Text(message, color = palette.textPrimary, fontSize = safeMetrics.labelSp)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(tokens.spaceSm, Alignment.End)
                ) {
                    Box(
                        modifier = Modifier
                            .focusRequester(cancelFocus)
                            .tvGlassFocusable(palette = palette, cornerRadius = tokens.radiusSm) { onDismiss() }
                            .padding(horizontal = tokens.spaceMd, vertical = tokens.spaceSm)
                    ) {
                        Text("Cancel", color = palette.textSecondary, fontSize = safeMetrics.labelSp, fontWeight = FontWeight.SemiBold)
                    }
                    Box(
                        modifier = Modifier
                            .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = tokens.radiusSm) {
                                onConfirmDelete()
                            }
                            .padding(horizontal = tokens.spaceLg, vertical = tokens.spaceSm)
                    ) {
                        Text(confirmLabel, color = palette.danger, fontSize = safeMetrics.labelSp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        }
    }
}
