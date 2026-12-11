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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Smart Hybrid TV Virtual Mouse Cursor:
// - Stays invisible & completely passive during finger/touchscreen browsing (zero interference with scrolling/taps).
// - Appears smoothly as soon as TV D-Pad focuses the WebView area, with acceleration & edge auto-scroll.
// - Supports TV Remote Short-OK (click), Hold-OK (native long-press -> opens Link Context Menu!), and Ch±/Page± scrolling.
// - Releases focus cleanly at left/top/right edges so TV remote reaches Sidebar, Omnibox & StreamRadar naturally.
@Composable
fun VirtualCursorOverlay(
    enabled: Boolean,
    cursorSpeed: Float,
    accentColor: Color,
    webView: WebView?,
    content: @Composable () -> Unit
) {
    var boxSize by remember { mutableStateOf(IntSize(1280, 720)) }
    var cursorX by remember { mutableFloatStateOf(420f) }
    var cursorY by remember { mutableFloatStateOf(280f) }
    var repeatSteps by remember { mutableIntStateOf(0) }
    var lastMoveTime by remember { mutableLongStateOf(0L) }
    var isTouchActive by remember { mutableStateOf(false) }
    var showCursorVisual by remember { mutableStateOf(false) }
    // Track OK key press start timestamp so holding OK on TV remote triggers a native long-press on WebView!
    var okPressDownTime by remember { mutableLongStateOf(0L) }
    var okLongPressFired by remember { mutableStateOf(false) }

    // Keep cursor centered inside viewport when size first resolves
    LaunchedEffect(boxSize) {
        if (boxSize.width > 0 && boxSize.height > 0) {
            cursorX = cursorX.coerceIn(24f, (boxSize.width - 24f).coerceAtLeast(24f))
            cursorY = cursorY.coerceIn(24f, (boxSize.height - 24f).coerceAtLeast(24f))
        }
    }

    // Compute accelerated pointer step when holding down D-Pad directions continuously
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
            // Passively observe touch down (without consuming it!) to hide D-Pad cursor dot on touchscreens
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (event.changes.any { it.pressed }) {
                            isTouchActive = true
                            showCursorVisual = false
                        }
                    }
                }
            }
            .onPreviewKeyEvent { event ->
                if (!enabled) return@onPreviewKeyEvent false

                // Handle TV Remote Short-OK vs Hold-OK (Long-Press for Link Context Menu!)
                val isOkKey = event.key == Key.DirectionCenter || event.key == Key.Enter || event.key == Key.NumPadEnter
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
                        val now = SystemClock.uptimeMillis()
                        if (okPressDownTime == 0L) {
                            okPressDownTime = now
                            okLongPressFired = false
                        } else if (!okLongPressFired && (now - okPressDownTime) >= 480L) {
                            okLongPressFired = true
                            simulateLongPress(webView, cursorX, cursorY)
                        }
                        return@onPreviewKeyEvent true
                    } else if (event.type == KeyEventType.KeyUp) {
                        val wasLong = okLongPressFired
                        okPressDownTime = 0L
                        okLongPressFired = false
                        if (!wasLong) {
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
                        webView?.scrollBy(0, -(boxSize.height * 0.65f).toInt().coerceAtLeast(240))
                        true
                    }
                    Key.ChannelDown, Key.PageDown -> {
                        webView?.scrollBy(0, (boxSize.height * 0.65f).toInt().coerceAtLeast(240))
                        true
                    }
                    Key.DirectionUp -> {
                        isTouchActive = false
                        showCursorVisual = true
                        val step = computeStep()
                        if (cursorY <= 10f) {
                            val canScrollUp = webView?.canScrollVertically(-1) == true
                            if (canScrollUp) {
                                webView?.scrollBy(0, -(step * 4).toInt())
                                true
                            } else {
                                showCursorVisual = false
                                false // Escape focus up to Omnibox / Tabs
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
                            webView?.scrollBy(0, (step * 4).toInt())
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
                            return@onPreviewKeyEvent false // Escape focus to Left Sidebar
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
                            return@onPreviewKeyEvent false // Escape focus to Right StreamRadar
                        }
                        cursorX = (cursorX + step).coerceAtMost(boxSize.width.toFloat())
                        true
                    }
                    else -> false
                }
            }
            .onFocusChanged { state ->
                if (enabled && state.isFocused) {
                    webView?.isFocusable = false
                    webView?.isFocusableInTouchMode = false
                    if (!isTouchActive) {
                        showCursorVisual = true
                    }
                } else if (!state.hasFocus) {
                    showCursorVisual = false
                    okPressDownTime = 0L
                    okLongPressFired = false
                }
            }
            .then(if (enabled) Modifier.focusable() else Modifier)
    ) {
        content()

        if (enabled && showCursorVisual) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val center = Offset(cursorX, cursorY)
                drawCircle(
                    color = Color.Black.copy(alpha = 0.35f),
                    radius = 22f,
                    center = center + Offset(1.5f, 2f)
                )
                drawCircle(
                    color = accentColor.copy(alpha = 0.28f),
                    radius = 20f,
                    center = center
                )
                drawCircle(
                    color = accentColor.copy(alpha = 0.94f),
                    radius = 9.5f,
                    center = center
                )
                drawCircle(
                    color = Color.White,
                    radius = 10.5f,
                    center = center,
                    style = Stroke(width = 2.4f)
                )
            }

            Text(
                text = "TV Mouse • OK Click • Hold OK Menu • Ch± Scroll",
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

// Synthesize a native Android touch DOWN+UP tap at (x, y) inside the active WebView
private fun simulateTouchClick(webView: WebView?, x: Float, y: Float) {
    webView ?: return
    val hitType = runCatching { webView.hitTestResult.type }.getOrDefault(WebView.HitTestResult.UNKNOWN_TYPE)
    if (hitType == WebView.HitTestResult.EDIT_TEXT_TYPE) {
        webView.isFocusable = true
        webView.isFocusableInTouchMode = true
        webView.requestFocus()
    }
    val downTime = SystemClock.uptimeMillis()
    val downEvent = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, x, y, 0)
    val upEvent = MotionEvent.obtain(downTime, downTime + 45, MotionEvent.ACTION_UP, x, y, 0)
    webView.dispatchTouchEvent(downEvent)
    webView.dispatchTouchEvent(upEvent)
    downEvent.recycle()
    upEvent.recycle()
}

// Synthesize a native Android Long-Press at (x, y) so WebView's OnLongClickListener opens the Link Context Menu!
private fun simulateLongPress(webView: WebView?, x: Float, y: Float) {
    webView ?: return
    val downTime = SystemClock.uptimeMillis()
    val downEvent = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, x, y, 0)
    webView.dispatchTouchEvent(downEvent)
    downEvent.recycle()
    webView.postDelayed({
        runCatching {
            webView.performLongClick(x, y)
            val cancelTime = SystemClock.uptimeMillis()
            val cancelEvent = MotionEvent.obtain(downTime, cancelTime, MotionEvent.ACTION_CANCEL, x, y, 0)
            webView.dispatchTouchEvent(cancelEvent)
            cancelEvent.recycle()
        }
    }, 60L)
}
