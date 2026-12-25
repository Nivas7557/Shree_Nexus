package tv.shree.nexus.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tv.shree.nexus.engine.CrashLogEntry
import tv.shree.nexus.engine.CrashLogLanServer
import tv.shree.nexus.engine.CrashLogger
import tv.shree.nexus.engine.TvQrCodeCard

/**
 * TV & Mobile glass modal for inspecting local offline crash & native-exit reports,
 * copying full stack traces to clipboard, or scanning a LAN QR code to view/download on a phone.
 */
@Composable
fun CrashLogViewerDialog(
    palette: NexusPalette,
    onLogsChanged: () -> Unit = {},
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val tokens = LocalNexusTokens.current
    val scope = rememberCoroutineScope()
    val closeFocus = remember { FocusRequester() }

    var logs by remember { mutableStateOf<List<CrashLogEntry>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var selectedEntry by remember { mutableStateOf<CrashLogEntry?>(null) }
    var selectedContent by remember { mutableStateOf("") }
    var showQrTransfer by remember { mutableStateOf(false) }

    // Load saved crash logs asynchronously on Dispatchers.IO when the modal opens
    LaunchedEffect(Unit) {
        val loaded = CrashLogger.listLogs(context)
        logs = loaded
        val first = loaded.firstOrNull()
        selectedEntry = first
        selectedContent = if (first != null) CrashLogger.readLogContent(first.file) else ""
        isLoading = false
    }

    // Load text whenever the user picks a different crash report
    LaunchedEffect(selectedEntry?.file?.absolutePath) {
        val entry = selectedEntry ?: return@LaunchedEffect
        selectedContent = CrashLogger.readLogContent(entry.file)
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = NexusDialogProperties
    ) {
        NexusResponsiveDialogHost {
        val safeMetrics = LocalNexusMetrics.current
        val safeTokens = LocalNexusTokens.current
        BackHandler {
            if (showQrTransfer) showQrTransfer = false else onDismiss()
        }
        // Anchor focus once when dialog opens so toggling Phone QR does not yank focus back to Close.
        TvModalFocusAnchor(focusRequester = closeFocus, enabled = true, keys = arrayOf("crashLogDialog"))

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0x5C020706))
                .tvScrimDismiss {
                    if (showQrTransfer) showQrTransfer = false else onDismiss()
                }
                .nexusDialogSafePadding(),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .width(safeMetrics.pctW(0.90f, safeMetrics.scaledDp(340f, 280f, 380f), safeMetrics.scaledDp(880f, 700f, 980f)).coerceAtMost((safeMetrics.viewportWidth - safeMetrics.padH).coerceAtLeast(safeMetrics.scaledDp(300f, 260f, 340f))))
                    .height(safeMetrics.dialogMaxHeight)
                    .cinemaDialogSurface(palette = palette, cornerRadius = tokens.radiusXl, borderColor = palette.glassHairline)
                    .tvModalSurface(onDismiss = {
                        if (showQrTransfer) showQrTransfer = false else onDismiss()
                    })
                    .padding(safeMetrics.dialogInnerPad),
                verticalArrangement = Arrangement.spacedBy(safeMetrics.gapLg)
            ) {
                // Header row with title, storage path hint, and action buttons
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier.weight(1f).padding(end = safeMetrics.gapMd),
                        verticalArrangement = Arrangement.spacedBy(safeTokens.spaceXs * 0.5f)
                    ) {
                        Text(
                            text = "Offline Crash & Exit Logs (${logs.size})",
                            color = palette.textPrimary,
                            fontSize = safeMetrics.titleSp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = CrashLogger.getDisplayDirectoryPath(context),
                            color = palette.textMuted,
                            fontSize = safeMetrics.labelSp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(safeMetrics.gapSm)) {
                        if (selectedEntry != null && selectedContent.isNotBlank()) {
                            CrashActionButton(
                                label = "Copy",
                                accent = palette.accent,
                                palette = palette
                            ) {
                                runCatching {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cm.setPrimaryClip(ClipData.newPlainText("ShreeNexus Crash Log", selectedContent))
                                    Toast.makeText(context, "Crash log copied to clipboard", Toast.LENGTH_SHORT).show()
                                }
                            }
                            CrashActionButton(
                                label = if (showQrTransfer) "Hide QR" else "QR Share",
                                accent = Color(0xFF38BDF8),
                                palette = palette
                            ) {
                                showQrTransfer = !showQrTransfer
                            }
                        }
                        if (logs.isNotEmpty()) {
                            CrashActionButton(
                                label = "Clear All",
                                accent = Color(0xFFF87171),
                                palette = palette
                            ) {
                                scope.launch {
                                    CrashLogger.clearAllLogs(context)
                                    logs = emptyList()
                                    selectedEntry = null
                                    selectedContent = ""
                                    showQrTransfer = false
                                    onLogsChanged()
                                    Toast.makeText(context, "All crash logs cleared", Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                        CrashActionButton(
                            label = "Close",
                            accent = palette.textPrimary,
                            palette = palette,
                            modifier = Modifier.focusRequester(closeFocus)
                        ) {
                            onDismiss()
                        }
                    }
                }

                // Body: Loading / Empty / QR Transfer / Split List + Preview
                if (isLoading) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("Loading local crash logs...", color = palette.textSecondary, fontSize = safeMetrics.bodySp)
                    }
                } else if (logs.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(safeMetrics.gapSm)
                        ) {
                            Text(
                                text = "No crashes recorded yet",
                                color = palette.accent,
                                fontSize = safeMetrics.headingSp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "If the app ever crashes or gets killed by Android TV OS, the exact log file will appear here automatically.",
                                color = palette.textMuted,
                                fontSize = safeMetrics.bodySp,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.widthIn(max = safeMetrics.dialogWidthMedium)
                            )
                        }
                    }
                } else if (showQrTransfer && selectedEntry != null) {
                    val activeEntry = selectedEntry
                    if (activeEntry != null) {
                        CrashLogQrTransferPane(
                            entry = activeEntry,
                            content = selectedContent,
                            palette = palette,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxSize(),
                        horizontalArrangement = Arrangement.spacedBy(safeMetrics.gapMd)
                    ) {
                        // Left pane: saved crash & system exit log files
                        LazyColumn(
                            modifier = Modifier
                                .weight(0.34f)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(safeTokens.radiusLg))
                                .background(Color.White.copy(alpha = 0.03f)),
                            contentPadding = PaddingValues(safeMetrics.gapMd),
                            verticalArrangement = Arrangement.spacedBy(safeMetrics.gapSm)
                        ) {
                            items(logs, key = { it.file.absolutePath }) { item ->
                                val isSelected = selectedEntry?.file?.absolutePath == item.file.absolutePath
                                val badgeColor = when (item.badge) {
                                    "NATIVE", "CRASH" -> Color(0xFFF87171)
                                    "ANR" -> Color(0xFFFBBF24)
                                    "OOM" -> Color(0xFFC084FC)
                                    else -> palette.accent
                                }
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .tvGlassFocusable(
                                            palette = palette,
                                            isSelected = isSelected,
                                            cornerRadius = safeTokens.radiusMd
                                        ) {
                                            selectedEntry = item
                                        }
                                        .padding(horizontal = safeMetrics.gapMd, vertical = safeMetrics.gapSm),
                                    verticalArrangement = Arrangement.spacedBy(safeTokens.spaceXs * 0.75f)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = item.badge,
                                            color = Color.Black,
                                            fontSize = safeMetrics.microSp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(safeTokens.radiusSm))
                                                .background(badgeColor)
                                                .padding(horizontal = safeMetrics.gapSm, vertical = safeTokens.spaceXs * 0.25f)
                                        )
                                        Text(
                                            text = "${(item.sizeBytes / 1024L).coerceAtLeast(1L)} KB",
                                            color = palette.textMuted,
                                            fontSize = safeMetrics.labelSp
                                        )
                                    }
                                    Text(
                                        text = item.name,
                                        color = if (isSelected) palette.accent else palette.textPrimary,
                                        fontSize = safeMetrics.bodySp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = item.timestampLabel,
                                        color = palette.textMuted,
                                        fontSize = safeMetrics.labelSp,
                                        maxLines = 1
                                    )
                                }
                            }
                        }

                        // Right pane: TV D-Pad focusable & scrollable monospace stack trace viewer.
                        val traceScrollState = rememberScrollState()
                        var traceFocused by remember { mutableStateOf(false) }
                        Box(
                            modifier = Modifier
                                .weight(0.66f)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(safeTokens.radiusLg))
                                .background(Color.White.copy(alpha = 0.035f))
                                .then(
                                    if (traceFocused) {
                                        Modifier.border(
                                            width = safeMetrics.scaledDp(1.4f, 1.1f, 1.8f),
                                            color = palette.accent.copy(alpha = 0.72f),
                                            shape = RoundedCornerShape(safeTokens.radiusLg)
                                        )
                                    } else {
                                        Modifier
                                    }
                                )
                                .onFocusChanged { traceFocused = it.isFocused }
                                .focusable()
                                .onPreviewKeyEvent { ev ->
                                    if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                    when (ev.key) {
                                        Key.DirectionDown -> {
                                            if (traceScrollState.value < traceScrollState.maxValue) {
                                                scope.launch { traceScrollState.animateScrollBy(180f) }
                                                true
                                            } else false
                                        }
                                        Key.DirectionUp -> {
                                            if (traceScrollState.value > 0) {
                                                scope.launch { traceScrollState.animateScrollBy(-180f) }
                                                true
                                            } else false
                                        }
                                        else -> false
                                    }
                                }
                                .padding(safeMetrics.gapMd)
                        ) {
                            Text(
                                text = selectedContent.ifBlank { "Reading report..." },
                                color = palette.textPrimary,
                                fontSize = safeMetrics.bodySp,
                                lineHeight = safeMetrics.headingSp,
                                fontFamily = FontFamily.Monospace,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .verticalScroll(traceScrollState)
                            )
                        }
                    }
                }
            }
        }
        }
    }
}

