package app.sterna

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #2064 T30: `cloudmail://message/<account>/<id>`, the link back from Cloud Tasks.
 *
 * Planted defects that turn it red: accepting any account; accepting a path with more or fewer segments; an id with
 * markup or control characters; the filter made BROWSABLE (a web page could fire it); the filter removed.
 */
class CloudMailLink2064Test {
    private val known = setOf("acc-1", "acc 2")

    @Test fun `a valid link opens that message of that account`() {
        assertEquals(CloudMailLink.Result.Open("acc-1", "Mxyz_09-a"), CloudMailLink.parse("cloudmail", "message", "/acc-1/Mxyz_09-a", known))
        assertEquals(CloudMailLink.Result.Open("acc 2", "imap:acc 2:INBOX/Sub:7"), CloudMailLink.parse("cloudmail", "message", "/acc%202/imap%3Aacc%202%3AINBOX%2FSub%3A7", known))
        assertEquals("a literal + is not a space", CloudMailLink.Result.Invalid("id"), CloudMailLink.parse("cloudmail", "message", "/acc-1/a+b", known))
    }

    @Test fun `anything else opens the Inbox, never a message`() {
        assertEquals(CloudMailLink.Result.Invalid("account"), CloudMailLink.parse("cloudmail", "message", "/someone-else/M1", known))
        assertEquals(CloudMailLink.Result.Invalid("path"), CloudMailLink.parse("cloudmail", "message", "/acc-1", known))
        assertEquals(CloudMailLink.Result.Invalid("path"), CloudMailLink.parse("cloudmail", "message", "/acc-1/M1/extra", known))
        assertEquals(CloudMailLink.Result.Invalid("path"), CloudMailLink.parse("cloudmail", "message", null, known))
        assertEquals(CloudMailLink.Result.Invalid("id"), CloudMailLink.parse("cloudmail", "message", "/acc-1/%3Cscript%3E", known))
        assertEquals(CloudMailLink.Result.Invalid("id"), CloudMailLink.parse("cloudmail", "message", "/acc-1/imap%3Ax%0Ay", known))
        assertEquals(CloudMailLink.Result.Invalid("host"), CloudMailLink.parse("cloudmail", "compose", "/acc-1/M1", known))
        assertEquals(CloudMailLink.Result.NotALink, CloudMailLink.parse("mailto", null, "x@example.org", known))
        assertEquals(CloudMailLink.Result.Invalid("account"), CloudMailLink.parse("cloudmail", "message", "/acc-1/M1", emptySet()))
    }

    @Test fun `the manifest answers the link without BROWSABLE`() {
        val m = File("src/main/AndroidManifest.xml").readText()
        val at = m.indexOf("<data android:scheme=\"cloudmail\" android:host=\"message\" />")
        assertTrue("the cloudmail://message filter is missing", at > 0)
        val filter = m.substring(m.lastIndexOf("<intent-filter>", at), m.indexOf("</intent-filter>", at))
        assertTrue(filter.contains("android.intent.action.VIEW"))
        assertTrue(filter.contains("android.intent.category.DEFAULT"))
        assertFalse("BROWSABLE would let any web page open a mail", filter.contains("BROWSABLE"))
        val act = File("src/main/kotlin/app/sterna/MainActivity.kt").readText()
        assertTrue(act.contains("parseEmailOpen(intent) ?: parseCloudMailLink(intent)"))
    }
}
