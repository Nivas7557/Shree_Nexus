package tv.shree.nexus.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

/**
 * Lightweight pure-Compose Canvas vector icons (zero external icon-font APK bloat).
 */
@Composable
fun VectorIcon(type: String, tint: Color, modifier: Modifier = Modifier.size(22.dp)) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val sw = (w * 0.09f).coerceAtLeast(1.8f)
        val stroke = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)

        when (type) {
            "VIDEO" -> {
                drawCircle(tint, radius = w * 0.42f, style = stroke)
                val path = Path().apply {
                    moveTo(w * 0.41f, h * 0.30f)
                    lineTo(w * 0.70f, h * 0.50f)
                    lineTo(w * 0.41f, h * 0.70f)
                    close()
                }
                drawPath(path, tint)
            }
            "FILES", "FOLDER" -> {
                val path = Path().apply {
                    moveTo(w * 0.12f, h * 0.25f)
                    lineTo(w * 0.42f, h * 0.25f)
                    lineTo(w * 0.50f, h * 0.35f)
                    lineTo(w * 0.88f, h * 0.35f)
                    lineTo(w * 0.88f, h * 0.80f)
                    lineTo(w * 0.12f, h * 0.80f)
                    close()
                }
                drawPath(path, tint, style = stroke)
            }
            "BROWSER" -> {
                drawCircle(tint, radius = w * 0.42f, style = stroke)
                drawLine(tint, Offset(w * 0.08f, h * 0.5f), Offset(w * 0.92f, h * 0.5f), strokeWidth = sw * 0.85f)
                drawOval(tint, topLeft = Offset(w * 0.30f, h * 0.08f), size = Size(w * 0.40f, h * 0.84f), style = stroke)
            }
            "SETTINGS" -> {
                drawCircle(tint, radius = w * 0.34f, style = stroke)
                drawCircle(tint, radius = w * 0.13f)
                drawLine(tint, Offset(w * 0.5f, h * 0.05f), Offset(w * 0.5f, h * 0.17f), strokeWidth = sw)
                drawLine(tint, Offset(w * 0.5f, h * 0.83f), Offset(w * 0.5f, h * 0.95f), strokeWidth = sw)
                drawLine(tint, Offset(w * 0.05f, h * 0.5f), Offset(w * 0.17f, h * 0.5f), strokeWidth = sw)
                drawLine(tint, Offset(w * 0.83f, h * 0.5f), Offset(w * 0.95f, h * 0.5f), strokeWidth = sw)
            }
            "STREAM" -> {
                drawCircle(tint, radius = w * 0.12f)
                drawArc(tint, -45f, 90f, false, Offset(w * 0.26f, h * 0.26f), Size(w * 0.48f, h * 0.48f), style = stroke)
                drawArc(tint, 135f, 90f, false, Offset(w * 0.26f, h * 0.26f), Size(w * 0.48f, h * 0.48f), style = stroke)
                drawArc(tint, -45f, 90f, false, Offset(w * 0.10f, h * 0.10f), Size(w * 0.80f, h * 0.80f), style = stroke)
                drawArc(tint, 135f, 90f, false, Offset(w * 0.10f, h * 0.10f), Size(w * 0.80f, h * 0.80f), style = stroke)
            }
            "HISTORY" -> {
                drawCircle(tint, radius = w * 0.40f, style = stroke)
                drawLine(tint, Offset(w * 0.50f, h * 0.28f), Offset(w * 0.50f, h * 0.52f), strokeWidth = sw)
                drawLine(tint, Offset(w * 0.50f, h * 0.52f), Offset(w * 0.68f, h * 0.62f), strokeWidth = sw)
            }
            "CAST" -> {
                drawRoundRect(tint, Offset(w * 0.12f, h * 0.18f), Size(w * 0.76f, h * 0.56f), CornerRadius(w * 0.08f), style = stroke)
                drawLine(tint, Offset(w * 0.34f, h * 0.84f), Offset(w * 0.66f, h * 0.84f), strokeWidth = sw)
                drawCircle(tint, radius = w * 0.07f, center = Offset(w * 0.26f, h * 0.60f))
            }
            "SHIELD" -> {
                val path = Path().apply {
                    moveTo(w * 0.5f, h * 0.10f)
                    lineTo(w * 0.84f, h * 0.24f)
                    lineTo(w * 0.78f, h * 0.66f)
                    lineTo(w * 0.5f, h * 0.90f)
                    lineTo(w * 0.22f, h * 0.66f)
                    lineTo(w * 0.16f, h * 0.24f)
                    close()
                }
                drawPath(path, tint, style = stroke)
            }
            "CURSOR" -> {
                val path = Path().apply {
                    moveTo(w * 0.24f, h * 0.14f)
                    lineTo(w * 0.24f, h * 0.82f)
                    lineTo(w * 0.44f, h * 0.62f)
                    lineTo(w * 0.76f, h * 0.62f)
                    close()
                }
                drawPath(path, tint)
            }
            "PLAY" -> {
                val path = Path().apply {
                    moveTo(w * 0.28f, h * 0.18f)
                    lineTo(w * 0.82f, h * 0.50f)
                    lineTo(w * 0.28f, h * 0.82f)
                    close()
                }
                drawPath(path, tint)
            }
            "PAUSE" -> {
                drawRoundRect(tint, Offset(w * 0.24f, h * 0.20f), Size(w * 0.18f, h * 0.60f), CornerRadius(w * 0.05f))
                drawRoundRect(tint, Offset(w * 0.58f, h * 0.20f), Size(w * 0.18f, h * 0.60f), CornerRadius(w * 0.05f))
            }
            "STOP" -> {
                drawRoundRect(tint, Offset(w * 0.22f, h * 0.22f), Size(w * 0.56f, h * 0.56f), CornerRadius(w * 0.08f))
            }
            "BACK" -> {
                val path = Path().apply {
                    moveTo(w * 0.66f, h * 0.20f)
                    lineTo(w * 0.30f, h * 0.50f)
                    lineTo(w * 0.66f, h * 0.80f)
                }
                drawPath(path, tint, style = stroke)
            }
            "FORWARD" -> {
                val path = Path().apply {
                    moveTo(w * 0.34f, h * 0.20f)
                    lineTo(w * 0.70f, h * 0.50f)
                    lineTo(w * 0.34f, h * 0.80f)
                }
                drawPath(path, tint, style = stroke)
            }
            "REFRESH" -> {
                drawArc(tint, -40f, 290f, false, Offset(w * 0.16f, h * 0.16f), Size(w * 0.68f, h * 0.68f), style = stroke)
                val arrow = Path().apply {
                    moveTo(w * 0.70f, h * 0.16f)
                    lineTo(w * 0.86f, h * 0.32f)
                    lineTo(w * 0.62f, h * 0.34f)
                    close()
                }
                drawPath(arrow, tint)
            }
            "FULLSCREEN" -> {
                val p = Path().apply {
                    moveTo(w * 0.14f, h * 0.36f); lineTo(w * 0.14f, h * 0.14f); lineTo(w * 0.36f, h * 0.14f)
                    moveTo(w * 0.64f, h * 0.14f); lineTo(w * 0.86f, h * 0.14f); lineTo(w * 0.86f, h * 0.36f)
                    moveTo(w * 0.86f, h * 0.64f); lineTo(w * 0.86f, h * 0.86f); lineTo(w * 0.64f, h * 0.86f)
                    moveTo(w * 0.36f, h * 0.86f); lineTo(w * 0.14f, h * 0.86f); lineTo(w * 0.14f, h * 0.64f)
                }
                drawPath(p, tint, style = stroke)
            }
            "EXIT_FULLSCREEN" -> {
                val p = Path().apply {
                    moveTo(w * 0.36f, h * 0.14f); lineTo(w * 0.36f, h * 0.36f); lineTo(w * 0.14f, h * 0.36f)
                    moveTo(w * 0.64f, h * 0.14f); lineTo(w * 0.64f, h * 0.36f); lineTo(w * 0.86f, h * 0.36f)
                    moveTo(w * 0.86f, h * 0.64f); lineTo(w * 0.64f, h * 0.64f); lineTo(w * 0.64f, h * 0.86f)
                    moveTo(w * 0.14f, h * 0.64f); lineTo(w * 0.36f, h * 0.64f); lineTo(w * 0.36f, h * 0.86f)
                }
                drawPath(p, tint, style = stroke)
            }
            "BOOKMARK" -> {
                val p = Path().apply {
                    moveTo(w * 0.24f, h * 0.14f)
                    lineTo(w * 0.76f, h * 0.14f)
                    lineTo(w * 0.76f, h * 0.86f)
                    lineTo(w * 0.50f, h * 0.66f)
                    lineTo(w * 0.24f, h * 0.86f)
                    close()
                }
                drawPath(p, tint, style = stroke)
            }
            "DOWNLOAD" -> {
                drawLine(tint, Offset(w * 0.50f, h * 0.16f), Offset(w * 0.50f, h * 0.66f), strokeWidth = sw)
                val arrow = Path().apply {
                    moveTo(w * 0.28f, h * 0.48f)
                    lineTo(w * 0.50f, h * 0.70f)
                    lineTo(w * 0.72f, h * 0.48f)
                }
                drawPath(arrow, tint, style = stroke)
                drawLine(tint, Offset(w * 0.20f, h * 0.84f), Offset(w * 0.80f, h * 0.84f), strokeWidth = sw)
            }
            "TRASH" -> {
                drawLine(tint, Offset(w * 0.18f, h * 0.26f), Offset(w * 0.82f, h * 0.26f), strokeWidth = sw)
                drawRoundRect(tint, Offset(w * 0.26f, h * 0.26f), Size(w * 0.48f, h * 0.58f), CornerRadius(w * 0.06f), style = stroke)
                drawLine(tint, Offset(w * 0.40f, h * 0.16f), Offset(w * 0.60f, h * 0.16f), strokeWidth = sw)
            }
            "APK" -> {
                drawRoundRect(tint, Offset(w * 0.18f, h * 0.22f), Size(w * 0.64f, h * 0.60f), CornerRadius(w * 0.10f), style = stroke)
                drawLine(tint, Offset(w * 0.18f, h * 0.44f), Offset(w * 0.82f, h * 0.44f), strokeWidth = sw * 0.8f)
                drawLine(tint, Offset(w * 0.50f, h * 0.22f), Offset(w * 0.50f, h * 0.44f), strokeWidth = sw * 0.8f)
            }
            "USB" -> {
                drawRoundRect(tint, Offset(w * 0.30f, h * 0.34f), Size(w * 0.40f, h * 0.50f), CornerRadius(w * 0.08f), style = stroke)
                drawRect(tint, Offset(w * 0.38f, h * 0.14f), Size(w * 0.24f, h * 0.20f), style = stroke)
            }
            "CLOSE" -> {
                drawLine(tint, Offset(w * 0.24f, h * 0.24f), Offset(w * 0.76f, h * 0.76f), strokeWidth = sw)
                drawLine(tint, Offset(w * 0.76f, h * 0.24f), Offset(w * 0.24f, h * 0.76f), strokeWidth = sw)
            }
            "PLUS" -> {
                drawLine(tint, Offset(w * 0.50f, h * 0.20f), Offset(w * 0.50f, h * 0.80f), strokeWidth = sw)
                drawLine(tint, Offset(w * 0.20f, h * 0.50f), Offset(w * 0.80f, h * 0.50f), strokeWidth = sw)
            }
            else -> {
                drawRoundRect(tint, Offset(w * 0.22f, h * 0.14f), Size(w * 0.56f, h * 0.72f), CornerRadius(w * 0.08f), style = stroke)
            }
        }
    }
}
