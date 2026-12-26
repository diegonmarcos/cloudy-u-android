package com.diegonmarcos.cloudlib.webengine

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/** #2454 the measurement page's script run by node (src/test/js): every IndexedDB database of an app counts, with its mutant. */
class MeasureIdbTest {
    @Test fun `every database of an app is counted`() {
        val run = ProcessBuilder("node", File("src/test/js/measure-idb.test.js").absolutePath).redirectErrorStream(true).start()
        val out = run.inputStream.bufferedReader().readText()
        assertEquals(out, 0, run.waitFor())
    }
}
