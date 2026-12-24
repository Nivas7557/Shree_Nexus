package tv.shree.nexus.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import tv.shree.nexus.R

/**
 * Razor-sharp, frameless, dynamically percentage-scaled "Srinivas" calligraphy signature logo.
 * - Default static mode (`animate = false`): zero infinite recompositions & zero idle GPU burn on TV boxes.
 * - Optional cinema shimmer mode (`animate = true`): continuous prismatic contour & diagonal sheen sweep.
 */
@Composable
fun SrinivasSignatureLogo(
    palette: NexusPalette,
    modifier: Modifier = Modifier,
    subtitle: String = "TV WORKSPACE",
    animate: Boolean = false
) {
    val logoBitmap = ImageBitmap.imageResource(id = R.drawable.srinivas_signature_logo)
    val edgeMaskBitmap = ImageBitmap.imageResource(id = R.drawable.srinivas_signature_edge_mask)
    val metrics = LocalNexusMetrics.current

    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val logoHeight = (maxWidth * 0.34f).coerceIn(metrics.scaledDp(38f, 30f, 48f), metrics.scaledDp(92f, 76f, 112f))
        val subFontSize = metrics.scaledSp((maxWidth.value * 0.049f).coerceIn(7.8f, 10.8f), min = 7.2f, max = 12f)
        val subSpacing = metrics.scaledSp((maxWidth.value * 0.013f).coerceIn(1.4f, 2.8f), min = 1.1f, max = 3.2f)

        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(metrics.scaledDp(3f, 2f, 4.5f))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(logoHeight)
            ) {
                if (animate) {
                    AnimatedSignatureCanvases(
                        palette = palette,
                        logoBitmap = logoBitmap,
                        edgeMaskBitmap = edgeMaskBitmap
                    )
                } else {
                    // Zero-recomposition static render (no infinite animation clock ticking in background)
                    SignatureCanvases(
                        palette = palette,
                        logoBitmap = logoBitmap,
                        edgeMaskBitmap = edgeMaskBitmap,
                        spectrumShift = 0.28f,
                        sheenProgress = null
                    )
                }
            }

            // Ultra-delicate prismatic reflection hairline harmonized to the active Nexus palette
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.72f)
                    .height(metrics.hairlineWidth)
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(
                                Color.Transparent,
                                palette.accent.copy(alpha = 0.52f),
                                palette.textPrimary.copy(alpha = 0.45f),
                                palette.secondary.copy(alpha = 0.56f),
                                palette.accent.copy(alpha = 0.42f),
                                Color.Transparent
                            )
                        )
                    )
            )

            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    color = palette.accent.copy(alpha = 0.85f),
                    fontSize = subFontSize,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = subSpacing
                )
            }
        }
    }
}

// Isolates infinite animation state so static mode allocates zero frame-driven transitions
@Composable
private fun AnimatedSignatureCanvases(
    palette: NexusPalette,
    logoBitmap: ImageBitmap,
    edgeMaskBitmap: ImageBitmap
) {
    val infiniteTransition = rememberInfiniteTransition(label = "srinivasLogoFx")

    val spectrumShift by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 5200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "edgeSpectrumShift"
    )

    val sheenProgress by infiniteTransition.animateFloat(
        initialValue = -0.35f,
        targetValue = 1.45f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "letterOnlySheenSweep"
    )

    SignatureCanvases(
        palette = palette,
        logoBitmap = logoBitmap,
        edgeMaskBitmap = edgeMaskBitmap,
        spectrumShift = spectrumShift,
        sheenProgress = sheenProgress
    )
}

// Shared two-layer offscreen canvas renderer for prismatic edge-light + crisp calligraphy strokes
@Composable
private fun SignatureCanvases(
    palette: NexusPalette,
    logoBitmap: ImageBitmap,
    edgeMaskBitmap: ImageBitmap,
    spectrumShift: Float,
    sheenProgress: Float?
) {
    // Cache prismatic edge stops by palette so animated signature sweeps allocate zero lists per frame
    val prismColors = androidx.compose.runtime.remember(palette) {
        listOf(
            palette.accent,
            palette.textPrimary.copy(alpha = 0.92f),
            palette.secondary,
            palette.accent.copy(alpha = 0.85f),
            palette.secondary.copy(alpha = 0.90f),
            palette.accent
        )
    }

    // LAYER 1: Crisp Prismatic Edge-Lighting tightly clipped to the letter rim alpha
    Canvas(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
    ) {
        val dstSize = fitSignatureSize(size.width, size.height, edgeMaskBitmap.width, edgeMaskBitmap.height)
        val dstOffset = IntOffset(
            ((size.width - dstSize.width) / 2f).toInt(),
            ((size.height - dstSize.height) / 2f).toInt()
        )
        drawImage(
            image = edgeMaskBitmap,
            dstOffset = dstOffset,
            dstSize = dstSize,
            filterQuality = FilterQuality.High
        )
        val shiftPx = size.width * spectrumShift
        drawRect(
            brush = Brush.linearGradient(
                colors = prismColors,
                start = Offset(-size.width + shiftPx, 0f),
                end = Offset(shiftPx, size.height * 0.30f),
                tileMode = TileMode.Repeated
            ),
            blendMode = BlendMode.SrcIn
        )
    }

    // LAYER 2: Razor-Sharp "Srinivas" Calligraphy + Optional Letter-Masked Diagonal Light Sweep
    Canvas(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
    ) {
        val dstSize = fitSignatureSize(size.width, size.height, logoBitmap.width, logoBitmap.height)
        val dstOffset = IntOffset(
            ((size.width - dstSize.width) / 2f).toInt(),
            ((size.height - dstSize.height) / 2f).toInt()
        )
        drawImage(
            image = logoBitmap,
            dstOffset = dstOffset,
            dstSize = dstSize,
            filterQuality = FilterQuality.High
        )

        if (sheenProgress != null) {
            val w = size.width
            val h = size.height
            val cx = w * sheenProgress
            val ribbonHalf = w * 0.135f
            drawRect(
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color.Transparent,
                        Color(0x45EA4335),
                        Color(0xD8FFF9EB),
                        Color(0xF5FFFFFF),
                        Color(0x6600F5D4),
                        Color.Transparent
                    ),
                    start = Offset(cx - ribbonHalf, 0f),
                    end = Offset(cx + ribbonHalf, h)
                ),
                blendMode = BlendMode.SrcAtop
            )
        }
    }
}

// Preserve exact calligraphy aspect ratio while fitting cleanly inside dynamic container bounds
private fun fitSignatureSize(availW: Float, availH: Float, bmpW: Int, bmpH: Int): IntSize {
    if (bmpW <= 0 || bmpH <= 0 || availW <= 0f || availH <= 0f) return IntSize(1, 1)
    val scale = minOf(availW / bmpW.toFloat(), availH / bmpH.toFloat())
    return IntSize(
        width = (bmpW * scale).toInt().coerceAtLeast(1),
        height = (bmpH * scale).toInt().coerceAtLeast(1)
    )
}
