package tv.shree.nexus.ui.screens.browser

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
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
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import tv.shree.nexus.engine.MediaSnifferEngine
import tv.shree.nexus.engine.SmartTubeBridge
import tv.shree.nexus.model.DetectedMedia
import tv.shree.nexus.model.NexusSettingsState
import tv.shree.nexus.model.PendingRecaptureRequest
import tv.shree.nexus.ui.components.LocalNexusMetrics
import tv.shree.nexus.ui.components.LocalNexusTokens
import tv.shree.nexus.ui.components.NexusDialogProperties
import tv.shree.nexus.ui.components.NexusPalette
import tv.shree.nexus.ui.components.NexusResponsiveDialogHost
import tv.shree.nexus.ui.components.TvModalFocusAnchor
import tv.shree.nexus.ui.components.VectorIcon
import tv.shree.nexus.ui.components.nexusDialogSafePadding
import tv.shree.nexus.ui.components.tvFocusTrap
import tv.shree.nexus.ui.components.tvGlassFocusable
import tv.shree.nexus.ui.components.tvModalSurface
import tv.shree.nexus.ui.components.tvScrimDismiss
import java.util.Locale

/**
 * Floating desktop viewport banners & error cards inside the WebView container.
 */
@Composable
fun BoxScope.BrowserViewportBanners(
    session: ShreeSurfSession,
    settings: NexusSettingsState,
    palette: NexusPalette,
    isScreenActive: Boolean,
    isDialogModalOpen: Boolean,
    pendingRecapture: PendingRecaptureRequest?,
    onDismissRecapture: () -> Unit,
    onToggleShield: () -> Unit,
    onToggleElementBlock: () -> Unit
) {
    val metrics = LocalNexusMetrics.current

    // Main-Frame Load Error Recovery Card
    if (session.loadErrorMessage != null) {
        val retryFocus = remember { FocusRequester() }
        TvModalFocusAnchor(
            focusRequester = retryFocus,
            enabled = isScreenActive && !isDialogModalOpen,
            keys = arrayOf("loadError", session.loadErrorMessage ?: "")
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(palette.rootGradient)
                .tvFocusTrap(),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 520.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(palette.glossyCardBrush(false, false))
                    .border(0.85.dp, palette.glossyBorderBrush(false, false), RoundedCornerShape(16.dp))
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                VectorIcon("BROWSER", palette.accent, Modifier.size(30.dp))
                Text("Page couldn't load", color = palette.textPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Text(session.loadErrorMessage.orEmpty(), color = palette.textSecondary, fontSize = 12.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        modifier = Modifier
                            .focusRequester(retryFocus)
                            .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = 9.dp) {
                                session.loadErrorMessage = null
                                session.activeWebView?.reload()
                            }
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                    ) {
                        Text("Retry", color = palette.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                    if (settings.browserVpnEnabled) {
                        Box(
                            modifier = Modifier
                                .tvGlassFocusable(palette = palette, cornerRadius = 9.dp) {
                                    session.turnOffVpnAndReload()
                                }
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            Text("VPN Off", color = palette.accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    if (settings.shieldEnabled && !session.isCurrentSitePaused) {
                        Box(
                            modifier = Modifier
                                .tvGlassFocusable(palette = palette, cornerRadius = 9.dp) {
                                    session.pauseShieldOnErrorAndReload(onToggleShield)
                                }
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            Text("Pause Shield", color = palette.secondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }

    // Auto Re-Capture Banner
    AnimatedVisibility(
        visible = pendingRecapture != null,
        enter = fadeIn(tween(150)),
        exit = fadeOut(tween(120)),
        modifier = Modifier
            .align(Alignment.TopCenter)
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        val req = pendingRecapture
        if (req != null) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(13.dp))
                    .background(palette.cardSurfaceBase.copy(alpha = 0.96f))
                    .border(1.dp, palette.accent.copy(alpha = 0.72f), RoundedCornerShape(13.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                VectorIcon("REFRESH", palette.accent, Modifier.size(16.dp))
                Column(modifier = Modifier.widthIn(max = 360.dp)) {
                    Text(
                        text = "Auto Re-Capture: ${req.title}",
                        color = palette.textPrimary,
                        fontSize = metrics.labelSp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (req.telegramSourceUrl.isNotBlank()) "Waiting for Telegram Web to refresh stream..." else "Tap the video once - StreamRadar will resume",
                        color = palette.textSecondary,
                        fontSize = metrics.captionSp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Box(
                    modifier = Modifier
                        .tvGlassFocusable(palette = palette, cornerRadius = 8.dp, borderlessWhenIdle = true) { onDismissRecapture() }
                        .padding(horizontal = 8.dp, vertical = 5.dp)
                ) {
                    Text("Cancel", color = palette.textMuted, fontSize = metrics.captionSp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }

    // Interactive Element Picker Control Bar
    AnimatedVisibility(
        visible = settings.elementBlockMode,
        enter = fadeIn(tween(150)),
        exit = fadeOut(tween(120)),
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .padding(horizontal = 16.dp, vertical = 14.dp)
    ) {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(15.dp))
                .background(palette.cardSurfaceBase.copy(alpha = 0.96f))
                .border(1.2.dp, palette.accent.copy(alpha = 0.72f), RoundedCornerShape(15.dp))
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Column(modifier = Modifier.widthIn(min = 170.dp, max = 280.dp)) {
                Text(
                    text = session.pickerSelector.ifBlank { "Element Picker Active" },
                    color = palette.accent,
                    fontSize = metrics.labelSp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (session.pickerSelector.isNotBlank()) "${session.pickerTagLabel} - Matches ${session.pickerMatchCount}" else "Tap any ad or overlay on the page",
                    color = palette.textSecondary,
                    fontSize = metrics.captionSp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (session.pickerSelector.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .tvGlassFocusable(palette = palette, isSelected = session.pickerCanExpand, cornerRadius = 8.dp) {
                            session.activeWebView?.evaluateJavascript("if(window.__shreePickerExpand)window.__shreePickerExpand();", null)
                        }
                        .padding(horizontal = 9.dp, vertical = 6.dp)
                ) {
                    Text("Wider", color = if (session.pickerCanExpand) palette.textPrimary else palette.textMuted, fontSize = metrics.captionSp, fontWeight = FontWeight.SemiBold)
                }
                Box(
                    modifier = Modifier
                        .tvGlassFocusable(palette = palette, isSelected = session.pickerCanShrink, cornerRadius = 8.dp) {
                            session.activeWebView?.evaluateJavascript("if(window.__shreePickerShrink)window.__shreePickerShrink();", null)
                        }
                        .padding(horizontal = 9.dp, vertical = 6.dp)
                ) {
                    Text("Narrower", color = if (session.pickerCanShrink) palette.textPrimary else palette.textMuted, fontSize = metrics.captionSp, fontWeight = FontWeight.SemiBold)
                }
                Box(
                    modifier = Modifier
                        .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = 8.dp) {
                            session.activeWebView?.evaluateJavascript("if(window.__shreePickerBlockSelected)window.__shreePickerBlockSelected();", null)
                        }
                        .padding(horizontal = 11.dp, vertical = 6.dp)
                ) {
                    Text("Block & Save", color = palette.accent, fontSize = metrics.captionSp, fontWeight = FontWeight.Bold)
                }
            }
            Box(
                modifier = Modifier
                    .tvGlassFocusable(palette = palette, cornerRadius = 8.dp) { onToggleElementBlock() }
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Text("Done", color = palette.textPrimary, fontSize = metrics.captionSp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

/**
 * Root-level floating toasts and specialized modals (Saved Blob Video Banner, Cross-Domain Popup Prompt,
 * Fullscreen HTML5 Video Player, and Long-Press Context Menu).
 */
@Composable
fun BoxScope.BrowserRootOverlays(
    session: ShreeSurfSession,
    settings: NexusSettingsState,
    palette: NexusPalette,
    onAddBookmark: (title: String, url: String, useVpn: Boolean) -> Unit,
    onPlayStreamInPlayer: (DetectedMedia) -> Unit
) {
    val context = LocalContext.current

    // Saved Telegram Local File Quick-Play Banner
    val savedLocal = session.savedLocalFileBanner
    if (savedLocal != null) {
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 16.dp, start = 16.dp, end = 16.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(palette.glossyCardBrush(true, false))
                .border(1.dp, palette.accent.copy(alpha = 0.7f), RoundedCornerShape(14.dp))
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            VectorIcon("PLAY", palette.accent, Modifier.size(16.dp))
            Text(
                text = "Saved: ${savedLocal.second}",
                color = palette.textPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 260.dp)
            )
            Box(
                modifier = Modifier
                    .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = 8.dp) {
                        session.savedLocalFileBanner = null
                        onPlayStreamInPlayer(
                            DetectedMedia(
                                url = savedLocal.first,
                                title = savedLocal.second,
                                format = savedLocal.second.substringAfterLast('.', "VIDEO").uppercase(Locale.US),
                                headers = emptyMap(),
                                host = "Local Storage"
                            )
                        )
                    }
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Text("Play in Player", color = palette.textPrimary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
            Box(
                modifier = Modifier
                    .tvGlassFocusable(palette = palette, cornerRadius = 8.dp, borderlessWhenIdle = true) {
                        session.savedLocalFileBanner = null
                    }
                    .padding(horizontal = 8.dp, vertical = 6.dp)
            ) {
                Text("Dismiss", color = palette.textMuted, fontSize = 11.sp)
            }
        }
    }

    // Cross-domain popup bar
    val popupPrompt = session.blockedPopupPrompt
    if (popupPrompt != null) {
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 18.dp, start = 16.dp, end = 16.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Color(0xEE071512))
                .border(1.dp, palette.accent.copy(alpha = 0.55f), RoundedCornerShape(14.dp))
                .padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            VectorIcon("SHIELD", palette.accent, Modifier.size(16.dp))
            Text(
                text = "Blocked popup: ${popupPrompt.first}",
                color = palette.textPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 280.dp)
            )
            Box(
                modifier = Modifier
                    .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = 8.dp) {
                        val targetUrl = popupPrompt.second
                        session.blockedPopupPrompt = null
                        session.openUrlInNewTab(targetUrl, true)
                    }
                    .padding(horizontal = 10.dp, vertical = 5.dp)
            ) {
                Text("Allow Once", color = palette.accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
            Box(
                modifier = Modifier
                    .tvGlassFocusable(palette = palette, cornerRadius = 8.dp, borderlessWhenIdle = true) {
                        session.blockedPopupPrompt = null
                    }
                    .padding(horizontal = 6.dp, vertical = 5.dp)
            ) {
                Text("X", color = palette.textMuted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }
    }

    // Fullscreen HTML5 Video Overlay
    val fsView: View? = session.fullscreenVideoView
    if (fsView != null) {
        val fsFocus = remember { FocusRequester() }
        BackHandler(enabled = true) { session.dismissFullscreenVideo() }
        TvModalFocusAnchor(focusRequester = fsFocus, enabled = true, keys = arrayOf(fsView))
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .focusRequester(fsFocus)
                .focusable()
                .tvFocusTrap()
        ) {
            key(fsView) {
                AndroidView(
                    factory = {
                        FrameLayout(it).apply {
                            isFocusable = false
                            isFocusableInTouchMode = false
                            descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                            (fsView.parent as? ViewGroup)?.removeView(fsView)
                            addView(
                                fsView,
                                FrameLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT
                                )
                            )
                        }
                    },
                    onRelease = { container -> runCatching { container.removeAllViews() } },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }

    // Long-Press Link & Image Context Menu Dialog
    val menuTarget = session.contextMenuTarget
    if (menuTarget != null) {
        val primaryUrl = menuTarget.linkUrl.ifBlank { menuTarget.imageUrl }
        val isDirectMedia = MediaSnifferEngine.isPotentialMediaUrl(primaryUrl)
        val ctxFocus = remember { FocusRequester() }
        Dialog(
            onDismissRequest = { session.contextMenuTarget = null },
            properties = NexusDialogProperties
        ) {
            NexusResponsiveDialogHost {
                val ctxMetrics = LocalNexusMetrics.current
                val ctxTokens = LocalNexusTokens.current
                BackHandler { session.contextMenuTarget = null }
                TvModalFocusAnchor(focusRequester = ctxFocus, enabled = true, keys = arrayOf(primaryUrl))
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0x52020706))
                        .tvScrimDismiss { session.contextMenuTarget = null },
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        modifier = Modifier
                            .nexusDialogSafePadding()
                            .width(ctxMetrics.dialogWidthCompact)
                            .clip(RoundedCornerShape(ctxTokens.radiusLg))
                            .background(palette.cardSurfaceBase.copy(alpha = 0.96f))
                            .border(1.dp, palette.accent.copy(alpha = 0.5f), RoundedCornerShape(ctxTokens.radiusLg))
                            .tvModalSurface(onDismiss = { session.contextMenuTarget = null })
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = menuTarget.label.take(70),
                            color = palette.textPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (menuTarget.linkUrl.isNotBlank()) {
                            SurfContextAction("PLUS", "Open in New Tab", palette, true, Modifier.focusRequester(ctxFocus)) {
                                session.contextMenuTarget = null
                                session.openUrlInNewTab(menuTarget.linkUrl, true)
                            }
                            SurfContextAction("BROWSER", "Open in Background Tab", palette) {
                                session.contextMenuTarget = null
                                session.openUrlInNewTab(menuTarget.linkUrl, false)
                            }
                            SurfContextAction("BOOKMARK", "Pin to Speed Dial", palette) {
                                val url = menuTarget.linkUrl
                                val host = runCatching { Uri.parse(url).host.orEmpty() }.getOrDefault("Site")
                                onAddBookmark(host, url, settings.browserVpnEnabled)
                                session.contextMenuTarget = null
                                Toast.makeText(context, "Pinned $host to Speed Dial", Toast.LENGTH_SHORT).show()
                            }
                            if (SmartTubeBridge.isYouTubeUrl(menuTarget.linkUrl) &&
                                SmartTubeBridge.detectInstalled(context, settings.smartTubeChannel).installed
                            ) {
                                SurfContextAction("YOUTUBE", "Open in SmartTube (4K Ad-Free)", palette, true) {
                                    val ytUrl = menuTarget.linkUrl
                                    session.contextMenuTarget = null
                                    SmartTubeBridge.openVideo(context, ytUrl, settings.smartTubeChannel)
                                }
                            }
                        }
                        if (isDirectMedia) {
                            SurfContextAction("PLAY", "Play in Video Player", palette, true) {
                                val ua = session.currentResolvedUa()
                                val headers = mapOf("User-Agent" to ua, "Referer" to session.activeTab.url)
                                val media = MediaSnifferEngine.detectFromUrl(primaryUrl, session.activeTab.title, headers)
                                session.contextMenuTarget = null
                                if (media != null) onPlayStreamInPlayer(media)
                            }
                        }
                        SurfContextAction(
                            icon = "EDIT",
                            label = "Copy Address",
                            palette = palette,
                            modifier = if (menuTarget.linkUrl.isBlank()) Modifier.focusRequester(ctxFocus) else Modifier
                        ) {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cm?.setPrimaryClip(ClipData.newPlainText("URL", primaryUrl))
                            session.contextMenuTarget = null
                            Toast.makeText(context, "Link copied", Toast.LENGTH_SHORT).show()
                        }
                        SurfContextAction("CLOSE", "Cancel", palette) {
                            session.contextMenuTarget = null
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SurfContextAction(
    icon: String,
    label: String,
    palette: NexusPalette,
    highlighted: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(modifier)
            .tvGlassFocusable(
                palette = palette,
                isSelected = highlighted,
                cornerRadius = 10.dp,
                borderlessWhenIdle = !highlighted
            ) { onClick() }
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        VectorIcon(icon, if (highlighted) palette.accent else palette.textSecondary, Modifier.size(15.dp))
        Text(
            text = label,
            color = if (highlighted) palette.textPrimary else palette.textSecondary,
            fontSize = 12.sp,
            fontWeight = if (highlighted) FontWeight.Bold else FontWeight.Medium
        )
    }
}
