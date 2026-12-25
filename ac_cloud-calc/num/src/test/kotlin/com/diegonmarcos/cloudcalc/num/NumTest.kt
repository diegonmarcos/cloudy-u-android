package com.diegonmarcos.cloudcalc.num

import org.junit.Assert.assertEquals
import org.junit.Test
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.util.Locale
import kotlin.math.pow
import kotlin.random.Random

/** Parity with what these replaced: java.math.BigDecimal and String.format(Locale.ROOT, ...). */
class NumTest {
    private val rnd = Random(2350)
    private val samples: List<Double> =
        listOf(0.0, -0.0, 1.0, -1.0, 0.1, 0.5, 1.005, 2.675, -0.001, 9.9995, 99.995, 1e15, 1.5e16, 1e-9, 3e-10, 123456789.125, 1e21) +
            (1..4000).map { (rnd.nextDouble() - 0.5) * 10.0.pow(rnd.nextInt(-8, 14)) } +
            (1..1000).map { rnd.nextInt(-100000, 100000) / 1000.0 }

    @Test fun exactAndShortestAreBigDecimal() {
        for (v in samples) {
            assertEquals("exact $v", BigDecimal(v).toPlainString().trimZeros(), Dec.exact(v).toPlainString().trimZeros())
            assertEquals("shortest $v", BigDecimal.valueOf(v).toPlainString().trimZeros(), Dec.shortest(v).toPlainString().trimZeros())
        }
    }

    @Test fun roundingIsBigDecimal() {
        for (v in samples) {
            for (scale in listOf(-3, 0, 2, 7)) assertEquals("$v setScale $scale",
                BigDecimal(v).setScale(scale, RoundingMode.HALF_UP).toPlainString(), Dec.exact(v).setScale(scale).toPlainString())
            val j = BigDecimal(v).round(MathContext(10, RoundingMode.HALF_UP)).stripTrailingZeros()
            val d = Dec.exact(v).round(10).stripTrailingZeros()
            assertEquals("$v round", j.toPlainString(), d.toPlainString())
            if (v != 0.0) assertEquals("$v toString", j.toString(), d.toString())
        }
    }

    @Test fun formatIsStringFormat() {
        for (v in samples) {
            for (p in listOf("%.0f", "%.1f", "%.2f", "%.3f", "%.4f", "%,.2f", "%+.1f", "%.3g", "%.4g")) {
                assertEquals("$p $v", String.format(Locale.ROOT, p, v), p.fmt(v))
            }
        }
        for (n in listOf(0, 7, 42, -5, 1234567, Int.MAX_VALUE)) {
            for (p in listOf("%d", "%02d", "%03d", "%05d", "%-3d|", "%,d", "%X", "%02X", "%08X", "%010X")) {
                assertEquals("$p $n", String.format(Locale.ROOT, p, n), p.fmt(n))
            }
        }
        for (n in listOf(0L, 255L, 0xFFFFFFFFL, -1L)) assertEquals(String.format(Locale.ROOT, "%010X %d %,d", n, n, n), "%010X %d %,d".fmt(n, n, n))
        assertEquals("Y7   a int  b bal 50%", "Y%-3d %s int  %s bal %d%%".fmt(7, "a", "b", 50))
    }

    private fun String.trimZeros() = if ('.' in this) trimEnd('0').trimEnd('.') else this
}
