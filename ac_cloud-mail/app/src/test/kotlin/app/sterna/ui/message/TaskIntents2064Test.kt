package app.sterna.ui.message

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.URLDecoder
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * #2064 T28: the reader's Add to a Task / Add to Event hand-off to Cloud Tasks.
 *
 * Planted defects that turn it red: forgetting the package (any app would answer); an unencoded id (an id with `/`
 * breaks the link back); dropping the MAIL_REF extra; uncapped title or details; a wrong calendar data URI; the
 * contract strings drifting from what Cloud Tasks reads.
 */
class TaskIntents2064Test {
    private val pkg = "com.diegonmarcos.cloudagenda"
    private val facts = TaskIntents.MailFacts(
        accountId = "acc/1 %x", emailId = "M a/b%c", subject = "Quarterly review",
        senderName = "Ana", senderAddress = "ana@example.org", preview = "Can we meet on Friday?",
    )

    @Test fun `a new task carries the package, the action and every extra`() {
        val s = TaskIntents.newTask(facts, pkg, "(no subject)")
        assertEquals("com.diegonmarcos.cloud.action.NEW_TASK", s.action)
        assertEquals(pkg, s.pkg)
        assertEquals(null, s.data)
        assertEquals("Quarterly review", s.extras["title"])
        assertEquals("From: Ana <ana@example.org>\nCan we meet on Friday?", s.extras["details"])
        assertEquals("Quarterly review", s.extras["com.diegonmarcos.cloud.extra.MAIL_SUBJECT"])
        assertEquals("ana@example.org", s.extras["com.diegonmarcos.cloud.extra.MAIL_SENDER"])
        assertEquals("mail:acc%2F1%20%25x/M%20a%2Fb%25c", s.extras["com.diegonmarcos.cloud.extra.MAIL_REF"])
    }

    @Test fun `the references round-trip through Cloud Tasks' decoding, slash and percent included`() {
        val ref = TaskIntents.mailRef(facts.accountId, facts.emailId).removePrefix("mail:").split('/')
        assertEquals(2, ref.size)
        assertEquals(facts.accountId, URLDecoder.decode(ref[0], "UTF-8"))
        assertEquals(facts.emailId, URLDecoder.decode(ref[1], "UTF-8"))
        val link = TaskIntents.mailLink(facts.accountId, facts.emailId)
        assertTrue(link.startsWith("cloudmail://message/"))
        assertEquals(2, link.removePrefix("cloudmail://message/").split('/').size)
    }

    @Test fun `a new event is a calendar insert for Cloud Tasks with the link back and the next full hour`() {
        val zone = ZoneId.of("Europe/Madrid")
        val now = ZonedDateTime.of(2026, 12, 9, 10, 41, 7, 0, zone).toInstant().toEpochMilli()
        val s = TaskIntents.newEvent(facts, pkg, now, zone, "(no subject)")
        assertEquals("android.intent.action.INSERT", s.action)
        assertEquals("content://com.android.calendar/events", s.data)
        assertEquals(pkg, s.pkg)
        assertEquals(ZonedDateTime.of(2026, 12, 9, 11, 0, 0, 0, zone).toInstant().toEpochMilli(), s.extras["beginTime"])
        assertFalse("no end: Cloud Tasks defaults to one hour", s.extras.containsKey("endTime"))
        assertEquals("ana@example.org", s.extras["organizer"])
        val d = s.extras["description"] as String
        assertTrue(d.startsWith("From: Ana <ana@example.org>\nCan we meet on Friday?\n\n"))
        assertTrue(d.endsWith(TaskIntents.mailLink(facts.accountId, facts.emailId)))
        assertEquals(TaskIntents.mailRef(facts.accountId, facts.emailId), s.extras["com.diegonmarcos.cloud.extra.MAIL_REF"])
        assertFalse("no guests: adding the sender as an attendee is a side effect", s.extras.containsKey("android.intent.extra.EMAIL"))
        assertEquals("the fallback (any calendar app) has no package", null, TaskIntents.newEvent(facts, null, now, zone, "x").pkg)
    }

    @Test fun `lengths are capped and a blank subject gets the fallback title`() {
        val long = facts.copy(subject = "s".repeat(5000), preview = "p".repeat(9000))
        val t = TaskIntents.newTask(long, pkg, "(no subject)")
        assertEquals(200, (t.extras["title"] as String).length)
        assertTrue((t.extras["details"] as String).length <= 2000)
        assertTrue("the preview is cut at 500", (t.extras["details"] as String).length <= "From: Ana <ana@example.org>\n".length + 500)
        assertEquals("(no subject)", TaskIntents.newTask(facts.copy(subject = "  "), pkg, "(no subject)").extras["title"])
    }

    @Test fun `the contract matches what Cloud Tasks reads`() {
        val tasks = File("../../ac_cloud-tasks/app/src/commonMain/kotlin/com/diegonmarcos/cloudagenda/data/MailIntents.kt").readText()
        for (k in listOf(TaskIntents.ACTION_NEW_TASK, TaskIntents.EXTRA_MAIL_REF, TaskIntents.EXTRA_MAIL_SUBJECT, TaskIntents.EXTRA_MAIL_SENDER)) {
            assertTrue("Cloud Tasks does not read $k", tasks.contains("\"$k\""))
        }
        val manifest = File("../../ac_cloud-tasks/app/src/main/AndroidManifest.xml").readText()
        assertTrue("Cloud Tasks has no NEW_TASK filter", manifest.contains("android:name=\"${TaskIntents.ACTION_NEW_TASK}\""))
    }
}
