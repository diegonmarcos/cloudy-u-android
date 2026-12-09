package com.diegonmarcos.superapp.launcher

import android.app.Application
import android.app.PendingIntent
import android.content.Intent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.diegonmarcos.superapp.notificationcenter.BackgroundSection
import com.diegonmarcos.superapp.notificationcenter.BackgroundSection.Decl
import com.diegonmarcos.superapp.notificationcenter.BackgroundSection.DeclCard
import com.diegonmarcos.superapp.notificationcenter.BackgroundSection.Live
import com.diegonmarcos.superapp.notificationcenter.BackgroundSection.State
import com.diegonmarcos.superapp.ui.KitPageHarness
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * #2055 Notify > Cards > Background.
 *   B1 the Cards strip is All | Persistents | Background | Cloudy Apps | Phone Apps | Configs, every page before it kept (id,
 *      label, icon, shared state), the Background page declares the background_apps panel
 *   B2 the fleet's declarations are baked from each app's build.json (Tasks, Calc and the SuperApp at least, with the clock cards)
 *   B3 grouping: one row per declared app and per undeclared fleet app with a background card; running first, then idle, then not
 *      installed, each by label; a live card goes under the declared card of its channel (a silent _silent_v2 channel and the hub
 *      card included), the rest after; non-fleet apps and cards that are not background are left out
 *   B4 render: the rows in that order with their state, the live card's lines and buttons (a tap fires the app's own action),
 *      declared cards not posted now, the not-declared marker, the notification access line when the listener is off
 * test-notify-background-2055.sh plants mutants in the code these tests hold.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h2000dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NotifyBackground2055Test : KitPageHarness() {
    private val notify get() = Sections.byId("communication")!!
    private val app get() = RuntimeEnvironment.getApplication()

    @Test fun `B1 the Cards strip is All, Persistents, Background, then the others in their order`() {
        val cards = notify.rowGroups.first { it.id == "cards" }
        assertEquals(listOf("my-rss", "notify-badges", "notify-background", "notify-cloudy", "notify-phone", "notify-configs"), cards.pageIds)
        val pages = notify.allPages.associateBy { it.id }
        assertEquals(listOf("All", "Persistents", "Background", "Cloudy Apps", "Phone Apps", "Configs"), cards.pageIds.map { pages[it]!!.label })
        // every page that was there keeps its label and icon (rule 16)
        val before = linkedMapOf("my-rss" to ("All" to "ic_p_sol_personal"), "notify-badges" to ("Persistents" to "ic_rss"),
            "notify-cloudy" to ("Cloudy Apps" to "ic_p_sol_cloud"), "notify-phone" to ("Phone Apps" to "ic_p_inbox"), "notify-configs" to ("Configs" to "ic_settings"))
        before.forEach { (id, f) -> assertEquals(id, f, pages[id]!!.label to pages[id]!!.iconName) }
        // #2060 Persistents and Background are one group: no bar between them, the bar after Background (before Cloudy Apps)
        assertTrue(pages["notify-badges"]!!.separatorBefore)
        assertFalse(pages["notify-background"]!!.separatorBefore)
        assertTrue(pages["notify-cloudy"]!!.separatorBefore)
        val panels = Sections.aggregatorStackFor(notify, "notify-background")
        assertEquals(listOf("background_apps"), panels.map { it.kind })
        // the old sub-pages keep their panels
        assertEquals(listOf("notification_badges"), Sections.aggregatorStackFor(notify, "notify-badges").map { it.kind })
    }

    @Test fun `B2 the declarations come from each app's build json`() {
        val d = BackgroundSection.declared(org.robolectric.RuntimeEnvironment.getApplication()).associateBy { it.pkg }   // #1477 the seed (not served in a test)
        for (pkg in listOf("com.diegonmarcos.cloudagenda", "com.diegonmarcos.cloudcalc", "com.diegonmarcos.superapp")) {
            val decl = assertNotNullV(d[pkg], pkg)
            assertTrue(pkg, decl.cards.any { it.channel == "clock_next" && it.controls == listOf("Skip next", "Open alarms") })
        }
        assertTrue(d["com.diegonmarcos.superapp"]!!.cards.any { it.channel == "network_mesh" })
        assertEquals("Cloud Tasks", d["com.diegonmarcos.cloudagenda"]!!.label)
    }

    private fun <T> assertNotNullV(v: T?, what: String): T { assertNotNull(what, v); return v!! }

    private val tasks = Decl("ac_cloud-tasks", "com.diegonmarcos.cloudagenda", "Cloud Tasks", listOf(
        DeclCard("next-alarm", "Next alarm", "clock_next", "The next alarm", listOf("Skip next", "Open alarms")),
        DeclCard("clock-running", "Clock running", "clock_running", "A timer runs", emptyList())))
    private val mail = Decl("ac_cloud-mail", "com.diegonmarcos.comms.mail", "Cloud Mail", listOf(
        DeclCard("keep-alive", "Keep-alive", "fleet_background_service", "Mail sync", emptyList())))
    private val store = Decl("ac_cloud-store", "com.diegonmarcos.cloudstore", "Cloud Store", listOf(
        DeclCard("torrents", "Torrent downloads", "torrent_downloads", "Torrents", emptyList())))
    private val nav = Decl("ac_cloud-nav", "com.diegonmarcos.cloudnav", "Cloud Nav", listOf(
        DeclCard("tracker", "Location tracker", "maps_tracker", "Tracking", emptyList())))

    private fun live(key: String, pkg: String, channel: String, title: String, ongoing: Boolean = true, hub: Boolean = false, at: Long = 1,
                     actions: List<BackgroundSection.Action> = emptyList(), label: String = "") =
        Live(key, pkg, label, channel, title, "", ongoing = ongoing, hub = hub, at = at, actions = actions)

    private val sample = listOf(
        live("t1", "com.diegonmarcos.cloudagenda", "clock_next", "Gym"),
        live("m1", "com.diegonmarcos.comms.mail", "fleet_background_apps", "Cloud Mail · syncing", hub = true, at = 5),
        live("m2", "com.diegonmarcos.comms.mail", "push_service", "Push connected", at = 3),
        live("s1", "com.diegonmarcos.cloudstore", "torrent_downloads_silent_v2", "2 torrents"),
        live("x1", "com.diegonmarcos.cloudkeyboard", "listen", "Listening", label = "Cloud Keyboard"),
        live("o1", "com.whatsapp", "calls", "Ongoing call"),
        live("n1", "com.diegonmarcos.cloudagenda", "clock_reminder", "Bedtime", ongoing = false),
    )
    private val installed: (String) -> Boolean = { it != "com.diegonmarcos.cloudnav" }

    @Test fun `B3 rows, their order and which live card is which declared card`() {
        val rows = BackgroundSection.group(listOf(tasks, nav, mail, store), sample, installed)
        assertEquals(listOf("Cloud Keyboard", "Cloud Mail", "Cloud Store", "Cloud Tasks", "Cloud Nav"), rows.map { it.label })
        assertEquals(listOf(State.RUNNING, State.RUNNING, State.RUNNING, State.RUNNING, State.NOT_INSTALLED), rows.map { it.state })
        assertFalse("an undeclared fleet app is marked", rows[0].declared)
        assertTrue(rows.drop(1).all { it.declared })
        assertTrue("a non-fleet app is left out", rows.none { it.pkg == "com.whatsapp" })
        val t = rows.first { it.pkg == "com.diegonmarcos.cloudagenda" }
        assertEquals(listOf("next-alarm" to "t1", "clock-running" to null), t.cards.map { it.decl?.id to it.live?.key })
        assertEquals("a card that is not background is left out", 1, t.liveCount)
        val m = rows.first { it.pkg == "com.diegonmarcos.comms.mail" }
        assertEquals("the hub card is the declared keep-alive, the push card follows undeclared",
            listOf("keep-alive" to "m1", null to "m2"), m.cards.map { it.decl?.id to it.live?.key })
        val s = rows.first { it.pkg == "com.diegonmarcos.cloudstore" }
        assertEquals("a silent channel is its declared channel", "torrents" to "s1", s.cards.single().let { it.decl?.id to it.live?.key })
        assertNull(rows.last().cards.single().live)
        // nothing posted: the declared apps are idle (or not installed), in label order
        val idle = BackgroundSection.group(listOf(tasks, nav, mail), emptyList(), installed)
        assertEquals(listOf("Cloud Mail" to State.IDLE, "Cloud Tasks" to State.IDLE, "Cloud Nav" to State.NOT_INSTALLED), idle.map { it.label to it.state })
    }

    @Test fun `B3b two declarations of one package are one row, a declared app with two cards on one channel shows both`() {
        val more = Decl("x", "com.diegonmarcos.cloudagenda", "Cloud Tasks", listOf(DeclCard("snoozed", "Snoozed", "clock_snoozed", "", emptyList())))
        val rows = BackgroundSection.group(listOf(tasks, more), listOf(
            live("a", "com.diegonmarcos.cloudagenda", "clock_snoozed", "A", at = 1), live("b", "com.diegonmarcos.cloudagenda", "clock_snoozed", "B", at = 2)), installed)
        assertEquals(1, rows.size)
        assertEquals(listOf("next-alarm" to null, "clock-running" to null, "snoozed" to "b", "snoozed" to "a"), rows.single().cards.map { it.decl?.id to it.live?.key })
    }

    @Test fun `B4 the page draws the rows with their state, lines and buttons`() {
        val fired = PendingIntent.getBroadcast(app, 7, Intent("bg.test.SKIP").setPackage(app.packageName), PendingIntent.FLAG_IMMUTABLE)
        val withAction = sample.map { if (it.key == "t1") it.copy(actions = listOf(BackgroundSection.Action("Skip next", fired)), text = "Today 07:00 · Sound") else it }
        val snap = BackgroundSection.Snapshot(BackgroundSection.group(listOf(tasks, nav, mail, store), withAction, installed), listenerConnected = false)
        showKit { Column(Modifier.verticalScroll(rememberScrollState())) { BackgroundAppsList(snap) } }
        compose.onNodeWithTag(BackgroundTags.SUMMARY).assertTextContains("5 apps · 4 running · 5 live cards")
        compose.onNodeWithTag(BackgroundTags.LISTENER_OFF).assertExists()
        compose.onNodeWithTag(BackgroundTags.state("com.diegonmarcos.cloudagenda"), useUnmergedTree = true).assertTextContains("Running · live cards: 1")
        compose.onNodeWithTag(BackgroundTags.state("com.diegonmarcos.cloudnav"), useUnmergedTree = true).performScrollTo().assertTextContains("Not installed")
        compose.onNodeWithTag(BackgroundTags.row("com.diegonmarcos.cloudkeyboard")).performScrollTo().assertTextContains("not declared in its build.json", substring = true)
        compose.onNodeWithTag(BackgroundTags.card("com.diegonmarcos.cloudagenda", 0)).performScrollTo()
            .assertTextContains("Gym", substring = true)
        compose.onNodeWithTag(BackgroundTags.card("com.diegonmarcos.cloudagenda", 1))
            .assertTextContains("Not posted now (channel clock_running)", substring = true)
        // rows in order on the page
        val tops = listOf("com.diegonmarcos.cloudkeyboard", "com.diegonmarcos.comms.mail", "com.diegonmarcos.cloudstore", "com.diegonmarcos.cloudagenda", "com.diegonmarcos.cloudnav")
            .map { compose.onNodeWithTag(BackgroundTags.row(it)).fetchSemanticsNode().positionInRoot.y }
        assertEquals(tops.sorted(), tops)
        compose.onNodeWithTag(BackgroundTags.action("com.diegonmarcos.cloudagenda", "Skip next")).performScrollTo().performClick()
        compose.waitForIdle()
        assertTrue("the app's own action was sent", shadowOf(app).broadcastIntents.any { it.action == "bg.test.SKIP" })
        compose.onNodeWithTag(BackgroundTags.open("com.diegonmarcos.cloudagenda")).assertExists()
    }
}
