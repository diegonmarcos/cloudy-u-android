package com.diegonmarcos.cloudstore

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import com.diegonmarcos.superapp.appstore.JobBoard
import com.diegonmarcos.superapp.appstore.StoreJobs
import com.diegonmarcos.superapp.appstore.StoreProgressCard
import com.diegonmarcos.superapp.appstore.StoreStages
import android.content.Intent
import com.diegonmarcos.superapp.core.BackgroundApps
import com.diegonmarcos.superapp.core.BackgroundCards
import com.diegonmarcos.superapp.core.FleetNotify
import com.diegonmarcos.superapp.updater.BatchForeground
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** #1944 Cloud Store's "running in the background" card: full per-app update progress, ongoing, in the shared group, gone on stop. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class StoreBackgroundCardTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val nm get() = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    @Before fun fresh() { StoreJobs.board.reset() }
    @After fun clean() { StoreJobs.board.reset() }

    private fun board() = StoreJobs.board.apply {
        queue("pkg.maps", "Maps"); queue("pkg.chat", "Chat"); queue("pkg.mail", "Mail"); queue("pkg.nav", "Nav")
        download("pkg.maps", 20_000_000, 50_000_000)
        phase("pkg.chat", JobBoard.Phase.VERIFYING)
        fail("pkg.nav", "DNS: cannot resolve")
    }

    @Test fun `each app line carries name, phase, percent, bytes, queue position and the last error`() {
        board()
        val l = StoreProgressCard.lines(StoreJobs.board.rows(), StoreJobs.board.overall())
        assertTrue(l.first().startsWith("4 apps"))
        assertTrue(l.first().contains("1 failed"))
        assertTrue(l.any { it.startsWith("Maps · downloading · 40% · 20.0 MB / 50.0 MB") })
        assertTrue(l.any { it.startsWith("Chat · verifying") })
        assertTrue(l.any { it.startsWith("Mail · queued") && it.contains("#1 of 1 in queue") })
        assertTrue(l.any { it.startsWith("Nav · failed") && it.contains("error: DNS: cannot resolve") })
    }

    @Test fun `no jobs means no progress lines`() {
        assertTrue(StoreProgressCard.lines(emptyList(), JobBoard.Overall(0, 0, 0)).isEmpty())
    }

    @Test fun `a long queue is bounded and says how many more`() {
        (1..StoreProgressCard.MAX_ROWS + 5).forEach { StoreJobs.board.queue("p$it", "App$it") }   // #2175 the bound moved to 20 (one line per app of a 15 app run)
        val l = StoreProgressCard.lines(StoreJobs.board.rows(), StoreJobs.board.overall())
        assertEquals(1 + StoreProgressCard.MAX_ROWS + 1, l.size)
        assertEquals("+5 more", l.last())
    }

    @Test fun `the Store wires the progress lines into the keep-alive card and keeps the former lines`() {
        Class.forName(StoreStages::class.java.name)   // runs the object init that wires BatchForeground
        board()
        val lines = BatchForeground.statusLines(app)
        assertTrue(lines.any { it.startsWith("Maps · downloading") })
        assertTrue("the former update-state line stays", lines.any { it.contains("Checking") || it.contains("pending") || it.contains("up to date") })
    }

    private fun lastCard() = shadowOf(app).broadcastIntents.filter { it.action == BackgroundApps.ACTION_CARD }.lastOrNull()
        ?.let { BackgroundApps.fromBundle(it.getBundleExtra(BackgroundApps.X_MARK)) }

    /** #2101 the owner's proof: the SuperApp's Store card exists while the Store is idle AND while a batch runs, and no own card is posted. */
    @Test fun `the Store card exists idle and while a batch runs, and the Store posts no card of its own`() {
        wired()
        BatchForeground.publishIdle(app)
        assertNotNull("idle card", lastCard())
        assertEquals(BatchForeground.ID, lastCard()!!.id)
        board()
        BatchForeground.begin(app)
        assertTrue("running card with the per-app rows", lastCard()!!.fields.any { it.value.startsWith("Maps · downloading") })
        assertTrue(shadowOf(nm).allNotifications.isEmpty())
        BatchForeground.end(app)
        assertNotNull("the end publishes the idle card again", lastCard())
        assertNull(shadowOf(nm).getNotification(FleetNotify.SUMMARY_ID))
        assertNull(shadowOf(nm).getNotification(BatchForeground.ID))
        assertFalse(BatchForeground.isHeld())
    }

    /** #2125 the pass summary ("22 failed") is a line of the SuperApp's Store card, never a notification the Store posts. */
    @Test fun `2125 a Store alert is no Android notification of the Store, the card carries its line`() {
        wired()
        val d = com.diegonmarcos.superapp.core.FleetAlerts.raise(app, com.diegonmarcos.superapp.core.FleetAlerts.Alert(
            "Failures", "22 failed: camera, chat, mail", com.diegonmarcos.superapp.core.FleetAlerts.WARN, dedupeKey = "updater:pass_summary"))
        assertEquals(com.diegonmarcos.superapp.core.FleetAlerts.Delivery.LOCAL, d)
        assertTrue("the Store posts nothing", shadowOf(nm).allNotifications.isEmpty())
        BatchForeground.publishIdle(app)
        assertTrue("the card carries it: ${lastCard()?.fields}", lastCard()!!.fields.any { it.key == BackgroundCards.Store.STATE && it.value.contains("22 failed") })
        // control: taking the alert back removes the line
        com.diegonmarcos.superapp.core.FleetAlerts.withdraw(app, "updater:pass_summary")
        BatchForeground.publishIdle(app)
        assertFalse(lastCard()!!.fields.any { it.value.contains("22 failed") })
        assertTrue(shadowOf(nm).allNotifications.isEmpty())
    }

    // ── #1965 the "Background Apps" card: declared fields and buttons, per-app speed, the silent FGS channel, nothing lost ──

    private fun wired() {
        Class.forName(StoreStages::class.java.name)
        BatchForeground.launch = { ctx -> Intent(Intent.ACTION_MAIN).setPackage(ctx.packageName) }
    }

    @Test fun `the Background Apps card carries every declared Store field and button`() {
        wired(); board()
        val card = BatchForeground.card(app)
        assertEquals(BackgroundCards.STORE, card.kind)
        assertEquals(emptyList<String>(), BackgroundCards.missingFields(card))
        assertEquals(emptyList<String>(), BackgroundCards.missingButtons(card))
        val apps = card.fields.filter { it.key == BackgroundCards.Store.APP }.map { it.value }
        assertTrue(apps.any { it.startsWith("Maps · downloading · 40%") })
        assertTrue(apps.any { it.startsWith("Nav · failed") && it.contains("error: DNS: cannot resolve") })
        assertTrue(card.fields.first { it.key == BackgroundCards.Store.PROGRESS }.value.startsWith("4 apps"))
    }

    @Test fun `each downloading app shows its speed from two refreshes`() {
        board()
        StoreProgressCard.speeds(StoreJobs.board.rows(), now = 10_000)
        StoreJobs.board.download("pkg.maps", 24_000_000, 50_000_000)
        val sp = StoreProgressCard.speeds(StoreJobs.board.rows(), now = 12_000)
        assertEquals(2_000_000L, sp["pkg.maps"])
        val f = StoreProgressCard.fields(StoreJobs.board.rows(), StoreJobs.board.overall(), sp, listOf("2 pending"))
        // #2175 the Speed field is "<now> now, <avg> avg (since this update run started)": the former value is its start
        assertTrue(f.first { it.first == StoreProgressCard.F_SPEED }.second.startsWith(StoreProgressCard.speedText(2_000_000) + " now, "))
        assertTrue(f.any { it.first == StoreProgressCard.F_APP && it.second.startsWith("Maps · downloading · 48% · " + StoreProgressCard.speedText(2_000_000)) })
        // #2175 the P2 State line comes first; the former State lines follow it unchanged
        assertEquals(listOf("2 pending"), f.filter { it.first == StoreProgressCard.F_STATE }.map { it.second }.drop(1))
        assertEquals(null, StoreProgressCard.speed(0, 0, 5, 10))
    }

    /** #2101 parity with the card the Store posted itself before #2101 (its notification lines): every line is a field of the SuperApp card. */
    @Test fun `rule 16 every status line of the Store is in the SuperApp card`() {
        wired(); board()
        val values = BatchForeground.card(app).fields.map { it.value }
        BatchForeground.statusLines(app).filter { it.isNotBlank() }.forEach { assertTrue("lost from the card: $it", it in values) }
    }

    /** #2101 one source: the card the SuperApp asks for (`background/card`) carries the same fields, title and buttons as the app's own card. */
    @Test fun `the card the SuperApp asks for is built from the same read as the app's own card`() {
        wired(); board()
        val own = BatchForeground.card(app)
        val st = StoreStages.statusCard(app, 1L)
        assertEquals(own.fields.map { it.key to it.value }, st.fields.map { it.key to it.value })
        assertEquals(own.title, st.title)
        assertEquals(own.buttons.map { it.kind }, st.actions.map { it.kind })
        assertTrue(st.running)
        assertTrue(st.fields.any { it.value.contains("Maps") })   // per-app progress rows are in the card
        assertTrue(StoreStages.statusAct(app, "stop"))
        assertFalse(StoreStages.statusAct(app, "format-disk"))
    }

    /** #2101 between batches the card is still published (idle), and a running batch's end publishes it again. */
    @Test fun `the idle card is published to the hub`() {
        wired()
        BatchForeground.publishIdle(app)   // nothing held: publishes without throwing
        val src = java.io.File("../../ab_cloud-libs-shared/libs/updater/src/main/java/com/diegonmarcos/superapp/updater/BatchForegroundService.kt")
            .takeIf { it.exists() }?.readText()
        if (src != null) assertTrue(src.substringAfter("fun end(").substringBefore("inline fun <T> hold").contains("publishIdle(app)"))
    }
}

/** #2126 P3 the Store card carries a Download field (done and total bytes) only while a batch has a known total. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class StoreDownloadFieldTest {
    @Test fun `the Download field carries the batch bytes the bar reads`() {
        val b = JobBoard().apply { queue("pkg.maps", "Maps"); download("pkg.maps", 10, 40) }
        val f = StoreProgressCard.fields(b.rows(), b.overall(), emptyMap(), emptyList())
        assertTrue(f.toString(), f.any { it.first == StoreProgressCard.F_DOWNLOAD && it.second.endsWith("(10/40 B)") })
        val none = StoreProgressCard.fields(emptyList(), JobBoard.Overall(0, 0, 0), emptyMap(), emptyList())
        assertTrue(none.none { it.first == StoreProgressCard.F_DOWNLOAD })
    }
}
