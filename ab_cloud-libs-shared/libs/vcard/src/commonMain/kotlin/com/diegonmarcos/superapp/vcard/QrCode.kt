package com.diegonmarcos.superapp.vcard

/**
 * #2490 the QR code of the Websites cards, encoded in common code so the APK and the web page draw the same one (byte mode, error
 * correction M, versions 1-40; the construction of ISO/IEC 18004). Websites2035Test decodes what it makes with zxing.
 */
object QrCode {
    private val ECC_PER_BLOCK = intArrayOf(10, 16, 26, 18, 24, 16, 18, 22, 22, 26, 30, 22, 22, 24, 24, 28, 28, 26, 26, 26, 26, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28)
    private val BLOCKS = intArrayOf(1, 1, 1, 2, 2, 4, 4, 4, 5, 5, 5, 8, 9, 9, 10, 10, 11, 13, 14, 16, 17, 17, 18, 20, 21, 23, 25, 26, 28, 29, 31, 33, 35, 37, 38, 40, 43, 45, 47, 49)

    private fun rawModules(v: Int): Int {
        var r = (16 * v + 128) * v + 64
        if (v >= 2) {
            val a = v / 7 + 2
            r -= (25 * a - 10) * a - 55
            if (v >= 7) r -= 36
        }
        return r
    }

    private fun dataCodewords(v: Int) = rawModules(v) / 8 - ECC_PER_BLOCK[v - 1] * BLOCKS[v - 1]

    private fun multiply(x: Int, y: Int): Int {
        var z = 0
        for (i in 7 downTo 0) {
            z = (z shl 1) xor ((z ushr 7) * 0x11D)
            z = z xor (((y ushr i) and 1) * x)
        }
        return z and 0xFF
    }

    private fun divisor(degree: Int): IntArray {
        val r = IntArray(degree).also { it[degree - 1] = 1 }
        var root = 1
        repeat(degree) {
            for (j in 0 until degree) {
                r[j] = multiply(r[j], root)
                if (j + 1 < degree) r[j] = r[j] xor r[j + 1]
            }
            root = multiply(root, 2)
        }
        return r
    }

    private fun remainder(data: IntArray, div: IntArray): IntArray {
        val r = IntArray(div.size)
        for (b in data) {
            val f = b xor r[0]
            for (i in 0 until r.size - 1) r[i] = r[i + 1]
            r[r.size - 1] = 0
            for (i in r.indices) r[i] = r[i] xor multiply(div[i], f)
        }
        return r
    }

    /** The data codewords of [bytes] for version [v]: mode, count, data, terminator, padding. */
    private fun codewords(bytes: ByteArray, v: Int): IntArray {
        val bits = ArrayList<Int>()
        fun put(value: Int, n: Int) { for (i in n - 1 downTo 0) bits.add((value ushr i) and 1) }
        put(4, 4)
        put(bytes.size, if (v < 10) 8 else 16)
        bytes.forEach { put(it.toInt() and 0xFF, 8) }
        val capacity = dataCodewords(v) * 8
        put(0, minOf(4, capacity - bits.size))
        put(0, (8 - bits.size % 8) % 8)
        var pad = 0xEC
        while (bits.size < capacity) { put(pad, 8); pad = pad xor (0xEC xor 0x11) }
        return IntArray(capacity / 8) { i -> (0 until 8).fold(0) { a, k -> (a shl 1) or bits[i * 8 + k] } }
    }

    /** Error correction per block, then the blocks interleaved. */
    private fun interleave(data: IntArray, v: Int): IntArray {
        val blocks = BLOCKS[v - 1]
        val ecc = ECC_PER_BLOCK[v - 1]
        val raw = rawModules(v) / 8
        val short = blocks - raw % blocks
        val shortData = raw / blocks - ecc
        val div = divisor(ecc)
        var k = 0
        val parts = (0 until blocks).map { i ->
            val d = data.copyOfRange(k, k + shortData + if (i < short) 0 else 1)
            k += d.size
            d to remainder(d, div)
        }
        val out = ArrayList<Int>(raw)
        for (i in 0..shortData) parts.forEach { (d, _) -> if (i < d.size) out.add(d[i]) }
        for (i in 0 until ecc) parts.forEach { (_, e) -> out.add(e[i]) }
        return out.toIntArray()
    }

    private class Grid(val size: Int) {
        val dark = Array(size) { BooleanArray(size) }
        val fixed = Array(size) { BooleanArray(size) }
        fun set(x: Int, y: Int, on: Boolean) { dark[y][x] = on; fixed[y][x] = true }
    }

    private fun bit(v: Int, i: Int) = (v ushr i) and 1 != 0

