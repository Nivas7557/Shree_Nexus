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
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import tv.shree.nexus.BuildConfig
import tv.shree.nexus.engine.AppUpdateUiState
import tv.shree.nexus.engine.AppUpdaterEngine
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
    val metrics = LocalNexusMetrics.current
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
                    .clip(RoundedCornerShape(tokens.radiusXl))
                    .background(Color(0xF6071512))
                    .border(1.2.dp, palette.accent.copy(alpha = 0.55f), RoundedCornerShape(tokens.radiusXl))
                    .tvModalSurface(onDismiss = {
                        if (updateState !is AppUpdateUiState.Downloading) onDismiss()
                    })
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Header with App Update badge + Version comparison pill
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier.weight(1f).padding(end = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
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
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = activeRelease?.title?.ifBlank { "GitHub Release ${activeRelease.tagName}" }
                                ?: "GitHub Releases Updater",
                            color = palette.textSecondary,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    if (activeRelease != null) {
                        val channelSuffix = if (activeRelease.isPrerelease) " BETA" else ""
                        Text(
                            text = "v${BuildConfig.VERSION_NAME}  →  v${activeRelease.versionName}$channelSuffix",
                            color = Color.Black,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (activeRelease.isPrerelease) Color(0xFFFBBF24) else palette.accent)
                                .padding(horizontal = 10.dp, vertical = 5.dp)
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
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0x28FFFFFF))
                            .border(0.75.dp, palette.glassHairline, RoundedCornerShape(10.dp))
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = activeRelease.apkFileName,
                            color = palette.textPrimary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).padding(end = 8.dp)
                        )
                        Text(
                            text = sizeLabel,
                            color = palette.accent,
                            fontSize = 11.sp,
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
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color(0x28000000))
                                .border(0.75.dp, palette.glassHairline, RoundedCornerShape(12.dp))
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "$readLabel / $totalLabel",
                                    color = palette.textSecondary,
                                    fontSize = 12.sp
                                )
                                Text(
                                    text = "$pct%",
                                    color = palette.accent,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            LinearProgressIndicator(
                                progress = { animatedProgress },
                                color = palette.accent,
                                trackColor = Color(0x33FFFFFF),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .clip(RoundedCornerShape(4.dp))
                            )
                            Text(
                                text = "Verifying package signature and preparing Android installer automatically after download...",
                                color = palette.textMuted,
                                fontSize = 11.sp
                            )
                        }
                    }

                    is AppUpdateUiState.PermissionRequired -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color(0x30FBBF24))
                                .border(0.85.dp, Color(0x88FBBF24), RoundedCornerShape(12.dp))
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "One-Time Unknown App Permission Needed",
                                color = Color(0xFFFDE68A),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "APK downloaded & verified! Toggle ON \"Allow from this source\" for ShreeNexus in Android Settings, then press Back to install immediately.",
                                color = palette.textPrimary,
                                fontSize = 12.sp,
                                lineHeight = 17.sp
                            )
                        }
                    }

                    is AppUpdateUiState.ReadyToInstall -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(palette.accent.copy(alpha = 0.14f))
                                .border(0.85.dp, palette.accent.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "Verified APK Ready",
                                color = palette.accent,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Tap \"Install Now\" if Android's package installer prompt didn't appear automatically.",
                                color = palette.textSecondary,
                                fontSize = 12.sp
                            )
                        }
                    }

                    is AppUpdateUiState.Error -> {
                        Text(
                            text = updateState.message,
                            color = Color(0xFFFCA5A5),
                            fontSize = 12.sp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color(0x28EF4444))
                                .padding(12.dp)
                        )
                    }

                    else -> {
                        // Scrollable release changelog preview
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 76.dp, max = 180.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color(0x26000000))
                                .border(0.75.dp, palette.glassHairline, RoundedCornerShape(12.dp))
                                .verticalScroll(rememberScrollState())
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "WHAT'S NEW IN ${activeRelease?.tagName.orEmpty()}",
                                color = palette.accent,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.6.sp
                            )
                            Text(
                                text = activeRelease?.changelog.orEmpty(),
                                color = palette.textSecondary,
                                fontSize = 12.sp,
                                lineHeight = 17.sp
                            )
                        }
                    }
                }

                // Bottom D-Pad friendly action row (all minimum 48dp target height)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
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
    Box(
        modifier = modifier
            .defaultMinSize(minHeight = 48.dp)
            .tvGlassFocusable(
                palette = palette,
                isSelected = isPrimary,
                cornerRadius = 11.dp,
                onClick = onClick
            )
            .background(if (isPrimary) palette.accent.copy(alpha = 0.22f) else Color.Transparent)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (isPrimary) palette.accent else palette.textPrimary,
            fontSize = 13.sp,
            fontWeight = if (isPrimary) FontWeight.Bold else FontWeight.Medium
        )
    }
}
