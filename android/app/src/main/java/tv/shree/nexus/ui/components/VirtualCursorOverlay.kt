package tv.shree.nexus.ui.components

import android.os.SystemClock
import android.view.MotionEvent
import android.webkit.WebView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/**
 * Desktop Windows-Style Virtual Mouse Pointer for ShreeSurf Android TV Browser:
 * - Renders a crisp Windows white Arrow cursor (hotspot at exact tip) and automatically
 *   morphs into a Windows Pointing Hand cursor when hovering over links/buttons/inputs!
 * - Stays completely invisible & passive during touchscreen browsing or when leaving Browser.
 * - Supports Short-OK (click), Hold-OK (native long-press -> Link Context Menu), & Ch± scroll.
 * - Releases focus cleanly at edges so TV remote reaches Sidebar, Address Bar & StreamRadar.
 */
@Composable
fun VirtualCursorOverlay(
    enabled: Boolean,
    cursorSpeed: Float,
    accentColor: Color,
    webView: WebView?,
    allowWebViewFocus: Boolean = true,
    content: @Composable () -> Unit
) {
    var boxSize by remember { mutableStateOf(IntSize(1280, 720)) }
    var cursorX by remember { mutableFloatStateOf(420f) }
    var cursorY by remember { mutableFloatStateOf(280f) }
    var repeatSteps by remember { mutableIntStateOf(0) }
    var lastMoveTime by remember { mutableLongStateOf(0L) }
    var isTouchActive by remember { mutableStateOf(false) }
    var showCursorVisual by remember { mutableStateOf(false) }
    var isHoveringClickable by remember { mutableStateOf(false) }
    var okPressDownTime by remember { mutableLongStateOf(0L) }
    var okLongPressFired by remember { mutableStateOf(false) }
    val latestAllowWebViewFocus by rememberUpdatedState(allowWebViewFocus)

    // Hide pointer and sync WebView focusability safely (never restore WebView focus while an overlay is active)
    LaunchedEffect(enabled, allowWebViewFocus, webView) {
        if (!enabled) {
            showCursorVisual = false
            isHoveringClickable = false
            okPressDownTime = 0L
            okLongPressFired = false
            webView?.let { wv ->
                if (allowWebViewFocus) {
                    wv.isFocusable = true
                    wv.isFocusableInTouchMode = true
                } else {
                    if (wv.hasFocus()) wv.clearFocus()
                    wv.isFocusable = false
                    wv.isFocusableInTouchMode = false
                }
            }
        }
    }

    // Keep native touch keyboard working on phones/tablets whenever TV pointer is hidden and no overlay is active
    LaunchedEffect(showCursorVisual, isTouchActive, allowWebViewFocus, webView) {
        if (allowWebViewFocus && (isTouchActive || !showCursorVisual)) {
            webView?.let { wv ->
                if (!wv.isFocusableInTouchMode) {
                    wv.isFocusable = true
                    wv.isFocusableInTouchMode = true
                }
            }
        }
    }

    // Keep cursor inside viewport when size resolves
    LaunchedEffect(boxSize) {
        if (boxSize.width > 0 && boxSize.height > 0) {
            cursorX = cursorX.coerceIn(24f, (boxSize.width - 24f).coerceAtLeast(24f))
            cursorY = cursorY.coerceIn(24f, (boxSize.height - 24f).coerceAtLeast(24f))
        }
    }

    // Lightweight grid-quantized DOM hit-test: switches Arrow <-> Windows Pointing Hand without spamming JS on rapid D-Pad repeats!
    val hitCellX = (cursorX / 14f).toInt()
    val hitCellY = (cursorY / 14f).toInt()
    LaunchedEffect(enabled, showCursorVisual, hitCellX, hitCellY, webView) {
        if (!enabled || !showCursorVisual || webView == null) {
            isHoveringClickable = false
            return@LaunchedEffect
        }
        delay(160L)
        // Map physical cursor coordinates to CSS viewport pixels using window.innerWidth so Desktop 80% zoom stays aligned
        val viewW = boxSize.width.coerceAtLeast(1)
        val js = """
            (function(){
                try {
                    var scale = (window.innerWidth || $viewW) / $viewW;
                    var cssX = Math.round($cursorX * scale);
                    var cssY = Math.round($cursorY * scale);
                    var el = document.elementFromPoint(cssX, cssY);
                    if (!el) return '0';
                    var cur = el;
                    for (var i = 0; i < 4 && cur; i++) {
                        var tag = (cur.tagName || '').toUpperCase();
                        if (tag === 'A' || tag === 'BUTTON' || tag === 'INPUT' || tag === 'SELECT' || tag === 'TEXTAREA' || tag === 'VIDEO') return '1';
                        var role = cur.getAttribute && cur.getAttribute('role');
                        if (role === 'button' || role === 'link' || role === 'tab') return '1';
                        var style = window.getComputedStyle && window.getComputedStyle(cur);
                        if (style && style.cursor === 'pointer') return '1';
                        cur = cur.parentElement;
                    }
                    return '0';
                } catch(e) { return '0'; }
            })();
        """.trimIndent()
        runCatching {
            webView.evaluateJavascript(js) { res ->
                isHoveringClickable = res?.contains("1") == true
            }
        }
    }

    fun computeStep(): Float {
        val now = SystemClock.uptimeMillis()
        repeatSteps = if (now - lastMoveTime < 220L) (repeatSteps + 1).coerceAtMost(14) else 0
        lastMoveTime = now
        val boost = 1f + (repeatSteps * 0.16f)
        return (cursorSpeed * boost).coerceAtMost(cursorSpeed * 2.8f)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { boxSize = it }
            .pointerInput(webView) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (event.changes.any { it.pressed }) {
                            isTouchActive = true
                            showCursorVisual = false
                            if (latestAllowWebViewFocus) {
                                webView?.let { wv ->
                                    if (!wv.isFocusableInTouchMode) {
                                        wv.isFocusable = true
                                        wv.isFocusableInTouchMode = true
                                    }
                                }
                            }
                        }
                    }
                }
            }
            .onPreviewKeyEvent { event ->
                val isOkKey = event.key == Key.DirectionCenter || event.key == Key.Enter || event.key == Key.NumPadEnter
                if (!enabled) {
                    // Absorb residual held OK repeats/KeyUp after virtual pointer long-press opened a context menu
                    if (isOkKey && TvOkKeyGuard.isClickSuppressed()) {
                        return@onPreviewKeyEvent when (event.type) {
                            KeyEventType.KeyDown -> TvOkKeyGuard.onOkKeyDown(event.nativeKeyEvent.repeatCount)
                            KeyEventType.KeyUp -> {
                                okPressDownTime = 0L
                                okLongPressFired = false
                                TvOkKeyGuard.onOkKeyUp()
                            }
                            else -> false
                        }
                    }
                    return@onPreviewKeyEvent false
                }

                val isNavKey = event.key == Key.DirectionUp ||
                    event.key == Key.DirectionDown ||
                    event.key == Key.DirectionLeft ||
                    event.key == Key.DirectionRight

                if (event.type == KeyEventType.KeyDown && (isNavKey || isOkKey)) {
                    isTouchActive = false
                    if (!showCursorVisual) {
                        showCursorVisual = true
                    }
                }

                if (isOkKey && showCursorVisual) {
                    if (event.type == KeyEventType.KeyDown) {
                        if (TvOkKeyGuard.onOkKeyDown(event.nativeKeyEvent.repeatCount)) {
                            okPressDownTime = 0L
                            okLongPressFired = false
                            return@onPreviewKeyEvent true
                        }
                        val now = SystemClock.uptimeMillis()
                        if (okPressDownTime == 0L) {
                            okPressDownTime = now
                            okLongPressFired = false
                        } else if (!okLongPressFired && (now - okPressDownTime) >= 480L) {
                            okLongPressFired = true
                            TvOkKeyGuard.markLongPressTriggered()
                            simulateLongPress(webView, cursorX, cursorY)
                        }
                        return@onPreviewKeyEvent true
                    } else if (event.type == KeyEventType.KeyUp) {
                        val wasPressedHere = okPressDownTime > 0L
                        val wasLong = okLongPressFired
                        okPressDownTime = 0L
                        okLongPressFired = false
                        if (TvOkKeyGuard.onOkKeyUp()) {
                            return@onPreviewKeyEvent true
                        }
                        if (wasPressedHere && !wasLong && !TvOkKeyGuard.isClickSuppressed()) {
                            simulateTouchClick(webView, cursorX, cursorY)
                        }
                        return@onPreviewKeyEvent true
                    }
                }

                if (event.type == KeyEventType.KeyUp) {
                    repeatSteps = 0
                    return@onPreviewKeyEvent false
                }
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false

                when (event.key) {
                    Key.ChannelUp, Key.PageUp -> {
                        runCatching { webView?.scrollBy(0, -(boxSize.height * 0.65f).toInt().coerceAtLeast(240)) }
                        true
                    }
                    Key.ChannelDown, Key.PageDown -> {
                        runCatching { webView?.scrollBy(0, (boxSize.height * 0.65f).toInt().coerceAtLeast(240)) }
                        true
                    }
                    Key.DirectionUp -> {
                        isTouchActive = false
                        showCursorVisual = true
                        val step = computeStep()
                        if (cursorY <= 10f) {
                            val canScrollUp = runCatching { webView?.canScrollVertically(-1) == true }.getOrDefault(false)
                            if (canScrollUp) {
                                runCatching { webView?.scrollBy(0, -(step * 4).toInt()) }
                                true
                            } else {
                                showCursorVisual = false
                                false
                            }
                        } else {
                            cursorY = (cursorY - step).coerceAtLeast(0f)
                            true
                        }
                    }
                    Key.DirectionDown -> {
                        isTouchActive = false
                        showCursorVisual = true
                        val step = computeStep()
                        if (cursorY >= boxSize.height - 16f) {
                            runCatching { webView?.scrollBy(0, (step * 4).toInt()) }
                        } else {
                            cursorY = (cursorY + step).coerceAtMost(boxSize.height.toFloat())
                        }
                        true
                    }
                    Key.DirectionLeft -> {
                        isTouchActive = false
                        showCursorVisual = true
                        val step = computeStep()
                        if (cursorX <= 8f) {
                            showCursorVisual = false
                            return@onPreviewKeyEvent false
                        }
                        cursorX = (cursorX - step).coerceAtLeast(0f)
                        true
                    }
                    Key.DirectionRight -> {
                        isTouchActive = false
                        showCursorVisual = true
                        val step = computeStep()
                        if (cursorX >= boxSize.width - 10f) {
                            showCursorVisual = false
                            return@onPreviewKeyEvent false
                        }
                        cursorX = (cursorX + step).coerceAtMost(boxSize.width.toFloat())
                        true
                    }
                    else -> false
                }
            }
            .onFocusChanged { state ->
                if (enabled && state.isFocused && !isTouchActive) {
                    webView?.isFocusable = false
                    webView?.isFocusableInTouchMode = false
                    showCursorVisual = true
                } else if (!state.hasFocus) {
                    showCursorVisual = false
                    isHoveringClickable = false
                    okPressDownTime = 0L
                    okLongPressFired = false
                    if (allowWebViewFocus) {
                        webView?.let { wv ->
                            wv.isFocusable = true
                            wv.isFocusableInTouchMode = true
                        }
                    }
                }
            }
            .then(if (enabled) Modifier.focusable() else Modifier)
    ) {
        content()

        if (enabled && showCursorVisual) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                if (isHoveringClickable) {
                    drawWindowsHandPointer(
                        tip = Offset(cursorX, cursorY),
                        accentColor = accentColor
                    )
                } else {
                    drawWindowsArrowPointer(
                        tip = Offset(cursorX, cursorY),
                        accentColor = accentColor
                    )
                }
            }

            Text(
                text = "TV Pointer • OK Click • Hold OK Menu • Ch± Scroll",
                color = Color.White.copy(alpha = 0.92f),
                fontSize = 9.5.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 8.dp, end = 10.dp)
                    .focusProperties { canFocus = false }
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xB8050D0A))
                    .border(0.75.dp, accentColor.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 9.dp, vertical = 4.dp)
            )
        }
    }
}

