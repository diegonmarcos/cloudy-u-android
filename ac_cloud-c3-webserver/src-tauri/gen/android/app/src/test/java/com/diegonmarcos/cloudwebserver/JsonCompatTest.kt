package com.diegonmarcos.cloudwebserver

import com.diegonmarcos.cloudwebserver.json.JSONArray
import com.diegonmarcos.cloudwebserver.json.JSONObject
import com.diegonmarcos.cloudwebserver.ui.objs
import com.diegonmarcos.cloudwebserver.ui.str
import org.junit.Assert.assertEquals
import org.junit.Test

/** #2490 the shared pages read JSON through their own JSONObject (kotlinx.serialization): every read answers as org.json does, and Api.enc as URLEncoder did.
 *  The JVM test classpath holds org.json:json, not Android's org.json: they differ only in optString of a JSON null, held to Android's answer below. */
class JsonCompatTest {
    private val text = """{"s":"a","n":5,"big":1790000000000,"d":1.5,"t":true,"ts":"TRUE","ns":"7","z":null,"o":{"k":"v"},"a":["x",1,null,{"i":2}]}"""
    private val keys = listOf("s", "n", "big", "d", "t", "ts", "ns", "z", "o", "a", "missing")

    @Test fun everyReadAnswersAsOrgJson() {
        val want = org.json.JSONObject(text)
        val got = JSONObject(text)
        for (k in keys) {
            assertEquals("has $k", want.has(k), got.has(k))
            assertEquals("isNull $k", want.isNull(k), got.isNull(k))
            if (k != "o" && k != "a" && k != "z") assertEquals("optString $k", want.optString(k), got.optString(k))
            if (k != "z") assertEquals("optString default $k", want.optString(k, "-") == "-", got.optString(k, "-") == "-")
            assertEquals("optBoolean $k", want.optBoolean(k), got.optBoolean(k))
            assertEquals("optInt $k", want.optInt(k, 3), got.optInt(k, 3))
            assertEquals("optLong $k", want.optLong(k, 3L), got.optLong(k, 3L))
            assertEquals("optJSONObject $k", want.optJSONObject(k) == null, got.optJSONObject(k) == null)
            assertEquals("optJSONArray $k", want.optJSONArray(k) == null, got.optJSONArray(k) == null)
        }
        assertEquals("Android's answer for a JSON null", "null", got.optString("z", "-"))
        assertEquals(want.getJSONArray("a").length(), got.getJSONArray("a").length())
        assertEquals(1, got.optJSONArray("a").objs().size)
        assertEquals("x, 1, null, {\"i\":2}", got.str("a"))
        assertEquals("-", got.str("z"))
    }

    @Test fun writesRoundTripThroughOrgJson() {
        val body = JSONObject().put("op", "declare").put("port", 8100).put("on", false).put("x", JSONObject.NULL).put("l", JSONArray().put("a"))
        val back = org.json.JSONObject(body.toString())
        assertEquals("declare", back.getString("op"))
        assertEquals(8100, back.getInt("port"))
        assertEquals(false, back.getBoolean("on"))
        assertEquals(true, back.isNull("x") && back.has("x"))
        assertEquals("a", back.getJSONArray("l").getString(0))
    }

    @Test fun encodesAsUrlEncoderDid() {
        val s = "a b/c?d=e&f~g*h-i.j_k é'()!+%"
        assertEquals(java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20"), Api.enc(s))
    }
}
