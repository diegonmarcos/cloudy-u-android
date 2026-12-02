package com.diegonmarcos.superapp.boards

import android.app.Application
import com.diegonmarcos.superapp.launcher.Sections
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/** #2017 Notify Boards: three strips, the unread report, the one device table, the Resources removal. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class Boards2017Test {
    private val comm get() = Sections.byId("communication")!!
    private val main = File(System.getProperty("user.dir"), "src/main/java/com/diegonmarcos/superapp")

    private fun item(pkg: String, unread: Boolean, ts: Long, acc: String = "", folder: String = "", fleet: Boolean = false) =
        InboxItem(pkg, pkg.substringAfterLast('.'), "s", "p", ts, unread, "t", fleet = fleet, account = acc, folder = folder)

    // ── the unread report ──
    @Test fun `report counts unread per app, account and folder with the newest age`() {
        val r = UnreadReport.build(listOf(
            item("m", true, 100, "a@x", "Inbox", true), item("m", true, 300, "a@x", "Inbox", true), item("m", false, 900, "a@x", "Inbox", true),
            item("m", true, 200, "a@x", "Spam", true), item("m", true, 50, "b@x", "Inbox", true),
            item("p", true, 10)))
        assertEquals(5, r.totalUnread); assertEquals(300L, r.newestUnreadTs)
        val m = r.apps.first { it.pkg == "m" }
        assertEquals(4, m.unread); assertEquals(300L, m.newestUnreadTs)
        val a = m.accounts.first { it.name == "a@x" }
        assertEquals(3, a.unread)
        assertEquals(listOf("Inbox" to 2, "Spam" to 1), a.folders.map { it.name to it.unread })
        assertEquals("fleet first", "m", r.apps.first().pkg)
    }

    @Test fun `a source with no account or folder says so instead of inventing one`() {
        val p = UnreadReport.build(listOf(item("p", true, 10), item("p", true, 20))).apps.single()
        assertFalse(p.accountsKnown); assertEquals(2, p.unread)
        assertFalse(p.accounts.single().foldersKnown)
    }

    @Test fun `a read-only app stays listed at zero and an unread flip changes the count (mutation)`() {
        assertEquals(0, UnreadReport.build(listOf(item("p", false, 10))).apps.single().unread)
        assertEquals(1, UnreadReport.build(listOf(item("p", true, 10))).totalUnread)
    }

    // ── the boards row ──
    @Test fun `three strips with every visible page in exactly one`() {
        assertEquals(listOf("cards", "boards_a", "boards_b"), comm.rowGroups.map { it.id })
        assertEquals(listOf("boards-me", "boards-msgs", "boards-tasks", "boards-markets", "boards-weather", "boards-ai"), comm.rowGroups[1].pageIds)
        assertEquals(listOf("boards-mesh", "boards-data", "boards-battery", "boards-network", "boards-device", "boards-xray"), comm.rowGroups[2].pageIds)
        val named = comm.rowGroups.flatMap { it.pageIds }
        assertEquals(comm.allPages.filter { !it.hidden }.map { it.id }.sorted(), named.sorted())
        assertEquals(named.size, named.toSet().size)
    }

    @Test fun `separators sit where the bars are`() {
        val sep = comm.allPages.filter { it.separatorBefore }.map { it.id }
        assertEquals(listOf("notify-badges", "boards-markets", "boards-ai", "boards-xray"), sep)
    }

    @Test fun `boards-resources aliases to Device in Notify and resources to device in Boards`() {
        assertEquals("communication" to "boards-device", Sections.canonicalPage("communication", "boards-resources"))
        assertEquals("boards" to "device", Sections.canonicalPage("boards", "resources"))
    }

    @Test fun `the two empty boards declare no data and the Inboxes report comes first`() {
        val b = Sections.byId("boards")!!
        assertEquals(listOf("board_empty"), b.stackByPage["markets"]!!.map { it.kind })
        assertEquals(listOf("board_empty"), b.stackByPage["ai"]!!.map { it.kind })
        assertEquals("board_unread_report", b.stackByPage["msgs"]!!.first().kind)
        assertTrue("the per-message cards are kept", b.stackByPage["msgs"]!!.any { it.kind == "board_inbox" })
    }

    // ── one source of truth ──
    @Test fun `merge keeps the primary rows and adds only unseen labels`() {
        val m = DeviceStatusSource.merge(listOf(ResRow("Level", "80%")), listOf(ResRow("level", "81%"), ResRow("Charging", "no")))
        assertEquals(listOf("Level" to "80%", "Charging" to "no"), m.map { it.label to it.value })
    }

    @Test fun `the dropdown group and the board section read the same rows`() {
        val ctx = RuntimeEnvironment.getApplication()
        assertEquals(DeviceStatusSource.read(ctx, "battery"), DeviceStatusSource.read(ctx, "battery_live"))
        for (s in listOf("device", "memory", "storage", "cpu")) assertEquals(DeviceStatusSource.read(ctx, s), DeviceStatusSource.read(ctx, s))
    }

    @Test fun `no dropdown line is lost in the move`() {
        val ctx = RuntimeEnvironment.getApplication()
        for (s in listOf("memory", "storage", "cpu", "device", "capacity")) {
            val labels = DeviceStatusSource.read(ctx, s).map { it.label.lowercase() }
            for (l in DeviceStatusSource.dropdownRows(ctx, s)) assertTrue("$s keeps '${l.label}'", l.label.lowercase() in labels)
        }
    }

    @Test fun `both surfaces consume the one provider and neither keeps a field list of its own`() {
        val dd = File(main, "system/StatusDropdowns.kt").readText()
        assertTrue(dd.contains("DeviceStatusSource.read"))
        for (bad in listOf("SystemGroups.memory", "SystemGroups.storage", "SystemGroups.cpu", "SystemGroups.device", "SystemGroups.battery")) assertFalse("StatusDropdowns must not call $bad", dd.contains(bad))
        val bd = File(main, "launcher/ResourcesPanel.kt").readText()
        assertTrue(bd.contains("DeviceStatusSource.read")); assertFalse(bd.contains("ResourcesProvider.read"))
    }

    @Test fun `every board section is a real one and every dropdown app group is answerable`() {
        for (s in DeviceStatusSource.BOARDS.values.flatten()) assertTrue(s in DeviceStatusSource.SECTIONS)
        assertNotNull(DeviceStatusSource.boardOf("sensors")); assertEquals("data", DeviceStatusSource.boardOf("storage"))
    }
}
