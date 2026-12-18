package tv.shree.nexus.engine

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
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
import java.nio.charset.StandardCharsets
import kotlin.math.abs
import kotlin.math.floor

/**
 * Pure-Kotlin ISO/IEC 18004 Byte-mode QR Code Generator (Error Correction Level M, Versions 1..10).
 *
 * Matrix indexing convention throughout this generator is matrix[row][col]:
 * - Top-left is (row = 0, col = 0)
 * - Copy 1 format bits travel down col = 8 (rows 0..8) and left across row = 8 (cols 7..0)
 * - Copy 2 format bits travel left across row = 8 (cols n-1..n-8) and down col = 8 (rows n-7..n-1)
 */
object QrMatrixGenerator {

    private data class VersionSpec(
        val version: Int,
        val size: Int,
        val totalDataCodewords: Int,
        val ecCodewordsPerBlock: Int,
        val blocksGroup1: Int,
        val dataBytesGroup1: Int,
        val blocksGroup2: Int = 0,
        val dataBytesGroup2: Int = 0,
        val alignmentCenters: IntArray = intArrayOf()
    )

    // Exact ISO/IEC 18004 EC Level M specifications for Versions 1 through 10
    private val SPECS_M = arrayOf(
        VersionSpec(1, 21, 16, 10, 1, 16, alignmentCenters = intArrayOf()),
        VersionSpec(2, 25, 28, 16, 1, 28, alignmentCenters = intArrayOf(6, 18)),
        VersionSpec(3, 29, 44, 26, 1, 44, alignmentCenters = intArrayOf(6, 22)),
        VersionSpec(4, 33, 64, 18, 2, 32, alignmentCenters = intArrayOf(6, 26)),
        VersionSpec(5, 37, 86, 24, 2, 43, alignmentCenters = intArrayOf(6, 30)),
        VersionSpec(6, 41, 108, 16, 4, 27, alignmentCenters = intArrayOf(6, 34)),
        VersionSpec(7, 45, 124, 18, 4, 31, alignmentCenters = intArrayOf(6, 22, 38)),
        VersionSpec(8, 49, 154, 22, 2, 38, 2, 39, alignmentCenters = intArrayOf(6, 24, 42)),
        VersionSpec(9, 53, 182, 22, 3, 36, 2, 37, alignmentCenters = intArrayOf(6, 26, 46)),
        VersionSpec(10, 57, 216, 26, 4, 43, 1, 44, alignmentCenters = intArrayOf(6, 28, 50))
    )

    private val GF_EXP = IntArray(512)
    private val GF_LOG = IntArray(256)

    init {
        var value = 1
        for (i in 0 until 255) {
            GF_EXP[i] = value
            GF_EXP[i + 255] = value
            GF_LOG[value] = i
            value = value shl 1
            if ((value and 0x100) != 0) {
                value = value xor 0x11D
            }
        }
    }

    private fun gfMul(a: Int, b: Int): Int {
        if (a == 0 || b == 0) return 0
        return GF_EXP[GF_LOG[a] + GF_LOG[b]]
    }

    private fun rsGeneratorPoly(degree: Int): IntArray {
        val poly = IntArray(degree)
        poly[degree - 1] = 1
        var root = 1
        for (i in 0 until degree) {
            for (j in 0 until degree) {
                poly[j] = gfMul(poly[j], root)
                if (j + 1 < degree) {
                    poly[j] = poly[j] xor poly[j + 1]
                }
            }
            root = gfMul(root, 0x02)
        }
        return poly
    }

    private fun rsComputeRemainder(data: IntArray, divisor: IntArray): IntArray {
        val deg = divisor.size
        val rem = IntArray(deg)
        for (b in data) {
            val factor = b xor rem[0]
            for (i in 0 until deg - 1) {
                rem[i] = rem[i + 1] xor gfMul(divisor[i], factor)
            }
            rem[deg - 1] = gfMul(divisor[deg - 1], factor)
        }
        return rem
    }

