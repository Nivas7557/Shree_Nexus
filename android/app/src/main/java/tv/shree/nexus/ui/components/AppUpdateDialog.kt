package tv.shree.nexus.ui.components

import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import tv.shree.nexus.BuildConfig
import tv.shree.nexus.engine.AppUpdateUiState
import tv.shree.nexus.engine.ReleaseUpdateInfo

/**
 * TV Remote (D-Pad) & Mobile glass dialog presenting a new GitHub Release APK update,
 * streaming download progress, Unknown-Sources permission prompt, Skip Version, and Package Installer launch.
 */
@Composable
fun AppUpdateDialog(
    updateState: AppUpdateUiState,
    palette: NexusPalette,
    onDownloadAndInstall: (ReleaseUpdateInfo) -> Unit,
    onGrantInstallPermission: () -> Unit,
    onInstallDownloaded: (AppUpdateUiState.ReadyToInstall) -> Unit,
    onCancelDownload: () -> Unit,
    onSkipVersion: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val tokens = LocalNexusTokens.current
    val primaryFocus = remember { FocusRequester() }

    val activeRelease: ReleaseUpdateInfo? = when (updateState) {
        is AppUpdateUiState.UpdateAvailable -> updateState.release
        is AppUpdateUiState.Downloading -> updateState.release
        is AppUpdateUiState.PermissionRequired -> updateState.release
        is AppUpdateUiState.ReadyToInstall -> updateState.release
        else -> null
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = NexusDialogProperties
    ) {
        NexusResponsiveDialogHost {
        val safeMetrics = LocalNexusMetrics.current
        BackHandler {
            if (updateState is AppUpdateUiState.Downloading) {
                onCancelDownload()
            } else {
                onDismiss()
            }
        }

        TvModalFocusAnchor(focusRequester = primaryFocus, enabled = true, keys = arrayOf(updateState::class.simpleName))

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0x5C020706))
                .tvScrimDismiss {
                    if (updateState !is AppUpdateUiState.Downloading) {
                        onDismiss()
                    }
                }
                .nexusDialogSafePadding(),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .width(safeMetrics.dialogWidthWide.coerceAtMost(safeMetrics.pctW(0.74f, 340.dp, 640.dp)))
                    .heightIn(max = safeMetrics.dialogMaxHeight)
                    .cinemaDialogSurface(palette = palette, cornerRadius = tokens.radiusXl, borderColor = palette.accent.copy(alpha = 0.52f))
                    .tvModalSurface(onDismiss = {
                        if (updateState !is AppUpdateUiState.Downloading) onDismiss()
                    })
                    .padding(safeMetrics.dialogInnerPad),
                verticalArrangement = Arrangement.spacedBy(tokens.spaceMd)
            ) {
                // Header with App Update badge + Version comparison pill
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier.weight(1f).padding(end = tokens.spaceMd),
                        verticalArrangement = Arrangement.spacedBy(tokens.spaceXs * 0.5f)
                    ) {
                        Text(
                            text = when (updateState) {
                                is AppUpdateUiState.Downloading -> "Downloading ShreeNexus Update..."
                                is AppUpdateUiState.PermissionRequired -> "Allow Install Permission"
                                is AppUpdateUiState.ReadyToInstall -> "Ready to Install ShreeNexus"
                                is AppUpdateUiState.Error -> "App Update Issue"
                                else -> "New ShreeNexus Release Available"
                            },
                            color = palette.textPrimary,
                            fontSize = safeMetrics.titleSp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = activeRelease?.title?.ifBlank { "GitHub Release ${activeRelease.tagName}" }
                                ?: "GitHub Releases Updater",
                            color = palette.textSecondary,
                            fontSize = safeMetrics.labelSp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    if (activeRelease != null) {
                        val channelSuffix = if (activeRelease.isPrerelease) " BETA" else ""
                        Text(
                            text = "v${BuildConfig.VERSION_NAME}  →  v${activeRelease.versionName}$channelSuffix",
                            color = Color.Black,
                            fontSize = safeMetrics.captionSp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(tokens.radiusSm))
                                .background(if (activeRelease.isPrerelease) Color(0xFFFBBF24) else palette.accent)
                                .padding(horizontal = tokens.spaceSm, vertical = tokens.spaceXs)
                        )
                    }
                }

                // Package filename & size summary pill
                if (activeRelease != null) {
                    val sizeLabel = if (activeRelease.apkSizeBytes > 0L) {
                        Formatter.formatFileSize(context, activeRelease.apkSizeBytes)
                    } else {
                        "Universal APK"
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(tokens.radiusMd))
                            .background(Color(0x28FFFFFF))
                            .border(safeMetrics.hairlineWidth, palette.glassHairline, RoundedCornerShape(tokens.radiusMd))
                            .padding(horizontal = tokens.spaceMd, vertical = tokens.spaceSm),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = activeRelease.apkFileName,
                            color = palette.textPrimary,
                            fontSize = safeMetrics.captionSp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).padding(end = tokens.spaceSm)
                        )
                        Text(
                            text = sizeLabel,
                            color = palette.accent,
                            fontSize = safeMetrics.captionSp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                // State-specific middle body: Release Notes OR Streaming Progress OR Permission Guide OR Error
                when (updateState) {
                    is AppUpdateUiState.Downloading -> {
                        val animatedProgress by animateFloatAsState(
                            targetValue = updateState.progress,
                            label = "apk_download_progress"
                        )
                        val readLabel = Formatter.formatFileSize(context, updateState.bytesRead)
                        val totalLabel = if (updateState.totalBytes > 0L) {
                            Formatter.formatFileSize(context, updateState.totalBytes)
                        } else "..."
                        val pct = (updateState.progress * 100f).toInt().coerceIn(0, 100)

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(tokens.radiusMd))
                                .background(Color(0x28000000))
                                .border(safeMetrics.hairlineWidth, palette.glassHairline, RoundedCornerShape(tokens.radiusMd))
                                .padding(tokens.spaceMd),
                            verticalArrangement = Arrangement.spacedBy(tokens.spaceSm)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "$readLabel / $totalLabel",
                                    color = palette.textSecondary,
                                    fontSize = safeMetrics.labelSp
                                )
                                Text(
                                    text = "$pct%",
                                    color = palette.accent,
                                    fontSize = safeMetrics.labelSp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            LinearProgressIndicator(
                                progress = { animatedProgress },
                                color = palette.accent,
                                trackColor = Color(0x33FFFFFF),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(safeMetrics.scaledDp(8f, 5f, 10f))
                                    .clip(RoundedCornerShape(tokens.radiusSm * 0.5f))
                            )
                            Text(
                                text = "Verifying package signature and preparing Android installer automatically after download...",
                                color = palette.textMuted,
                                fontSize = safeMetrics.captionSp
                            )
                        }
                    }

                    is AppUpdateUiState.PermissionRequired -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(tokens.radiusMd))
                                .background(Color(0x30FBBF24))
                                .border(safeMetrics.hairlineWidth, Color(0x88FBBF24), RoundedCornerShape(tokens.radiusMd))
                                .padding(tokens.spaceMd),
                            verticalArrangement = Arrangement.spacedBy(tokens.spaceXs)
                        ) {
                            Text(
                                text = "One-Time Unknown App Permission Needed",
                                color = Color(0xFFFDE68A),
                                fontSize = safeMetrics.bodySp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "APK downloaded & verified! Toggle ON \"Allow from this source\" for ShreeNexus in Android Settings, then press Back to install immediately.",
                                color = palette.textPrimary,
                                fontSize = safeMetrics.labelSp
                            )
                        }
                    }

                    is AppUpdateUiState.ReadyToInstall -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(tokens.radiusMd))
                                .background(palette.accent.copy(alpha = 0.14f))
                                .border(safeMetrics.hairlineWidth, palette.accent.copy(alpha = 0.45f), RoundedCornerShape(tokens.radiusMd))
                                .padding(tokens.spaceMd),
                            verticalArrangement = Arrangement.spacedBy(tokens.spaceXs * 0.6f)
                        ) {
                            Text(
                                text = "Verified APK Ready",
                                color = palette.accent,
                                fontSize = safeMetrics.bodySp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Tap \"Install Now\" if Android's package installer prompt didn't appear automatically.",
                                color = palette.textSecondary,
                                fontSize = safeMetrics.labelSp
                            )
                        }
                    }

                    is AppUpdateUiState.Error -> {
                        Text(
                            text = updateState.message,
                            color = Color(0xFFFCA5A5),
                            fontSize = safeMetrics.labelSp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(tokens.radiusMd))
                                .background(Color(0x28EF4444))
                                .padding(tokens.spaceMd)
                        )
                    }

                    else -> {
                        // Scrollable release changelog preview
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = safeMetrics.pctH(0.14f, 64.dp, 96.dp), max = safeMetrics.pctH(0.34f, 120.dp, 210.dp))
                                .clip(RoundedCornerShape(tokens.radiusMd))
                                .background(Color(0x26000000))
                                .border(safeMetrics.hairlineWidth, palette.glassHairline, RoundedCornerShape(tokens.radiusMd))
                                .verticalScroll(rememberScrollState())
                                .padding(tokens.spaceMd),
                            verticalArrangement = Arrangement.spacedBy(tokens.spaceXs * 0.6f)
                        ) {
                            Text(
                                text = "WHAT'S NEW IN ${activeRelease?.tagName.orEmpty()}",
                                color = palette.accent,
                                fontSize = safeMetrics.microSp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = activeRelease?.changelog.orEmpty(),
                                color = palette.textSecondary,
                                fontSize = safeMetrics.labelSp
                            )
                        }
                    }
                }

                // Bottom D-Pad friendly action row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(tokens.spaceSm, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    when (updateState) {
                        is AppUpdateUiState.Downloading -> {
                            UpdateModalActionButton(
                                label = "Cancel Download",
                                isPrimary = false,
                                palette = palette,
                                modifier = Modifier.focusRequester(primaryFocus),
                                onClick = onCancelDownload
                            )
                        }

                        is AppUpdateUiState.PermissionRequired -> {
                            UpdateModalActionButton(
                                label = "Later",
                                isPrimary = false,
                                palette = palette,
                                onClick = onDismiss
                            )
                            UpdateModalActionButton(
                                label = "Allow Install Permission",
                                isPrimary = true,
                                palette = palette,
                                modifier = Modifier.focusRequester(primaryFocus),
                                onClick = onGrantInstallPermission
                            )
                        }

                        is AppUpdateUiState.ReadyToInstall -> {
                            UpdateModalActionButton(
                                label = "Close",
                                isPrimary = false,
                                palette = palette,
                                onClick = onDismiss
                            )
                            UpdateModalActionButton(
                                label = "Install Now",
                                isPrimary = true,
                                palette = palette,
                                modifier = Modifier.focusRequester(primaryFocus),
                                onClick = { onInstallDownloaded(updateState) }
                            )
                        }

                        is AppUpdateUiState.UpdateAvailable -> {
                            UpdateModalActionButton(
                                label = "Skip ${updateState.release.tagName}",
                                isPrimary = false,
                                palette = palette,
                                onClick = { onSkipVersion(updateState.release.tagName) }
                            )
                            UpdateModalActionButton(
                                label = "Later",
                                isPrimary = false,
                                palette = palette,
                                onClick = onDismiss
                            )
                            UpdateModalActionButton(
                                label = "Download & Install",
                                isPrimary = true,
                                palette = palette,
                                modifier = Modifier.focusRequester(primaryFocus),
                                onClick = { onDownloadAndInstall(updateState.release) }
                            )
                        }

                        else -> {
                            UpdateModalActionButton(
                                label = "Close",
                                isPrimary = true,
                                palette = palette,
                                modifier = Modifier.focusRequester(primaryFocus),
                                onClick = onDismiss
                            )
                        }
                    }
                }
            }
        }
        }
    }
}

@Composable
private fun UpdateModalActionButton(
    label: String,
    isPrimary: Boolean,
    palette: NexusPalette,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val metrics = LocalNexusMetrics.current
    val tokens = LocalNexusTokens.current
    Box(
        modifier = modifier
            .defaultMinSize(minHeight = 48.dp)
            .tvGlassFocusable(
                palette = palette,
                isSelected = isPrimary,
                cornerRadius = tokens.radiusMd,
                onClick = onClick
            )
            .background(if (isPrimary) palette.accent.copy(alpha = 0.22f) else Color.Transparent)
            .padding(horizontal = tokens.spaceLg, vertical = tokens.spaceSm),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (isPrimary) palette.accent else palette.textPrimary,
            fontSize = metrics.bodySp,
            fontWeight = if (isPrimary) FontWeight.Bold else FontWeight.Medium
        )
    }
}
