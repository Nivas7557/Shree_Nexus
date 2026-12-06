package tv.shree.nexus.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

@Composable
fun VectorIcon(type: String, tint: Color, modifier: Modifier = Modifier.size(24.dp)) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = w * 0.09f)

        when (type) {
            "VIDEO" -> {
                drawCircle(tint, radius = w * 0.42f, style = stroke)
                val path = Path().apply {
                    moveTo(w * 0.42f, h * 0.32f)
                    lineTo(w * 0.68f, h * 0.50f)
                    lineTo(w * 0.42f, h * 0.68f)
                    close()
                }
                drawPath(path, tint)
            }
            "FILES" -> {
                drawRect(tint, topLeft = Offset(w * 0.15f, h * 0.28f), size = Size(w * 0.7f, h * 0.52f), style = stroke)
                drawLine(tint, Offset(w * 0.15f, h * 0.28f), Offset(w * 0.45f, h * 0.28f), strokeWidth = w * 0.12f)
            }
            "BROWSER" -> {
                drawCircle(tint, radius = w * 0.42f, style = stroke)
                drawLine(tint, Offset(w * 0.08f, h * 0.5f), Offset(w * 0.92f, h * 0.5f), strokeWidth = w * 0.07f)
                drawOval(tint, topLeft = Offset(w * 0.30f, h * 0.08f), size = Size(w * 0.40f, h * 0.84f), style = stroke)
            }
            "SETTINGS" -> {
                drawCircle(tint, radius = w * 0.35f, style = stroke)
                drawCircle(tint, radius = w * 0.12f)
            }
            "SHIELD" -> {
                val path = Path().apply {
                    moveTo(w * 0.5f, h * 0.12f)
                    lineTo(w * 0.84f, h * 0.28f)
                    lineTo(w * 0.76f, h * 0.70f)
                    lineTo(w * 0.5f, h * 0.88f)
                    lineTo(w * 0.24f, h * 0.70f)
                    lineTo(w * 0.16f, h * 0.28f)
                    close()
                }
                drawPath(path, tint, style = stroke)
            }
            "BLOCK" -> {
                drawCircle(tint, radius = w * 0.40f, style = stroke)
                drawLine(tint, Offset(w * 0.22f, h * 0.22f), Offset(w * 0.78f, h * 0.78f), strokeWidth = w * 0.09f)
            }
            "CURSOR" -> {
                val path = Path().apply {
                    moveTo(w * 0.25f, h * 0.18f)
                    lineTo(w * 0.25f, h * 0.78f)
                    lineTo(w * 0.45f, h * 0.62f)
                    lineTo(w * 0.72f, h * 0.62f)
                    close()
                }
                drawPath(path, tint)
            }
        }
    }
}