    fun encode(text: String): Array<BooleanArray> {
        val utf8Bytes = text.toByteArray(StandardCharsets.UTF_8)
        val rawLength = utf8Bytes.size
        val spec = SPECS_M.firstOrNull { spec ->
            val charCountBits = if (spec.version < 10) 8 else 16
            val neededBits = 4 + charCountBits + rawLength * 8
            neededBits <= spec.totalDataCodewords * 8
        } ?: SPECS_M.last()

        val charCountBits = if (spec.version < 10) 8 else 16
        val maxDataBytes = (spec.totalDataCodewords * 8 - 4 - charCountBits) / 8
        val payloadCount = rawLength.coerceAtMost(maxDataBytes)

        // Build Byte-mode bit stream: mode (0100) + length + payload + terminator + 0xEC/0x11 pad
        val bitBuffer = ArrayList<Int>(spec.totalDataCodewords * 8)
        fun pushBits(value: Int, count: Int) {
            for (bit in count - 1 downTo 0) {
                bitBuffer.add((value ushr bit) and 1)
            }
        }
        pushBits(0b0100, 4)
        pushBits(payloadCount, charCountBits)
        for (i in 0 until payloadCount) {
            pushBits(utf8Bytes[i].toInt() and 0xFF, 8)
        }
        val dataBitCapacity = spec.totalDataCodewords * 8
        val terminatorBits = minOf(4, dataBitCapacity - bitBuffer.size)
        pushBits(0, terminatorBits)
        while ((bitBuffer.size % 8) != 0) {
            bitBuffer.add(0)
        }
        val dataCodewords = IntArray(spec.totalDataCodewords)
        var cwIdx = 0
        var i = 0
        while (i < bitBuffer.size && cwIdx < dataCodewords.size) {
            var b = 0
            for (k in 0 until 8) {
                b = (b shl 1) or bitBuffer[i + k]
            }
            dataCodewords[cwIdx++] = b
            i += 8
        }
        var padCycle = 0
        while (cwIdx < dataCodewords.size) {
            dataCodewords[cwIdx++] = if ((padCycle and 1) == 0) 0xEC else 0x11
            padCycle++
        }

        // Split data across RS blocks and compute EC codewords per block
        val totalBlocks = spec.blocksGroup1 + spec.blocksGroup2
        val dataBlocks = ArrayList<IntArray>(totalBlocks)
        val ecBlocks = ArrayList<IntArray>(totalBlocks)
        val rsDivisor = rsGeneratorPoly(spec.ecCodewordsPerBlock)
        var cursor = 0
        repeat(spec.blocksGroup1) {
            val block = dataCodewords.copyOfRange(cursor, cursor + spec.dataBytesGroup1)
            cursor += spec.dataBytesGroup1
            dataBlocks.add(block)
            ecBlocks.add(rsComputeRemainder(block, rsDivisor))
        }
        repeat(spec.blocksGroup2) {
            val block = dataCodewords.copyOfRange(cursor, cursor + spec.dataBytesGroup2)
            cursor += spec.dataBytesGroup2
            dataBlocks.add(block)
            ecBlocks.add(rsComputeRemainder(block, rsDivisor))
        }

        // Interleave data codewords followed by error-correction codewords
        val totalCodewords = spec.totalDataCodewords + totalBlocks * spec.ecCodewordsPerBlock
        val interleaved = IntArray(totalCodewords)
        var outIdx = 0
        val maxBlockDataLen = maxOf(spec.dataBytesGroup1, spec.dataBytesGroup2)
        for (pos in 0 until maxBlockDataLen) {
            for (blk in dataBlocks) {
                if (pos < blk.size) interleaved[outIdx++] = blk[pos]
            }
        }
        for (pos in 0 until spec.ecCodewordsPerBlock) {
            for (ec in ecBlocks) {
                interleaved[outIdx++] = ec[pos]
            }
        }

        val n = spec.size
        val modules = Array(n) { BooleanArray(n) }
        val isFunction = Array(n) { BooleanArray(n) }

        fun setFunctionModule(row: Int, col: Int, dark: Boolean) {
            if (row in 0 until n && col in 0 until n) {
                modules[row][col] = dark
                isFunction[row][col] = true
            }
        }

        // 1. Finder patterns (7x7) + 1-module white separator
        fun drawFinderPattern(top: Int, left: Int) {
            for (dr in -1..7) {
                for (dc in -1..7) {
                    val r = top + dr
                    val c = left + dc
                    if (r !in 0 until n || c !in 0 until n) continue
                    val dark = if (dr in 0..6 && dc in 0..6) {
                        maxOf(abs(dr - 3), abs(dc - 3)) != 2
                    } else {
                        false
                    }
                    setFunctionModule(r, c, dark)
                }
            }
        }
        drawFinderPattern(0, 0)
        drawFinderPattern(0, n - 7)
        drawFinderPattern(n - 7, 0)

        // 2. Timing patterns (row 6 and col 6)
        for (pos in 8 until n - 8) {
            val dark = (pos and 1) == 0
            setFunctionModule(6, pos, dark)
            setFunctionModule(pos, 6, dark)
        }

        // 3. Alignment patterns (skipping only the 3 finder regions, never row/col 6 timing overlap)
        val centers = spec.alignmentCenters
        for (r in centers) {
            for (c in centers) {
                val overlapsTopLeft = r <= 8 && c <= 8
                val overlapsTopRight = r <= 8 && c >= n - 9
                val overlapsBottomLeft = r >= n - 9 && c <= 8
                if (overlapsTopLeft || overlapsTopRight || overlapsBottomLeft) continue
                for (dr in -2..2) {
                    for (dc in -2..2) {
                        setFunctionModule(r + dr, c + dc, maxOf(abs(dr), abs(dc)) != 1)
                    }
                }
            }
        }

        // 4. Reserve format information modules and fixed dark module
        for (idx in 0..8) {
            if (idx != 6) {
                setFunctionModule(idx, 8, false)
                setFunctionModule(8, idx, false)
            }
        }
        for (idx in 0..7) {
            setFunctionModule(8, n - 1 - idx, false)
            setFunctionModule(n - 1 - idx, 8, false)
        }
        setFunctionModule(n - 8, 8, true)

        // 5. Version information blocks for Version 7+
        if (spec.version >= 7) {
            val verBits = computeVersionBits(spec.version)
            for (bit in 0 until 18) {
                val dark = ((verBits ushr bit) and 1) != 0
                val a = n - 11 + (bit % 3)
                val b = bit / 3
                setFunctionModule(a, b, dark)
                setFunctionModule(b, a, dark)
            }
        }

        // 6. Place zigzag codewords from bottom-right
        var bitPos = 0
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
                        val dark = if (bitPos < totalBits) {
                            val cw = interleaved[bitPos ushr 3]
                            ((cw ushr (7 - (bitPos and 7))) and 1) != 0
                        } else {
                            false
                        }
                        modules[row][c] = dark
                        bitPos++
                    }
                }
            }
            upward = !upward
            col -= 2
        }

        // 7. Evaluate all 8 mask patterns using complete ISO/IEC 18004 N1..N4 penalty rules
        var bestMask = 0
        var bestScore = Int.MAX_VALUE
        var bestMatrix = modules
        for (mask in 0..7) {
            val candidate = Array(n) { r ->
                BooleanArray(n) { c ->
                    val raw = modules[r][c]
                    if (!isFunction[r][c] && shouldInvert(mask, r, c)) !raw else raw
                }
            }
            applyFormatBits(candidate, mask)
            val score = computeIsoPenalty(candidate)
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
        // EC Level M format indicator is 00
        val data = (0b00 shl 3) or (mask and 0x7)
        var rem = data
        repeat(10) {
            rem = (rem shl 1) xor ((rem ushr 9) * 0x537)
        }
        return ((data shl 10) or rem) xor 0x5412
    }

    private fun computeVersionBits(version: Int): Int {
        var rem = version
        repeat(12) {
            rem = (rem shl 1) xor ((rem ushr 11) * 0x1F25)
        }
        return (version shl 12) or rem
    }

    private fun applyFormatBits(matrix: Array<BooleanArray>, mask: Int) {
        val n = matrix.size
        val bits = computeFormatBits(mask)
        fun bit(pos: Int): Boolean = ((bits ushr pos) and 1) != 0

        // Copy 1 around top-left finder: bits 0..7 descend col 8, bits 8..14 travel left across row 8
        for (i in 0..5) matrix[i][8] = bit(i)
        matrix[7][8] = bit(6)
        matrix[8][8] = bit(7)
        matrix[8][7] = bit(8)
        for (i in 9..14) matrix[8][14 - i] = bit(i)

        // Copy 2 split across top-right (row 8, cols n-1..n-8) and bottom-left (rows n-7..n-1, col 8)
        for (i in 0..7) matrix[8][n - 1 - i] = bit(i)
        for (i in 8..14) matrix[n - 15 + i][8] = bit(i)
        matrix[n - 8][8] = true
    }

    private fun computeIsoPenalty(m: Array<BooleanArray>): Int {
        val n = m.size
        var penalty = 0
        var darkCount = 0

        // Rule N1 (runs of 5+) & Rule N3 (1:1:3:1:1 pattern) on rows
        for (r in 0 until n) {
            var runLen = 1
            var finderHist = 0
            for (c in 0 until n) {
                val isDark = m[r][c]
                if (isDark) darkCount++
                if (c > 0) {
                    if (isDark == m[r][c - 1]) {
                        runLen++
                        if (runLen == 5) penalty += 3 else if (runLen > 5) penalty += 1
                    } else {
                        runLen = 1
                    }
                }
                finderHist = ((finderHist shl 1) or if (isDark) 1 else 0) and 0x7FF
                if (c >= 10 && (finderHist == 0b10111010000 || finderHist == 0b00001011101)) {
                    penalty += 40
                }
            }
        }

        // Rule N1 & Rule N3 on columns
        for (c in 0 until n) {
            var runLen = 1
            var finderHist = 0
            for (r in 0 until n) {
                val isDark = m[r][c]
                if (r > 0) {
                    if (isDark == m[r - 1][c]) {
                        runLen++
                        if (runLen == 5) penalty += 3 else if (runLen > 5) penalty += 1
                    } else {
                        runLen = 1
                    }
                }
                finderHist = ((finderHist shl 1) or if (isDark) 1 else 0) and 0x7FF
                if (r >= 10 && (finderHist == 0b10111010000 || finderHist == 0b00001011101)) {
                    penalty += 40
                }
            }
        }

        // Rule N2: 2x2 same-color blocks
        for (r in 0 until n - 1) {
            for (c in 0 until n - 1) {
                val v = m[r][c]
                if (v == m[r][c + 1] && v == m[r + 1][c] && v == m[r + 1][c + 1]) {
                    penalty += 3
                }
            }
        }

        // Rule N4: Balance of dark vs light modules centered at 50%
        val total = n * n
        val k = (abs(darkCount * 2 - total) * 10) / total
        penalty += k * 10
        return penalty
    }
}

