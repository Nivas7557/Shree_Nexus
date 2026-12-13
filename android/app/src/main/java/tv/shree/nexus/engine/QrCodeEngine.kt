package tv.shree.nexus.engine

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Pure Kotlin ISO/IEC 18004 QR Code Matrix Generator (Byte Mode, Error Correction Level M, Versions 1..10).
 * Zero external dependencies — renders crisp high-contrast QR codes scannable from 5–8 feet away on Android TV!
 */
object QrCodeEngine {

    private data class VersionSpec(
        val version: Int,
        val totalCodewords: Int,
        val ecCodewordsPerBlock: Int,
        val numBlocksGroup1: Int,
        val dataCodewordsGroup1: Int,
        val numBlocksGroup2: Int = 0,
        val dataCodewordsGroup2: Int = 0,
        val alignmentCenters: IntArray = intArrayOf()
    ) {
        val totalDataCodewords: Int
            get() = numBlocksGroup1 * dataCodewordsGroup1 + numBlocksGroup2 * dataCodewordsGroup2
        val size: Int
            get() = version * 4 + 17
    }

    private val VERSION_SPECS_M = listOf(
        VersionSpec(1, 26, 10, 1, 16, alignmentCenters = intArrayOf()),
        VersionSpec(2, 44, 16, 1, 28, alignmentCenters = intArrayOf(6, 18)),
        VersionSpec(3, 70, 26, 1, 44, alignmentCenters = intArrayOf(6, 22)),
        VersionSpec(4, 100, 18, 2, 32, alignmentCenters = intArrayOf(6, 26)),
        VersionSpec(5, 134, 24, 2, 43, alignmentCenters = intArrayOf(6, 30)),
        VersionSpec(6, 172, 16, 4, 27, alignmentCenters = intArrayOf(6, 34)),
        VersionSpec(7, 196, 18, 4, 31, alignmentCenters = intArrayOf(6, 22, 38)),
        VersionSpec(8, 242, 22, 2, 38, 2, 39, alignmentCenters = intArrayOf(6, 24, 42)),
        VersionSpec(9, 292, 22, 3, 36, 2, 37, alignmentCenters = intArrayOf(6, 26, 46)),
        VersionSpec(10, 346, 26, 4, 43, 1, 44, alignmentCenters = intArrayOf(6, 28, 50))
    )

    private val GF_EXP = IntArray(512)
    private val GF_LOG = IntArray(256)

    init {
        var x = 1
        for (i in 0 until 255) {
            GF_EXP[i] = x
            GF_LOG[x] = i
            x = x shl 1
            if (x and 0x100 != 0) x = x xor 0x11D
        }
        for (i in 255 until 512) {
            GF_EXP[i] = GF_EXP[i - 255]
        }
    }

    private fun gfMul(a: Int, b: Int): Int {
        if (a == 0 || b == 0) return 0
        return GF_EXP[GF_LOG[a] + GF_LOG[b]]
    }

    private fun rsGeneratorPoly(degree: Int): IntArray {
        var poly = intArrayOf(1)
        for (i in 0 until degree) {
            val next = IntArray(poly.size + 1)
            val factor = GF_EXP[i]
            for (j in poly.indices) {
                next[j] = next[j] xor poly[j]
                next[j + 1] = next[j + 1] xor gfMul(poly[j], factor)
            }
            poly = next
        }
        return poly
    }

    private fun rsComputeRemainder(data: IntArray, ecLen: Int): IntArray {
        val gen = rsGeneratorPoly(ecLen)
        val rem = IntArray(ecLen)
        for (b in data) {
            val factor = b xor rem[0]
            System.arraycopy(rem, 1, rem, 0, ecLen - 1)
            rem[ecLen - 1] = 0
            if (factor != 0) {
                for (i in 0 until ecLen) {
                    rem[i] = rem[i] xor gfMul(gen[i + 1], factor)
                }
            }
        }
        return rem
    }

