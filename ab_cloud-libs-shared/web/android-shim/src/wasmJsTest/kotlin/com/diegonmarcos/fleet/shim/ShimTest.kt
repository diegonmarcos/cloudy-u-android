package com.diegonmarcos.fleet.shim

import android.content.Context
import android.net.Uri
import android.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * #2216 S3 the android-shim against what Android itself answers. Every expected value is the answer of the Android API for the same call (android.net.Uri,
 * android.util.Base64), so a screen file that moves to commonMain behaves the same on both targets.
 */
class ShimTest {
    @Test fun uriLikeAndroid() {
        val u = Uri.parse("https://user@host.example:8443/a%20b/c?q=1+2&x=%C3%A9#frag")
        assertEquals("https", u.scheme)
        assertEquals("host.example", u.host)
        assertEquals(8443, u.port)
        assertEquals("/a b/c", u.path)
        assertEquals("c", u.lastPathSegment)
        assertEquals("1 2", u.getQueryParameter("q"))
        assertEquals("é", u.getQueryParameter("x"))
        assertEquals("frag", u.fragment)
        assertEquals("a%20b%2Fc", Uri.encode("a b/c"))
        assertEquals("a/b", Uri.encode("a/b", "/"))
        assertEquals("a+b", Uri.decode("a+b"))
        assertEquals("https://h/p/q%20r?k=v%26", Uri.Builder().scheme("https").authority("h").appendPath("p").appendPath("q r").appendQueryParameter("k", "v&").build().toString())
        assertEquals("mailto:a@b.c", Uri.parse("mailto:a@b.c").toString())
    }

    @Test fun base64LikeAndroid() {
        val bytes = "hello world".encodeToByteArray()
        assertEquals("aGVsbG8gd29ybGQ=\n", Base64.encodeToString(bytes, Base64.DEFAULT))
        assertEquals("aGVsbG8gd29ybGQ=", Base64.encodeToString(bytes, Base64.NO_WRAP))
        assertEquals("aGVsbG8gd29ybGQ", Base64.encodeToString(bytes, Base64.NO_WRAP or Base64.NO_PADDING))
        assertEquals("hello world", Base64.decode("aGVsbG8gd29ybGQ", Base64.DEFAULT).decodeToString())
        assertEquals("-_8=", Base64.encodeToString(byteArrayOf(-5, -1), Base64.URL_SAFE or Base64.NO_WRAP))
        assertEquals(listOf<Byte>(-5, -1), Base64.decode("-_8=", Base64.URL_SAFE).toList())
    }

    @Test fun urlCodecLikeJava() {
        assertEquals("a+b%2Fc", java.net.URLEncoder.encode("a b/c", "UTF-8"))
        assertEquals("a b/c", java.net.URLDecoder.decode("a+b%2Fc", "UTF-8"))
        assertFailsWith<java.io.UnsupportedEncodingException> { java.net.URLEncoder.encode("x", "Latin-9") }
    }

    @Test fun uuidParsesLikeJava() {
        assertEquals("00000001-0002-0003-0004-000000000005", java.util.UUID.fromString("1-2-3-4-5").toString())
        assertFailsWith<IllegalArgumentException> { java.util.UUID.fromString("nope") }
        assertEquals("en-US", java.util.Locale.US.toLanguageTag())
        assertEquals("und", java.util.Locale.ROOT.toLanguageTag())
    }

    @Test fun preferencesRoundTrip() {
        val p = Context.app.getSharedPreferences("t", Context.MODE_PRIVATE)
        var changed: String? = null
        p.registerOnSharedPreferenceChangeListener { _, k -> changed = k }
        p.edit().putString("s", "v").putInt("i", 3).putBoolean("b", true).putStringSet("set", setOf("x", "y")).apply()
        assertEquals("v", p.getString("s", null))
        assertEquals(3, p.getInt("i", 0))
        assertTrue(p.getBoolean("b", false))
        assertEquals(setOf("x", "y"), p.getStringSet("set", null))
        assertEquals("set", changed)
        p.edit().remove("s").commit()
        assertFalse(p.contains("s"))
        p.edit().clear().apply()
        assertTrue(p.all.isEmpty())
    }
}
