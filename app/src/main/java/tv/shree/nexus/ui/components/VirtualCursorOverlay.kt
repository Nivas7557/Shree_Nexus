package tv.shree.nexus.ui.components

import android.os.SystemClock
import android.view.MotionEvent
import android.webkit.WebView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize

// Smart Hybrid TV Virtual Mouse Cursor:
// - Stays invisible & completely passive during finger/touchscreen browsing (zero interference with scrolling/taps).
// - Appears smoothly on D-Pad arrow input with acceleration & edge auto-scroll for TV remotes.
// - Releases focus cleanly at left/top/right edges so TV remote reaches Sidebar, Omnibox & StreamRadar easily.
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
    // Only draw the cursor pointer after D-Pad activity; hide immediately when user touches the screen
    var showCursorVisual by remember { mutableStateOf(false) }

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
                            showCursorVisual = false
                        }
                    }
                }
            }
            .onPreviewKeyEvent { event ->
                if (!enabled) return@onPreviewKeyEvent false
                if (event.type == KeyEventType.KeyUp) {
                    repeatSteps = 0
                    return@onPreviewKeyEvent false
                }
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false

                when (event.key) {
                    Key.DirectionUp -> {
                        showCursorVisual = true
                        val step = computeStep()
                        if (cursorY <= 8f) {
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
                        showCursorVisual = true
                        val step = computeStep()
                        if (cursorX <= 6f) {
                            showCursorVisual = false
                            return@onPreviewKeyEvent false // Escape focus to Left Sidebar
                        }
                        cursorX = (cursorX - step).coerceAtLeast(0f)
                        true
                    }
                    Key.DirectionRight -> {
                        showCursorVisual = true
                        val step = computeStep()
                        if (cursorX >= boxSize.width - 8f) {
                            showCursorVisual = false
                            return@onPreviewKeyEvent false // Escape focus to Right StreamRadar
                        }
                        cursorX = (cursorX + step).coerceAtMost(boxSize.width.toFloat())
                        true
                    }
                    Key.DirectionCenter, Key.Enter -> {
                        if (showCursorVisual) {
                            simulateTouchClick(webView, cursorX, cursorY)
                            true
                        } else {
                            false
                        }
                    }
                    else -> false
                }
            }
            .then(if (enabled) Modifier.focusable() else Modifier)
    ) {
        content()

        if (enabled && showCursorVisual) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val center = Offset(cursorX, cursorY)
                drawCircle(
                    color = accentColor.copy(alpha = 0.24f),
                    radius = 20f,
                    center = center
                )
                drawCircle(
                    color = accentColor.copy(alpha = 0.92f),
                    radius = 10f,
                    center = center
                )
                drawCircle(
                    color = Color.White,
                    radius = 11f,
                    center = center,
                    style = Stroke(width = 2.2f)
                )
            }
        }
    }
}

// Synthesize a native Android touch DOWN+UP tap at (x, y) inside the active WebView
private fun simulateTouchClick(webView: WebView?, x: Float, y: Float) {
    webView ?: return
    val downTime = SystemClock.uptimeMillis()
    val downEvent = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, x, y, 0)
    val upEvent = MotionEvent.obtain(downTime, downTime + 45, MotionEvent.ACTION_UP, x, y, 0)
    webView.dispatchTouchEvent(downEvent)
    webView.dispatchTouchEvent(upEvent)
    downEvent.recycle()
    upEvent.recycle()
}
