package tv.shree.nexus.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import tv.shree.nexus.model.UiIconStyle
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

// Global CompositionLocal controlling whether all VectorIcons render as Colourful Gradients, Smart Focus Glow, or Normal single-color tint
val LocalUiIconStyle = compositionLocalOf { UiIconStyle.COLORFUL_GRADIENTS }

// Primary navigation & hero semantic icons that stay colourful even in Smart Focus Glow mode
private val PRIMARY_HERO_ICONS = setOf(
    "LIVE_TV", "VIDEO", "YOUTUBE", "FILES", "FOLDER", "BROWSER", "SETTINGS",
    "STAR_FILLED", "SHIELD", "VPN", "SPARKLE", "STREAM", "APK"
)

// Curated vibrant jewel-tone gradient palettes for each semantic icon category across the ShreeNexus UI
private fun iconPaletteFor(type: String): List<Color> = when (type) {
    "LIVE_TV" -> listOf(Color(0xFF00F5D4), Color(0xFF00BBF9), Color(0xFF7B61FF))
    "VIDEO" -> listOf(Color(0xFFFF5E7E), Color(0xFFF15BB5), Color(0xFFFFD166))
    "YOUTUBE" -> listOf(Color(0xFFFF3B5C), Color(0xFFFF6B6B), Color(0xFFFFB703))
    "FILES", "FOLDER" -> listOf(Color(0xFFFFD166), Color(0xFFFF9F1C), Color(0xFFFF6B6B))
    "BROWSER" -> listOf(Color(0xFF38BDF8), Color(0xFF00F5D4), Color(0xFF6366F1))
    "SETTINGS", "GEAR" -> listOf(Color(0xFF60A5FA), Color(0xFFA78BFA), Color(0xFF00F5D4))
    "STREAM" -> listOf(Color(0xFF00F5D4), Color(0xFFA855F7), Color(0xFFF472B6))
    "HISTORY", "CLOCK" -> listOf(Color(0xFF38BDF8), Color(0xFF818CF8), Color(0xFFC084FC))
    "CAST" -> listOf(Color(0xFF2DD4BF), Color(0xFF38BDF8), Color(0xFF818CF8))
    "SHIELD" -> listOf(Color(0xFF34D399), Color(0xFF10B981), Color(0xFF06B6D4))
    "VPN" -> listOf(Color(0xFF00F5D4), Color(0xFF4285F4), Color(0xFFD946EF))
    "STAR", "STAR_FILLED", "SPARKLE" -> listOf(Color(0xFFFFE066), Color(0xFFFFB703), Color(0xFFFF6B6B))
    "BOOKMARK" -> listOf(Color(0xFFFF758F), Color(0xFFFF9F1C), Color(0xFFFFD166))
    "DOWNLOAD" -> listOf(Color(0xFF34D399), Color(0xFF00F5D4), Color(0xFF38BDF8))
    "TRASH" -> listOf(Color(0xFFFF6B6B), Color(0xFFF43F5E), Color(0xFFFB7185))
    "PLAY", "PAUSE", "STOP", "PREV", "NEXT" -> listOf(Color(0xFF00F5D4), Color(0xFF38BDF8), Color(0xFFA78BFA))
    "REWIND_10", "FORWARD_10", "REFRESH" -> listOf(Color(0xFF38BDF8), Color(0xFF00F5D4), Color(0xFF60A5FA))
    "VOLUME", "AUDIO_TRACK" -> listOf(Color(0xFFF472B6), Color(0xFFA855F7), Color(0xFF38BDF8))
    "MUTE" -> listOf(Color(0xFFFB7185), Color(0xFFF97316), Color(0xFFFCA5A5))
    "SUBTITLES" -> listOf(Color(0xFFFFD166), Color(0xFF38BDF8), Color(0xFF00F5D4))
    "BRIGHTNESS" -> listOf(Color(0xFFFFE066), Color(0xFFFF9F1C), Color(0xFFFF5E7E))
    "SLIDERS" -> listOf(Color(0xFF00F5D4), Color(0xFF818CF8), Color(0xFFF472B6))
    "LOCK" -> listOf(Color(0xFFFFD166), Color(0xFF34D399), Color(0xFF00BBF9))
    "FULLSCREEN", "EXIT_FULLSCREEN" -> listOf(Color(0xFF00F5D4), Color(0xFF38BDF8), Color(0xFFC084FC))
    "HOME" -> listOf(Color(0xFF38BDF8), Color(0xFF34D399), Color(0xFFFFD166))
    "SEARCH" -> listOf(Color(0xFF00F5D4), Color(0xFF60A5FA), Color(0xFFA78BFA))
    "PLUS", "CHECK" -> listOf(Color(0xFF34D399), Color(0xFF00F5D4), Color(0xFF38BDF8))
    "CLOSE" -> listOf(Color(0xFFFB7185), Color(0xFFF472B6), Color(0xFFFFB703))
    "APK" -> listOf(Color(0xFF4ADE80), Color(0xFF00F5D4), Color(0xFF38BDF8))
    "USB" -> listOf(Color(0xFF60A5FA), Color(0xFFA78BFA), Color(0xFF00F5D4))
    "GRID", "LIST" -> listOf(Color(0xFF38BDF8), Color(0xFF00F5D4), Color(0xFFA78BFA))
    "CURSOR" -> listOf(Color(0xFFFFD166), Color(0xFF00F5D4), Color(0xFF38BDF8))
    "EDIT" -> listOf(Color(0xFFFFD166), Color(0xFF00F5D4), Color(0xFF60A5FA))
    "INFO" -> listOf(Color(0xFF38BDF8), Color(0xFF60A5FA), Color(0xFFA78BFA))
    else -> listOf(Color(0xFF38BDF8), Color(0xFF00F5D4), Color(0xFFA78BFA))
}