/**
 * High-contrast black-on-white QR code composable with guaranteed ISO 4.5+ module quiet zone
 * and exact integer-pixel grid alignment so mobile camera scanners lock reliably across living-room distances.
 */
@Composable
fun TvQrCodeCard(
    data: String,
    size: Dp? = null,
    quietZonePadding: Dp? = null,
    modifier: Modifier = Modifier
) {
    val tokens = tv.shree.nexus.ui.components.LocalNexusTokens.current
    val resolvedSize = size ?: tokens.qrDisplaySize
    val resolvedQuietZone = quietZonePadding ?: tokens.qrQuietZonePadding
    val matrix = remember(data) { QrMatrixGenerator.encode(data) }
    Box(
        modifier = modifier
            .size(resolvedSize)
            .clip(RoundedCornerShape(tokens.radiusMd)),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            // Paint solid white canvas background first so rounded corners never clip inside the quiet zone
            drawRect(color = Color.White, topLeft = Offset.Zero, size = this.size)
            val n = matrix.size
            if (n <= 0) return@Canvas
            val minPadPx = resolvedQuietZone.toPx()
            val canvasPx = minOf(this.size.width, this.size.height)
            val cellFromPadding = floor((canvasPx - minPadPx * 2f).coerceAtLeast(n * 2f) / n)
            val cellFromQuietModules = floor(canvasPx / (n + 9f))
            val cell = minOf(cellFromPadding, cellFromQuietModules).coerceAtLeast(2f)
            val qrSpan = cell * n
            val offsetX = floor((this.size.width - qrSpan) * 0.5f)
            val offsetY = floor((this.size.height - qrSpan) * 0.5f)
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
