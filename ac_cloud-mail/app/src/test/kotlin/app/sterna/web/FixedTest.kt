package app.sterna.web

import org.junit.Assert.assertEquals
import org.junit.Test

/** #2490 the web Intelligence pages' decimals read as the phone's String.format draws them. */
class FixedTest {
    @Test fun `decimals are padded, rounded and signed`() {
        assertEquals("0.0012", fixed(0.0012, 4))
        assertEquals("0.00", fixed(0.0, 2))
        assertEquals("12.35", fixed(12.345001, 2))
        assertEquals("1.000", fixed(0.99999, 3))
        assertEquals("-0.50", fixed(-0.5, 2))
    }
}
