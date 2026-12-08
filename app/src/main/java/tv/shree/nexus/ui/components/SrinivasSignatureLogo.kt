package tv.shree.nexus.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tv.shree.nexus.R

/**
 * Custom animated "Srinivas" calligraphy signature logo banner featuring:
 * 1. Colorful Google-inspired prismatic edge-lighting flowing seamlessly along every letter edge.
 * 2. Netflix-style cinematic 32-degree diagonal volumetric light beam sweeping smoothly across the strokes.
 */
@Composable
fun SrinivasSignatureLogo(
    palette: NexusPalette,
    modifier: Modifier = Modifier,
    subtitle: String = "TV WORKSPACE"
) {
    val logoBitmap = ImageBitmap.imageResource(id = R.drawable.srinivas_signature_logo)
    val edgeMaskBitmap = ImageBitmap.imageResource(id = R.drawable.srinivas_signature_edge_mask)

    val infiniteTransition = rememberInfiniteTransition(label = "srinivasLogoFx")

    // Smooth continuous prismatic color flow around the letter edges (Google-style colorful edge lighting)
    val spectrumShift by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 5200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "edgeSpectrumShift"
    )

    // Cinematic diagonal beam sweep (Netflix-style light ray gliding across with a gentle breath between sweeps)
    val beamProgress by infiniteTransition.animateFloat(
        initialValue = -0.55f,
        targetValue = 1.65f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 4200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "diagonalBeamSweep"
    )

    // Google-inspired vibrant multi-spectrum edge colors
    val prismColors = listOf(
        Color(0xFF4285F4), // Electric Blue
        Color(0xFF00F5D4), // Neon Cyan
        Color(0xFF34A853), // Emerald Green
        Color(0xFFFBBC05), // Luminous Gold
        Color(0xFFEA4335), // Crimson Red
        Color(0xFFD946EF), // Radiant Magenta
        Color(0xFF4285F4)  // Seamless Loop Back to Blue
    )

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(62.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(
                    Brush.linearGradient(
                        colors = listOf(
                            Color(0x4D090D18),
                            Color(0x2E151B2E),
                            Color(0x4D070B14)
                        )
                    )
                )
                .border(
                    width = 0.85.dp,
                    brush = Brush.linearGradient(
                        colors = listOf(
                            Color(0xFF4285F4).copy(alpha = 0.45f),
                            Color(0xFFEA4335).copy(alpha = 0.35f),
                            Color(0xFFFBBC05).copy(alpha = 0.42f),
                            Color(0xFF34A853).copy(alpha = 0.42f)
                        )
                    ),
                    shape = RoundedCornerShape(14.dp)
                )
        ) {
            // LAYER 1: Ambient Netflix-Style Volumetric Diagonal Light Ray sweeping across backdrop
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val cx = w * beamProgress
                val beamW = w * 0.28f
                val slant = h * 0.62f

                val beamPath = Path().apply {
                    moveTo(cx - beamW * 0.5f + slant, 0f)
                    lineTo(cx + beamW * 0.5f + slant, 0f)
                    lineTo(cx + beamW * 0.5f - slant, h)
                    lineTo(cx - beamW * 0.5f - slant, h)
                    close()
                }
                drawPath(
                    path = beamPath,
                    brush = Brush.linearGradient(
                        colors = listOf(
                            Color.Transparent,
                            Color(0x22EA4335),
                            Color(0x3DFFE6B0),
                            Color(0x284285F4),
                            Color.Transparent
                        ),
                        start = Offset(cx - beamW * 0.7f, 0f),
                        end = Offset(cx + beamW * 0.7f, h)
                    )
                )
            }

            // LAYER 2: Flowing Colorful Prismatic Edge-Lighting tightly hugging every "Srinivas" letter contour
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 4.dp, vertical = 3.dp)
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
                    dstSize = dstSize
                )
                val shiftPx = size.width * spectrumShift
                drawRect(
                    brush = Brush.linearGradient(
                        colors = prismColors,
                        start = Offset(-size.width + shiftPx, 0f),
                        end = Offset(shiftPx, size.height * 0.35f),
                        tileMode = TileMode.Repeated
                    ),
                    blendMode = BlendMode.SrcIn
                )
            }

            // LAYER 3: Authentic Rose-Gold "Srinivas" Calligraphy + Masked Diagonal Specular Cinema Beam Sweep
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 4.dp, vertical = 3.dp)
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
                    dstSize = dstSize
                )

                // Masked crisp diagonal light ribbon gliding strictly across the metallic calligraphy strokes
                val w = size.width
                val h = size.height
                val cx = w * beamProgress
                val ribbonHalf = w * 0.16f
                drawRect(
                    brush = Brush.linearGradient(
                        colors = listOf(
                            Color.Transparent,
                            Color(0x55EA4335),
                            Color(0xDDFFF9EB),
                            Color(0xEEFFFFFF),
                            Color(0x7000F5D4),
                            Color.Transparent
                        ),
                        start = Offset(cx - ribbonHalf, 0f),
                        end = Offset(cx + ribbonHalf, h * 0.95f)
                    ),
                    blendMode = BlendMode.SrcAtop
                )
            }

            // Subtle bottom prismatic reflection hairline
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth(0.76f)
                    .height(1.2.dp)
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(
                                Color.Transparent,
                                Color(0xFF4285F4).copy(alpha = 0.70f),
                                Color(0xFFEA4335).copy(alpha = 0.65f),
                                Color(0xFFFBBC05).copy(alpha = 0.75f),
                                Color(0xFF34A853).copy(alpha = 0.70f),
                                Color.Transparent
                            )
                        )
                    )
            )
        }

        if (subtitle.isNotBlank()) {
            Text(
                text = subtitle,
                color = palette.accent.copy(alpha = 0.85f),
                fontSize = 8.5.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 2.4.sp
            )
        }
    }
}

// Preserve exact calligraphy aspect ratio while fitting cleanly inside the sidebar header bounds
private fun fitSignatureSize(availW: Float, availH: Float, bmpW: Int, bmpH: Int): IntSize {
    if (bmpW <= 0 || bmpH <= 0 || availW <= 0f || availH <= 0f) return IntSize(1, 1)
    val scale = minOf(availW / bmpW.toFloat(), availH / bmpH.toFloat())
    return IntSize(
        width = (bmpW * scale).toInt().coerceAtLeast(1),
        height = (bmpH * scale).toInt().coerceAtLeast(1)
    )
}
