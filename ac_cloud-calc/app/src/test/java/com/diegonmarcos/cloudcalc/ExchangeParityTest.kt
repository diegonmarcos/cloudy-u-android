package com.diegonmarcos.cloudcalc

import org.junit.Assert.assertEquals
import org.junit.Test
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.text.NumberFormat
import java.util.Locale

/** #2463 Exchange computes with the shared (multiplatform) decimals: they give what java's BigDecimal and NumberFormat gave on the phone. */
class ExchangeParityTest {
    private val perBase = mapOf("EUR" to 1.0, "USD" to 1.0831, "INR" to 92.3456, "BTC" to 0.0000123456, "IRR" to 45612.75)

    @Test fun conversionsAndCanonicalFormsMatchJava() {
        for (amount in listOf("0", "0.01", "1", "858.02", "1234567.89", "99999999999.99")) for (from in perBase.keys) for (to in perBase.keys) {
            val a = BigDecimal(amount)
            val java = if (from == to) a else a.multiply(BigDecimal(perBase.getValue(to))).divide(BigDecimal(perBase.getValue(from)), MathContext.DECIMAL128)
            val shared = Exchange.convertExact(a, perBase, from, to)!!
            val label = "$amount $from to $to"
            assertEquals(label, java.setScale(12, RoundingMode.HALF_UP).toPlainString(), shared.setScale(12, RoundingMode.HALF_UP).toPlainString())
            assertEquals(label, java.round(MathContext(25)).stripTrailingZeros().toPlainString(), Exchange.canonical(shared))
        }
    }

    @Test fun amountsAndRatesReadAsNumberFormatWroteThem() {
        for (locale in listOf(Locale.US, Locale.GERMANY)) for (x in listOf("0", "0.125", "7.2", "1234567.895", "0.00001234")) {
            val java = NumberFormat.getNumberInstance(locale).apply { minimumFractionDigits = 2; maximumFractionDigits = 2; roundingMode = RoundingMode.HALF_UP }
            assertEquals(java.format(BigDecimal(x)), Exchange.amountText(BigDecimal(x), locale))
        }
        assertEquals("0.0108", Exchange.rateText(0.010802, Locale.US))
        assertEquals("0.00001234", Exchange.rateText(0.00001234, Locale.US))
    }
}
