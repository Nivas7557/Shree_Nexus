package tv.shree.nexus.ui.components

import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color

/**
 * Lightweight ambient background tint bus driven by the currently focused TV card
 * (Live TV channel, Video item, YourTube card). Reading [tintColor] exclusively inside
 * the ambient background layer keeps focus traversal zero-recomposition across grids.
 */
@Stable
class AmbientGlowController(
    var enabled: Boolean = true
) {
    var tintColor by mutableStateOf<Color?>(null)
        private set

    fun publish(color: Color?) {
        if (enabled) {
            if (tintColor != color) {
                tintColor = color
            }
        } else if (tintColor != null) {
            tintColor = null
        }
    }

    fun clear() {
        if (tintColor != null) {
            tintColor = null
        }
    }
}

val LocalAmbientGlow = compositionLocalOf<AmbientGlowController?> { null }

/**
 * Shared jewel-tone swatch resolver used by Live TV monogram badges and dynamic
 * ambient background blooming so both stay visually harmonious at zero runtime cost.
 */
val NexusJewelSwatches: List<Pair<Color, Color>> = listOf(
    Color(0xFF00D6A3) to Color(0xFF0095FF),
    Color(0xFF9B5BFF) to Color(0xFFEA4C89),
    Color(0xFFFF5E8E) to Color(0xFFFF965B),
    Color(0xFF2D8EFF) to Color(0xFF00D2B4),
    Color(0xFF00C9FF) to Color(0xFF8E2DE2),
    Color(0xFFFF9F1C) to Color(0xFFFF4D6D),
    Color(0xFF10E59E) to Color(0xFF38B6FF)
)

fun resolveJewelSwatch(seed: String): Pair<Color, Color> {
    if (seed.isBlank()) return NexusJewelSwatches[0]
    val idx = (seed.hashCode() and 0x7FFFFFFF) % NexusJewelSwatches.size
    return NexusJewelSwatches[idx]
}

/**
 * Lightweight zero-dependency vibrant color sampler for thumbnail Bitmaps.
 * Samples an 8x8 interior grid in HSV space and picks the most vivid balanced color
 * so ambient background tinting stays instantaneous with zero Palette library bloat.
 */
fun extractVibrantBitmapColor(bitmap: android.graphics.Bitmap?): Color? {
    if (bitmap == null || bitmap.isRecycled || bitmap.width < 8 || bitmap.height < 8) return null
    return runCatching {
        val hsv = FloatArray(3)
        var bestScore = -1f
        var bestColor: Int? = null
        val stepX = (bitmap.width / 8).coerceAtLeast(1)
        val stepY = (bitmap.height / 8).coerceAtLeast(1)
        for (gx in 1 until 8) {
            val x = (gx * stepX).coerceIn(0, bitmap.width - 1)
            for (gy in 1 until 8) {
                val y = (gy * stepY).coerceIn(0, bitmap.height - 1)
                val pixel = bitmap.getPixel(x, y)
                if (android.graphics.Color.alpha(pixel) < 180) continue
                android.graphics.Color.colorToHSV(pixel, hsv)
                val sat = hsv[1]
                val lum = hsv[2]
                if (lum < 0.22f || lum > 0.94f) continue
                // Reward rich saturation balanced near mid-high luminance
                val score = sat * (1f - kotlin.math.abs(lum - 0.62f))
                if (score > bestScore) {
                    bestScore = score
                    bestColor = pixel
                }
            }
        }
        bestColor?.let { px ->
            android.graphics.Color.colorToHSV(px, hsv)
            hsv[1] = hsv[1].coerceIn(0.45f, 0.88f)
            hsv[2] = hsv[2].coerceIn(0.58f, 0.92f)
            Color(android.graphics.Color.HSVToColor(hsv))
        }
    }.getOrNull()
}
