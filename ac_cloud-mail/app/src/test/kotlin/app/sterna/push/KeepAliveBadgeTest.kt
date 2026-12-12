package app.sterna.push

import android.app.Application
import android.app.Notification
import app.sterna.R
import app.sterna.core.data.db.RecentEmailRow
import app.sterna.core.data.settings.NotificationContent
import android.app.NotificationManager
import com.diegonmarcos.superapp.core.BackgroundApps
import com.diegonmarcos.superapp.core.BackgroundCards
import com.diegonmarcos.superapp.core.FleetNotify
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/** The push service's badge shows MAIL DATA (unread count, latest sender and subject) and is a keep-alive notification. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class KeepAliveBadgeTest {
    private val app get() = RuntimeEnvironment.getApplication()

    private val texts = KeepAliveBadge.Texts(
        unread = { "$it unread" }, noUnread = "No unread mail", watching = "Watching for new mail",
        hidden = "Message hidden", unknownSender = "(unknown sender)", noSubject = "(no subject)",
    )

    private fun row(from: String? = "Alice", subject: String? = "Lunch on Friday") =
        RecentEmailRow("m1", "a1", "inbox", subject, from, "alice@example.org", false, 1L, null)

    @Test fun `the headline is the unread count and the first line the latest sender and subject`() {
        val c = KeepAliveBadge.content(3, row(), NotificationContent.SENDER_AND_SUBJECT, false, texts)
        assertEquals("3 unread", c.title)
        assertEquals("Alice - Lunch on Friday", c.lines.first())
        assertTrue(c.lines.contains("Watching for new mail"))
    }

    @Test fun `no unread says so, and an unknown count falls back to the watching line`() {
        assertEquals("No unread mail", KeepAliveBadge.content(0, row(), NotificationContent.SENDER_AND_SUBJECT, false, texts).title)
        val unknown = KeepAliveBadge.content(null, null, NotificationContent.SENDER_AND_SUBJECT, false, texts)
        assertEquals("Watching for new mail", unknown.title)
        assertTrue(unknown.lines.isEmpty())
    }

    @Test fun `the content setting and the app lock hide names exactly as on the widget`() {
        val none = KeepAliveBadge.content(2, row(), NotificationContent.NONE, false, texts)
        assertEquals("2 unread", none.title)
        assertEquals("Message hidden", none.lines.first())
        val locked = KeepAliveBadge.content(2, row(), NotificationContent.SENDER_AND_SUBJECT, true, texts)
        assertFalse(locked.lines.any { it.contains("Alice") || it.contains("Lunch") })
        val senderOnly = KeepAliveBadge.content(2, row(), NotificationContent.SENDER_ONLY, false, texts)
        assertEquals("Alice - Message hidden", senderOnly.lines.first())
    }

    @Test fun `a blank sender or subject takes the stand-ins`() {
        val c = KeepAliveBadge.content(1, row(from = "", subject = " ").copy(fromEmail = null), NotificationContent.SENDER_AND_SUBJECT, false, texts)
        assertEquals("(unknown sender) - (no subject)", c.lines.first())
    }

    @Test fun `the Mail card carries the mail data, Stop as Pause, Sync now, Open and a tap that opens the app`() {
        val badge = KeepAliveBadge.content(3, row(), NotificationContent.SENDER_AND_SUBJECT, false, KeepAliveBadge.texts(app))
        val c = Notifications.serviceCard(app, badge)
        assertEquals(Notifications.SERVICE_ID, c.id)
        assertTrue("a tap must open the app", c.content != null)
        assertEquals(listOf(Notifications.SYNC_LABEL, Notifications.OPEN_LABEL, Notifications.PAUSE_LABEL), c.buttons.map { it.label })
        assertEquals(badge.title, c.title)
        assertTrue(c.title.contains("3"))
        assertTrue(BackgroundApps.lines(c).any { it.contains("Alice") && it.contains("Lunch on Friday") })
    }

    @Test fun `the first frame, before the data lands, is still the full card with its buttons`() {
        val c = Notifications.serviceCard(app)
        assertEquals(3, c.buttons.size)
        assertEquals(app.getString(R.string.notif_watching), c.title)
    }

    @Test fun `#2101 the push service posts NO notification and runs NO foreground service, it publishes the SuperApp card and asks to be hosted`() {
        val svc = File("src/main/kotlin/app/sterna/push/PushService.kt").readText()
        assertFalse(svc.contains("startKeepAlive("))
        assertFalse(svc.contains("startForeground"))
        assertFalse(svc.contains("FleetNotify.post("))
        assertTrue(svc.contains("FleetNotify.publishCard(this, Notifications.SERVICE_ID, Notifications.serviceCard("))
        assertTrue(svc.contains("FleetHost.request(context, HOST_KEY)"))
        assertTrue(svc.contains("KeepAliveBadge.read("))
        assertTrue(svc.contains("ACTION_STOP"))
        val notif = File("src/main/kotlin/app/sterna/push/Notifications.kt").readText()
        assertFalse(notif.contains("keepAliveNotification("))
        assertFalse(notif.contains("backgroundSummary("))
    }

    // ── #1944 per-folder unread for the categories 0* to 9*, in the shared background group ──

    @Test fun `only folders whose name starts with a digit 0 to 9 get a line, one per folder, in name order`() {
        val lines = KeepAliveBadge.folderLines(
            listOf("1_Work" to 4, "0_Inbox" to 12, "Inbox" to 99, "Archive" to 7, "9_Later" to 0, "_x" to 5, "5_Money" to 2), texts,
        )
        assertEquals(listOf("0_Inbox · 12 unread", "1_Work · 4 unread", "5_Money · 2 unread", "9_Later · 0 unread"), lines)
    }

    @Test fun `every digit from 0 to 9 is a category and a letter is not`() {
        ('0'..'9').forEach { assertTrue("$it", KeepAliveBadge.isCategoryFolder("${it}_f")) }
        assertFalse(KeepAliveBadge.isCategoryFolder("A_f"))
        assertFalse(KeepAliveBadge.isCategoryFolder(""))
    }

    @Test fun `the same folder on two accounts is one line with the counts added`() {
        assertEquals(listOf("0_Inbox · 5 unread"), KeepAliveBadge.folderLines(listOf("0_Inbox" to 2, "0_Inbox" to 3), texts))
    }

    @Test fun `the badge content carries the folder lines before the watching line`() {
        val c = KeepAliveBadge.content(3, row(), NotificationContent.SENDER_AND_SUBJECT, false, texts, folders = listOf("2_Bills" to 1, "Misc" to 8))
        assertTrue(c.lines.contains("2_Bills · 1 unread"))
        assertFalse(c.lines.any { it.startsWith("Misc") })
        assertEquals("Watching for new mail", c.lines.last())
    }

    @Test fun `#2101 the card goes when the service stops and the folder rows are the report rule`() {
        val svc = File("src/main/kotlin/app/sterna/push/PushService.kt").readText()
        assertTrue(svc.substringAfter("override fun onDestroy()").contains("FleetNotify.retractCard(this, Notifications.SERVICE_ID)"))
        assertTrue(File("src/main/kotlin/app/sterna/push/KeepAliveBadge.kt").readText().contains("agentUnreadFolders("))
    }

    @Test fun `#2101 the first start of this version cancels the old cards and deletes their channels`() {
        assertTrue(Notifications.RETIRED_CHANNELS.containsAll(listOf(Notifications.CHANNEL_SERVICE, FleetNotify.CHANNEL_BACKGROUND_HIDDEN,
            FleetNotify.CHANNEL_BACKGROUND_SERVICE, FleetNotify.CHANNEL_KEEP_ALIVE)))
        val appSrc = File("src/main/kotlin/app/sterna/SternaApplication.kt").readText()
        assertTrue(appSrc.contains("FleetNotify.retireOwnNotifications(this, BuildConfig.VERSION_CODE.toLong(), app.sterna.push.Notifications.RETIRED_CHANNELS)"))
    }

    // ── #1965 the "Background Apps" card: declared fields and buttons, the silent FGS channel, nothing lost ──

    private fun richBadge() = KeepAliveBadge.content(
        7, row(), NotificationContent.SENDER_AND_SUBJECT, false, texts,
        folders = listOf("0_Inbox" to 5, "3_Bills" to 2, "Archive" to 9), lastSync = "18:34",
    )

    @Test fun `the Background Apps card carries every declared Mail field and button`() {
        val card = BackgroundApps.fromNotification(Notifications.serviceCard(app, richBadge())
        assertEquals(BackgroundCards.MAIL, card.kind)
        assertEquals(emptyList<String>(), BackgroundCards.missingFields(card))
        assertEquals(emptyList<String>(), BackgroundCards.missingButtons(card))
        assertEquals(listOf(BackgroundCards.SYNC, BackgroundCards.OPEN, BackgroundCards.PAUSE), card.buttonKinds())
        val v = card.fields.groupBy({ it.key }, { it.value })
        assertEquals(listOf("7 unread"), v[BackgroundCards.Mail.UNREAD])
        assertEquals(listOf("0_Inbox · 5 unread", "3_Bills · 2 unread"), v[BackgroundCards.Mail.FOLDER])
        assertEquals(listOf("18:34"), v[BackgroundCards.Mail.LAST_SYNC])
        assertEquals(listOf("Alice - Lunch on Friday"), v[BackgroundCards.Mail.LATEST])
    }

    @Test fun `an unknown count with no count line says counting, and a known folder line is never counting`() {
        val none = KeepAliveBadge.content(null, null, NotificationContent.SENDER_AND_SUBJECT, false, texts)
        assertEquals("counting…", none.fields.first { it.key == BackgroundCards.Mail.UNREAD }.value)
        assertEquals("never", none.fields.first { it.key == BackgroundCards.Mail.LAST_SYNC }.value)
        val c = KeepAliveBadge.content(null, null, NotificationContent.SENDER_AND_SUBJECT, false, texts, folders = listOf("1_a" to 1))
        assertEquals("1 unread", c.fields.first { it.key == BackgroundCards.Mail.UNREAD }.value)
        assertEquals(listOf("1_a · 1 unread"), c.fields.filter { it.key == BackgroundCards.Mail.FOLDER }.map { it.value })
    }

    /** #2101 the phone: folder lines 01_Alerts 24822, 01_No-Alerts 570 and the headline stuck at "counting…" (the aggregate timed out). */
    @Test fun `#2101 the phone case, the aggregate missed and the headline is the sum of the folder lines`() {
        val c = KeepAliveBadge.content(null, null, NotificationContent.SENDER_AND_SUBJECT, false, texts,
            folders = listOf("INBOX/01_Alerts" to 24822, "INBOX/01_No-Alerts" to 570, "Admin" to 12))
        assertEquals("25392 unread", c.fields.first { it.key == BackgroundCards.Mail.UNREAD }.value)
        assertEquals("25392 unread", c.title)
    }

    @Test fun `#2101 a missed aggregate takes the inbox counts from the folder rows, a planted miss without the fallback is null`() {
        fun r(acc: String, name: String, role: String, cached: Int, server: Int) =
            app.sterna.core.data.db.UnreadFolderRow(acc, "$acc/$name", name, role, server, cached, 0L)
        val rows = listOf(r("a", "INBOX", "inbox", 3, 9), r("a", "01_Alerts", "", 5, 5), r("b", "Inbox", "INBOX", 0, 4))
        assertEquals(mapOf("a" to 3, "b" to 4), KeepAliveBadge.inboxFallback(rows))
        assertEquals(null, KeepAliveBadge.inboxFallback(rows.filter { it.role.isEmpty() }))
        val read = File("src/main/kotlin/app/sterna/push/KeepAliveBadge.kt").readText().substringAfter("suspend fun read(").substringBefore("fun accountLabel")
        assertTrue(read.contains("?: inboxFallback(rows)"))
    }

    @Test fun `a category folder inside an IMAP path counts by its own name`() {
        assertTrue(KeepAliveBadge.isCategoryFolder("INBOX/4_Travel"))
        assertEquals(listOf("4_Travel · 3 unread"), KeepAliveBadge.folderLines(listOf("INBOX/4_Travel" to 3), texts))
        assertTrue(KeepAliveBadge.isCategoryFolder("1. Urgent"))
    }

    @Test fun `the card the SuperApp asks for is built from the same content as the app's own card`() {
        val badge = richBadge()
        val st = KeepAliveBadge.statusCard(app, badge, true, 1L)
        val own = Notifications.serviceCard(app, badge)
        assertEquals(own.fields.map { it.key to it.value }, st.fields.map { it.key to it.value })
        assertEquals(own.title, st.title)
        assertEquals(own.buttons.map { it.kind to it.label }, st.actions.map { it.kind to it.label })
        assertTrue(st.running)
        assertFalse(KeepAliveBadge.statusCard(app, badge, false, 1L).running)
    }

    @Test fun `the headline total is the sum of the inbox lines shown and a folder line is its real count`() {
        val c = KeepAliveBadge.content(99, row(), NotificationContent.SENDER_AND_SUBJECT, false, texts,
            folders = listOf("1_Bills" to 4), inboxes = listOf("work" to 3, "home" to 2))
        assertEquals("9 unread", c.title)   // #2101 3 + 2 + 4: every count line shown, never the 99 the lines do not add up to
        assertTrue(c.lines.contains("Inbox work · 3 unread"))
        assertTrue(c.lines.contains("Inbox home · 2 unread"))
        assertTrue(c.lines.contains("1_Bills · 4 unread"))
        assertEquals(5, c.fields.filter { it.value.startsWith("Inbox ") }.sumOf { it.value.substringAfter("· ").substringBefore(" ").toInt() })
    }

    @Test fun `the badge reads real folder counts and the newest unread message, not unreadForList or a read subject`() {
        val src = File("src/main/kotlin/app/sterna/push/KeepAliveBadge.kt").readText()
        val read = src.substringAfter("suspend fun read(").substringBefore("fun lastSyncText")
        assertTrue(read.contains("recentUnreadInbox(1)"))
        assertFalse(read.contains("recentUnifiedInbox(1)"))
        assertTrue(src.contains("MailUnreadReport.unreadOf(it)"))
        assertFalse(src.substringAfter("private suspend fun readFolderRows").substringBefore("fun inboxFallback(").contains("unreadForList"))
    }

    @Test fun `rule 16 every line of the app card is in the Background Apps card`() {
        val badge = richBadge()
        val card = Notifications.serviceCard(app, badge)
        val shown = card.fields.map { it.value } + BackgroundApps.lines(card)
        badge.lines.forEach { assertTrue("lost from the card: $it", it in shown) }
        assertTrue(badge.title in shown)
        // the app card keeps every former line and gained the last sync
        assertTrue(badge.lines.contains("Watching for new mail"))
        assertTrue(badge.lines.contains("Last sync: 18:34"))
    }

    @Test fun `the Sync now action reaches the running service`() {
        val svc = File("src/main/kotlin/app/sterna/push/PushService.kt").readText()
        assertTrue(svc.contains("intent?.action == ACTION_SYNC"))
        assertTrue(svc.substringAfter("intent?.action == ACTION_SYNC").substringBefore("return START_NOT_STICKY").contains("OfflineSyncWorker.runNow(this)"))
    }
}
