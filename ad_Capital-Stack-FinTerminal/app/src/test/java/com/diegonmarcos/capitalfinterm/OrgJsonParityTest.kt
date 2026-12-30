package com.diegonmarcos.capitalfinterm

import com.diegonmarcos.capitalfinterm.json.JSONArray
import com.diegonmarcos.capitalfinterm.json.JSONObject
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #2490 the common JSON reader answers as the phone's org.json did, for every key of every shipped data file. The library on this classpath is
 * not Android's: where the two differ (a JSON null's text, a text read as a number) the expected answer is Android's, exactly.
 */
class OrgJsonParityTest {
    private val files: List<File> = listOf("../data", "data").map { File(it) }.first { File(it, "sources.json").isFile }.listFiles()!!.filter { it.extension == "json" }

    /** Android's org.json: a text is a number when Double.valueOf takes it; optInt and optLong truncate that double. */
    private fun androidDouble(text: String): Double? = runCatching { java.lang.Double.valueOf(text).toDouble() }.getOrNull()

    private fun same(path: String, old: Any?, new: Any?) {
        when (old) {
            is org.json.JSONObject -> {
                val o = new as JSONObject
                // keys(), not the library's keySet(): the suite compiles against Android's org.json
                val keys = old.keys().asSequence().map { it.toString() }.toSet()
                assertEquals(path, keys, o.keys().asSequence().toSet())
                for (k in keys) {
                    val p = "$path.$k"
                    assertEquals(p, old.isNull(k), o.isNull(k))
                    val text = old.opt(k) as? String
                    val number = text?.let { androidDouble(it) }
                    assertEquals(p, if (text == null) old.optInt(k, -7) else number?.toInt() ?: -7, o.optInt(k, -7))
                    assertEquals(p, if (text == null) old.optLong(k, -7L) else number?.toLong() ?: -7L, o.optLong(k, -7L))
                    assertEquals(p, if (text == null) old.optDouble(k, -7.5) else number ?: -7.5, o.optDouble(k, -7.5), 0.0)
                    assertEquals(p, old.optBoolean(k, true), o.optBoolean(k, true))
                    // org.json:json keeps a number's spelling, Android's org.json (what the phone ran) prints the double: numbers are compared above.
                    if (old.opt(k) is String || old.opt(k) is Boolean) assertEquals(p, old.optString(k, "-"), o.optString(k, "-"))
                    if (old.isNull(k)) assertEquals(p, "null", o.optString(k, "-"))
                    same(p, old.opt(k), o.opt(k))
                }
            }
            is org.json.JSONArray -> {
                val a = new as JSONArray
                assertEquals(path, old.length(), a.length())
                for (i in 0 until old.length()) {
                    val p = "$path[$i]"
                    val text = old.opt(i) as? String
                    val number = text?.let { androidDouble(it) }
                    assertEquals(p, if (text == null) old.optInt(i, -7) else number?.toInt() ?: -7, a.optInt(i, -7))
                    assertEquals(p, if (text == null) old.optDouble(i, -7.5) else number ?: -7.5, a.optDouble(i, -7.5), 0.0)
                    if (old.opt(i) is String || old.opt(i) is Boolean) assertEquals(p, old.optString(i, "-"), a.optString(i, "-"))
                    if (old.isNull(i)) assertEquals(p, "null", a.optString(i, "-"))
                    same(p, old.opt(i), a.opt(i))
                }
            }
            is Number -> assertEquals(path, old.toDouble(), (new as Number).toDouble(), 0.0)
            org.json.JSONObject.NULL -> assertTrue(path, new === JSONObject.NULL)
            else -> assertEquals(path, old, new)
        }
    }

    @Test
    fun everyDataFileReadsTheSame() {
        assertTrue(files.size > 5)
        for (f in files) {
            val text = f.readText()
            val new = JSONObject(text)
            same(f.name, org.json.JSONObject(text), new)
            // written and read again, nothing is lost
            same(f.name, org.json.JSONObject(text), JSONObject(new.toString()))
        }
    }

    @Test
    fun writesAndRemovesAsOrgJson() {
        val o = JSONObject().put("a", 1).put("b", null).put("c", JSONObject.NULL).put("d", JSONArray().put("x").put(null).put(2.5))
        assertEquals("""{"a":1,"c":null,"d":["x",null,2.5]}""", o.toString())
        assertTrue(o.isNull("c"))
        assertEquals("null", o.optString("c"))
        o.put("a", null)
        assertTrue(!o.has("a"))
    }

    @Test
    fun anExplicitNullReadsAsTheTextNull() {
        val o = JSONObject("""{"n":null,"a":[null]}""")
        assertEquals("null", o.optString("n"))
        assertEquals("null", o.optString("n", "-"))
        assertEquals("null", o.getString("n"))
        assertEquals("null", o.getJSONArray("a").optString(0, "-"))
        assertEquals("-", o.optString("missing", "-"))
        assertEquals("-", o.getJSONArray("a").optString(1, "-"))
        assertEquals(-7, o.optInt("n", -7))
        assertTrue(o.isNull("n"))
    }

    @Test
    fun textsReadAsNumbersAsOnThePhone() {
        for (text in listOf("91D", "1d", "2.5f", "0000320193", "043602", " 12 ", "+1", "5.", ".5", "1e3", "1e10", "-1e10", "Infinity", "-Infinity", "NaN", "91M", "1,5", "D", "", "NaNd", "1 d", "null")) {
            val o = JSONObject().put("v", text)
            val a = JSONArray().put(text)
            val number = androidDouble(text)
            assertEquals(text, number ?: -7.5, o.optDouble("v", -7.5), 0.0)
            assertEquals(text, number?.toInt() ?: -7, o.optInt("v", -7))
            assertEquals(text, number?.toLong() ?: -7L, o.optLong("v", -7L))
            assertEquals(text, number ?: -7.5, a.optDouble(0, -7.5), 0.0)
            assertEquals(text, number?.toInt() ?: -7, a.optInt(0, -7))
            assertEquals(text, text, o.optString("v"))
        }
    }
}
