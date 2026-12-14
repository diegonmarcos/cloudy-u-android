package com.diegonmarcos.superapp.wallet

import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/**
 * #1562 the vCard contact is the served personal dataset `personal/qrcodes` (tier 1, Cloud Account), never an APK asset. SYNTHETIC fixture only:
 * no real contact data is in this repo. The parse is the same one the cards used when the file was bundled.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class QrcodesData1562Test {
    private val served = """{"schemaVersion":1,"links":{"landpage":{"value":"https://example.test/"},"linktree":{"value":"https://example.test/tree"},"socials":{"value":"@example"}},
        "contact":{"given":"Ada","family":"Example","email":"ada@example.test","tel":"+000","birthday":"1970-01-01","address":{"street":"1 Test St","city":"Testville","region":"TV","country":"Nowhere"}}}"""

    @Test fun theServedManifestParsesToTheContact() {
        val c = QrcodesData.parse(served)!!
        assertEquals("Ada Example", c.displayName); assertEquals("ada@example.test", c.email); assertEquals("Testville, Nowhere", c.cityCountry)
        assertEquals("https://example.test/", c.landingUrl); assertEquals("@example", c.socials)
        assertTrue(c.fullCardTagline().contains("BDAY 1970-01-01"))
    }

    @Test fun malformedOrAbsentIsNullNotACrash() {
        assertNull(QrcodesData.parse("not json")); assertNull(QrcodesData.parse("""{"schemaVersion":1}"""))
    }

    @Test fun notServedIsALoadingStateNotACrashAndNothingIsBundled() {
        // no provider in the unit environment: the read answers null, and the APK carries no copy to fall back on
        assertNull(QrcodesData.manifestText(RuntimeEnvironment.getApplication()))
        assertNull(QrcodesData.contact(RuntimeEnvironment.getApplication()))
        assertTrue(!File("src/main/assets/qrcodes/qrcodes.json").exists())
        assertEquals("personal/qrcodes", QrcodesData.DATASET)
    }
}
