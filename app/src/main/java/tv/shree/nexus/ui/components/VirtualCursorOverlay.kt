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
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize

/**
 * Accelerated TV Virtual Mouse Cursor:
 * - Hold D-Pad to smoothly accelerate across large 1080p/4K TV screens.
 * - Auto-scrolls WebView cleanly when reaching top/bottom edges.
 * - Releases focus cleanly at left/top edges so TV remote can reach Sidebar & Omnibox effortlessly.
 */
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
            .onPreviewKeyEvent { event ->
                if (!enabled) return@onPreviewKeyEvent false
                if (event.type == KeyEventType.KeyUp) {
                    repeatSteps = 0
                    return@onPreviewKeyEvent false
                }
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false

                when (event.key) {
                    Key.DirectionUp -> {
                        val step = computeStep()
                        if (cursorY <= 8f) {
                            val canScrollUp = webView?.canScrollVertically(-1) == true
                            if (canScrollUp) {
                                webView?.scrollBy(0, -(step * 4).toInt())
                                true
                            } else {
                                // Let focus escape up to URL bar / Tabs
                                false
                            }
                        } else {
                            cursorY = (cursorY - step).coerceAtLeast(0f)
                            true
                        }
                    }
                    Key.DirectionDown -> {
                        val step = computeStep()
                        if (cursorY >= boxSize.height - 16f) {
                            webView?.scrollBy(0, (step * 4).toInt())
                        } else {
                            cursorY = (cursorY + step).coerceAtMost(boxSize.height.toFloat())
                        }
                        true
                    }
                    Key.DirectionLeft -> {
                        val step = computeStep()
                        if (cursorX <= 6f) return@onPreviewKeyEvent false // Escape to Left Sidebar
                        cursorX = (cursorX - step).coerceAtLeast(0f)
                        true
                    }
                    Key.DirectionRight -> {
                        val step = computeStep()
                        if (cursorX >= boxSize.width - 8f) return@onPreviewKeyEvent false // Escape to Right Sniffer
                        cursorX = (cursorX + step).coerceAtMost(boxSize.width.toFloat())
                        true
                    }
                    Key.DirectionCenter, Key.Enter -> {
                        simulateTouchClick(webView, cursorX, cursorY)
                        true
                    }
                    else -> false
                }
            }
            .focusable()
    ) {
        content()

        if (enabled) {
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

// Synthesize a native Android touch DOWN+UP tap at (x, y) inside the WebView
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