// Compute gentle vibrancy multiplier from caller's semantic tint so muted/inactive controls soften gracefully
private fun vibrancyFromTint(tint: Color): Float {
    val luma = 0.299f * tint.red + 0.587f * tint.green + 0.114f * tint.blue
    val sat = maxOf(tint.red, tint.green, tint.blue) - minOf(tint.red, tint.green, tint.blue)
    return when {
        tint.alpha < 0.55f -> 0.58f
        sat < 0.08f && luma < 0.52f -> 0.66f // Muted/disabled slate
        sat < 0.08f && luma < 0.78f -> 0.84f // Secondary neutral
        else -> 1.0f                         // Active / bright primary
    }
}

// Creative, compact, dual-layer pure-Compose Canvas vector icon system supporting Colourful Gradients, Smart Focus Glow & Normal tint
@Composable
fun VectorIcon(
    type: String,
    tint: Color,
    modifier: Modifier = Modifier.size(20.dp),
    colorful: Boolean = true,
    overrideStyle: UiIconStyle? = null
) {
    val activeStyle = overrideStyle ?: LocalUiIconStyle.current
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val sw = (w * 0.09f).coerceAtLeast(1.75f)
        val thinSw = (w * 0.068f).coerceAtLeast(1.35f)
        val stroke = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val thinStroke = Stroke(width = thinSw, cap = StrokeCap.Round, join = StrokeJoin.Round)

        val sat = maxOf(tint.red, tint.green, tint.blue) - minOf(tint.red, tint.green, tint.blue)
        val useGradient = colorful && when (activeStyle) {
            UiIconStyle.COLORFUL_GRADIENTS -> true
            UiIconStyle.SMART_FOCUS -> type in PRIMARY_HERO_ICONS || sat >= 0.12f
            UiIconStyle.NORMAL -> false
        }

        val alphaMul = vibrancyFromTint(tint)
        val gradColors = if (useGradient) {
            iconPaletteFor(type).map { it.copy(alpha = alphaMul) }
        } else {
            listOf(tint, tint)
        }
        val primaryBrush = Brush.linearGradient(
            colors = gradColors,
            start = Offset(0f, 0f),
            end = Offset(w, h)
        )
        val softFillBrush = Brush.linearGradient(
            colors = gradColors.map { it.copy(alpha = alphaMul * 0.22f) },
            start = Offset(0f, 0f),
            end = Offset(w, h)
        )
        val accentDot = if (colorful) Color(0xFFFFD166).copy(alpha = alphaMul) else tint
        val liveDot = if (colorful) Color(0xFFFF5E7E).copy(alpha = alphaMul) else tint

        when (type) {
            "LIVE_TV" -> {
                // Soft glass screen fill + vibrant gradient bezel + twin antennas + glowing coral live beacon & waves
                drawRoundRect(softFillBrush, Offset(w * 0.11f, h * 0.27f), Size(w * 0.78f, h * 0.51f), CornerRadius(w * 0.12f))
                drawRoundRect(primaryBrush, Offset(w * 0.11f, h * 0.27f), Size(w * 0.78f, h * 0.51f), CornerRadius(w * 0.12f), style = stroke)
                drawLine(primaryBrush, Offset(w * 0.34f, h * 0.11f), Offset(w * 0.50f, h * 0.26f), strokeWidth = thinSw, cap = StrokeCap.Round)
                drawLine(primaryBrush, Offset(w * 0.66f, h * 0.11f), Offset(w * 0.50f, h * 0.26f), strokeWidth = thinSw, cap = StrokeCap.Round)
                drawLine(primaryBrush, Offset(w * 0.34f, h * 0.89f), Offset(w * 0.66f, h * 0.89f), strokeWidth = sw, cap = StrokeCap.Round)
                drawCircle(liveDot, radius = w * 0.085f, center = Offset(w * 0.30f, h * 0.525f))
                drawArc(primaryBrush, -45f, 90f, false, Offset(w * 0.42f, h * 0.38f), Size(w * 0.24f, h * 0.29f), style = thinStroke)
                drawArc(primaryBrush, -45f, 90f, false, Offset(w * 0.52f, h * 0.33f), Size(w * 0.28f, h * 0.39f), style = thinStroke)
            }
            "VIDEO" -> {
                // Luminous dual-layer cinema play medallion
                drawCircle(softFillBrush, radius = w * 0.41f)
                drawCircle(primaryBrush, radius = w * 0.41f, style = stroke)
                val playTri = Path().apply {
                    moveTo(w * 0.40f, h * 0.31f)
                    lineTo(w * 0.71f, h * 0.50f)
                    lineTo(w * 0.40f, h * 0.69f)
                    close()
                }
                drawPath(playTri, primaryBrush)
            }
            "YOUTUBE" -> {
                // Sleek glass cinema display with centered play triangle
                drawRoundRect(softFillBrush, Offset(w * 0.09f, h * 0.21f), Size(w * 0.82f, h * 0.58f), CornerRadius(w * 0.18f))
                drawRoundRect(primaryBrush, Offset(w * 0.09f, h * 0.21f), Size(w * 0.82f, h * 0.58f), CornerRadius(w * 0.18f), style = stroke)
                val ytTri = Path().apply {
                    moveTo(w * 0.41f, h * 0.35f)
                    lineTo(w * 0.67f, h * 0.50f)
                    lineTo(w * 0.41f, h * 0.65f)
                    close()
                }
                drawPath(ytTri, accentDot)
            }
            "FILES", "FOLDER" -> {
                // Dual-layer golden glass folder with sleek inner crest line
                val path = Path().apply {
                    moveTo(w * 0.12f, h * 0.24f)
                    lineTo(w * 0.42f, h * 0.24f)
                    lineTo(w * 0.51f, h * 0.35f)
                    lineTo(w * 0.88f, h * 0.35f)
                    lineTo(w * 0.88f, h * 0.80f)
                    lineTo(w * 0.12f, h * 0.80f)
                    close()
                }
                drawPath(path, softFillBrush)
                drawPath(path, primaryBrush, style = stroke)
                drawLine(accentDot.copy(alpha = alphaMul * 0.8f), Offset(w * 0.24f, h * 0.49f), Offset(w * 0.76f, h * 0.49f), strokeWidth = thinSw * 0.85f, cap = StrokeCap.Round)
            }
            "BROWSER" -> {
                // Glossy prism globe with equator, meridian & radiant polar gleam
                drawCircle(softFillBrush, radius = w * 0.41f)
                drawCircle(primaryBrush, radius = w * 0.41f, style = stroke)
                drawLine(primaryBrush, Offset(w * 0.10f, h * 0.50f), Offset(w * 0.90f, h * 0.50f), strokeWidth = thinSw)
                drawOval(primaryBrush, topLeft = Offset(w * 0.30f, h * 0.09f), size = Size(w * 0.40f, h * 0.82f), style = thinStroke)
                drawCircle(accentDot, radius = w * 0.065f, center = Offset(w * 0.72f, h * 0.28f))
            }
            "SETTINGS", "GEAR" -> {
                // Precision sculpted 8-tooth architectural vector gear with glowing golden core
                val cx = w * 0.5f
                val cy = h * 0.5f
                val outerR = w * 0.44f
                val rootR = w * 0.31f
                val teeth = 8
                val step = (2.0 * PI) / teeth
                val gearPath = Path()
                for (i in 0 until teeth) {
                    val baseAngle = i * step - PI / 2.0
                    val a1 = baseAngle - step * 0.24
                    val a2 = baseAngle - step * 0.13
                    val a3 = baseAngle + step * 0.13
                    val a4 = baseAngle + step * 0.24
                    val x1 = cx + (rootR * cos(a1)).toFloat()
                    val y1 = cy + (rootR * sin(a1)).toFloat()
                    val x2 = cx + (outerR * cos(a2)).toFloat()
                    val y2 = cy + (outerR * sin(a2)).toFloat()
                    val x3 = cx + (outerR * cos(a3)).toFloat()
                    val y3 = cy + (outerR * sin(a3)).toFloat()
                    val x4 = cx + (rootR * cos(a4)).toFloat()
                    val y4 = cy + (rootR * sin(a4)).toFloat()
                    if (i == 0) gearPath.moveTo(x1, y1) else gearPath.lineTo(x1, y1)
                    gearPath.lineTo(x2, y2)
                    gearPath.lineTo(x3, y3)
                    gearPath.lineTo(x4, y4)
                }
                gearPath.close()
                drawPath(gearPath, softFillBrush)
                drawPath(gearPath, primaryBrush, style = thinStroke)
                drawCircle(accentDot, radius = w * 0.13f, center = Offset(cx, cy), style = thinStroke)
                drawCircle(accentDot.copy(alpha = alphaMul * 0.45f), radius = w * 0.06f, center = Offset(cx, cy))
            }
            "STREAM" -> {
                // Vibrant StreamRadar dual-wing broadcast waves with golden pulse center
                drawCircle(accentDot, radius = w * 0.115f)
                drawArc(primaryBrush, -45f, 90f, false, Offset(w * 0.25f, h * 0.25f), Size(w * 0.50f, h * 0.50f), style = stroke)
                drawArc(primaryBrush, 135f, 90f, false, Offset(w * 0.25f, h * 0.25f), Size(w * 0.50f, h * 0.50f), style = stroke)
                drawArc(primaryBrush, -45f, 90f, false, Offset(w * 0.09f, h * 0.09f), Size(w * 0.82f, h * 0.82f), style = thinStroke)
                drawArc(primaryBrush, 135f, 90f, false, Offset(w * 0.09f, h * 0.09f), Size(w * 0.82f, h * 0.82f), style = thinStroke)
            }
            "HISTORY", "CLOCK" -> {
                drawCircle(softFillBrush, radius = w * 0.39f)
                drawCircle(primaryBrush, radius = w * 0.39f, style = stroke)
                drawLine(accentDot, Offset(w * 0.50f, h * 0.26f), Offset(w * 0.50f, h * 0.52f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(accentDot, Offset(w * 0.50f, h * 0.52f), Offset(w * 0.69f, h * 0.63f), strokeWidth = sw, cap = StrokeCap.Round)
                drawCircle(primaryBrush, radius = w * 0.055f, center = Offset(w * 0.50f, h * 0.52f))
            }
            "CAST" -> {
                drawRoundRect(softFillBrush, Offset(w * 0.12f, h * 0.17f), Size(w * 0.76f, h * 0.56f), CornerRadius(w * 0.10f))
                drawRoundRect(primaryBrush, Offset(w * 0.12f, h * 0.17f), Size(w * 0.76f, h * 0.56f), CornerRadius(w * 0.10f), style = stroke)
                drawLine(primaryBrush, Offset(w * 0.34f, h * 0.84f), Offset(w * 0.66f, h * 0.84f), strokeWidth = sw, cap = StrokeCap.Round)
                drawCircle(accentDot, radius = w * 0.065f, center = Offset(w * 0.26f, h * 0.59f))
                drawArc(accentDot, -90f, 90f, false, Offset(w * 0.12f, h * 0.44f), Size(w * 0.30f, h * 0.30f), style = thinStroke)
            }
            "SHIELD" -> {
                val path = Path().apply {
                    moveTo(w * 0.50f, h * 0.09f)
                    lineTo(w * 0.85f, h * 0.23f)
                    lineTo(w * 0.79f, h * 0.64f)
                    quadraticTo(w * 0.72f, h * 0.82f, w * 0.50f, h * 0.91f)
                    quadraticTo(w * 0.28f, h * 0.82f, w * 0.21f, h * 0.64f)
                    lineTo(w * 0.15f, h * 0.23f)
                    close()
                }
                drawPath(path, softFillBrush)
                drawPath(path, primaryBrush, style = stroke)
                val check = Path().apply {
                    moveTo(w * 0.34f, h * 0.51f)
                    lineTo(w * 0.46f, h * 0.63f)
                    lineTo(w * 0.68f, h * 0.39f)
                }
                drawPath(check, accentDot, style = thinStroke)
            }
            "VPN" -> {
                // Prismatic VPN Shield + Glowing Golden Tunnel Keyhole + Dual Encrypted Arcs
                val shield = Path().apply {
                    moveTo(w * 0.50f, h * 0.08f)
                    lineTo(w * 0.86f, h * 0.22f)
                    lineTo(w * 0.81f, h * 0.60f)
                    quadraticTo(w * 0.74f, h * 0.81f, w * 0.50f, h * 0.92f)
                    quadraticTo(w * 0.26f, h * 0.81f, w * 0.19f, h * 0.60f)
                    lineTo(w * 0.14f, h * 0.22f)
                    close()
                }
                drawPath(shield, softFillBrush)
                drawPath(shield, primaryBrush, style = stroke)
                drawCircle(accentDot, radius = w * 0.115f, center = Offset(w * 0.50f, h * 0.43f), style = thinStroke)
                drawLine(accentDot, Offset(w * 0.50f, h * 0.54f), Offset(w * 0.50f, h * 0.72f), strokeWidth = sw, cap = StrokeCap.Round)
                drawArc(primaryBrush, 150f, 60f, false, Offset(w * 0.26f, h * 0.30f), Size(w * 0.48f, h * 0.34f), style = thinStroke)
                drawArc(primaryBrush, -30f, 60f, false, Offset(w * 0.26f, h * 0.30f), Size(w * 0.48f, h * 0.34f), style = thinStroke)
            }
            "CURSOR" -> {
                val path = Path().apply {
                    moveTo(w * 0.24f, h * 0.14f)
                    lineTo(w * 0.24f, h * 0.82f)
                    lineTo(w * 0.44f, h * 0.62f)
                    lineTo(w * 0.76f, h * 0.62f)
                    close()
                }
                drawPath(path, primaryBrush)
            }
            "PLAY" -> {
                val path = Path().apply {
                    moveTo(w * 0.28f, h * 0.18f)
                    lineTo(w * 0.82f, h * 0.50f)
                    lineTo(w * 0.28f, h * 0.82f)
                    close()
                }
                drawPath(path, primaryBrush)
            }
            "PAUSE" -> {
                drawRoundRect(primaryBrush, Offset(w * 0.23f, h * 0.20f), Size(w * 0.19f, h * 0.60f), CornerRadius(w * 0.07f))
                drawRoundRect(primaryBrush, Offset(w * 0.58f, h * 0.20f), Size(w * 0.19f, h * 0.60f), CornerRadius(w * 0.07f))
            }
            "STOP" -> {
                drawRoundRect(softFillBrush, Offset(w * 0.22f, h * 0.22f), Size(w * 0.56f, h * 0.56f), CornerRadius(w * 0.12f))
                drawRoundRect(primaryBrush, Offset(w * 0.22f, h * 0.22f), Size(w * 0.56f, h * 0.56f), CornerRadius(w * 0.12f), style = stroke)
            }
            "BACK" -> {
                drawLine(primaryBrush, Offset(w * 0.78f, h * 0.50f), Offset(w * 0.24f, h * 0.50f), strokeWidth = sw, cap = StrokeCap.Round)
                val head = Path().apply {
                    moveTo(w * 0.48f, h * 0.26f)
                    lineTo(w * 0.22f, h * 0.50f)
                    lineTo(w * 0.48f, h * 0.74f)
                }
                drawPath(head, primaryBrush, style = stroke)
            }
            "CHEVRON_LEFT" -> {
                val path = Path().apply {
                    moveTo(w * 0.64f, h * 0.22f)
                    lineTo(w * 0.34f, h * 0.50f)
                    lineTo(w * 0.64f, h * 0.78f)
                }
                drawPath(path, primaryBrush, style = stroke)
            }
            "FORWARD", "CHEVRON_RIGHT" -> {
                val path = Path().apply {
                    moveTo(w * 0.36f, h * 0.22f)
                    lineTo(w * 0.66f, h * 0.50f)
                    lineTo(w * 0.36f, h * 0.78f)
                }
                drawPath(path, primaryBrush, style = stroke)
            }
            "CHEVRON_DOWN" -> {
                val path = Path().apply {
                    moveTo(w * 0.24f, h * 0.36f)
                    lineTo(w * 0.50f, h * 0.66f)
                    lineTo(w * 0.76f, h * 0.36f)
                }
                drawPath(path, primaryBrush, style = stroke)
            }
            "REFRESH" -> {
                drawArc(primaryBrush, -40f, 290f, false, Offset(w * 0.16f, h * 0.16f), Size(w * 0.68f, h * 0.68f), style = stroke)
                val arrow = Path().apply {
                    moveTo(w * 0.70f, h * 0.16f)
                    lineTo(w * 0.87f, h * 0.32f)
                    lineTo(w * 0.62f, h * 0.35f)
                    close()
                }
                drawPath(arrow, accentDot)
            }
            "FULLSCREEN" -> {
                val p = Path().apply {
                    moveTo(w * 0.15f, h * 0.36f); lineTo(w * 0.15f, h * 0.15f); lineTo(w * 0.36f, h * 0.15f)
                    moveTo(w * 0.64f, h * 0.15f); lineTo(w * 0.85f, h * 0.15f); lineTo(w * 0.85f, h * 0.36f)
                    moveTo(w * 0.85f, h * 0.64f); lineTo(w * 0.85f, h * 0.85f); lineTo(w * 0.64f, h * 0.85f)
                    moveTo(w * 0.36f, h * 0.85f); lineTo(w * 0.15f, h * 0.85f); lineTo(w * 0.15f, h * 0.64f)
                }
                drawPath(p, primaryBrush, style = stroke)
            }
            "EXIT_FULLSCREEN" -> {
                val p = Path().apply {
                    moveTo(w * 0.36f, h * 0.15f); lineTo(w * 0.36f, h * 0.36f); lineTo(w * 0.15f, h * 0.36f)
                    moveTo(w * 0.64f, h * 0.15f); lineTo(w * 0.64f, h * 0.36f); lineTo(w * 0.85f, h * 0.36f)
                    moveTo(w * 0.85f, h * 0.64f); lineTo(w * 0.64f, h * 0.64f); lineTo(w * 0.64f, h * 0.85f)
                    moveTo(w * 0.15f, h * 0.64f); lineTo(w * 0.36f, h * 0.64f); lineTo(w * 0.36f, h * 0.85f)
                }
                drawPath(p, primaryBrush, style = stroke)
            }
            "LOCK" -> {
                drawRoundRect(softFillBrush, Offset(w * 0.22f, h * 0.44f), Size(w * 0.56f, h * 0.42f), CornerRadius(w * 0.10f))
                drawRoundRect(primaryBrush, Offset(w * 0.22f, h * 0.44f), Size(w * 0.56f, h * 0.42f), CornerRadius(w * 0.10f), style = stroke)
                drawArc(primaryBrush, 180f, 180f, false, Offset(w * 0.31f, h * 0.14f), Size(w * 0.38f, h * 0.48f), style = stroke)
                drawCircle(accentDot, radius = w * 0.06f, center = Offset(w * 0.50f, h * 0.65f))
            }
            "MUTE" -> {
                val speaker = Path().apply {
                    moveTo(w * 0.16f, h * 0.38f); lineTo(w * 0.34f, h * 0.38f)
                    lineTo(w * 0.54f, h * 0.22f); lineTo(w * 0.54f, h * 0.78f)
                    lineTo(w * 0.34f, h * 0.62f); lineTo(w * 0.16f, h * 0.62f); close()
                }
                drawPath(speaker, primaryBrush)
                drawLine(liveDot, Offset(w * 0.66f, h * 0.38f), Offset(w * 0.86f, h * 0.62f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(liveDot, Offset(w * 0.86f, h * 0.38f), Offset(w * 0.66f, h * 0.62f), strokeWidth = sw, cap = StrokeCap.Round)
            }
            "VOLUME" -> {
                val speaker = Path().apply {
                    moveTo(w * 0.16f, h * 0.38f); lineTo(w * 0.34f, h * 0.38f)
                    lineTo(w * 0.54f, h * 0.22f); lineTo(w * 0.54f, h * 0.78f)
                    lineTo(w * 0.34f, h * 0.62f); lineTo(w * 0.16f, h * 0.62f); close()
                }
                drawPath(speaker, primaryBrush)
                drawArc(primaryBrush, -45f, 90f, false, Offset(w * 0.52f, h * 0.30f), Size(w * 0.24f, h * 0.40f), style = thinStroke)
                drawArc(accentDot, -45f, 90f, false, Offset(w * 0.56f, h * 0.20f), Size(w * 0.34f, h * 0.60f), style = thinStroke)
            }
            "AUDIO_TRACK" -> {
                drawCircle(primaryBrush, radius = w * 0.135f, center = Offset(w * 0.34f, h * 0.72f))
                drawLine(primaryBrush, Offset(w * 0.45f, h * 0.72f), Offset(w * 0.45f, h * 0.22f), strokeWidth = sw, cap = StrokeCap.Round)
                val flag = Path().apply {
                    moveTo(w * 0.45f, h * 0.22f)
                    lineTo(w * 0.77f, h * 0.30f)
                    lineTo(w * 0.77f, h * 0.45f)
                    lineTo(w * 0.45f, h * 0.37f)
                    close()
                }
                drawPath(flag, primaryBrush)
            }
            "SUBTITLES" -> {
                drawRoundRect(softFillBrush, Offset(w * 0.12f, h * 0.22f), Size(w * 0.76f, h * 0.56f), CornerRadius(w * 0.12f))
                drawRoundRect(primaryBrush, Offset(w * 0.12f, h * 0.22f), Size(w * 0.76f, h * 0.56f), CornerRadius(w * 0.12f), style = stroke)
                drawLine(accentDot, Offset(w * 0.24f, h * 0.54f), Offset(w * 0.44f, h * 0.54f), strokeWidth = thinSw, cap = StrokeCap.Round)
                drawLine(primaryBrush, Offset(w * 0.52f, h * 0.54f), Offset(w * 0.76f, h * 0.54f), strokeWidth = thinSw, cap = StrokeCap.Round)
                drawLine(primaryBrush, Offset(w * 0.24f, h * 0.67f), Offset(w * 0.62f, h * 0.67f), strokeWidth = thinSw, cap = StrokeCap.Round)
            }
            "REWIND_10" -> {
                drawArc(primaryBrush, -120f, 300f, false, Offset(w * 0.16f, h * 0.18f), Size(w * 0.68f, h * 0.68f), style = stroke)
                val arrow = Path().apply {
                    moveTo(w * 0.36f, h * 0.12f)
                    lineTo(w * 0.20f, h * 0.26f)
                    lineTo(w * 0.38f, h * 0.34f)
                }
                drawPath(arrow, accentDot, style = stroke)
            }
            "FORWARD_10" -> {
                drawArc(primaryBrush, -60f, -300f, false, Offset(w * 0.16f, h * 0.18f), Size(w * 0.68f, h * 0.68f), style = stroke)
                val arrow = Path().apply {
                    moveTo(w * 0.64f, h * 0.12f)
                    lineTo(w * 0.80f, h * 0.26f)
                    lineTo(w * 0.62f, h * 0.34f)
                }
                drawPath(arrow, accentDot, style = stroke)
            }
            "PREV" -> {
                drawLine(accentDot, Offset(w * 0.24f, h * 0.24f), Offset(w * 0.24f, h * 0.76f), strokeWidth = sw, cap = StrokeCap.Round)
                val tri = Path().apply {
                    moveTo(w * 0.76f, h * 0.24f)
                    lineTo(w * 0.34f, h * 0.50f)
                    lineTo(w * 0.76f, h * 0.76f)
                    close()
                }
                drawPath(tri, primaryBrush)
            }
            "NEXT" -> {
                drawLine(accentDot, Offset(w * 0.76f, h * 0.24f), Offset(w * 0.76f, h * 0.76f), strokeWidth = sw, cap = StrokeCap.Round)
                val tri = Path().apply {
                    moveTo(w * 0.24f, h * 0.24f)
                    lineTo(w * 0.66f, h * 0.50f)
                    lineTo(w * 0.24f, h * 0.76f)
                    close()
                }
                drawPath(tri, primaryBrush)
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
                drawPath(p, softFillBrush)
                drawPath(p, primaryBrush, style = stroke)
            }
            "DOWNLOAD" -> {
                drawLine(primaryBrush, Offset(w * 0.50f, h * 0.16f), Offset(w * 0.50f, h * 0.65f), strokeWidth = sw, cap = StrokeCap.Round)
                val arrow = Path().apply {
                    moveTo(w * 0.28f, h * 0.47f)
                    lineTo(w * 0.50f, h * 0.69f)
                    lineTo(w * 0.72f, h * 0.47f)
                }
                drawPath(arrow, primaryBrush, style = stroke)
                drawLine(accentDot, Offset(w * 0.20f, h * 0.84f), Offset(w * 0.80f, h * 0.84f), strokeWidth = sw, cap = StrokeCap.Round)
            }
            "TRASH" -> {
                drawLine(primaryBrush, Offset(w * 0.18f, h * 0.26f), Offset(w * 0.82f, h * 0.26f), strokeWidth = sw, cap = StrokeCap.Round)
                drawRoundRect(softFillBrush, Offset(w * 0.26f, h * 0.26f), Size(w * 0.48f, h * 0.58f), CornerRadius(w * 0.08f))
                drawRoundRect(primaryBrush, Offset(w * 0.26f, h * 0.26f), Size(w * 0.48f, h * 0.58f), CornerRadius(w * 0.08f), style = stroke)
                drawLine(primaryBrush, Offset(w * 0.40f, h * 0.16f), Offset(w * 0.60f, h * 0.16f), strokeWidth = sw, cap = StrokeCap.Round)
            }
            "APK" -> {
                drawRoundRect(softFillBrush, Offset(w * 0.18f, h * 0.22f), Size(w * 0.64f, h * 0.60f), CornerRadius(w * 0.12f))
                drawRoundRect(primaryBrush, Offset(w * 0.18f, h * 0.22f), Size(w * 0.64f, h * 0.60f), CornerRadius(w * 0.12f), style = stroke)
                drawLine(primaryBrush, Offset(w * 0.18f, h * 0.44f), Offset(w * 0.82f, h * 0.44f), strokeWidth = thinSw)
                drawLine(accentDot, Offset(w * 0.50f, h * 0.22f), Offset(w * 0.50f, h * 0.44f), strokeWidth = thinSw)
            }
            "USB" -> {
                drawRoundRect(softFillBrush, Offset(w * 0.30f, h * 0.34f), Size(w * 0.40f, h * 0.50f), CornerRadius(w * 0.09f))
                drawRoundRect(primaryBrush, Offset(w * 0.30f, h * 0.34f), Size(w * 0.40f, h * 0.50f), CornerRadius(w * 0.09f), style = stroke)
                drawRect(accentDot, Offset(w * 0.38f, h * 0.14f), Size(w * 0.24f, h * 0.20f), style = thinStroke)
            }
            "GRID" -> {
                drawRoundRect(softFillBrush, Offset(w * 0.16f, h * 0.16f), Size(w * 0.28f, h * 0.28f), CornerRadius(w * 0.07f))
                drawRoundRect(primaryBrush, Offset(w * 0.16f, h * 0.16f), Size(w * 0.28f, h * 0.28f), CornerRadius(w * 0.07f), style = stroke)
                drawRoundRect(softFillBrush, Offset(w * 0.56f, h * 0.16f), Size(w * 0.28f, h * 0.28f), CornerRadius(w * 0.07f))
                drawRoundRect(primaryBrush, Offset(w * 0.56f, h * 0.16f), Size(w * 0.28f, h * 0.28f), CornerRadius(w * 0.07f), style = stroke)
                drawRoundRect(softFillBrush, Offset(w * 0.16f, h * 0.56f), Size(w * 0.28f, h * 0.28f), CornerRadius(w * 0.07f))
                drawRoundRect(primaryBrush, Offset(w * 0.16f, h * 0.56f), Size(w * 0.28f, h * 0.28f), CornerRadius(w * 0.07f), style = stroke)
                drawRoundRect(softFillBrush, Offset(w * 0.56f, h * 0.56f), Size(w * 0.28f, h * 0.28f), CornerRadius(w * 0.07f))
                drawRoundRect(primaryBrush, Offset(w * 0.56f, h * 0.56f), Size(w * 0.28f, h * 0.28f), CornerRadius(w * 0.07f), style = stroke)
            }
            "LIST" -> {
                drawCircle(accentDot, radius = w * 0.06f, center = Offset(w * 0.20f, h * 0.28f))
                drawLine(primaryBrush, Offset(w * 0.34f, h * 0.28f), Offset(w * 0.84f, h * 0.28f), strokeWidth = sw, cap = StrokeCap.Round)
                drawCircle(accentDot, radius = w * 0.06f, center = Offset(w * 0.20f, h * 0.50f))
                drawLine(primaryBrush, Offset(w * 0.34f, h * 0.50f), Offset(w * 0.84f, h * 0.50f), strokeWidth = sw, cap = StrokeCap.Round)
                drawCircle(accentDot, radius = w * 0.06f, center = Offset(w * 0.20f, h * 0.72f))
                drawLine(primaryBrush, Offset(w * 0.34f, h * 0.72f), Offset(w * 0.84f, h * 0.72f), strokeWidth = sw, cap = StrokeCap.Round)
            }
            "CLOSE" -> {
                drawLine(primaryBrush, Offset(w * 0.24f, h * 0.24f), Offset(w * 0.76f, h * 0.76f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(primaryBrush, Offset(w * 0.76f, h * 0.24f), Offset(w * 0.24f, h * 0.76f), strokeWidth = sw, cap = StrokeCap.Round)
            }
            "HOME" -> {
                val houseFill = Path().apply {
                    moveTo(w * 0.50f, h * 0.17f)
                    lineTo(w * 0.80f, h * 0.45f)
                    lineTo(w * 0.76f, h * 0.84f)
                    lineTo(w * 0.24f, h * 0.84f)
                    lineTo(w * 0.20f, h * 0.45f)
                    close()
                }
                drawPath(houseFill, softFillBrush)
                val roof = Path().apply {
                    moveTo(w * 0.14f, h * 0.48f)
                    lineTo(w * 0.50f, h * 0.16f)
                    lineTo(w * 0.86f, h * 0.48f)
                }
                drawPath(roof, primaryBrush, style = stroke)
                val body = Path().apply {
                    moveTo(w * 0.24f, h * 0.44f)
                    lineTo(w * 0.24f, h * 0.84f)
                    lineTo(w * 0.76f, h * 0.84f)
                    lineTo(w * 0.76f, h * 0.44f)
                }
                drawPath(body, primaryBrush, style = stroke)
            }
            "SPARKLE" -> {
                val star = Path().apply {
                    moveTo(w * 0.50f, h * 0.08f)
                    quadraticTo(w * 0.55f, h * 0.45f, w * 0.92f, h * 0.50f)
                    quadraticTo(w * 0.55f, h * 0.55f, w * 0.50f, h * 0.92f)
                    quadraticTo(w * 0.45f, h * 0.55f, w * 0.08f, h * 0.50f)
                    quadraticTo(w * 0.45f, h * 0.45f, w * 0.50f, h * 0.08f)
                    close()
                }
                drawPath(star, primaryBrush)
            }
            "PLUS" -> {
                drawLine(primaryBrush, Offset(w * 0.50f, h * 0.20f), Offset(w * 0.50f, h * 0.80f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(primaryBrush, Offset(w * 0.20f, h * 0.50f), Offset(w * 0.80f, h * 0.50f), strokeWidth = sw, cap = StrokeCap.Round)
            }
            "BRIGHTNESS" -> {
                drawCircle(softFillBrush, radius = w * 0.22f)
                drawCircle(primaryBrush, radius = w * 0.22f, style = stroke)
                drawLine(primaryBrush, Offset(w * 0.50f, h * 0.08f), Offset(w * 0.50f, h * 0.19f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(primaryBrush, Offset(w * 0.50f, h * 0.81f), Offset(w * 0.50f, h * 0.92f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(primaryBrush, Offset(w * 0.08f, h * 0.50f), Offset(w * 0.19f, h * 0.50f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(primaryBrush, Offset(w * 0.81f, h * 0.50f), Offset(w * 0.92f, h * 0.50f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(accentDot, Offset(w * 0.20f, h * 0.20f), Offset(w * 0.28f, h * 0.28f), strokeWidth = thinSw, cap = StrokeCap.Round)
                drawLine(accentDot, Offset(w * 0.72f, h * 0.72f), Offset(w * 0.80f, h * 0.80f), strokeWidth = thinSw, cap = StrokeCap.Round)
                drawLine(accentDot, Offset(w * 0.80f, h * 0.20f), Offset(w * 0.72f, h * 0.28f), strokeWidth = thinSw, cap = StrokeCap.Round)
                drawLine(accentDot, Offset(w * 0.28f, h * 0.72f), Offset(w * 0.20f, h * 0.80f), strokeWidth = thinSw, cap = StrokeCap.Round)
            }
            "SLIDERS" -> {
                drawLine(primaryBrush, Offset(w * 0.14f, h * 0.28f), Offset(w * 0.86f, h * 0.28f), strokeWidth = thinSw, cap = StrokeCap.Round)
                drawCircle(accentDot, radius = w * 0.095f, center = Offset(w * 0.36f, h * 0.28f))
                drawLine(primaryBrush, Offset(w * 0.14f, h * 0.52f), Offset(w * 0.86f, h * 0.52f), strokeWidth = thinSw, cap = StrokeCap.Round)
                drawCircle(primaryBrush, radius = w * 0.095f, center = Offset(w * 0.68f, h * 0.52f))
                drawLine(primaryBrush, Offset(w * 0.14f, h * 0.76f), Offset(w * 0.86f, h * 0.76f), strokeWidth = thinSw, cap = StrokeCap.Round)
                drawCircle(liveDot, radius = w * 0.095f, center = Offset(w * 0.44f, h * 0.76f))
            }
            "CHECK" -> {
                val p = Path().apply {
                    moveTo(w * 0.20f, h * 0.52f)
                    lineTo(w * 0.42f, h * 0.74f)
                    lineTo(w * 0.82f, h * 0.28f)
                }
                drawPath(p, primaryBrush, style = stroke)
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
                if (type == "STAR_FILLED") {
                    drawPath(star, primaryBrush)
                } else {
                    drawPath(star, softFillBrush)
                    drawPath(star, primaryBrush, style = stroke)
                }
            }
            "SEARCH" -> {
                drawCircle(softFillBrush, radius = w * 0.28f, center = Offset(w * 0.44f, h * 0.44f))
                drawCircle(primaryBrush, radius = w * 0.28f, center = Offset(w * 0.44f, h * 0.44f), style = stroke)
                drawLine(accentDot, Offset(w * 0.65f, h * 0.65f), Offset(w * 0.86f, h * 0.86f), strokeWidth = sw * 1.15f, cap = StrokeCap.Round)
            }
            "QR_CODE" -> {
                val boxSize = Size(w * 0.30f, h * 0.30f)
                val cr = CornerRadius(w * 0.06f)
                drawRoundRect(primaryBrush, Offset(w * 0.14f, h * 0.14f), boxSize, cr, style = thinStroke)
                drawRect(accentDot, Offset(w * 0.23f, h * 0.23f), Size(w * 0.12f, h * 0.12f))
                drawRoundRect(primaryBrush, Offset(w * 0.56f, h * 0.14f), boxSize, cr, style = thinStroke)
                drawRect(accentDot, Offset(w * 0.65f, h * 0.23f), Size(w * 0.12f, h * 0.12f))
                drawRoundRect(primaryBrush, Offset(w * 0.14f, h * 0.56f), boxSize, cr, style = thinStroke)
                drawRect(accentDot, Offset(w * 0.23f, h * 0.65f), Size(w * 0.12f, h * 0.12f))
                drawRect(primaryBrush, Offset(w * 0.56f, h * 0.56f), Size(w * 0.13f, h * 0.13f))
                drawRect(accentDot, Offset(w * 0.73f, h * 0.73f), Size(w * 0.13f, h * 0.13f))
                drawRect(primaryBrush, Offset(w * 0.73f, h * 0.56f), Size(w * 0.13f, h * 0.10f))
                drawRect(primaryBrush, Offset(w * 0.56f, h * 0.75f), Size(w * 0.11f, h * 0.11f))
            }
            "KEYBOARD" -> {
                drawRoundRect(softFillBrush, Offset(w * 0.10f, h * 0.24f), Size(w * 0.80f, h * 0.52f), CornerRadius(w * 0.12f))
                drawRoundRect(primaryBrush, Offset(w * 0.10f, h * 0.24f), Size(w * 0.80f, h * 0.52f), CornerRadius(w * 0.12f), style = stroke)
                for (i in 0..3) {
                    val x = w * (0.22f + i * 0.16f)
                    drawCircle(accentDot, radius = w * 0.042f, center = Offset(x, h * 0.42f))
                }
                drawLine(primaryBrush, Offset(w * 0.26f, h * 0.60f), Offset(w * 0.74f, h * 0.60f), strokeWidth = thinSw, cap = StrokeCap.Round)
            }
            "EDIT" -> {
                // Crisp diagonal pencil icon for Rename actions
                val pencil = Path().apply {
                    moveTo(w * 0.66f, h * 0.14f)
                    lineTo(w * 0.86f, h * 0.34f)
                    lineTo(w * 0.36f, h * 0.84f)
                    lineTo(w * 0.14f, h * 0.86f)
                    lineTo(w * 0.16f, h * 0.64f)
                    close()
                }
                drawPath(pencil, softFillBrush)
                drawPath(pencil, primaryBrush, style = stroke)
                drawLine(accentDot, Offset(w * 0.56f, h * 0.24f), Offset(w * 0.76f, h * 0.44f), strokeWidth = thinSw, cap = StrokeCap.Round)
            }
            "INFO" -> {
                // Crisp circled 'i' icon for File/Video Info properties
                drawCircle(softFillBrush, radius = w * 0.41f)
                drawCircle(primaryBrush, radius = w * 0.41f, style = stroke)
                drawCircle(accentDot, radius = w * 0.065f, center = Offset(w * 0.50f, h * 0.31f))
                drawLine(primaryBrush, Offset(w * 0.50f, h * 0.45f), Offset(w * 0.50f, h * 0.72f), strokeWidth = sw, cap = StrokeCap.Round)
            }
            else -> {
                drawRoundRect(softFillBrush, Offset(w * 0.22f, h * 0.14f), Size(w * 0.56f, h * 0.72f), CornerRadius(w * 0.10f))
                drawRoundRect(primaryBrush, Offset(w * 0.22f, h * 0.14f), Size(w * 0.56f, h * 0.72f), CornerRadius(w * 0.10f), style = stroke)
            }
        }
    }
}
