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

// Lightweight pure-Compose Canvas vector icon renderer (zero external icon-font APK bloat)
@Composable
fun VectorIcon(type: String, tint: Color, modifier: Modifier = Modifier.size(20.dp)) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val sw = (w * 0.085f).coerceAtLeast(1.7f)
        val stroke = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)

        when (type) {
            "VIDEO" -> {
                drawCircle(tint, radius = w * 0.41f, style = stroke)
                val path = Path().apply {
                    moveTo(w * 0.41f, h * 0.31f)
                    lineTo(w * 0.70f, h * 0.50f)
                    lineTo(w * 0.41f, h * 0.69f)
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
                drawCircle(tint, radius = w * 0.41f, style = stroke)
                drawLine(tint, Offset(w * 0.09f, h * 0.5f), Offset(w * 0.91f, h * 0.5f), strokeWidth = sw * 0.85f)
                drawOval(tint, topLeft = Offset(w * 0.30f, h * 0.09f), size = Size(w * 0.40f, h * 0.82f), style = stroke)
            }
            "SETTINGS" -> {
                drawCircle(tint, radius = w * 0.33f, style = stroke)
                drawCircle(tint, radius = w * 0.12f)
                drawLine(tint, Offset(w * 0.5f, h * 0.06f), Offset(w * 0.5f, h * 0.18f), strokeWidth = sw)
                drawLine(tint, Offset(w * 0.5f, h * 0.82f), Offset(w * 0.5f, h * 0.94f), strokeWidth = sw)
                drawLine(tint, Offset(w * 0.06f, h * 0.5f), Offset(w * 0.18f, h * 0.5f), strokeWidth = sw)
                drawLine(tint, Offset(w * 0.82f, h * 0.5f), Offset(w * 0.94f, h * 0.5f), strokeWidth = sw)
            }
            "STREAM" -> {
                drawCircle(tint, radius = w * 0.11f)
                drawArc(tint, -45f, 90f, false, Offset(w * 0.26f, h * 0.26f), Size(w * 0.48f, h * 0.48f), style = stroke)
                drawArc(tint, 135f, 90f, false, Offset(w * 0.26f, h * 0.26f), Size(w * 0.48f, h * 0.48f), style = stroke)
                drawArc(tint, -45f, 90f, false, Offset(w * 0.10f, h * 0.10f), Size(w * 0.80f, h * 0.80f), style = stroke)
                drawArc(tint, 135f, 90f, false, Offset(w * 0.10f, h * 0.10f), Size(w * 0.80f, h * 0.80f), style = stroke)
            }
            "HISTORY" -> {
                drawCircle(tint, radius = w * 0.40f, style = stroke)
                drawLine(tint, Offset(w * 0.50f, h * 0.27f), Offset(w * 0.50f, h * 0.52f), strokeWidth = sw)
                drawLine(tint, Offset(w * 0.50f, h * 0.52f), Offset(w * 0.68f, h * 0.63f), strokeWidth = sw)
            }
            "CAST" -> {
                drawRoundRect(tint, Offset(w * 0.12f, h * 0.18f), Size(w * 0.76f, h * 0.56f), CornerRadius(w * 0.08f), style = stroke)
                drawLine(tint, Offset(w * 0.34f, h * 0.84f), Offset(w * 0.66f, h * 0.84f), strokeWidth = sw)
                drawCircle(tint, radius = w * 0.06f, center = Offset(w * 0.26f, h * 0.60f))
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
                    moveTo(w * 0.30f, h * 0.18f)
                    lineTo(w * 0.82f, h * 0.50f)
                    lineTo(w * 0.30f, h * 0.82f)
                    close()
                }
                drawPath(path, tint)
            }
            "PAUSE" -> {
                drawRoundRect(tint, Offset(w * 0.24f, h * 0.20f), Size(w * 0.18f, h * 0.60f), CornerRadius(w * 0.05f))
                drawRoundRect(tint, Offset(w * 0.58f, h * 0.20f), Size(w * 0.18f, h * 0.60f), CornerRadius(w * 0.05f))
            }
            "STOP" -> {
                drawRoundRect(tint, Offset(w * 0.23f, h * 0.23f), Size(w * 0.54f, h * 0.54f), CornerRadius(w * 0.08f))
            }
            "BACK" -> {
                drawLine(tint, Offset(w * 0.78f, h * 0.50f), Offset(w * 0.24f, h * 0.50f), strokeWidth = sw)
                val head = Path().apply {
                    moveTo(w * 0.48f, h * 0.26f)
                    lineTo(w * 0.22f, h * 0.50f)
                    lineTo(w * 0.48f, h * 0.74f)
                }
                drawPath(head, tint, style = stroke)
            }
            "CHEVRON_LEFT" -> {
                val path = Path().apply {
                    moveTo(w * 0.64f, h * 0.22f)
                    lineTo(w * 0.34f, h * 0.50f)
                    lineTo(w * 0.64f, h * 0.78f)
                }
                drawPath(path, tint, style = stroke)
            }
            "FORWARD", "CHEVRON_RIGHT" -> {
                val path = Path().apply {
                    moveTo(w * 0.36f, h * 0.22f)
                    lineTo(w * 0.66f, h * 0.50f)
                    lineTo(w * 0.36f, h * 0.78f)
                }
                drawPath(path, tint, style = stroke)
            }
            "CHEVRON_DOWN" -> {
                val path = Path().apply {
                    moveTo(w * 0.24f, h * 0.36f)
                    lineTo(w * 0.50f, h * 0.66f)
                    lineTo(w * 0.76f, h * 0.36f)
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
                    moveTo(w * 0.15f, h * 0.36f); lineTo(w * 0.15f, h * 0.15f); lineTo(w * 0.36f, h * 0.15f)
                    moveTo(w * 0.64f, h * 0.15f); lineTo(w * 0.85f, h * 0.15f); lineTo(w * 0.85f, h * 0.36f)
                    moveTo(w * 0.85f, h * 0.64f); lineTo(w * 0.85f, h * 0.85f); lineTo(w * 0.64f, h * 0.85f)
                    moveTo(w * 0.36f, h * 0.85f); lineTo(w * 0.15f, h * 0.85f); lineTo(w * 0.15f, h * 0.64f)
                }
                drawPath(p, tint, style = stroke)
            }
            "EXIT_FULLSCREEN" -> {
                val p = Path().apply {
                    moveTo(w * 0.36f, h * 0.15f); lineTo(w * 0.36f, h * 0.36f); lineTo(w * 0.15f, h * 0.36f)
                    moveTo(w * 0.64f, h * 0.15f); lineTo(w * 0.64f, h * 0.36f); lineTo(w * 0.85f, h * 0.36f)
                    moveTo(w * 0.85f, h * 0.64f); lineTo(w * 0.64f, h * 0.64f); lineTo(w * 0.64f, h * 0.85f)
                    moveTo(w * 0.15f, h * 0.64f); lineTo(w * 0.36f, h * 0.64f); lineTo(w * 0.36f, h * 0.85f)
                }
                drawPath(p, tint, style = stroke)
            }
            "LOCK" -> {
                drawRoundRect(tint, Offset(w * 0.22f, h * 0.44f), Size(w * 0.56f, h * 0.42f), CornerRadius(w * 0.08f), style = stroke)
                drawArc(tint, 180f, 180f, false, Offset(w * 0.31f, h * 0.14f), Size(w * 0.38f, h * 0.48f), style = stroke)
            }
            "MUTE" -> {
                val speaker = Path().apply {
                    moveTo(w * 0.16f, h * 0.38f); lineTo(w * 0.34f, h * 0.38f)
                    lineTo(w * 0.54f, h * 0.22f); lineTo(w * 0.54f, h * 0.78f)
                    lineTo(w * 0.34f, h * 0.62f); lineTo(w * 0.16f, h * 0.62f); close()
                }
                drawPath(speaker, tint)
                drawLine(tint, Offset(w * 0.66f, h * 0.38f), Offset(w * 0.86f, h * 0.62f), strokeWidth = sw)
                drawLine(tint, Offset(w * 0.86f, h * 0.38f), Offset(w * 0.66f, h * 0.62f), strokeWidth = sw)
            }
            "VOLUME" -> {
                val speaker = Path().apply {
                    moveTo(w * 0.16f, h * 0.38f); lineTo(w * 0.34f, h * 0.38f)
                    lineTo(w * 0.54f, h * 0.22f); lineTo(w * 0.54f, h * 0.78f)
                    lineTo(w * 0.34f, h * 0.62f); lineTo(w * 0.16f, h * 0.62f); close()
                }
                drawPath(speaker, tint)
                drawArc(tint, -45f, 90f, false, Offset(w * 0.52f, h * 0.30f), Size(w * 0.24f, h * 0.40f), style = stroke)
                drawArc(tint, -45f, 90f, false, Offset(w * 0.56f, h * 0.20f), Size(w * 0.34f, h * 0.60f), style = stroke)
            }
            "AUDIO_TRACK" -> {
                drawCircle(tint, radius = w * 0.13f, center = Offset(w * 0.34f, h * 0.72f))
                drawLine(tint, Offset(w * 0.45f, h * 0.72f), Offset(w * 0.45f, h * 0.22f), strokeWidth = sw)
                val flag = Path().apply {
                    moveTo(w * 0.45f, h * 0.22f)
                    lineTo(w * 0.76f, h * 0.30f)
                    lineTo(w * 0.76f, h * 0.44f)
                    lineTo(w * 0.45f, h * 0.36f)
                    close()
                }
                drawPath(flag, tint)
            }
            "SUBTITLES" -> {
                drawRoundRect(tint, Offset(w * 0.12f, h * 0.22f), Size(w * 0.76f, h * 0.56f), CornerRadius(w * 0.10f), style = stroke)
                drawLine(tint, Offset(w * 0.24f, h * 0.56f), Offset(w * 0.44f, h * 0.56f), strokeWidth = sw)
                drawLine(tint, Offset(w * 0.52f, h * 0.56f), Offset(w * 0.76f, h * 0.56f), strokeWidth = sw)
                drawLine(tint, Offset(w * 0.24f, h * 0.68f), Offset(w * 0.60f, h * 0.68f), strokeWidth = sw)
            }
            "REWIND_10" -> {
                drawArc(tint, -120f, 300f, false, Offset(w * 0.16f, h * 0.18f), Size(w * 0.68f, h * 0.68f), style = stroke)
                val arrow = Path().apply {
                    moveTo(w * 0.36f, h * 0.12f)
                    lineTo(w * 0.20f, h * 0.26f)
                    lineTo(w * 0.38f, h * 0.34f)
                }
                drawPath(arrow, tint, style = stroke)
            }
            "FORWARD_10" -> {
                drawArc(tint, -60f, -300f, false, Offset(w * 0.16f, h * 0.18f), Size(w * 0.68f, h * 0.68f), style = stroke)
                val arrow = Path().apply {
                    moveTo(w * 0.64f, h * 0.12f)
                    lineTo(w * 0.80f, h * 0.26f)
                    lineTo(w * 0.62f, h * 0.34f)
                }
                drawPath(arrow, tint, style = stroke)
            }
            "PREV" -> {
                drawLine(tint, Offset(w * 0.24f, h * 0.24f), Offset(w * 0.24f, h * 0.76f), strokeWidth = sw)
                val tri = Path().apply {
                    moveTo(w * 0.76f, h * 0.24f)
                    lineTo(w * 0.34f, h * 0.50f)
                    lineTo(w * 0.76f, h * 0.76f)
                    close()
                }
                drawPath(tri, tint)
            }
            "NEXT" -> {
                drawLine(tint, Offset(w * 0.76f, h * 0.24f), Offset(w * 0.76f, h * 0.76f), strokeWidth = sw)
                val tri = Path().apply {
                    moveTo(w * 0.24f, h * 0.24f)
                    lineTo(w * 0.66f, h * 0.50f)
                    lineTo(w * 0.24f, h * 0.76f)
                    close()
                }
                drawPath(tri, tint)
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
            "GRID" -> {
                drawRoundRect(tint, Offset(w * 0.16f, h * 0.16f), Size(w * 0.28f, h * 0.28f), CornerRadius(w * 0.05f), style = stroke)
                drawRoundRect(tint, Offset(w * 0.56f, h * 0.16f), Size(w * 0.28f, h * 0.28f), CornerRadius(w * 0.05f), style = stroke)
                drawRoundRect(tint, Offset(w * 0.16f, h * 0.56f), Size(w * 0.28f, h * 0.28f), CornerRadius(w * 0.05f), style = stroke)
                drawRoundRect(tint, Offset(w * 0.56f, h * 0.56f), Size(w * 0.28f, h * 0.28f), CornerRadius(w * 0.05f), style = stroke)
            }
            "LIST" -> {
                drawLine(tint, Offset(w * 0.18f, h * 0.28f), Offset(w * 0.82f, h * 0.28f), strokeWidth = sw)
                drawLine(tint, Offset(w * 0.18f, h * 0.50f), Offset(w * 0.82f, h * 0.50f), strokeWidth = sw)
                drawLine(tint, Offset(w * 0.18f, h * 0.72f), Offset(w * 0.82f, h * 0.72f), strokeWidth = sw)
            }
            "CLOSE" -> {
                drawLine(tint, Offset(w * 0.24f, h * 0.24f), Offset(w * 0.76f, h * 0.76f), strokeWidth = sw)
                drawLine(tint, Offset(w * 0.76f, h * 0.24f), Offset(w * 0.24f, h * 0.76f), strokeWidth = sw)
            }
            "HOME" -> {
                val roof = Path().apply {
                    moveTo(w * 0.14f, h * 0.48f)
                    lineTo(w * 0.50f, h * 0.16f)
                    lineTo(w * 0.86f, h * 0.48f)
                }
                drawPath(roof, tint, style = stroke)
                val body = Path().apply {
                    moveTo(w * 0.24f, h * 0.44f)
                    lineTo(w * 0.24f, h * 0.84f)
                    lineTo(w * 0.76f, h * 0.84f)
                    lineTo(w * 0.76f, h * 0.44f)
                }
                drawPath(body, tint, style = stroke)
            }
            "SPARKLE" -> {
                val star = Path().apply {
                    moveTo(w * 0.50f, h * 0.10f)
                    quadraticTo(w * 0.54f, h * 0.46f, w * 0.90f, h * 0.50f)
                    quadraticTo(w * 0.54f, h * 0.54f, w * 0.50f, h * 0.90f)
                    quadraticTo(w * 0.46f, h * 0.54f, w * 0.10f, h * 0.50f)
                    quadraticTo(w * 0.46f, h * 0.46f, w * 0.50f, h * 0.10f)
                    close()
                }
                drawPath(star, tint)
            }
            "PLUS" -> {
                drawLine(tint, Offset(w * 0.50f, h * 0.20f), Offset(w * 0.50f, h * 0.80f), strokeWidth = sw)
                drawLine(tint, Offset(w * 0.20f, h * 0.50f), Offset(w * 0.80f, h * 0.50f), strokeWidth = sw)
            }
            "BRIGHTNESS" -> {
                drawCircle(tint, radius = w * 0.22f, style = stroke)
                drawLine(tint, Offset(w * 0.50f, h * 0.08f), Offset(w * 0.50f, h * 0.19f), strokeWidth = sw)
                drawLine(tint, Offset(w * 0.50f, h * 0.81f), Offset(w * 0.50f, h * 0.92f), strokeWidth = sw)
                drawLine(tint, Offset(w * 0.08f, h * 0.50f), Offset(w * 0.19f, h * 0.50f), strokeWidth = sw)
                drawLine(tint, Offset(w * 0.81f, h * 0.50f), Offset(w * 0.92f, h * 0.50f), strokeWidth = sw)
                drawLine(tint, Offset(w * 0.20f, h * 0.20f), Offset(w * 0.28f, h * 0.28f), strokeWidth = sw)
                drawLine(tint, Offset(w * 0.72f, h * 0.72f), Offset(w * 0.80f, h * 0.80f), strokeWidth = sw)
                drawLine(tint, Offset(w * 0.80f, h * 0.20f), Offset(w * 0.72f, h * 0.28f), strokeWidth = sw)
                drawLine(tint, Offset(w * 0.28f, h * 0.72f), Offset(w * 0.20f, h * 0.80f), strokeWidth = sw)
            }
            "SLIDERS" -> {
                drawLine(tint, Offset(w * 0.14f, h * 0.28f), Offset(w * 0.86f, h * 0.28f), strokeWidth = sw)
                drawCircle(tint, radius = w * 0.09f, center = Offset(w * 0.36f, h * 0.28f))
                drawLine(tint, Offset(w * 0.14f, h * 0.52f), Offset(w * 0.86f, h * 0.52f), strokeWidth = sw)
                drawCircle(tint, radius = w * 0.09f, center = Offset(w * 0.68f, h * 0.52f))
                drawLine(tint, Offset(w * 0.14f, h * 0.76f), Offset(w * 0.86f, h * 0.76f), strokeWidth = sw)
                drawCircle(tint, radius = w * 0.09f, center = Offset(w * 0.44f, h * 0.76f))
            }
            "CHECK" -> {
                val p = Path().apply {
                    moveTo(w * 0.20f, h * 0.52f)
                    lineTo(w * 0.42f, h * 0.74f)
                    lineTo(w * 0.82f, h * 0.28f)
                }
                drawPath(p, tint, style = stroke)
            }
            "CLOCK" -> {
                drawCircle(tint, radius = w * 0.38f, style = stroke)
                drawLine(tint, Offset(w * 0.50f, h * 0.26f), Offset(w * 0.50f, h * 0.52f), strokeWidth = sw)
                drawLine(tint, Offset(w * 0.50f, h * 0.52f), Offset(w * 0.70f, h * 0.62f), strokeWidth = sw)
            }
            "LIVE_TV" -> {
                drawRoundRect(tint, Offset(w * 0.11f, h * 0.26f), Size(w * 0.78f, h * 0.52f), CornerRadius(w * 0.09f), style = stroke)
                drawLine(tint, Offset(w * 0.34f, h * 0.12f), Offset(w * 0.50f, h * 0.26f), strokeWidth = sw)
                drawLine(tint, Offset(w * 0.66f, h * 0.12f), Offset(w * 0.50f, h * 0.26f), strokeWidth = sw)
                drawLine(tint, Offset(w * 0.34f, h * 0.88f), Offset(w * 0.66f, h * 0.88f), strokeWidth = sw)
                drawCircle(tint, radius = w * 0.07f, center = Offset(w * 0.29f, h * 0.52f))
                drawArc(tint, -45f, 90f, false, Offset(w * 0.40f, h * 0.37f), Size(w * 0.26f, h * 0.30f), style = stroke)
                drawArc(tint, -45f, 90f, false, Offset(w * 0.50f, h * 0.31f), Size(w * 0.30f, h * 0.42f), style = stroke)
            }
            "STAR", "STAR_FILLED" -> {
                val star = Path().apply {
                    moveTo(w * 0.50f, h * 0.12f)
                    lineTo(w * 0.61f, h * 0.38f)
                    lineTo(w * 0.88f, h * 0.40f)
                    lineTo(w * 0.67f, h * 0.58f)
                    lineTo(w * 0.74f, h * 0.86f)
                    lineTo(w * 0.50f, h * 0.71f)
                    lineTo(w * 0.26f, h * 0.86f)
                    lineTo(w * 0.33f, h * 0.58f)
                    lineTo(w * 0.12f, h * 0.40f)
                    lineTo(w * 0.39f, h * 0.38f)
                    close()
                }
                if (type == "STAR_FILLED") drawPath(star, tint) else drawPath(star, tint, style = stroke)
            }
            "SEARCH" -> {
                drawCircle(tint, radius = w * 0.28f, center = Offset(w * 0.44f, h * 0.44f), style = stroke)
                drawLine(tint, Offset(w * 0.65f, h * 0.65f), Offset(w * 0.86f, h * 0.86f), strokeWidth = sw * 1.1f)
            }
            "GEAR" -> {
                // Precision 8-tooth architectural vector gear drawn mathematically (zero emoji dependency)
                val cx = w * 0.5f
                val cy = h * 0.5f
                val outerR = w * 0.44f
                val rootR = w * 0.31f
                val teeth = 8
                val step = (2.0 * kotlin.math.PI) / teeth
                val gearPath = Path()
                for (i in 0 until teeth) {
                    val baseAngle = i * step - kotlin.math.PI / 2.0
                    val a1 = baseAngle - step * 0.24
                    val a2 = baseAngle - step * 0.14
                    val a3 = baseAngle + step * 0.14
                    val a4 = baseAngle + step * 0.24
                    val x1 = cx + (rootR * kotlin.math.cos(a1)).toFloat()
                    val y1 = cy + (rootR * kotlin.math.sin(a1)).toFloat()
                    val x2 = cx + (outerR * kotlin.math.cos(a2)).toFloat()
                    val y2 = cy + (outerR * kotlin.math.sin(a2)).toFloat()
                    val x3 = cx + (outerR * kotlin.math.cos(a3)).toFloat()
                    val y3 = cy + (outerR * kotlin.math.sin(a3)).toFloat()
                    val x4 = cx + (rootR * kotlin.math.cos(a4)).toFloat()
                    val y4 = cy + (rootR * kotlin.math.sin(a4)).toFloat()
                    if (i == 0) gearPath.moveTo(x1, y1) else gearPath.lineTo(x1, y1)
                    gearPath.lineTo(x2, y2)
                    gearPath.lineTo(x3, y3)
                    gearPath.lineTo(x4, y4)
                }
                gearPath.close()
                drawPath(gearPath, tint, style = stroke)
                drawCircle(tint, radius = w * 0.14f, center = Offset(cx, cy), style = stroke)
            }
            "VPN" -> {
                // Crisp vector VPN Shield + Tunnel Keyhole emblem (zero emoji dependency)
                val shield = Path().apply {
                    moveTo(w * 0.50f, h * 0.08f)
                    lineTo(w * 0.86f, h * 0.22f)
                    lineTo(w * 0.81f, h * 0.60f)
                    quadraticTo(w * 0.74f, h * 0.81f, w * 0.50f, h * 0.92f)
                    quadraticTo(w * 0.26f, h * 0.81f, w * 0.19f, h * 0.60f)
                    lineTo(w * 0.14f, h * 0.22f)
                    close()
                }
                drawPath(shield, tint, style = stroke)
                // Inner tunnel lock ring + keyhole stem
                drawCircle(tint, radius = w * 0.12f, center = Offset(w * 0.50f, h * 0.43f), style = stroke)
                drawLine(tint, Offset(w * 0.50f, h * 0.55f), Offset(w * 0.50f, h * 0.72f), strokeWidth = sw * 1.05f, cap = StrokeCap.Round)
                // Subtle encrypted signal arcs flanking the keyhole
                drawArc(tint, 150f, 60f, false, Offset(w * 0.26f, h * 0.30f), Size(w * 0.48f, h * 0.34f), style = Stroke(width = sw * 0.75f, cap = StrokeCap.Round))
                drawArc(tint, -30f, 60f, false, Offset(w * 0.26f, h * 0.30f), Size(w * 0.48f, h * 0.34f), style = Stroke(width = sw * 0.75f, cap = StrokeCap.Round))
            }
            else -> {
                drawRoundRect(tint, Offset(w * 0.22f, h * 0.14f), Size(w * 0.56f, h * 0.72f), CornerRadius(w * 0.08f), style = stroke)
            }
        }
    }
}
