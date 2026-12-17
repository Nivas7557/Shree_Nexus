package tv.shree.nexus.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

/**
 * Animated Calligraphy "S" Ambient Watermark modeled directly on the ornate first "S"
 * of the Srinivas signature emblem.
 *
 * Visual design:
 * - Renders BOTH sides (outer contour & inner contour) of the thick calligraphic "S" stroke
 *   plus its sweeping left entry flourish & lower spiral tail as gossamer hairlines (never heavy or muddy).
 * - Smooth luminous light-shimmer ribbons travel continuously along BOTH contour edges simultaneously
 *   ("like thick S edges being traced in starlight") using cached Path & PathMeasure instances for zero GC churn.
 * - Caller unmounts this layer during fullscreen video playback & live webpages so idle video playback incurs 0 GPU cost.
 */
@Composable
fun CalligraphicSAmbientShimmer(
    palette: NexusPalette,
    modifier: Modifier = Modifier
) {
    val infinite = rememberInfiniteTransition(label = "calligraphicSShimmer")
    val shimmerPhase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 6_800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "twinEdgeShimmerPhase"
    )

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

                // 1. OUTER CALLIGRAPHIC CONTOUR (left/outer border of the thick ornate Srinivas "S")
                val outerContour = Path().apply {
                    // Graceful tilted top-right apex loop matching the Srinivas first "S" crest
                    moveTo(px(0.68f), py(0.08f))
                    cubicTo(px(0.56f), py(0.01f), px(0.36f), py(0.09f), px(0.32f), py(0.28f))
                    cubicTo(px(0.29f), py(0.41f), px(0.41f), py(0.48f), px(0.54f), py(0.51f))
                    // Sweeping thick lower-right belly into deep ornate lower arc
                    cubicTo(px(0.69f), py(0.55f), px(0.75f), py(0.73f), px(0.60f), py(0.86f))
                    cubicTo(px(0.45f), py(0.97f), px(0.20f), py(0.91f), px(0.16f), py(0.74f))
                    // Classic calligraphic inner teardrop spiral curl on lower-left
                    cubicTo(px(0.13f), py(0.61f), px(0.25f), py(0.53f), px(0.35f), py(0.59f))
                    cubicTo(px(0.42f), py(0.63f), px(0.41f), py(0.73f), px(0.33f), py(0.75f))
                }

                // 2. INNER TWIN CALLIGRAPHIC CONTOUR (parallel right/inner border of the thick "S" stroke)
                val innerContour = Path().apply {
                    // Starts tightly paired at the crest, widens gracefully through the calligraphic swell, tapers at curl
                    moveTo(px(0.73f), py(0.11f))
                    cubicTo(px(0.61f), py(0.07f), px(0.45f), py(0.15f), px(0.42f), py(0.29f))
                    cubicTo(px(0.40f), py(0.38f), px(0.50f), py(0.43f), px(0.62f), py(0.47f))
                    // Twin parallel outer belly edge giving the unmistakable thick calligraphic ribbon silhouette
                    cubicTo(px(0.78f), py(0.52f), px(0.84f), py(0.74f), px(0.67f), py(0.89f))
                    cubicTo(px(0.49f), py(1.01f), px(0.15f), py(0.96f), px(0.11f), py(0.75f))
                    cubicTo(px(0.08f), py(0.58f), px(0.22f), py(0.48f), px(0.36f), py(0.54f))
                }

                // 3. ORNATE SIGNATURE FLOURISH (left sweeping entry loop + soaring crest loop + lower ribbon sweep)
                val flourishPath = Path().apply {
                    // Left swooping entry wave rising into the upper calligraphic loop (mirroring Srinivas signature)
                    moveTo(px(0.02f), py(0.69f))
                    cubicTo(px(0.06f), py(0.44f), px(0.25f), py(0.45f), px(0.39f), py(0.38f))
                    cubicTo(px(0.57f), py(0.29f), px(0.72f), py(0.19f), px(0.74f), py(0.09f))
                    cubicTo(px(0.75f), py(0.03f), px(0.66f), py(0.03f), px(0.62f), py(0.12f))
                    // Graceful descending diagonal calligraphy spine into bottom trailing ribbon
                    cubicTo(px(0.54f), py(0.31f), px(0.46f), py(0.60f), px(0.36f), py(0.81f))
                    cubicTo(px(0.29f), py(0.95f), px(0.62f), py(0.96f), px(0.94f), py(0.84f))
                }

                val outerMeasure = PathMeasure().apply { setPath(outerContour, false) }
                val innerMeasure = PathMeasure().apply { setPath(innerContour, false) }
                val flourishMeasure = PathMeasure().apply { setPath(flourishPath, false) }
                val segmentBuffer = Path()

                val intensityScale = if (palette.isMultiGradient) 1.0f else 0.88f

                // Whisper-clean static base contour strokes (airy & crisp, never muddy or distracting)
                val baseOuterBrush = Brush.linearGradient(
                    colors = listOf(
                        palette.accent.copy(alpha = 0.085f * intensityScale),
                        palette.textPrimary.copy(alpha = 0.070f * intensityScale),
                        palette.secondary.copy(alpha = 0.090f * intensityScale)
                    ),
                    start = Offset(px(0.15f), py(0.05f)),
                    end = Offset(px(0.85f), py(0.95f))
                )
                val baseInnerBrush = Brush.linearGradient(
                    colors = listOf(
                        palette.secondary.copy(alpha = 0.075f * intensityScale),
                        palette.accent.copy(alpha = 0.090f * intensityScale),
                        palette.textPrimary.copy(alpha = 0.060f * intensityScale)
                    ),
                    start = Offset(px(0.20f), py(0.05f)),
                    end = Offset(px(0.85f), py(0.95f))
                )
                val baseFlourishBrush = Brush.horizontalGradient(
                    colors = listOf(
                        Color.Transparent,
                        palette.accent.copy(alpha = 0.072f * intensityScale),
                        palette.secondary.copy(alpha = 0.078f * intensityScale),
                        Color.Transparent
                    ),
                    startX = px(0.0f),
                    endX = px(0.98f)
                )

                val baseStrokeOuter = Stroke(width = 1.25.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                val baseStrokeInner = Stroke(width = 1.05.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                val baseStrokeFlourish = Stroke(width = 0.90.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)

                val bloomStroke = Stroke(width = 5.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                val midStroke = Stroke(width = 2.3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                val coreStroke = Stroke(width = 1.15.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                val tipRadius = 2.6.dp.toPx()

                onDrawBehind {
                    // 1. Airy gossamer twin-edge outline of the calligraphic "S"
                    drawPath(flourishPath, brush = baseFlourishBrush, style = baseStrokeFlourish)
                    drawPath(outerContour, brush = baseOuterBrush, style = baseStrokeOuter)
                    drawPath(innerContour, brush = baseInnerBrush, style = baseStrokeInner)

                    // 2. Twin animated shimmer ribbons gliding simultaneously along BOTH sides of the thick "S"
                    drawTravellingRimShimmer(
                        measure = outerMeasure,
                        buffer = segmentBuffer,
                        phase = shimmerPhase,
                        arcFraction = 0.25f,
                        tint = palette.accent,
                        coreTint = Color.White,
                        alphaGain = 1.0f * intensityScale,
                        bloomStroke = bloomStroke,
                        midStroke = midStroke,
                        coreStroke = coreStroke,
                        tipRadius = tipRadius
                    )
                    drawTravellingRimShimmer(
                        measure = innerMeasure,
                        buffer = segmentBuffer,
                        phase = (shimmerPhase + 0.04f) % 1f,
                        arcFraction = 0.25f,
                        tint = palette.secondary,
                        coreTint = Color.White,
                        alphaGain = 0.96f * intensityScale,
                        bloomStroke = bloomStroke,
                        midStroke = midStroke,
                        coreStroke = coreStroke,
                        tipRadius = tipRadius
                    )

                    // 3. Soft counter-phase secondary glints keeping both rims gracefully luminous
                    drawTravellingRimShimmer(
                        measure = outerMeasure,
                        buffer = segmentBuffer,
                        phase = (shimmerPhase + 0.50f) % 1f,
                        arcFraction = 0.16f,
                        tint = palette.secondary,
                        coreTint = palette.textPrimary,
                        alphaGain = 0.62f * intensityScale,
                        bloomStroke = bloomStroke,
                        midStroke = midStroke,
                        coreStroke = coreStroke,
                        tipRadius = tipRadius * 0.78f
                    )
                    drawTravellingRimShimmer(
                        measure = innerMeasure,
                        buffer = segmentBuffer,
                        phase = (shimmerPhase + 0.54f) % 1f,
                        arcFraction = 0.16f,
                        tint = palette.accent,
                        coreTint = palette.textPrimary,
                        alphaGain = 0.58f * intensityScale,
                        bloomStroke = bloomStroke,
                        midStroke = midStroke,
                        coreStroke = coreStroke,
                        tipRadius = tipRadius * 0.78f
                    )

                    // 4. Delicate shimmer sweep gliding across the signature flourish
                    drawTravellingRimShimmer(
                        measure = flourishMeasure,
                        buffer = segmentBuffer,
                        phase = (shimmerPhase + 0.28f) % 1f,
                        arcFraction = 0.20f,
                        tint = palette.accent,
                        coreTint = Color.White,
                        alphaGain = 0.68f * intensityScale,
                        bloomStroke = bloomStroke,
                        midStroke = midStroke,
                        coreStroke = coreStroke,
                        tipRadius = tipRadius * 0.80f
                    )
                }
            }
    )
}

// Draw a directional comet-like shimmer segment (soft outer bloom -> luminous ribbon -> bright core + spark tip)
private fun DrawScope.drawTravellingRimShimmer(
    measure: PathMeasure,
    buffer: Path,
    phase: Float,
    arcFraction: Float,
    tint: Color,
    coreTint: Color,
    alphaGain: Float,
    bloomStroke: Stroke,
    midStroke: Stroke,
    coreStroke: Stroke,
    tipRadius: Float
) {
    val totalLen = measure.length
    if (totalLen <= 1f) return

    val headDist = (phase.coerceIn(0f, 1f)) * totalLen
    val segLen = totalLen * arcFraction
    val tailDist = (headDist - segLen).coerceAtLeast(0f)

    // Smooth entry/exit envelope so glints never pop abruptly at curve ends
    val headEnv = (headDist / (totalLen * 0.10f)).coerceIn(0f, 1f)
    val tailEnv = ((totalLen - headDist) / (totalLen * 0.10f)).coerceIn(0f, 1f)
    val envelope = (headEnv * tailEnv).coerceIn(0f, 1f)
    if (envelope <= 0.01f || headDist - tailDist <= 2f) return

    buffer.reset()
    if (!measure.getSegment(tailDist, headDist, buffer, true)) return

    val tailPos = measure.getPosition(tailDist)
    val headPos = measure.getPosition(headDist)
    if (tailPos == Offset.Unspecified || headPos == Offset.Unspecified) return
    val dx = headPos.x - tailPos.x
    val dy = headPos.y - tailPos.y
    if (dx * dx + dy * dy < 4f) return

    val bloomBrush = Brush.linearGradient(
        colors = listOf(
            Color.Transparent,
            tint.copy(alpha = 0.075f * alphaGain * envelope),
            tint.copy(alpha = 0.145f * alphaGain * envelope)
        ),
        start = tailPos,
        end = headPos
    )
    val midBrush = Brush.linearGradient(
        colors = listOf(
            Color.Transparent,
            tint.copy(alpha = 0.16f * alphaGain * envelope),
            tint.copy(alpha = 0.36f * alphaGain * envelope)
        ),
        start = tailPos,
        end = headPos
    )
    val coreBrush = Brush.linearGradient(
        colors = listOf(
            Color.Transparent,
            tint.copy(alpha = 0.24f * alphaGain * envelope),
            coreTint.copy(alpha = 0.62f * alphaGain * envelope)
        ),
        start = tailPos,
        end = headPos
    )

    drawPath(buffer, brush = bloomBrush, style = bloomStroke)
    drawPath(buffer, brush = midBrush, style = midStroke)
    drawPath(buffer, brush = coreBrush, style = coreStroke)

    // Soft needle-sharp leading glint dot at the shimmer tip
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                coreTint.copy(alpha = 0.56f * alphaGain * envelope),
                tint.copy(alpha = 0.20f * alphaGain * envelope),
                Color.Transparent
            ),
            center = headPos,
            radius = tipRadius * 2.4f
        ),
        radius = tipRadius * 2.4f,
        center = headPos
    )
}