    fun encode(text: String): Array<BooleanArray> {
        val bytes = text.toByteArray(Charsets.UTF_8)
        val spec = VERSION_SPECS_M.firstOrNull { s ->
            val countBits = if (s.version <= 9) 8 else 16
            val capacityBytes = (s.totalDataCodewords * 8 - 4 - countBits) / 8
            bytes.size <= capacityBytes
        } ?: VERSION_SPECS_M.last()

        val countBits = if (spec.version <= 9) 8 else 16
        val maxBytes = (spec.totalDataCodewords * 8 - 4 - countBits) / 8
        val payload = if (bytes.size > maxBytes) bytes.copyOf(maxBytes) else bytes

        val bits = ArrayList<Int>(spec.totalDataCodewords * 8)
        fun appendBits(value: Int, count: Int) {
            for (i in count - 1 downTo 0) bits.add((value ushr i) and 1)
        }

        appendBits(0b0100, 4) // Byte mode
        appendBits(payload.size, countBits)
        for (b in payload) appendBits(b.toInt() and 0xFF, 8)
        val totalDataBits = spec.totalDataCodewords * 8
        val termBits = minOf(4, totalDataBits - bits.size)
        appendBits(0, termBits)
        while (bits.size % 8 != 0) bits.add(0)

        var padToggle = true
        while (bits.size < totalDataBits) {
            appendBits(if (padToggle) 0xEC else 0x11, 8)
            padToggle = !padToggle
        }

        val dataCodewords = IntArray(spec.totalDataCodewords) { i ->
            var v = 0
            for (b in 0 until 8) v = (v shl 1) or bits[i * 8 + b]
            v
        }

        val dataBlocks = ArrayList<IntArray>()
        val ecBlocks = ArrayList<IntArray>()
        var offset = 0
        repeat(spec.numBlocksGroup1) {
            val block = dataCodewords.copyOfRange(offset, offset + spec.dataCodewordsGroup1)
            offset += spec.dataCodewordsGroup1
            dataBlocks.add(block)
            ecBlocks.add(rsComputeRemainder(block, spec.ecCodewordsPerBlock))
        }
        repeat(spec.numBlocksGroup2) {
            val block = dataCodewords.copyOfRange(offset, offset + spec.dataCodewordsGroup2)
            offset += spec.dataCodewordsGroup2
            dataBlocks.add(block)
            ecBlocks.add(rsComputeRemainder(block, spec.ecCodewordsPerBlock))
        }

        val interleaved = ArrayList<Int>(spec.totalCodewords)
        val maxDataBlockLen = maxOf(spec.dataCodewordsGroup1, spec.dataCodewordsGroup2)
        for (i in 0 until maxDataBlockLen) {
            for (block in dataBlocks) if (i < block.size) interleaved.add(block[i])
        }
        for (i in 0 until spec.ecCodewordsPerBlock) {
            for (ec in ecBlocks) interleaved.add(ec[i])
        }

        val n = spec.size
        val modules = Array(n) { BooleanArray(n) }
        val isFunction = Array(n) { BooleanArray(n) }

        fun setFunc(r: Int, c: Int, dark: Boolean) {
            if (r in 0 until n && c in 0 until n) {
                modules[r][c] = dark
                isFunction[r][c] = true
            }
        }

        fun drawFinder(top: Int, left: Int) {
            for (dr in -1..7) {
                for (dc in -1..7) {
                    val r = top + dr
                    val c = left + dc
                    if (r !in 0 until n || c !in 0 until n) continue
                    val dark = if (dr in 0..6 && dc in 0..6) {
                        maxOf(kotlin.math.abs(dr - 3), kotlin.math.abs(dc - 3)) != 2
                    } else false
                    setFunc(r, c, dark)
                }
            }
        }

        drawFinder(0, 0)
        drawFinder(0, n - 7)
        drawFinder(n - 7, 0)

        for (i in 8 until n - 8) {
            setFunc(6, i, i % 2 == 0)
            setFunc(i, 6, i % 2 == 0)
        }

        for (r in spec.alignmentCenters) {
            for (c in spec.alignmentCenters) {
                if (isFunction[r][c]) continue
                for (dr in -2..2) {
                    for (dc in -2..2) {
                        setFunc(r + dr, c + dc, maxOf(kotlin.math.abs(dr), kotlin.math.abs(dc)) != 1)
                    }
                }
            }
        }

        for (i in 0..8) {
            if (i != 6) {
                setFunc(8, i, false)
                setFunc(i, 8, false)
            }
        }
        for (i in 0..7) {
            setFunc(8, n - 1 - i, false)
            setFunc(n - 1 - i, 8, false)
        }
        setFunc(n - 8, 8, true)

        if (spec.version >= 7) {
            val verBits = computeVersionBits(spec.version)
            for (i in 0 until 18) {
                val dark = ((verBits ushr i) and 1) != 0
                val a = n - 11 + (i % 3)
                val b = i / 3
                setFunc(a, b, dark)
                setFunc(b, a, dark)
            }
        }

        var bitIdx = 0
        val totalBits = interleaved.size * 8
        var upward = true
        var col = n - 1
        while (col >= 1) {
            if (col == 6) col--
            for (step in 0 until n) {
                val row = if (upward) n - 1 - step else step
                for (dc in 0..1) {
                    val c = col - dc
                    if (!isFunction[row][c]) {
                        val dark = if (bitIdx < totalBits) {
                            val cw = interleaved[bitIdx ushr 3]
                            ((cw ushr (7 - (bitIdx and 7))) and 1) != 0
                        } else false
                        modules[row][c] = dark
                        bitIdx++
                    }
                }
            }
            upward = !upward
            col -= 2
        }

        var bestMask = 0
        var bestScore = Int.MAX_VALUE
        var bestMatrix = modules
        for (mask in 0..7) {
            val candidate = Array(n) { r ->
                BooleanArray(n) { c ->
                    val v = modules[r][c]
                    if (!isFunction[r][c] && shouldInvert(mask, r, c)) !v else v
                }
            }
            applyFormatBits(candidate, mask)
            val score = computePenalty(candidate)
            if (score < bestScore) {
                bestScore = score
                bestMask = mask
                bestMatrix = candidate
            }
        }
        applyFormatBits(bestMatrix, bestMask)
        return bestMatrix
    }

