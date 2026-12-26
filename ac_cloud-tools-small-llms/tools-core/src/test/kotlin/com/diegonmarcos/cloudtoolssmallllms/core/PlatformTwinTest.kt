package com.diegonmarcos.cloudtoolssmallllms.core

import org.junit.Assert.assertEquals
import org.junit.Test

/** #2353 the texts the cost chip and the sensor rows print. wasm-logic's LogicOnWasmTest asserts the same table on the browser twins. */
class PlatformTwinTest {
    @Test fun costText() {
        assertEquals("\$0", Costs.usd(0.0))
        assertEquals("\$1.25", Costs.usd(1.25))
        assertEquals("\$0.042", Costs.usd(0.042))
        assertEquals("\$3.00", Costs.usd(3.0))
        assertEquals("\$0.000123", Costs.usd(0.000123))
        assertEquals("\$0.00000012", Costs.usd(1.2e-7))
        assertEquals("—", Costs.usd(-1.0))
    }

    @Test fun sensorNumberText() {
        assertEquals("1000", Num.short(1000f))
        assertEquals("0.0012", Num.short(0.0012f))
        assertEquals("-2.5", Num.short(-2.5f))
        assertEquals("0", Num.short(0f))
        assertEquals("40000000", Num.short(4.0e7f))
        assertEquals("-", Num.short(Float.NaN))
    }
}