// Ephemeral LAN Wi-Fi QR viewer so TV users can copy/download a crash log right on their phone browser
@Composable
private fun CrashLogQrTransferPane(
    entry: CrashLogEntry,
    content: String,
    palette: NexusPalette,
    modifier: Modifier = Modifier
) {
    val metrics = LocalNexusMetrics.current
    val tokens = LocalNexusTokens.current
    val server = remember(entry.file.absolutePath, content.length) {
        CrashLogLanServer(fileName = entry.name, logContent = content)
    }
    var lanUrl by remember(server) { mutableStateOf<String?>(null) }
    var serverReady by remember(server) { mutableStateOf(false) }

    LaunchedEffect(server) {
        lanUrl = withContext(Dispatchers.IO) { server.start() }
        serverReady = true
    }
    DisposableEffect(server) {
        onDispose { server.stop() }
    }

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        if (!serverReady) {
            Text("Starting local Wi-Fi log viewer...", color = palette.textSecondary, fontSize = metrics.bodySp)
        } else {
            val activeLanUrl = lanUrl
            if (activeLanUrl == null) {
                Text(
                    text = "Connect TV and Phone to the same Wi-Fi network to scan and download this crash log.",
                    color = Color(0xFFFBBF24),
                    fontSize = metrics.bodySp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.widthIn(max = metrics.dialogWidthMedium)
                )
            } else {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(metrics.gapLg),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TvQrCodeCard(data = activeLanUrl, size = metrics.qrBoxSize)
                    Column(
                        modifier = Modifier.widthIn(max = metrics.dialogWidthCompact),
                        verticalArrangement = Arrangement.spacedBy(metrics.gapSm)
                    ) {
                        Text(
                            text = "Scan with Phone Camera",
                            color = palette.accent,
                            fontSize = metrics.headingSp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Opens ${entry.name} in your phone browser over local Wi-Fi with one-tap Copy & Download .txt buttons. Zero internet required.",
                            color = palette.textSecondary,
                            fontSize = metrics.bodySp,
                            lineHeight = metrics.headingSp
                        )
                        Text(
                            text = activeLanUrl,
                            color = palette.textPrimary,
                            fontSize = metrics.bodySp,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier
                                .clip(RoundedCornerShape(tokens.radiusMd))
                                .background(Color.White.copy(alpha = 0.055f))
                                .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CrashActionButton(
    label: String,
    accent: Color,
    palette: NexusPalette,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val metrics = LocalNexusMetrics.current
    val tokens = LocalNexusTokens.current
    Box(
        modifier = modifier
            .tvGlassFocusable(palette = palette, cornerRadius = tokens.radiusMd, onClick = onClick)
            .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = accent,
            fontSize = metrics.bodySp,
            fontWeight = FontWeight.Bold
        )
    }
}
