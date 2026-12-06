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

@Composable
fun VirtualCursorOverlay(
    enabled: Boolean,
    cursorSpeed: Float,
    accentColor: Color,
    webView: WebView?,
    content: @Composable () -> Unit
) {
    var boxSize by remember { mutableStateOf(IntSize(1280, 720)) }
    var cursorX by remember { mutableFloatStateOf(400f) }
    var cursorY by remember { mutableFloatStateOf(300f) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { boxSize = it }
            .onPreviewKeyEvent { event ->
                if (!enabled || event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (event.key) {
                    Key.DirectionUp -> {
                        if (cursorY <= 15f) webView?.scrollBy(0, -80)
                        else cursorY = (cursorY - cursorSpeed).coerceAtLeast(0f)
                        true
                    }
                    Key.DirectionDown -> {
                        if (cursorY >= boxSize.height - 15f) webView?.scrollBy(0, 80)
                        else cursorY = (cursorY + cursorSpeed).coerceAtMost(boxSize.height.toFloat())
                        true
                    }
                    Key.DirectionLeft -> {
                        if (cursorX <= 5f) return@onPreviewKeyEvent false
                        cursorX = (cursorX - cursorSpeed).coerceAtLeast(0f)
                        true
                    }
                    Key.DirectionRight -> {
                        cursorX = (cursorX + cursorSpeed).coerceAtMost(boxSize.width.toFloat())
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
                drawCircle(
                    color = accentColor.copy(alpha = 0.85f),
                    radius = 12f,
                    center = Offset(cursorX, cursorY)
                )
                drawCircle(
                    color = Color.Black,
                    radius = 13f,
                    center = Offset(cursorX, cursorY),
                    style = Stroke(width = 2f)
                )
            }
        }
    }
}

private fun simulateTouchClick(webView: WebView?, x: Float, y: Float) {
    webView ?: return
    val downTime = SystemClock.uptimeMillis()
    val downEvent = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, x, y, 0)
    val upEvent = MotionEvent.obtain(downTime, downTime + 50, MotionEvent.ACTION_UP, x, y, 0)
    webView.dispatchTouchEvent(downEvent)
    webView.dispatchTouchEvent(upEvent)
    downEvent.recycle()
    upEvent.recycle()
}
