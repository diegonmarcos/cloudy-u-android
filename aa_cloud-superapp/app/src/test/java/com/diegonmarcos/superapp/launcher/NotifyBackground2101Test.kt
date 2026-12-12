package com.diegonmarcos.superapp.launcher

import android.app.Application
import android.app.PendingIntent
import android.content.Intent
import android.service.notification.StatusBarNotification
import androidx.test.core.app.ApplicationProvider
import com.diegonmarcos.superapp.core.BackgroundApps
import com.diegonmarcos.superapp.devtools.BackgroundStatus
import com.diegonmarcos.superapp.notificationcenter.BackgroundSection
import com.diegonmarcos.superapp.notificationcenter.NotifyBackground
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * #2101 Notify > Cards > Background liveness and the one card model.
 *   L1 an app that answers its fleet door is judged by its own `running` claim, not by a card in the shade: a running Cloud Store with no batch
 *      (nothing posted) is a running card, a Cloud Mail whose push is stopped is gray even while a stale card is in the shade
 *   L2 an app without the door (older build) falls back to the shade as before
 *   L3 planted defect: the former proxy (shade only) violates L1, so the oracle is red on it
 *   P1 Cloud Mail and Cloud Store: the card Notify draws and the card the shade shows (the hub's child notification, parsed back as the listener
 *      reads it) carry identical title, rows and buttons
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class NotifyBackground2101Test {
    private val ctx get() = ApplicationProvider.getApplicationContext<Application>()
    private val now = System.currentTimeMillis()
    private val mailPkg = "com.diegonmarcos.comms.mail"
    private val storePkg = "com.diegonmarcos.cloudstore"

    private val mailDecl = NotifyBackground.Decl("cloud-mail", "Cloud Mail", "cloud-mail", NotifyBackground.SOURCE_SHADE, NotifyBackground.RUN_POSTED,
        NotifyBackground.IDLE_NOT_RUNNING, listOf(mailPkg))
    private val storeDecl = NotifyBackground.Decl("cloud-store", "Cloud Store", "cloud-store", NotifyBackground.SOURCE_SHADE, NotifyBackground.RUN_POSTED,
        NotifyBackground.IDLE_NOT_RUNNING, listOf(storePkg))
    private val decls = listOf(mailDecl, storeDecl)

    private fun st(pkg: String, app: String, running: Boolean, title: String, vararg rows: Pair<String, String>) = BackgroundStatus.Card(
        app, pkg, if (pkg == mailPkg) 1 else 0xB47C, running, if (running) "watching" else "stopped", title,
        rows.map { BackgroundStatus.Field(it.first, it.second) },
        listOf(BackgroundStatus.Action("a", "sync", "Sync now"), BackgroundStatus.Action("open", "open", "Open")), now)

    private val mailSt = st(mailPkg, "Cloud Mail", true, "5 unread", "Unread" to "5 unread", "Folder" to "Inbox work · 3 unread", "Folder" to "Inbox home · 2 unread",
        "Last sync" to "18:34", "Latest" to "Alice - Lunch on Friday")
    private val storeSt = st(storePkg, "Cloud Store", true, "Cloud Store", "Progress" to "2 apps · 1 downloading", "App" to "Maps · downloading · 40%",
        "State" to "3 updates pending · last check 2m ago")

    private fun cards(status: Map<String, BackgroundStatus.Card>, live: List<BackgroundSection.Live> = emptyList()) =
        NotifyBackground.cards(decls, live, null, true, { "App not running" }, "No access", status = status,
            statusButtons = { _, s -> s.actions.map { a -> NotifyBackground.Button(a.label) {} } })

    private val staleMailCard = BackgroundSection.Live("k", mailPkg, "Cloud Mail", "fleet_background_apps", "Cloud Mail · old", "stale", hub = true, at = now)

    /** The oracle of L1: [cardsOf] gets the status answers and the shade, and must judge by the apps' own word. */
    private fun livenessViolations(cardsOf: (Map<String, BackgroundStatus.Card>, List<BackgroundSection.Live>) -> List<NotifyBackground.Card>): List<String> {
        val v = mutableListOf<String>()
        // a Store that answers, running, with nothing in the shade
        cardsOf(mapOf(storePkg to storeSt), emptyList()).first { it.decl.id == "cloud-store" }.let { if (!it.running) v += "a running Store is gray" }
        // a Mail whose push is stopped, with a stale card still in the shade
        cardsOf(mapOf(mailPkg to mailSt.copy(running = false)), listOf(staleMailCard)).first { it.decl.id == "cloud-mail" }
            .let { if (it.running) v += "a stopped Mail is drawn running from a stale shade card" }
        return v
    }

    @Test fun `L1 liveness is the app's own claim over its door, not the shade`() {
        assertEquals(emptyList<String>(), livenessViolations { s, l -> cards(s, l) })
    }

    @Test fun `L2 an app without the door falls back to the shade`() {
        val c = cards(emptyMap(), listOf(staleMailCard)).first { it.decl.id == "cloud-mail" }
        assertTrue(c.running)
        assertFalse(cards(emptyMap()).first { it.decl.id == "cloud-store" }.running)
    }

    @Test fun `L3 planted defect, the shade-only proxy is red on the oracle`() {
        val proxy = { _: Map<String, BackgroundStatus.Card>, l: List<BackgroundSection.Live> -> cards(emptyMap(), l) }
        val v = livenessViolations(proxy)
        assertEquals(2, v.size)
    }

    private fun pi() = PendingIntent.getBroadcast(ctx, 0, Intent("x"), PendingIntent.FLAG_IMMUTABLE)

    /** The shade card for [s]: the hub's child notification, parsed back the way the listener reads it. */
    private fun shadeLive(s: BackgroundStatus.Card): BackgroundSection.Live {
        val hub = BackgroundApps.Card(s.pkg, s.id, "", s.app, s.title, s.fields.map { BackgroundApps.Field(it.key, it.value) },
            s.actions.map { BackgroundApps.Button(it.kind, it.label, pi()) }, null, now)
        val n = BackgroundApps.childNotification(ctx, hub)
        @Suppress("DEPRECATION")
        val sbn = StatusBarNotification(ctx.packageName, ctx.packageName, s.id, BackgroundApps.tagOf(s.pkg), 10123, 0, 0, n, android.os.Process.myUserHandle(), now)
        return BackgroundSection.fromNotification(sbn) { it }!!
    }

    private fun parity(s: BackgroundStatus.Card, d: NotifyBackground.Decl) {
        val inApp = cards(mapOf(s.pkg to s)).first { it.decl.id == d.id }
        val shade = NotifyBackground.cards(listOf(d), listOf(shadeLive(s)), null, true, { "gray" }, "no access").first()
        assertTrue(inApp.running); assertTrue(shade.running)
        assertEquals("title", shade.title, inApp.title)
        assertEquals("collapsed row", shade.text, inApp.text)
        assertEquals("expanded rows", shade.lines, inApp.lines)
        assertEquals("buttons", shade.buttons.map { it.label }, inApp.buttons.map { it.label })
    }

    @Test fun `P1 the Mail card in Notify and in the shade carry identical fields`() = parity(mailSt, mailDecl)

    @Test fun `P1 the Store card in Notify and in the shade carry identical fields`() = parity(storeSt, storeDecl)

    @Test fun `P1 a planted difference in one row is caught`() {
        val shade = NotifyBackground.cards(listOf(mailDecl), listOf(shadeLive(mailSt)), null, true, { "gray" }, "no access").first()
        val other = cards(mapOf(mailPkg to mailSt.copy(fields = mailSt.fields.map { if (it.key == "Last sync") it.copy(value = "19:00") else it }))).first()
        assertFalse(shade.lines == other.lines)
    }

    @Test fun `G1 the panel asks each app for its card off the main thread and never reads the shade for liveness of an answering app`() {
        val src = File("src/main/java/com/diegonmarcos/superapp/launcher/BackgroundAppsPanel.kt").readText()
        assertTrue(src.contains("status = loadOffMain {") && src.contains("askStatus(ctx, decls).also { st ->"))
        assertTrue("a stale hub card leaves the shade", src.contains("NotifyBackground.staleHubCards(") && src.contains("BackgroundApps.hubRetract(ctx, p, null)"))
        val nb = File("src/main/java/com/diegonmarcos/superapp/notificationcenter/NotifyBackground.kt").readText()
        assertTrue(nb.contains("fromStatus(d, answered.first, answered.second"))
    }

    // ── #2101 (phone 21:43) ONE source of truth with the shade: Mail read "App not running" in Notify while its shade card was live ──

    /** The in-app card for [d] when the SuperApp's own shade card for the app (hub) is [shade] and the door answered [st]. */
    private fun inAppWithShade(d: NotifyBackground.Decl, shade: BackgroundStatus.Card, st: BackgroundStatus.Card?) =
        NotifyBackground.cards(listOf(d), listOf(shadeLive(shade)), null, true, { "App not running" }, "no access",
            status = if (st == null) emptyMap() else mapOf(st.pkg to st), statusButtons = { _, s -> s.actions.map { a -> NotifyBackground.Button(a.label) {} } }).first()

    @Test fun `S1 with the shade card live, Notify draws exactly the shade card even when the door says something else`() {
        val shade = mailSt
        val door = mailSt.copy(title = "counting", fields = mailSt.fields.map { if (it.key == "Unread") it.copy(value = "counting…") else it })
        val onlyShade = NotifyBackground.cards(listOf(mailDecl), listOf(shadeLive(shade)), null, true, { "gray" }, "no access").first()
        for (answer in listOf(door, null)) {
            val c = inAppWithShade(mailDecl, shade, answer)
            assertTrue("never App not running while the shade card is live", c.running)
            assertEquals(onlyShade.title, c.title)
            assertEquals(onlyShade.text, c.text)
            assertEquals(onlyShade.lines, c.lines)
        }
    }

    @Test fun `S2 planted divergence, the door-first rule disagrees with the shade and is caught`() {
        val shade = mailSt
        val door = mailSt.copy(fields = mailSt.fields.map { if (it.key == "Last sync") it.copy(value = "19:00") else it })
        val doorFirst = NotifyBackground.fromStatus(mailDecl, mailPkg, door, { "gray" }) { _, _ -> emptyList() }   // the former rule
        val shown = NotifyBackground.cards(listOf(mailDecl), listOf(shadeLive(shade)), null, true, { "gray" }, "no access").first()
        assertFalse(doorFirst.lines == shown.lines && doorFirst.text == shown.text)
        assertEquals(shown.lines, inAppWithShade(mailDecl, shade, door).lines)
    }

    @Test fun `S3 an app that says it does not run is gray and its stale shade card is named for retraction`() {
        val live = listOf(shadeLive(mailSt))
        val stopped = mapOf(mailPkg to mailSt.copy(running = false))
        assertFalse(inAppWithShade(mailDecl, mailSt, mailSt.copy(running = false)).running)
        assertEquals(setOf(mailPkg), NotifyBackground.staleHubCards(live, stopped))
        assertEquals(emptySet<String>(), NotifyBackground.staleHubCards(live, mapOf(mailPkg to mailSt)))
        assertEquals(emptySet<String>(), NotifyBackground.staleHubCards(live, emptyMap()))
    }

    @Test fun `S4 a door that cannot say (no producer, a failed producer) is no answer, never not running`() {
        val noStatus = BackgroundStatus.toJson(BackgroundStatus.Card(mailPkg, mailPkg, 0, false, BackgroundStatus.NO_STATUS, "", emptyList(), emptyList(), now)).toString()
        val parsed = BackgroundStatus.parse(noStatus)!!
        assertEquals(BackgroundStatus.NO_STATUS, parsed.state)
        val src = File("../../ab_cloud-libs-shared/libs/devtools/src/main/java/com/diegonmarcos/superapp/devtools/BackgroundStatus.kt")
        if (src.exists()) assertTrue(src.readText().contains("parse(r.body)?.takeIf { it.state != NO_STATUS }"))
        val ws = File("../../ac_cloud-c3-webserver/src-tauri/gen/android/app/src/main/java/com/diegonmarcos/cloudwebserver/WebserverApp.kt")
        if (ws.exists()) assertTrue("C3 Webserver answers its door with its own state", ws.readText().contains("BackgroundStatus.producer = { ctx -> KeepAliveService.statusCard("))
    }
}
