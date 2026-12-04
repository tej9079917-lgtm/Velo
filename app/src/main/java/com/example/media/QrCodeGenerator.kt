package com.example.media

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.core.graphics.createBitmap

/**
 * Pure-Kotlin offline ISO/IEC 18004 QR Code (Model 2, Byte Mode, ECC-L, Versions 1..10) generator.
 * Renders crisp high-contrast Bitmaps for instant URL sharing and PNG export with zero external dependencies.
 */
object QrCodeGenerator {

    private data class VersionSpec(
        val version: Int,
        val size: Int,
        val totalCodewords: Int,
        val ecPerBlock: Int,
        val numBlocks: Int,
        val alignments: IntArray
    )

    private val VERSION_SPECS = listOf(
        VersionSpec(1, 21, 26, 7, 1, intArrayOf()),
        VersionSpec(2, 25, 44, 10, 1, intArrayOf(6, 18)),
        VersionSpec(3, 29, 70, 15, 1, intArrayOf(6, 22)),
        VersionSpec(4, 33, 100, 20, 1, intArrayOf(6, 26)),
        VersionSpec(5, 37, 134, 26, 1, intArrayOf(6, 30)),
        VersionSpec(6, 41, 172, 18, 2, intArrayOf(6, 34)),
        VersionSpec(7, 45, 196, 20, 2, intArrayOf(6, 22, 38)),
        VersionSpec(8, 49, 242, 24, 2, intArrayOf(6, 24, 42)),
        VersionSpec(9, 53, 292, 30, 2, intArrayOf(6, 26, 46)),
        VersionSpec(10, 57, 346, 18, 4, intArrayOf(6, 28, 50))
    )

    private val GF_EXP = IntArray(512)
    private val GF_LOG = IntArray(256)

    init {
        var x = 1
        for (i in 0 until 255) {
            GF_EXP[i] = x
            GF_LOG[x] = i
            x = x shl 1
            if ((x and 0x100) != 0) x = x xor 0x11D
        }
        for (i in 255 until 512) GF_EXP[i] = GF_EXP[i - 255]
    }

    private fun gfMul(a: Int, b: Int): Int {
        if (a == 0 || b == 0) return 0
        return GF_EXP[GF_LOG[a] + GF_LOG[b]]
    }

    private fun rsGenerator(degree: Int): IntArray {
        var poly = intArrayOf(1)
        for (i in 0 until degree) {
            val next = IntArray(poly.size + 1)
            val root = GF_EXP[i]
            for (j in poly.indices) {
                next[j] = next[j] xor poly[j]
                next[j + 1] = next[j + 1] xor gfMul(poly[j], root)
            }
            poly = next
        }
        return poly
    }

    private fun rsRemainder(data: IntArray, ecLen: Int): IntArray {
        val gen = rsGenerator(ecLen)
        val rem = IntArray(ecLen)
        for (b in data) {
            val factor = b xor rem[0]
            for (j in 0 until ecLen - 1) rem[j] = rem[j + 1]
            rem[ecLen - 1] = 0
            if (factor != 0) {
                for (j in 0 until ecLen) {
                    rem[j] = rem[j] xor gfMul(gen[j + 1], factor)
                }
            }
        }
        return rem
    }

