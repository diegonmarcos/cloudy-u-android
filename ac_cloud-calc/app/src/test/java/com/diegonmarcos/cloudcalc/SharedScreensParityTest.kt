package com.diegonmarcos.cloudcalc

import com.diegonmarcos.cloudcalc.engine.WebEngine
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2463 the engine screens are shared with the web page: the shared logic keeps org.json's format, and the web engine answers in the engine's shape. */
class SharedScreensParityTest {
    private val engine = WebEngine()
    private fun eval(e: String, options: String = "{}") = Logic.result(engine.eval(e, options))

    @Test fun `a history entry keeps every field in the format org json wrote`() {
        val e = Logic.Entry("standard", "1+1", "2", decision = "{\"a\":1}", ts = 1_700_000_000_000L, kind = "exchange", meta = Logic.exchangeMeta("EUR", "1", "USD", null, "web", 5L))
        val o = JSONArray(Logic.encode(listOf(e))).getJSONObject(0)
        assertEquals(setOf("mode", "expr", "result", "decision", "ts", "kind", "meta"), o.keys().asSequence().toSet())
        assertEquals(e.ts, o.getLong("ts"))
        assertTrue(JSONObject(e.meta).isNull("rate"))
        assertEquals(listOf(e), Logic.decode(Logic.encode(listOf(e))))
        // what the app already stored reads back
        val old = JSONArray().put(JSONObject().put("mode", "m").put("expr", "x").put("result", "y").put("ts", 7L)).toString()
        assertEquals(listOf(Logic.Entry("m", "x", "y", ts = 7L)), Logic.decode(old))
    }

    @Test fun `exact decimal cuts match BigDecimal`() {
        listOf(1.16349, 1.2 / 6, 123456.789012, -0.00001, 5.0e12, 1.0 / 3).forEach { x ->
            val want = java.math.BigDecimal(x.toString()).round(java.math.MathContext(10)).setScale(4, java.math.RoundingMode.DOWN).stripTrailingZeros().toPlainString()
            assertEquals("$x", if (want == "-0") "0" else want, Fx.trunc(x))
        }
    }

    @Test fun `the web engine converts, computes and says what it cannot`() {
        assertEquals("1000 m", eval("(1) km to m").text)
        assertEquals("212 oF", eval("(100) oC to oF").text)
        assertEquals("1024 B", eval("(1) KiB to B").text)
        assertEquals("14", eval("2+3*4").text)
        assertEquals("FF", eval("255", "{\"out_base\":16}").text)
        assertEquals("299792458 m/s", eval("c").text)
        assertFalse(eval("integrate(x)").ok)
    }

    @Test fun `every converter category of the declaration has web units, the default pair among them`() {
        val modes = Declarations.modes.filter { it.kind == "converter" && it.id != "currency" }
        assertEquals("every unit converter the declaration has", 26, modes.size)
        modes.forEach { m ->
            m.categories.forEach { c -> assertTrue("${m.id}: $c has no web units", Logic.items(engine.items("unit", c, 100)).size >= 2) }
        }
    }

    @Test fun `the shared recorder reads the APK writer's files as the writer does`() {
        val pcm = ShortArray(4000) { (it * 7 - 9000).toShort() }
        val file = java.io.File.createTempFile("rec", ".wav").apply { deleteOnExit() }
        com.diegonmarcos.cloudcalc.audio.WavWriter(file, 8000).use { it.write(pcm) }
        // the web page keeps the same bytes the phone writes
        org.junit.Assert.assertArrayEquals(file.readBytes(), com.diegonmarcos.cloudcalc.sound.Wav.encode(pcm, 8000))
        listOf(0L, 44L, 45L, file.length(), 960_044L).forEach {
            assertEquals("$it bytes", com.diegonmarcos.cloudcalc.audio.WavWriter.seconds(it, 8000), com.diegonmarcos.cloudcalc.ui.recordingSeconds(it, 8000))
        }
        listOf(0L, 999L, 61_000L, 3_600_000L).forEach { ms ->
            assertEquals("%d:%02d".format(ms / 60_000, ms / 1000 % 60), com.diegonmarcos.cloudcalc.ui.recorderClock(ms))
        }
    }

    @Test fun `the protractor arm snaps below the base line and the LF import takes JSON and CSV`() {
        assertEquals(90.0, com.diegonmarcos.cloudcalc.ui.protractorAngle(100, 100, 50f, 10f), 1e-9)
        assertEquals(0.0, com.diegonmarcos.cloudcalc.ui.protractorAngle(100, 100, 90f, 99f), 1e-9)
        assertEquals(180.0, com.diegonmarcos.cloudcalc.ui.protractorAngle(100, 100, 10f, 99f), 1e-9)
        val tags = listOf(com.diegonmarcos.cloudcalc.measure.LfTag(com.diegonmarcos.cloudcalc.measure.LfType.EM4100, "0100000001", name = "door"))
        val lib = com.diegonmarcos.cloudcalc.measure.LfLibrary
        assertEquals(lib.fromJson(lib.toJson(tags)), com.diegonmarcos.cloudcalc.ui.importedTags("  " + lib.toJson(tags)))
        assertEquals(lib.fromCsv(lib.toCsv(tags)), com.diegonmarcos.cloudcalc.ui.importedTags(lib.toCsv(tags)))
    }
}
