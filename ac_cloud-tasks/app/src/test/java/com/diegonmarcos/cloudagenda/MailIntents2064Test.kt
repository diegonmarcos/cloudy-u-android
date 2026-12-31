package com.diegonmarcos.cloudagenda

import android.content.Intent
import android.net.Uri
import com.diegonmarcos.cloudagenda.agent.MailLink
import com.diegonmarcos.cloudagenda.data.AttachmentKind
import com.diegonmarcos.cloudagenda.data.EventIntents
import com.diegonmarcos.cloudagenda.data.MailIntents
import com.diegonmarcos.cloudagenda.data.fromIntent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.time.ZoneId

/**
 * #2064 T29: Cloud Mail's Add to a Task (NEW_TASK) and Add to Event (MAIL_REF on the calendar insert).
 *
 * Planted defects that turn it red: saving the task as soon as it is offered (it must wait for the confirm); not
 * resetting the intent action (a rotation offers it twice); dropping MAIL_REF from the event; attaching the mail twice
 * on an update; accepting a reference that is not a mail link; the NEW_TASK filter removed or made BROWSABLE.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MailIntents2064Test {
    private val ref = MailLink.build("acc/1", "M a/b")

    private fun newTask() = Intent(MailIntents.ACTION_NEW_TASK)
        .putExtra("title", "Quarterly review")
        .putExtra("details", "From: Ana <ana@example.org>\nCan we meet?")
        .putExtra(MailIntents.EXTRA_MAIL_REF, ref)
        .putExtra(MailIntents.EXTRA_MAIL_SUBJECT, "Quarterly review")
        .putExtra(MailIntents.EXTRA_MAIL_SENDER, "ana@example.org")

    @Test fun `NEW_TASK is read into an offer with the mail attached`() {
        val t = MailIntents.fromIntent(newTask(), ZoneId.of("UTC"))!!
        assertEquals("Quarterly review", t.title)
        assertEquals("From: Ana <ana@example.org>\nCan we meet?", t.details)
        assertEquals(ref, t.mailRef)
        assertEquals("Quarterly review", t.mailLabel)
        assertNull(t.due)
        val d = MailIntents.fromIntent(newTask().putExtra("due", 1_800_000_000_000L), ZoneId.of("UTC"))!!
        assertEquals("2027-01-15", d.due.toString())
    }

    @Test fun `inputs are capped and a reference that is not a mail link is dropped`() {
        val t = MailIntents.fromIntent(newTask().putExtra("title", "x".repeat(900)).putExtra("details", "d".repeat(9000))
            .putExtra(MailIntents.EXTRA_MAIL_REF, "javascript:alert(1)"))!!
        assertEquals(200, t.title.length)
        assertEquals(2000, t.details.length)
        assertNull(t.mailRef)
        assertNull("another action is not a task", MailIntents.fromIntent(Intent(Intent.ACTION_VIEW).putExtra("title", "x")))
        assertNull("no title and no mail: nothing to offer", MailIntents.fromIntent(Intent(MailIntents.ACTION_NEW_TASK)))
    }

    @Test fun `the offer saves nothing until confirmed, then one task with the MAIL attachment`() {
        val env = FakeEnv(RuntimeEnvironment.getApplication())
        val c = env.controller
        val before = env.repo.snapshot().tasks.size
        c.offerTask(MailIntents.fromIntent(newTask())!!)
        assertNotNull(c.incomingTask)
        assertEquals("offered is not saved", before, env.repo.snapshot().tasks.size)
        c.saveIncomingTask(c.selectedListId, "Quarterly review (edited)", "notes")
        assertNull(c.incomingTask)
        val saved = env.repo.snapshot().tasks.filter { it.name == "Quarterly review (edited)" }
        assertEquals(1, saved.size)
        assertEquals("notes", saved[0].details)
        assertEquals(listOf(AttachmentKind.MAIL to ref), saved[0].attachments.map { it.kind to it.uri })
        assertEquals(before + 1, env.repo.snapshot().tasks.size)
    }

    @Test fun `a dismissed offer saves nothing`() {
        val env = FakeEnv(RuntimeEnvironment.getApplication())
        val before = env.repo.snapshot().tasks.size
        env.controller.offerTask(MailIntents.fromIntent(newTask())!!)
        env.controller.dismissTask()
        assertNull(env.controller.incomingTask)
        assertEquals(before, env.repo.snapshot().tasks.size)
    }

    @Test fun `MAIL_REF on Add to Event becomes one MAIL attachment, not two on an update`() {
        val i = Intent(Intent.ACTION_INSERT).setData(Uri.parse("content://com.android.calendar/events"))
            .putExtra("title", "Review").putExtra("beginTime", 1_800_000_000_000L)
            .putExtra(MailIntents.EXTRA_MAIL_REF, ref).putExtra(MailIntents.EXTRA_MAIL_SUBJECT, "Quarterly review")
        val e = EventIntents.fromIntent(i, ZoneId.of("UTC"))!!
        assertEquals(ref, e.mailRef)
        val t = e.toTask("t1", "l1")
        assertEquals(listOf(AttachmentKind.MAIL to ref), t.attachments.map { it.kind to it.uri })
        assertEquals("Quarterly review", t.attachments[0].label)
        assertEquals(1, e.toTask("t1", "l1", old = t).attachments.size)
        val plain = EventIntents.fromIntent(Intent(i).apply { removeExtra(MailIntents.EXTRA_MAIL_REF) }, ZoneId.of("UTC"))!!
        assertTrue(plain.toTask("t2", "l1").attachments.isEmpty())
    }

    @Test fun `the filter answers NEW_TASK without BROWSABLE and the activity resets the action`() {
        val m = File("src/main/AndroidManifest.xml").readText()
        val at = m.indexOf("<action android:name=\"com.diegonmarcos.cloud.action.NEW_TASK\" />")
        assertTrue("the NEW_TASK filter is missing", at > 0)
        val filter = m.substring(m.lastIndexOf("<intent-filter>", at), m.indexOf("</intent-filter>", at))
        assertTrue(filter.contains("android.intent.category.DEFAULT"))
        assertFalse(filter.contains("BROWSABLE"))
        val act = File("src/main/java/com/diegonmarcos/cloudagenda/MainActivity.kt").readText()
        val fn = act.substringAfter("private fun offerTask(").substringBefore("\n    }\n")
        assertTrue("a rotation would offer the task twice", fn.contains("intent.action = Intent.ACTION_MAIN"))
        assertFalse("the offer must not save", fn.contains("saveIncomingTask") || fn.contains("saveTask"))
    }
}
