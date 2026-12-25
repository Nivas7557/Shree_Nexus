package tv.shree.nexus.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

/**
 * Calm, GPU-cached Calligraphy "S" Ambient Watermark modeled on the ornate first "S"
 * of the Srinivas signature emblem.
 *
 * Uses zero infinite animations or moving sparkle/glitter segments so translucent glass
 * surfaces stay serene, flicker-free, and lock smoothly at 60fps on Android TV GPUs.
 */
@Composable
fun CalligraphicSAmbientShimmer(
    palette: NexusPalette,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .drawWithCache {
                val w = size.width
                val h = size.height

                // Fit the ornate calligraphic "S" comfortably across the workspace center-right
                val sH = (h * 0.62f).coerceIn(190f, 540f)
                val sW = sH * 1.18f
                val ox = w * 0.54f - sW * 0.50f
                val oy = h * 0.50f - sH * 0.50f

                fun px(u: Float) = ox + sW * u
                fun py(v: Float) = oy + sH * v

                // 1. Outer calligraphic contour of the ornate Srinivas "S"
                val outerContour = Path().apply {
                    moveTo(px(0.68f), py(0.08f))
                    cubicTo(px(0.56f), py(0.01f), px(0.36f), py(0.09f), px(0.32f), py(0.28f))
                    cubicTo(px(0.29f), py(0.41f), px(0.41f), py(0.48f), px(0.54f), py(0.51f))
                    cubicTo(px(0.69f), py(0.55f), px(0.75f), py(0.73f), px(0.60f), py(0.86f))
                    cubicTo(px(0.45f), py(0.97f), px(0.20f), py(0.91f), px(0.16f), py(0.74f))
                    cubicTo(px(0.13f), py(0.61f), px(0.25f), py(0.53f), px(0.35f), py(0.59f))
                    cubicTo(px(0.42f), py(0.63f), px(0.41f), py(0.73f), px(0.33f), py(0.75f))
                }

                // 2. Inner twin calligraphic contour paired along the stroke
                val innerContour = Path().apply {
                    moveTo(px(0.73f), py(0.11f))
                    cubicTo(px(0.61f), py(0.07f), px(0.45f), py(0.15f), px(0.42f), py(0.29f))
                    cubicTo(px(0.40f), py(0.38f), px(0.50f), py(0.43f), px(0.62f), py(0.47f))
                    cubicTo(px(0.78f), py(0.52f), px(0.84f), py(0.74f), px(0.67f), py(0.89f))
                    cubicTo(px(0.49f), py(1.01f), px(0.15f), py(0.96f), px(0.11f), py(0.75f))
                    cubicTo(px(0.08f), py(0.58f), px(0.22f), py(0.48f), px(0.36f), py(0.54f))
                }

                // 3. Signature sweeping flourish thread
                val flourishPath = Path().apply {
                    moveTo(px(0.02f), py(0.69f))
                    cubicTo(px(0.06f), py(0.44f), px(0.25f), py(0.45f), px(0.39f), py(0.38f))
                    cubicTo(px(0.57f), py(0.29f), px(0.72f), py(0.19f), px(0.74f), py(0.09f))
                    cubicTo(px(0.75f), py(0.03f), px(0.66f), py(0.03f), px(0.62f), py(0.12f))
                    cubicTo(px(0.54f), py(0.31f), px(0.46f), py(0.60f), px(0.36f), py(0.81f))
                    cubicTo(px(0.29f), py(0.95f), px(0.62f), py(0.96f), px(0.94f), py(0.84f))
                }

                val intensityScale = (if (palette.isMultiGradient) 1.15f else 0.90f) * palette.vibranceMultiplier.coerceIn(0.65f, 1.45f)

                val outerBrush = Brush.linearGradient(
                    colors = listOf(
                        palette.accent.copy(alpha = 0.085f * intensityScale),
                        palette.textPrimary.copy(alpha = 0.065f * intensityScale),
                        palette.secondary.copy(alpha = 0.085f * intensityScale)
                    ),
                    start = Offset(px(0.15f), py(0.05f)),
                    end = Offset(px(0.85f), py(0.95f))
                )
                val innerBrush = Brush.linearGradient(
                    colors = listOf(
                        palette.secondary.copy(alpha = 0.072f * intensityScale),
                        palette.accent.copy(alpha = 0.082f * intensityScale),
                        palette.textPrimary.copy(alpha = 0.055f * intensityScale)
                    ),
                    start = Offset(px(0.20f), py(0.05f)),
                    end = Offset(px(0.85f), py(0.95f))
                )
                val flourishBrush = Brush.horizontalGradient(
                    colors = listOf(
                        Color.Transparent,
                        palette.accent.copy(alpha = 0.062f * intensityScale),
                        palette.secondary.copy(alpha = 0.068f * intensityScale),
                        Color.Transparent
                    ),
                    startX = px(0.0f),
                    endX = px(0.98f)
                )

                val strokeOuter = Stroke(width = 1.25.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                val strokeInner = Stroke(width = 1.05.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                val strokeFlourish = Stroke(width = 0.90.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)

                onDrawBehind {
                    drawPath(flourishPath, brush = flourishBrush, style = strokeFlourish)
                    drawPath(outerContour, brush = outerBrush, style = strokeOuter)
                    drawPath(innerContour, brush = innerBrush, style = strokeInner)
                }
            }
    )
}