    private fun drawFormat(g: Grid, mask: Int) {
        var rem = mask   // the two bits of level M are 00
        repeat(10) { rem = (rem shl 1) xor ((rem ushr 9) * 0x537) }
        val b = ((mask shl 10) or rem) xor 0x5412
        for (i in 0..5) g.set(8, i, bit(b, i))
        g.set(8, 7, bit(b, 6)); g.set(8, 8, bit(b, 7)); g.set(7, 8, bit(b, 8))
        for (i in 9 until 15) g.set(14 - i, 8, bit(b, i))
        for (i in 0 until 8) g.set(g.size - 1 - i, 8, bit(b, i))
        for (i in 8 until 15) g.set(8, g.size - 15 + i, bit(b, i))
        g.set(8, g.size - 8, true)
    }

    private fun drawPatterns(g: Grid, v: Int) {
        val n = g.size
        for (i in 0 until n) { g.set(6, i, i % 2 == 0); g.set(i, 6, i % 2 == 0) }
        for ((cx, cy) in listOf(3 to 3, n - 4 to 3, 3 to n - 4)) for (dy in -4..4) for (dx in -4..4) {
            val d = maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy))
            if (cx + dx in 0 until n && cy + dy in 0 until n) g.set(cx + dx, cy + dy, d != 2 && d != 4)
        }
        if (v >= 2) {
            val count = v / 7 + 2
            val step = if (v == 32) 26 else (v * 4 + count * 2 + 1) / (count * 2 - 2) * 2
            val at = listOf(6) + (count - 2 downTo 0).map { n - 7 - it * step }
            for (i in at.indices) for (j in at.indices) {
                if ((i == 0 && j == 0) || (i == 0 && j == at.lastIndex) || (i == at.lastIndex && j == 0)) continue
                for (dy in -2..2) for (dx in -2..2) g.set(at[i] + dx, at[j] + dy, maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy)) != 1)
            }
        }
        drawFormat(g, 0)
        if (v >= 7) {
            var rem = v
            repeat(12) { rem = (rem shl 1) xor ((rem ushr 11) * 0x1F25) }
            val b = (v shl 12) or rem
            for (i in 0 until 18) {
                val a = n - 11 + i % 3
                g.set(a, i / 3, bit(b, i)); g.set(i / 3, a, bit(b, i))
            }
        }
    }

    private fun drawData(g: Grid, data: IntArray) {
        var i = 0
        var right = g.size - 1
        while (right >= 1) {
            if (right == 6) right = 5
            for (vert in 0 until g.size) for (j in 0..1) {
                val x = right - j
                val y = if ((right + 1) and 2 == 0) g.size - 1 - vert else vert
                if (!g.fixed[y][x] && i < data.size * 8) { g.dark[y][x] = bit(data[i ushr 3], 7 - (i and 7)); i++ }
            }
            right -= 2
        }
    }

    private fun applyMask(g: Grid, mask: Int) {
        for (y in 0 until g.size) for (x in 0 until g.size) {
            if (g.fixed[y][x]) continue
            val flip = when (mask) {
                0 -> (x + y) % 2 == 0
                1 -> y % 2 == 0
                2 -> x % 3 == 0
                3 -> (x + y) % 3 == 0
                4 -> (x / 3 + y / 2) % 2 == 0
                5 -> x * y % 2 + x * y % 3 == 0
                6 -> (x * y % 2 + x * y % 3) % 2 == 0
                else -> ((x + y) % 2 + x * y % 3) % 2 == 0
            }
            if (flip) g.dark[y][x] = !g.dark[y][x]
        }
    }

    /** Lower is easier to scan: long runs, 2x2 blocks and an uneven share of dark modules. */
    private fun penalty(m: Array<BooleanArray>): Int {
        val n = m.size
        var p = 0
        for (vertical in listOf(false, true)) for (a in 0 until n) {
            var run = 0
            var last = false
            for (b in 0 until n) {
                val v = if (vertical) m[b][a] else m[a][b]
                if (b > 0 && v == last) run++ else run = 1
                last = v
                if (run == 5) p += 3 else if (run > 5) p++
            }
        }
        for (y in 0 until n - 1) for (x in 0 until n - 1) if (m[y][x] == m[y][x + 1] && m[y][x] == m[y + 1][x] && m[y][x] == m[y + 1][x + 1]) p += 3
        val dark = m.sumOf { row -> row.count { it } }
        return p + kotlin.math.abs(dark * 20 - n * n * 10) / (n * n) * 10
    }

    /** The modules of the code of [text] (UTF-8), row by row (true = dark), without the quiet zone. */
    fun matrix(text: String): Array<BooleanArray> {
        val bytes = text.encodeToByteArray()
        val v = (1..40).firstOrNull { 4 + (if (it < 10) 8 else 16) + bytes.size * 8 <= dataCodewords(it) * 8 } ?: error("too long for a QR code: ${bytes.size} bytes")
        val g = Grid(v * 4 + 17)
        drawPatterns(g, v)
        drawData(g, interleave(codewords(bytes, v), v))
        var best = 0
        var score = Int.MAX_VALUE
        for (mask in 0 until 8) {
            applyMask(g, mask); drawFormat(g, mask)
            val s = penalty(g.dark)
            if (s < score) { score = s; best = mask }
            applyMask(g, mask)
        }
        applyMask(g, best); drawFormat(g, best)
        return g.dark
    }
}
