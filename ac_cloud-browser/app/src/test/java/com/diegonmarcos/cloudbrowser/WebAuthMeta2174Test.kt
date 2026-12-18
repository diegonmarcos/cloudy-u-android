package com.diegonmarcos.cloudbrowser

import com.diegonmarcos.cloudbrowser.provider.WebAuthMeta
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** #2174 the web sign-in metadata door: who may ask, the time conversion, and that no value column is ever named. */
class WebAuthMeta2174Test {
    @Test fun `only a signature holder or the browser itself is served`() {
        assertTrue(WebAuthMeta.allowed(10_1, 10_1, false))
        assertTrue(WebAuthMeta.allowed(10_2, 10_1, true))
        assertFalse(WebAuthMeta.allowed(10_2, 10_1, false))
    }

    @Test fun `chromium microseconds since 1601 become epoch ms and zero stays none`() {
        assertEquals(0L, WebAuthMeta.chromeMs(0))
        assertEquals(1_000L, WebAuthMeta.chromeMs((11_644_473_600_000L + 1_000L) * 1000L))
    }

    @Test fun `the statement names metadata columns and never a value column`() {
        val sql = WebAuthMeta.SQL.lowercase()
        assertFalse(sql.contains("value")); assertFalse(sql.contains("*"))
        for (c in listOf("host_key", "creation_utc", "last_access_utc", "expires_utc", "is_persistent")) assertTrue(c, sql.contains(c))
        val src = File("src/main/java/com/diegonmarcos/cloudbrowser/provider/WebAuthMetaProvider.kt").readText()
        assertFalse("the provider reads no value by name", Regex("encrypted_value|getBlob|\\bvalue\\b\\s*FROM", RegexOption.IGNORE_CASE).containsMatchIn(src))
        assertFalse(Regex("android\\.util\\.Log|println|Timber").containsMatchIn(src))
        assertTrue(src.indexOf("WebAuthMeta.allowed(") < src.indexOf("SQLiteDatabase.openDatabase"))
    }

    @Test fun `the door is exported only behind the signature permission`() {
        val manifest = File("src/main/AndroidManifest.xml").readText()
        val tag = manifest.substringAfter(".provider.WebAuthMetaProvider").substringBefore(">")
        assertTrue(tag.contains("android:permission=\"${WebAuthMeta.PERMISSION}\""))
        assertTrue(tag.contains("\${applicationId}.${WebAuthMeta.AUTHORITY_SUFFIX}"))
    }
}
