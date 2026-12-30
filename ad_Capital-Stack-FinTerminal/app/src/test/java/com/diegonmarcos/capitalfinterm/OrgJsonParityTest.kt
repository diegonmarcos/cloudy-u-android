package com.diegonmarcos.capitalfinterm

import com.diegonmarcos.capitalfinterm.json.JSONArray
import com.diegonmarcos.capitalfinterm.json.JSONObject
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2490 the common JSON reader answers as org.json does, for every key of every shipped data file. */
class OrgJsonParityTest {
    private val files: List<File> = listOf("../data", "data").map { File(it) }.first { File(it, "sources.json").isFile }.listFiles()!!.filter { it.extension == "json" }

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
                    assertEquals(p, old.optInt(k, -7), o.optInt(k, -7))
                    assertEquals(p, old.optLong(k, -7L), o.optLong(k, -7L))
                    assertEquals(p, old.optDouble(k, -7.5), o.optDouble(k, -7.5), 0.0)
                    assertEquals(p, old.optBoolean(k, true), o.optBoolean(k, true))
                    // org.json:json keeps a number's spelling, Android's org.json (what the phone ran) prints the double: numbers are compared above.
                    if (old.opt(k) is String || old.opt(k) is Boolean || old.isNull(k)) assertEquals(p, old.optString(k, "-"), o.optString(k, "-"))
                    same(p, old.opt(k), o.opt(k))
                }
            }
            is org.json.JSONArray -> {
                val a = new as JSONArray
                assertEquals(path, old.length(), a.length())
                for (i in 0 until old.length()) {
                    val p = "$path[$i]"
                    assertEquals(p, old.optInt(i, -7), a.optInt(i, -7))
                    assertEquals(p, old.optDouble(i, -7.5), a.optDouble(i, -7.5), 0.0)
                    if (old.opt(i) is String || old.opt(i) is Boolean) assertEquals(p, old.optString(i, "-"), a.optString(i, "-"))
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
        assertEquals("", o.optString("c"))
        o.put("a", null)
        assertTrue(!o.has("a"))
    }
}