    private fun shouldInvert(mask: Int, r: Int, c: Int): Boolean = when (mask) {
        0 -> (r + c) % 2 == 0
        1 -> r % 2 == 0
        2 -> c % 3 == 0
        3 -> (r + c) % 3 == 0
        4 -> ((r / 2) + (c / 3)) % 2 == 0
        5 -> (r * c) % 2 + (r * c) % 3 == 0
        6 -> ((r * c) % 2 + (r * c) % 3) % 2 == 0
        else -> ((r + c) % 2 + (r * c) % 3) % 2 == 0
    }

    private fun computeFormatBits(mask: Int): Int {
        val data = (0b00 shl 3) or (mask and 0x7)
        var rem = data
        repeat(10) { rem = (rem shl 1) xor ((rem ushr 9) * 0x537) }
        return ((data shl 10) or rem) xor 0x5412
    }

    private fun computeVersionBits(version: Int): Int {
        var rem = version
        repeat(12) { rem = (rem shl 1) xor ((rem ushr 11) * 0x1F25) }
        return (version shl 12) or rem
    }

    private fun applyFormatBits(matrix: Array<BooleanArray>, mask: Int) {
        val n = matrix.size
        val bits = computeFormatBits(mask)
        for (i in 0..5) matrix[8][i] = ((bits ushr i) and 1) != 0
        matrix[8][7] = ((bits ushr 6) and 1) != 0
        matrix[8][8] = ((bits ushr 7) and 1) != 0
        matrix[7][8] = ((bits ushr 8) and 1) != 0
        for (i in 9..14) matrix[14 - i][8] = ((bits ushr i) and 1) != 0

        for (i in 0..7) matrix[n - 1 - i][8] = ((bits ushr i) and 1) != 0
        for (i in 8..14) matrix[8][n - 15 + i] = ((bits ushr i) and 1) != 0
        matrix[n - 8][8] = true
    }

    private fun computePenalty(m: Array<BooleanArray>): Int {
        val n = m.size
        var penalty = 0
        for (r in 0 until n) {
            var runLen = 1
            for (c in 1 until n) {
                if (m[r][c] == m[r][c - 1]) {
                    runLen++
                    if (runLen == 5) penalty += 3 else if (runLen > 5) penalty += 1
                } else runLen = 1
            }
        }
        for (c in 0 until n) {
            var runLen = 1
            for (r in 1 until n) {
                if (m[r][c] == m[r - 1][c]) {
                    runLen++
                    if (runLen == 5) penalty += 3 else if (runLen > 5) penalty += 1
                } else runLen = 1
            }
        }
        for (r in 0 until n - 1) {
            for (c in 0 until n - 1) {
                val v = m[r][c]
                if (v == m[r][c + 1] && v == m[r + 1][c] && v == m[r + 1][c + 1]) penalty += 3
            }
        }
        return penalty
    }
}

/**
 * Large, ultra-crisp black-on-white QR code composable with guaranteed ISO 4-module white quiet zone
 * and exact integer-pixel module sizing so phone cameras lock onto it instantly from 5–8 feet away.
 */
@Composable
fun LargeTvQrCodeCard(
    data: String,
    size: Dp = 280.dp,
    quietZonePadding: Dp = 18.dp,
    modifier: Modifier = Modifier
) {
    val matrix = remember(data) { QrCodeEngine.encode(data) }
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(18.dp))
            .background(Color.White),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val n = matrix.size
            if (n <= 0) return@Canvas
            val minPadPx = quietZonePadding.toPx()
            val canvasPx = minOf(this.size.width, this.size.height)
            // Enforce at least 4 modules of pure white quiet zone on all 4 sides (ISO/IEC 18004 requirement)
            val maxGridFromPadding = (canvasPx - minPadPx * 2f).coerceAtLeast(n * 2f)
            val cellFromPadding = kotlin.math.floor(maxGridFromPadding / n)
            val cellFromQuietModules = kotlin.math.floor(canvasPx / (n + 8f))
            val cell = minOf(cellFromPadding, cellFromQuietModules).coerceAtLeast(2f)
            val qrSpan = cell * n
            val offsetX = kotlin.math.floor((this.size.width - qrSpan) * 0.5f)
            val offsetY = kotlin.math.floor((this.size.height - qrSpan) * 0.5f)
            for (r in 0 until n) {
                val row = matrix[r]
                val y = offsetY + r * cell
                for (c in 0 until n) {
                    if (row[c]) {
                        drawRect(
                            color = Color.Black,
                            topLeft = Offset(offsetX + c * cell, y),
                            size = Size(cell, cell)
                        )
                    }
                }
            }
        }
    }
}