/**
 * Draws a sharp classic Windows desktop arrow pointer with its click hotspot at exact [tip].
 */
private fun DrawScope.drawWindowsArrowPointer(
    tip: Offset,
    accentColor: Color
) {
    val s = 1.25.dp.toPx()
    val arrowPath = Path().apply {
        moveTo(0f, 0f)
        lineTo(0f, 22f * s)
        lineTo(5.4f * s, 17.2f * s)
        lineTo(9.4f * s, 25.2f * s)
        lineTo(12.6f * s, 23.6f * s)
        lineTo(8.7f * s, 15.8f * s)
        lineTo(15.6f * s, 15.8f * s)
        close()
    }

    val shadowDx = 1.8.dp.toPx()
    val shadowDy = 2.2.dp.toPx()

    // Soft drop shadow for high contrast on both bright & dark webpages
    withTransform({
        translate(left = tip.x + shadowDx, top = tip.y + shadowDy)
    }) {
        drawPath(path = arrowPath, color = Color.Black.copy(alpha = 0.44f), style = Fill)
    }

    // Crisp white arrow fill + dark charcoal Windows border
    withTransform({
        translate(left = tip.x, top = tip.y)
    }) {
        drawPath(path = arrowPath, color = Color.White, style = Fill)
        drawPath(
            path = arrowPath,
            color = Color(0xFF0E141B),
            style = Stroke(width = 1.8.dp.toPx(), join = StrokeJoin.Miter, cap = StrokeCap.Round)
        )
        // Subtle accent glint at tip so it stands out effortlessly from 10 feet on TV
        drawCircle(
            color = accentColor.copy(alpha = 0.85f),
            radius = 1.8.dp.toPx(),
            center = Offset(1.2f * s, 2.2f * s)
        )
    }
}