    fun generateBitmap(
        content: String,
        pixelSize: Int = 640,
        quietZoneModules: Int = 4,
        foregroundColor: Int = Color.BLACK,
        backgroundColor: Int = Color.WHITE
    ): Bitmap? {
        val matrix = encodeMatrix(content) ?: return null
        val n = matrix.size
        val totalModules = n + quietZoneModules * 2
        val modulePx = (pixelSize / totalModules).coerceAtLeast(4)
        val outSize = totalModules * modulePx
        val bmp = createBitmap(outSize, outSize, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(backgroundColor)
        val paint = Paint().apply {
            color = foregroundColor
            style = Paint.Style.FILL
            isAntiAlias = false
        }
        for (r in 0 until n) {
            for (c in 0 until n) {
                if (matrix[r][c]) {
                    val left = ((c + quietZoneModules) * modulePx).toFloat()
                    val top = ((r + quietZoneModules) * modulePx).toFloat()
                    canvas.drawRect(left, top, left + modulePx, top + modulePx, paint)
                }
            }
        }
        return bmp
    }

    fun encodeMatrix(text: String): Array<BooleanArray>? {
        val rawBytes = text.toByteArray(Charsets.UTF_8).let {
            if (it.size > 268) it.copyOf(268) else it
        }
        val spec = VERSION_SPECS.firstOrNull { s ->
            val dataCap = s.totalCodewords - s.ecPerBlock * s.numBlocks
            val charBits = if (s.version < 10) 8 else 16
            val neededBits = 4 + charBits + rawBytes.size * 8
            neededBits <= dataCap * 8
        } ?: return null

        val dataCap = spec.totalCodewords - spec.ecPerBlock * spec.numBlocks
        val bits = ArrayList<Int>(dataCap * 8)
        fun pushBits(value: Int, count: Int) {
            for (i in count - 1 downTo 0) bits.add((value ushr i) and 1)
        }
        // Byte mode indicator (0100)
        pushBits(0x4, 4)
        pushBits(rawBytes.size, if (spec.version < 10) 8 else 16)
        for (b in rawBytes) pushBits(b.toInt() and 0xFF, 8)
        // Terminator up to 4 zero bits
        val term = (dataCap * 8 - bits.size).coerceAtMost(4)
        repeat(term) { bits.add(0) }
        while (bits.size % 8 != 0) bits.add(0)
        val padBytes = intArrayOf(0xEC, 0x11)
        var padIdx = 0
        while (bits.size < dataCap * 8) {
            pushBits(padBytes[padIdx % 2], 8)
            padIdx++
        }

        val dataBytes = IntArray(dataCap) { i ->
            var v = 0
            for (b in 0 until 8) v = (v shl 1) or bits[i * 8 + b]
            v
        }

        // Split blocks & interleave
        val shortLen = dataCap / spec.numBlocks
        val longCount = dataCap % spec.numBlocks
        val shortCount = spec.numBlocks - longCount
        val dataBlocks = ArrayList<IntArray>(spec.numBlocks)
        val ecBlocks = ArrayList<IntArray>(spec.numBlocks)
        var offset = 0
        for (b in 0 until spec.numBlocks) {
            val len = shortLen + if (b >= shortCount) 1 else 0
            val slice = dataBytes.copyOfRange(offset, offset + len)
            offset += len
            dataBlocks.add(slice)
            ecBlocks.add(rsRemainder(slice, spec.ecPerBlock))
        }

        val finalCodewords = ArrayList<Int>(spec.totalCodewords)
        val maxDataLen = shortLen + if (longCount > 0) 1 else 0
        for (i in 0 until maxDataLen) {
            for (blk in dataBlocks) {
                if (i < blk.size) finalCodewords.add(blk[i])
            }
        }
        for (i in 0 until spec.ecPerBlock) {
            for (ec in ecBlocks) finalCodewords.add(ec[i])
        }

        val size = spec.size
        val modules = Array(size) { BooleanArray(size) }
        val isFunc = Array(size) { BooleanArray(size) }

        fun setFunc(r: Int, c: Int, dark: Boolean) {
            if (r in 0 until size && c in 0 until size) {
                modules[r][c] = dark
                isFunc[r][c] = true
            }
        }

        fun drawFinder(r0: Int, c0: Int) {
            for (dr in -1..7) {
                for (dc in -1..7) {
                    val r = r0 + dr
                    val c = c0 + dc
                    if (r !in 0 until size || c !in 0 until size) continue
                    val dark = dr in 0..6 && dc in 0..6 && (
                        dr == 0 || dr == 6 || dc == 0 || dc == 6 || (dr in 2..4 && dc in 2..4)
                    )
                    setFunc(r, c, dark)
                }
            }
        }

        drawFinder(0, 0)
        drawFinder(0, size - 7)
        drawFinder(size - 7, 0)

        // Timing patterns
        for (i in 8 until size - 8) {
            setFunc(6, i, i % 2 == 0)
            setFunc(i, 6, i % 2 == 0)
        }

        // Alignment patterns
        for (ar in spec.alignments) {
            for (ac in spec.alignments) {
                if (isFunc[ar][ac]) continue
                for (dr in -2..2) {
                    for (dc in -2..2) {
                        val d = maxOf(kotlin.math.abs(dr), kotlin.math.abs(dc))
                        setFunc(ar + dr, ac + dc, d != 1)
                    }
                }
            }
        }

        // Reserve format info strips & dark module
        for (i in 0..8) {
            if (!isFunc[8][i]) isFunc[8][i] = true
            if (!isFunc[i][8]) isFunc[i][8] = true
        }
        for (i in size - 8 until size) {
            isFunc[8][i] = true
            isFunc[i][8] = true
        }
        setFunc(size - 8, 8, true)

        // Version info (Versions 7..10)
        if (spec.version >= 7) {
            var vBits = spec.version shl 12
            var rem = vBits
            for (i in 17 downTo 12) {
                if (((rem ushr i) and 1) != 0) rem = rem xor (0x1F25 shl (i - 12))
            }
            vBits = vBits or rem
            for (i in 0 until 18) {
                val bit = ((vBits ushr i) and 1) != 0
                val a = size - 11 + (i % 3)
                val b = i / 3
                setFunc(a, b, bit)
                setFunc(b, a, bit)
            }
        }

        // Zigzag data placement
        val bitStream = ArrayList<Boolean>(finalCodewords.size * 8)
        for (cw in finalCodewords) {
            for (b in 7 downTo 0) bitStream.add(((cw ushr b) and 1) != 0)
        }
        var bitIdx = 0
        var col = size - 1
        var upward = true
        while (col > 0) {
            if (col == 6) col--
            for (step in 0 until size) {
                val r = if (upward) size - 1 - step else step
                for (dc in 0..1) {
                    val c = col - dc
                    if (!isFunc[r][c]) {
                        val dark = if (bitIdx < bitStream.size) bitStream[bitIdx++] else false
                        // Mask 0: (r + c) % 2 == 0
                        modules[r][c] = dark xor ((r + c) % 2 == 0)
                    }
                }
            }
            upward = !upward
            col -= 2
        }

        // Format info for ECC-L (01) + Mask 0 (000) => 5-bit data 0b01000 => 15-bit BCH + XOR 0x5412 = 0x77C4
        val fmt = 0x77C4
        val fmtCoords1 = arrayOf(
            8 to 0, 8 to 1, 8 to 2, 8 to 3, 8 to 4, 8 to 5, 8 to 7, 8 to 8,
            7 to 8, 5 to 8, 4 to 8, 3 to 8, 2 to 8, 1 to 8, 0 to 8
        )
        for (i in 0 until 15) {
            val bit = ((fmt ushr (14 - i)) and 1) != 0
            val (r1, c1) = fmtCoords1[i]
            modules[r1][c1] = bit
            if (i < 8) {
                modules[size - 1 - i][8] = bit
            } else {
                modules[8][size - 15 + i] = bit
            }
        }

        return modules
    }
}
