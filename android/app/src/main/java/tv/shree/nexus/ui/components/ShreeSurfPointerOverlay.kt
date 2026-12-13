package tv.shree.nexus.ui.components

import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.webkit.WebView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.delay

/**
 * Clean ShreeSurf TV Pointer & Touch Input Layer:
 * - Keeps Android WebView non-focusable during TV Virtual Pointer mode so Chromium NEVER hijacks D-Pad keys.
 * - Unlocks WebView focus transiently ONLY when clicking an HTML input field (EDIT_TEXT_TYPE) or when
 *   virtual cursor mode is explicitly switched OFF.
 * - Provides deterministic edge exits (top -> toolbar, right -> StreamRadar dock, left -> sidebar).
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun ShreeSurfPointerOverlay(
    enabled: Boolean,
    cursorSpeed: Float,
    accentColor: Color,
    webView: WebView?,
    allowWebViewFocus: Boolean,
    focusRequester: FocusRequester,
    onExitTop: () -> Unit,
    onExitRight: () -> Unit,
    onExitLeft: () -> Unit,
    onLongPressAt: (x: Float, y: Float) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    var boxSize by remember { mutableStateOf(IntSize.Zero) }
    var cursorX by remember { mutableFloatStateOf(420f) }
    var cursorY by remember { mutableFloatStateOf(240f) }
    var hasOverlayFocus by remember { mutableStateOf(false) }
    var activeInputFocusLock by remember { mutableStateOf(false) }
    var heldDirectionKey by remember { mutableStateOf<Key?>(null) }
    var isHoldingOk by remember { mutableStateOf(false) }
    var longPressTriggered by remember { mutableStateOf(false) }

    LaunchedEffect(boxSize) {
        if (boxSize.width > 0 && boxSize.height > 0) {
            cursorX = cursorX.coerceIn(0f, (boxSize.width - 1).toFloat())
            cursorY = cursorY.coerceIn(0f, (boxSize.height - 1).toFloat())
        }
    }

    // Strict WebView focus discipline: never allow Chromium to capture D-Pad while virtual cursor owns viewport
    LaunchedEffect(webView, enabled, allowWebViewFocus, hasOverlayFocus, activeInputFocusLock) {
        val wv = webView ?: return@LaunchedEffect
        val shouldWvFocus = when {
            !allowWebViewFocus -> false
            !enabled -> true
            activeInputFocusLock && !hasOverlayFocus -> true
            else -> false
        }
        if (!shouldWvFocus && wv.hasFocus()) {
            wv.clearFocus()
        }
        if (wv.isFocusable != shouldWvFocus) wv.isFocusable = shouldWvFocus
        if (wv.isFocusableInTouchMode != shouldWvFocus) wv.isFocusableInTouchMode = shouldWvFocus
    }

    // Smooth continuous D-Pad pointer gliding + edge exit check
    LaunchedEffect(heldDirectionKey, enabled, hasOverlayFocus, cursorSpeed) {
        val activeKey = heldDirectionKey ?: return@LaunchedEffect
        if (!enabled || !hasOverlayFocus) return@LaunchedEffect
        var step = cursorSpeed.coerceIn(10f, 38f)
        while (heldDirectionKey == activeKey && enabled && hasOverlayFocus) {
            delay(16L)
            val w = boxSize.width.toFloat().coerceAtLeast(100f)
            val h = boxSize.height.toFloat().coerceAtLeast(100f)
            when (activeKey) {
                Key.DirectionUp -> {
                    if (cursorY <= 8f) {
                        heldDirectionKey = null
                        onExitTop()
                        break
                    }
                    cursorY = (cursorY - step).coerceAtLeast(0f)
                    if (cursorY <= 2f) webView?.scrollBy(0, -(step * 3.0f).toInt())
                }
                Key.DirectionDown -> {
                    cursorY = (cursorY + step).coerceAtMost(h - 1f)
                    if (cursorY >= h - 4f) webView?.scrollBy(0, (step * 3.0f).toInt())
                }
                Key.DirectionLeft -> {
                    if (cursorX <= 8f) {
                        heldDirectionKey = null
                        onExitLeft()
                        break
                    }
                    cursorX = (cursorX - step).coerceAtLeast(0f)
                }
                Key.DirectionRight -> {
                    if (cursorX >= w - 10f) {
                        heldDirectionKey = null
                        onExitRight()
                        break
                    }
                    cursorX = (cursorX + step).coerceAtMost(w - 1f)
                }
            }
            step = (step + 1.1f).coerceAtMost(42f)
        }
    }

    LaunchedEffect(isHoldingOk, enabled, hasOverlayFocus) {
        if (!isHoldingOk || !enabled || !hasOverlayFocus) return@LaunchedEffect
        delay(540L)
        if (isHoldingOk && !longPressTriggered) {
            longPressTriggered = true
            TvOkKeyGuard.markLongPressTriggered()
            onLongPressAt(cursorX, cursorY)
        }
    }

    fun dispatchWebTap(x: Float, y: Float) {
        val wv = webView ?: return
        activeInputFocusLock = false
        val downTime = SystemClock.uptimeMillis()
        val downEvent = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, x, y, 0).apply {
            source = InputDevice.SOURCE_TOUCHSCREEN
        }
        val upEvent = MotionEvent.obtain(downTime, downTime + 45L, MotionEvent.ACTION_UP, x, y, 0).apply {
            source = InputDevice.SOURCE_TOUCHSCREEN
        }
        wv.dispatchTouchEvent(downEvent)
        wv.dispatchTouchEvent(upEvent)
        downEvent.recycle()
        upEvent.recycle()

        wv.postDelayed({
            runCatching {
                if (wv.hitTestResult?.type == WebView.HitTestResult.EDIT_TEXT_TYPE) {
                    activeInputFocusLock = true
                    wv.isFocusable = true
                    wv.isFocusableInTouchMode = true
                    wv.requestFocus()
                }
            }
        }, 80L)
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { boxSize = it }
            .pointerInteropFilter { ev ->
                if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
                    cursorX = ev.x
                    cursorY = ev.y
                    heldDirectionKey = null
                    isHoldingOk = false
                    if (webView != null) {
                        webView.postDelayed({
                            runCatching {
                                if (webView.hitTestResult?.type == WebView.HitTestResult.EDIT_TEXT_TYPE) {
                                    activeInputFocusLock = true
                                    webView.isFocusable = true
                                    webView.isFocusableInTouchMode = true
                                    webView.requestFocus()
                                }
                            }
                        }, 80L)
                    }
                }
                false
            }
            .focusRequester(focusRequester)
            .onFocusChanged { state ->
                hasOverlayFocus = state.hasFocus
                if (!state.hasFocus) {
                    heldDirectionKey = null
                    isHoldingOk = false
                    longPressTriggered = false
                } else {
                    activeInputFocusLock = false
                }
            }
            .focusable(enabled = enabled && allowWebViewFocus)
            .onPreviewKeyEvent { ev ->
                if (!enabled || !allowWebViewFocus) return@onPreviewKeyEvent false
                val w = boxSize.width.toFloat().coerceAtLeast(100f)
                val h = boxSize.height.toFloat().coerceAtLeast(100f)

                if (ev.key == Key.DirectionCenter || ev.key == Key.Enter || ev.key == Key.NumPadEnter) {
                    return@onPreviewKeyEvent when (ev.type) {
                        KeyEventType.KeyDown -> {
                            val repeat = ev.nativeKeyEvent.repeatCount
                            if (TvOkKeyGuard.onOkKeyDown(repeat)) {
                                isHoldingOk = false
                                longPressTriggered = false
                                return@onPreviewKeyEvent true
                            }
                            if (repeat == 0 && !isHoldingOk) {
                                isHoldingOk = true
                                longPressTriggered = false
                            }
                            true
                        }
                        KeyEventType.KeyUp -> {
                            val wasLongPress = longPressTriggered
                            isHoldingOk = false
                            longPressTriggered = false
                            if (TvOkKeyGuard.onOkKeyUp()) {
                                return@onPreviewKeyEvent true
                            }
                            if (!wasLongPress && !TvOkKeyGuard.isClickSuppressed()) {
                                dispatchWebTap(cursorX, cursorY)
                            }
                            true
                        }
                        else -> false
                    }
                }

                if (ev.key == Key.PageDown || ev.key == Key.ChannelDown) {
                    if (ev.type == KeyEventType.KeyDown) webView?.scrollBy(0, (h * 0.65f).toInt())
                    return@onPreviewKeyEvent true
                }
                if (ev.key == Key.PageUp || ev.key == Key.ChannelUp) {
                    if (ev.type == KeyEventType.KeyDown) webView?.scrollBy(0, -(h * 0.65f).toInt())
                    return@onPreviewKeyEvent true
                }

                if (ev.key == Key.DirectionUp || ev.key == Key.DirectionDown ||
                    ev.key == Key.DirectionLeft || ev.key == Key.DirectionRight
                ) {
                    if (ev.type == KeyEventType.KeyDown) {
                        heldDirectionKey = ev.key
                        val step = cursorSpeed.coerceIn(10f, 38f)
                        when (ev.key) {
                            Key.DirectionUp -> {
                                if (cursorY <= 8f) {
                                    heldDirectionKey = null
                                    onExitTop()
                                    return@onPreviewKeyEvent true
                                }
                                cursorY = (cursorY - step).coerceAtLeast(0f)
                                if (cursorY <= 2f) webView?.scrollBy(0, -(step * 2.5f).toInt())
                            }
                            Key.DirectionDown -> {
                                cursorY = (cursorY + step).coerceAtMost(h - 1f)
                                if (cursorY >= h - 4f) webView?.scrollBy(0, (step * 2.5f).toInt())
                            }
                            Key.DirectionLeft -> {
                                if (cursorX <= 8f) {
                                    heldDirectionKey = null
                                    onExitLeft()
                                    return@onPreviewKeyEvent true
                                }
                                cursorX = (cursorX - step).coerceAtLeast(0f)
                            }
                            Key.DirectionRight -> {
                                if (cursorX >= w - 10f) {
                                    heldDirectionKey = null
                                    onExitRight()
                                    return@onPreviewKeyEvent true
                                }
                                cursorX = (cursorX + step).coerceAtMost(w - 1f)
                            }
                        }
                        return@onPreviewKeyEvent true
                    } else if (ev.type == KeyEventType.KeyUp) {
                        if (heldDirectionKey == ev.key) heldDirectionKey = null
                        return@onPreviewKeyEvent true
                    }
                }
                false
            }
    ) {
        content()

        if (enabled && hasOverlayFocus && boxSize.width > 0 && boxSize.height > 0) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val x = cursorX.coerceIn(0f, size.width)
                val y = cursorY.coerceIn(0f, size.height)
                val pointerPath = Path().apply {
                    moveTo(x, y)
                    lineTo(x + 22f, y + 14f)
                    lineTo(x + 12f, y + 17f)
                    lineTo(x + 17f, y + 27f)
                    lineTo(x + 12f, y + 29f)
                    lineTo(x + 7f, y + 19f)
                    lineTo(x, y + 25f)
                    close()
                }
                drawCircle(
                    color = accentColor.copy(alpha = 0.28f),
                    radius = 20f,
                    center = Offset(x + 4f, y + 6f)
                )
                drawPath(
                    path = pointerPath,
                    color = Color.Black.copy(alpha = 0.78f),
                    style = Stroke(width = 4.5f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
                drawPath(
                    path = pointerPath,
                    color = Color.White
                )
                drawCircle(
                    color = accentColor,
                    radius = 3.5f,
                    center = Offset(x + 1f, y + 1f)
                )
            }
        }
    }
}
