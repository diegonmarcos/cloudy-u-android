package com.diegonmarcos.capitalfinterm

import java.math.BigDecimal
import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale
import kotlin.math.pow
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Test

/** #2490 the common number texts are the JDK's, on ties, carries, tiny and huge values and a seeded random sweep. */
class FinNumParityTest {
    private val values: List<Double> = run {
        val r = Random(2490)
        val fixed = listOf(0.0, -0.0, 0.5, -0.5, 1.005, 0.125, 5.525, 2.675, 9.995, 99.999999, -0.001, 1234567.891, 1.0E-7, 2.2250738585072014E-308, 1.0E21, -123456789012.345)
        fixed + (0 until 3000).map { (r.nextDouble() - 0.5) * 10.0.pow(r.nextInt(-6, 12)) } + (-2000..2000).map { it / 800.0 }
    }

    @Test
    fun formatIsStringFormat() {
        val patterns = listOf("%.0f", "%.1f", "%.2f", "%.3f", "%.4f", "%.5f", "%+.0f", "%+.1f", "%+.2f", "%,.0f", "%,.2f", "%,.6f", "%+.2f%%", "%+.1f %%", "%.3e")
        for (v in values) for (p in patterns) assertEquals("$p of $v", String.format(Locale.US, p, v), finFmt(p, v))
        for (v in listOf(0, 5, 26, 2026)) for (p in listOf("%02d", "%04d", "S%02d")) assertEquals(p, String.format(Locale.US, p, v), finFmt(p, v))
        assertEquals(String.format(Locale.US, "%s-%02d-%02d", "2026", 3, 7), finFmt("%s-%02d-%02d", "2026", 3, 7))
        assertEquals(String.format(Locale.US, "%04d%02d", 2026, 3), finFmt("%04d%02d", 2026, 3))
    }

    @Test
    fun markzFiguresAreBigDecimalAndDecimalFormat() {
        for (v in values) for (n in 0..4) {
            assertEquals("fixed $v $n", BigDecimal(v).setScale(n, RoundingMode.HALF_UP).toPlainString(), Markz.fixed(v, n))
            if (v == 0.0) continue
            val f = DecimalFormat("#,##0" + (if (n > 0) "." + "#".repeat(n) else ""), DecimalFormatSymbols(Locale.US)).apply { roundingMode = RoundingMode.HALF_UP }
            assertEquals("upTo $v $n", f.format(v), Markz.upTo(v, n))
        }
    }
}