/**
 * Draws a crisp Windows-style pointing hand cursor when hovering links/buttons, hotspot at index fingertip [tip].
 */
private fun DrawScope.drawWindowsHandPointer(
    tip: Offset,
    accentColor: Color
) {
    val s = 1.15.dp.toPx()
    // Offset so the raised index fingertip sits right at (tip.x, tip.y)
    val originX = tip.x - 7.5f * s
    val originY = tip.y - 1.5f * s

    val handPath = Path().apply {
        // Index finger pointing up
        moveTo(6f * s, 10f * s)
        lineTo(6f * s, 2.4f * s)
        cubicTo(6f * s, 0.8f * s, 9.2f * s, 0.8f * s, 9.2f * s, 2.4f * s)
        lineTo(9.2f * s, 9.5f * s)
        // Middle finger
        cubicTo(9.2f * s, 7.8f * s, 12.2f * s, 7.8f * s, 12.2f * s, 9.6f * s)
        lineTo(12.2f * s, 10.6f * s)
        // Ring finger
        cubicTo(12.2f * s, 8.9f * s, 15.2f * s, 8.9f * s, 15.2f * s, 10.8f * s)
        lineTo(15.2f * s, 11.8f * s)
        // Pinky finger
        cubicTo(15.2f * s, 10.4f * s, 18.0f * s, 10.4f * s, 18.0f * s, 12.3f * s)
        lineTo(18.0f * s, 17.4f * s)
        // Right palm & wrist curve
        cubicTo(18.0f * s, 21.0f * s, 15.2f * s, 23.4f * s, 11.4f * s, 23.4f * s)
        lineTo(7.4f * s, 23.4f * s)
        cubicTo(5.0f * s, 23.4f * s, 3.2f * s, 21.6f * s, 2.0f * s, 19.2f * s)
        // Left thumb
        lineTo(0.4f * s, 15.8f * s)
        cubicTo(-0.4f * s, 14.0f * s, 1.4f * s, 12.4f * s, 3.1f * s, 13.4f * s)
        lineTo(6f * s, 15.4f * s)
        close()
    }

    val shadowDx = 1.8.dp.toPx()
    val shadowDy = 2.2.dp.toPx()

    withTransform({
        translate(left = originX + shadowDx, top = originY + shadowDy)
    }) {
        drawPath(path = handPath, color = Color.Black.copy(alpha = 0.42f), style = Fill)
    }

    withTransform({
        translate(left = originX, top = originY)
    }) {
        drawPath(path = handPath, color = Color.White, style = Fill)
        drawPath(
            path = handPath,
            color = Color(0xFF0E141B),
            style = Stroke(width = 1.7.dp.toPx(), join = StrokeJoin.Round, cap = StrokeCap.Round)
        )
        // Subtle accent highlight at fingertip confirming clickable link target
        drawCircle(
            color = accentColor.copy(alpha = 0.85f),
            radius = 2.0.dp.toPx(),
            center = Offset(7.6f * s, 2.2f * s)
        )
    }
}

// Synthesize a native Android touch DOWN+UP tap at (x, y) safely inside the active WebView
private fun simulateTouchClick(webView: WebView?, x: Float, y: Float) {
    webView ?: return
    runCatching {
        val sx = webView.scaleX.let { if (it > 0.05f) it else 1f }
        val sy = webView.scaleY.let { if (it > 0.05f) it else 1f }
        val localX = x / sx
        val localY = y / sy
        val hitType = webView.hitTestResult.type
        if (hitType == WebView.HitTestResult.EDIT_TEXT_TYPE) {
            webView.isFocusable = true
            webView.isFocusableInTouchMode = true
            webView.requestFocus()
        }
        val downTime = SystemClock.uptimeMillis()
        val downEvent = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, localX, localY, 0)
        val upEvent = MotionEvent.obtain(downTime, downTime + 45, MotionEvent.ACTION_UP, localX, localY, 0)
        try {
            webView.dispatchTouchEvent(downEvent)
            webView.dispatchTouchEvent(upEvent)
        } finally {
            downEvent.recycle()
            upEvent.recycle()
        }
    }
}

// Synthesize a native Android Long-Press at (x, y) safely so WebView opens the Link Context Menu
private fun simulateLongPress(webView: WebView?, x: Float, y: Float) {
    webView ?: return
    runCatching {
        val sx = webView.scaleX.let { if (it > 0.05f) it else 1f }
        val sy = webView.scaleY.let { if (it > 0.05f) it else 1f }
        val localX = x / sx
        val localY = y / sy
        val downTime = SystemClock.uptimeMillis()
        val downEvent = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, localX, localY, 0)
        try {
            webView.dispatchTouchEvent(downEvent)
        } finally {
            downEvent.recycle()
        }
        webView.postDelayed({
            runCatching {
                webView.performLongClick(localX, localY)
                val cancelTime = SystemClock.uptimeMillis()
                val cancelEvent = MotionEvent.obtain(downTime, cancelTime, MotionEvent.ACTION_CANCEL, localX, localY, 0)
                try {
                    webView.dispatchTouchEvent(cancelEvent)
                } finally {
                    cancelEvent.recycle()
                }
            }
        }, 60L)
    }
}
