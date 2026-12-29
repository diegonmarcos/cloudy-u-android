package com.diegonmarcos.superapp.boards

import android.app.Application
import com.diegonmarcos.superapp.launcher.Sections
import com.diegonmarcos.superapp.launcher.StatusBarDecl
import com.diegonmarcos.superapp.notificationcenter.BadgeDeclaration
import com.diegonmarcos.superapp.notificationcenter.BadgeServices
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/** #2017 Notify Boards: three strips, the unread report, the one device table, the Resources removal, Markets / AI / Mobility. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class Boards2017Test {
    private val comm get() = Sections.byId("communication")!!
    private val boards get() = Sections.byId("boards")!!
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
        // mutation: a folder named by the source is known
        assertTrue(UnreadReport.build(listOf(item("p", true, 10, folder = "Family"))).apps.single().accounts.single().foldersKnown)
    }

    @Test fun `a read-only app stays listed at zero and an unread flip changes the count (mutation)`() {
        assertEquals(0, UnreadReport.build(listOf(item("p", false, 10))).apps.single().unread)
        assertEquals(1, UnreadReport.build(listOf(item("p", true, 10))).totalUnread)
    }

    @Test fun `a source that answered only a window is a lower bound, a complete one is exact`() {
        assertTrue(UnreadReport.windowed(200, 200)); assertFalse(UnreadReport.windowed(199, 200)); assertFalse(UnreadReport.windowed(5, 0))
        val items = listOf(item("m", true, 10, "1", "7", true), item("p", true, 5))
        val capped = UnreadReport.build(items, setOf("m"))
        assertTrue(capped.atLeast); assertTrue(capped.apps.first { it.pkg == "m" }.atLeast); assertFalse(capped.apps.first { it.pkg == "p" }.atLeast)
        assertFalse(UnreadReport.build(items).atLeast)
    }

    @Test fun `the mail rows carry the contract's account and mailbox ids, not guessed column names`() {
        val src = File(main, "boards/BoardsSource.kt").readText()
        assertTrue(src.contains("""c.getColumnIndex("account_id")""")); assertTrue(src.contains("""c.getColumnIndex("mailbox_id")"""))
        val contract = File(System.getProperty("user.dir"), "../../ac_cloud-mail/app/src/main/kotlin/app/sterna/agentapi/AgentMailContract.kt")
        if (contract.exists()) for (col in listOf("\"account_id\"", "\"mailbox_id\"", "\"seen\"")) assertTrue("the provider shares $col", contract.readText().contains(col))
        assertFalse(src.contains("account_email"))
    }

    @Test fun `the report declares its mail window and an undeclared one is refused, never defaulted`() {
        val card = boards.stackByPage["msgs"]!!.first()
        assertEquals("board_unread_report", card.kind); assertTrue(card.limit > 0)
        val r = FleetBoardsSource(RuntimeEnvironment.getApplication()).mailWindow(0)
        assertTrue(r is Read.Unavailable && r.detail.contains("not declared"))
    }

    // ── the boards rows ──
    private val rowA = listOf("boards-me", "boards-msgs", "boards-tasks", "boards-markets", "boards-weather", "boards-mobility", "boards-ai")
    private val rowB = listOf("boards-network", "boards-mesh", "boards-data", "boards-device", "boards-battery", "boards-xray")   // #2033 the order

    @Test fun `three strips with every visible page in exactly one`() {
        assertEquals(listOf("cards", "boards_a", "xray_device"), comm.rowGroups.map { it.id })   // #2053 row B is the X-Ray Device subsection
        assertEquals(rowA, comm.rowGroups[1].pageIds)
        assertEquals(rowB, comm.rowGroups[2].pageIds)
        val named = comm.rowGroups.flatMap { it.pageIds }
        assertEquals(comm.allPages.filter { !it.hidden }.map { it.id }.sorted(), named.sorted())
        assertEquals(named.size, named.toSet().size)
        assertEquals(listOf("Me", "Inboxes", "Tasks", "Markets", "Weather", "Mobility", "AI"), rowA.map { id -> comm.allPages.first { it.id == id }.label })
        assertEquals(listOf("Network", "Mesh", "Data", "Device", "Battery", "X-Ray Device"), rowB.map { id -> comm.allPages.first { it.id == id }.label })
        // mutation: a page moved to the other row is not this layout
        assertNotEquals(rowA - "boards-mobility", comm.rowGroups[1].pageIds)
    }

    @Test fun `separators sit where the bars are`() {
        val sep = comm.allPages.filter { it.separatorBefore }.map { it.id }
        assertEquals(listOf("notify-badges", "notify-cloudy", "boards-markets", "boards-ai", "boards-xray"), sep) // #2060 All | Persistents Background | Cloudy Apps ...
        assertFalse("no bar inside Markets, Weather, Mobility", comm.allPages.first { it.id == "boards-mobility" }.separatorBefore)
        assertFalse("the row break is the separator between AI and Network", comm.allPages.first { it.id == "boards-network" }.separatorBefore)
    }

    @Test fun `boards-resources aliases to Device in Notify and resources to device in Boards`() {
        assertEquals("communication" to "boards-device", Sections.canonicalPage("communication", "boards-resources"))
        assertEquals("boards" to "device", Sections.canonicalPage("boards", "resources"))
    }

    @Test fun `every Boards page of Notify mirrors a declared page that has content`() {
        for (id in (rowA + rowB) - "boards-xray") {
            val target = comm.allPages.first { it.id == id }.mirrorPage.removePrefix("boards/")
            assertTrue("$id -> $target is a Boards page", boards.allPages.any { it.id == target })
            if (target !in listOf("my-pm", "msgs", "tasks")) assertTrue("$target declares a stack", boards.stackByPage[target].orEmpty().isNotEmpty())
        }
    }

    // ── Markets, AI, Mobility: a real source or an honest state ──
    @Test fun `Markets and AI draw the declared badge of that name, not an empty board`() {
        // #2033 point 6: Markets is the full market data page, a superset of its badge (MarketsBoard2033ComposeTest)
        for ((page, badge, kind) in listOf(Triple("markets", "markets_prices", "board_markets"), Triple("ai", "ai_usage", "board_badge"))) {
            val card = boards.stackByPage[page]!!.single()
            assertEquals(kind, card.kind); assertEquals(badge, card.resource)
            assertNotNull("$badge is a declared badge", BadgeDeclaration.resolve(BadgeServices.declared, badge))
        }
        assertTrue("the Markets badge declares its instruments", BadgeDeclaration.resolve(BadgeServices.declared, "markets_prices")!!.instruments.isNotEmpty())
        assertEquals("the Inboxes report comes first", "board_unread_report", boards.stackByPage["msgs"]!!.first().kind)
        // #2017 (owner order 2026-12-11) the cards left the board (test/data/inboxes-board-removed-2017.json): the report is all of it
        assertEquals("the Inboxes board is the report alone", 1, boards.stackByPage["msgs"]!!.size)
    }

    @Test fun `Mobility declares its three modes, only approved sources and an open-in template`() {
        // #2107 the Trip planner stays the first card; the five transit cards follow it (TransitBoard2107Test)
        val cards = boards.stackByPage["mobility"]!!
        val card = cards.first()
        assertEquals("board_mobility", card.kind)
        assertEquals(listOf("city_bus", "city_tram", "bus", "train", "airplane"), cards.drop(1).map { it.resource })
        assertTrue(cards.drop(1).all { it.kind == "board_transit" })
        assertEquals(listOf("Bus", "Train", "Airplane"), card.rows.map { it.label })
        assertEquals("no mode names a source nobody approved", emptyList<String>(), unapproved(card.rows.map { it.value }, approvedSources()))
        assertTrue(card.url.contains("{from}") && card.url.contains("{to}")); assertTrue(card.note.isNotBlank())
    }

    private fun approvedSources(): org.json.JSONArray = org.json.JSONObject((File("build.json").takeIf { it.isFile } ?: File("../build.json")).readText())
        .getJSONArray("approved_timetable_sources")

    /** #2093 the non-blank source values that no declared entry with an attribution covers (blank = no source, always allowed). */
    private fun unapproved(values: List<String>, approved: org.json.JSONArray): List<String> {
        val ok = (0 until approved.length()).map { approved.getJSONObject(it) }.filter { it.optString("attribution").isNotBlank() && it.optString("state") != "retired" }.map { it.optString("value") }
        return values.filter { it.isNotBlank() && it !in ok }
    }

    @Test fun `an undeclared or retired source, or a missing attribution, is refused (mutation)`() {
        val approved = approvedSources()
        assertEquals(listOf("Transitous"), unapproved(listOf("", "Transitous"), approved))
        val entry = approved.getJSONObject(0)
        val value = entry.getString("value")
        assertEquals("a retired entry approves nothing", listOf(value), unapproved(listOf(value), org.json.JSONArray().put(entry.put("state", "retired"))))
        entry.remove("state")
        assertEquals(emptyList<String>(), unapproved(listOf(value), approved))
        for (near in listOf("$value 2", value.replace("CC BY 4.0", "CC BY 3.0"))) assertEquals(listOf(near), unapproved(listOf(near), approved))
        entry.put("attribution", " ")
        assertEquals(listOf(value), unapproved(listOf(value), approved))
    }

    // ── one source of truth ──
    @Test fun `merge keeps the primary rows and adds only unseen labels`() {
        val m = DeviceStatusSource.merge(listOf(ResRow("Level", "80%")), listOf(ResRow("level", "81%"), ResRow("Charging", "no")))
        assertEquals(listOf("Level" to "80%", "Charging" to "no"), m.map { it.label to it.value })
    }

    @Test fun `a dropdown group id and its section are one read of the one provider`() {
        val ctx = RuntimeEnvironment.getApplication()
        val real = DeviceStatusSource.provider
        val asked = ArrayList<String>()
        DeviceStatusSource.provider = object : DeviceStatusProvider by real {
            override fun rows(ctx: android.content.Context, section: String, limit: Int): List<ResRow> { asked += section; return listOf(ResRow("k", section)) }
        }
        try {
            assertEquals(DeviceStatusSource.read(ctx, "battery"), DeviceStatusSource.read(ctx, "battery_live"))
            assertEquals(listOf("battery", "battery"), asked)
            assertNotEquals(DeviceStatusSource.read(ctx, "battery"), DeviceStatusSource.read(ctx, "memory"))
        } finally { DeviceStatusSource.provider = real }
    }

    @Test fun `no dropdown line is lost in the move`() {
        val ctx = RuntimeEnvironment.getApplication()
        for (s in listOf("memory", "storage", "cpu", "device", "capacity", "soc", "gpu", "display")) {
            val labels = DeviceStatusSource.read(ctx, s).map { it.label.lowercase() }
            for (l in PlatformDeviceStatus.dropdownRows(ctx, s).filter { it.value.isNotBlank() }) assertTrue("$s keeps '${l.label}'", l.label.lowercase() in labels)
        }
        // the dropdown's fixed lines as they were before the move (frozen), each still answered by the one table
        val frozen = mapOf("device" to listOf("Model", "Android", "Uptime"), "memory" to listOf("RAM", "Available", "Low-mem threshold", "Swap", "App heap"),
            "capacity" to listOf("RAM total", "Storage total"))
        for ((s, want) in frozen) { val labels = DeviceStatusSource.read(ctx, s).map { it.label }; for (w in want) assertTrue("$s lost '$w'", w in labels) }
        // the one label the two lists used for different values: both values are kept, under two labels
        val dev = DeviceStatusSource.read(ctx, "device").map { it.label }
        assertTrue("Build" in dev); assertTrue("Build ID" in dev)
        // mutation: a label nobody reads is not answered
        assertFalse("Nope" in dev)
    }

    @Test fun `no Resources field is lost in the split (field parity with the removed board)`() {
        val ctx = RuntimeEnvironment.getApplication()
        // the removed board's rows, frozen from the last build that had it (ResourcesProvider before #2017)
        val frozen = mapOf(
            "battery" to listOf("Level", "State", "Power source", "Health", "Temperature", "Voltage", "Charge cycles"),
            "memory" to listOf("RAM", "Low-memory state"),
            "cpu" to listOf("Cores", "ABI", "Frequency (now)", "Load (1/5/15 min)"),
            "network" to listOf("Active", "Wi-Fi", "Wi-Fi signal", "Wi-Fi IP", "Carrier", "Mobile signal", "VPN / mesh", "Bluetooth"),
            "device" to listOf("Model", "Android", "Security patch", "Build", "Uptime"),
            "sensors" to listOf("Sensors", "Present"),
        )
        val src = File(main, "boards/ResourcesProvider.kt").readText()
        for ((s, labels) in frozen) for (l in labels) assertTrue("$s field '$l' is still read", src.contains("ResRow(\"$l\""))
        assertTrue("storage rows are still one per volume", src.contains("ResRow(name, ResourcesFormat.used(st.totalBytes, st.availableBytes))"))
        // every section of the removed board is a card on one of the new boards, read through the one table
        // #2033 the Device board IS the System dropdown's table: its app groups are sections of the one table too
        val cards = listOf("battery", "network", "device", "data").flatMap { boards.stackByPage[it].orEmpty() }.filter { it.kind == "board_resources" }.map { it.resource } +
            StatusBarDecl.declared.dropdown("right_system")!!.groups.filter { it.source == "app" }.map { DeviceStatusSource.sectionOf(it.id) }
        assertTrue(boards.stackByPage["device"]!!.any { it.kind == "board_status_dropdown" && it.resource == "right_system" })
        assertTrue(cards.containsAll(frozen.keys + "storage"))
        // and the rows that do not depend on the hardware answer under Robolectric with those very labels
        for (s in listOf("device", "memory")) assertTrue("$s rows", DeviceStatusSource.read(ctx, s).map { it.label }.containsAll(frozen[s]!!))
        assertTrue(DeviceStatusSource.read(ctx, "cpu").map { it.label }.contains("Cores"))
    }

    @Test fun `both surfaces consume the one provider and neither keeps a field list of its own`() {
        val dd = File(main, "boards/StatusGroups.kt").readText()   // #2033 the group blocks are drawn by Notify > Boards
        assertTrue(dd.contains("DeviceStatusSource.read"))
        for (bad in listOf("SystemGroups.memory", "SystemGroups.storage", "SystemGroups.cpu", "SystemGroups.device", "SystemGroups.battery")) assertFalse("the group blocks must not call $bad", dd.contains(bad))
        val bd = File(main, "launcher/ResourcesPanel.kt").readText()
        assertTrue(bd.contains("DeviceStatusSource.read")); assertFalse(bd.contains("ResourcesProvider.read"))
        val net = File(main, "boards/network/NetworkBoardTable.kt").readText()
        assertTrue(net.contains("DeviceStatusSource.networkFacts")); assertTrue(net.contains("DeviceStatusSource.networkUsage"))
        assertFalse("the network dropdown reads its table through Boards", net.contains("NetTableReader.read(")); assertFalse(net.contains("NetTableReader.usage("))
    }

    @Test fun `Battery and Network draw their status bar dropdown, and every app group of the System dropdown is a board card`() {
        val dropdowns = StatusBarDecl.declared
        for ((page, dd) in listOf("battery" to "right_battery", "network" to "left_network")) {
            assertNotNull("$dd is declared", dropdowns.dropdown(dd))
            assertTrue("$page draws $dd", boards.stackByPage[page]!!.any { it.kind == "board_status_dropdown" && it.resource == dd })
        }
        // #2033 the System dropdown's groups are no longer copied into cards: the Device board draws the dropdown's own table, whole
        val groups = dropdowns.dropdown("right_system")!!.groups.filter { it.source == "app" }
        assertTrue(groups.isNotEmpty())
        assertEquals(listOf("board_status_dropdown" to "right_system"), boards.stackByPage["device"]!!.map { it.kind to it.resource })
        // mutation: a board that drew another dropdown would not be the Device table
        assertNotEquals(listOf("board_status_dropdown" to "right_battery"), boards.stackByPage["device"]!!.map { it.kind to it.resource })
    }

    // ── #2017 point 3: the home strip's chips read the Boards device table ──
    @Test fun `the strip chips are drawn from the Boards provider - a fake reading is what the chips say`() {
        val ctx = RuntimeEnvironment.getApplication()
        val real = DeviceStatusSource.provider
        val fake = StripChips(ramPct = 61, storagePct = 47, loadAvg1m = 2.5, cores = 8)
        DeviceStatusSource.provider = object : DeviceStatusProvider by real { override fun chips(ctx: android.content.Context) = fake }
        try {
            val c = DeviceStatusSource.chips(ctx)
            assertEquals(fake, c)
            assertEquals("R61%", StripChipText.ram(c)); assertEquals("S47%", StripChipText.storage(c))
            assertEquals("C%.2fs".format(2.5), StripChipText.cpu(c)); assertEquals(31, StripChipText.cpuLevel(c))
            // not read is not drawn: no chip text from a missing reading, never a 0
            val none = StripChips(null, null, null, 8)
            assertEquals(null, StripChipText.ram(none)); assertEquals(null, StripChipText.storage(none)); assertEquals(null, StripChipText.cpu(none)); assertEquals(null, StripChipText.cpuLevel(none))
        } finally { DeviceStatusSource.provider = real }
        // mutation: a different reading gives different chips
        assertNotEquals("R61%", StripChipText.ram(fake.copy(ramPct = 60)))
    }

    @Test fun `the strip keeps no reader of its own - RAM, storage and load come from DeviceStatusSource chips`() {
        val strip = File(main, "launcher/LauncherStatusStrip.kt").readText()
        val src = File(main, "boards/DeviceStatusSource.kt").readText()
        assertTrue(strip.contains("DeviceStatusSource.chips(context)"))
        listOf("ActivityManager.MemoryInfo()", "StatFs(", "SysfsProc.cpuLoad()").forEach { r ->
            assertFalse("the strip still reads $r itself", strip.contains(r))
            assertTrue("the provider reads $r", src.contains(r))
        }
    }

    @Test fun `the BAT chip is drawn from the battery source of truth through the Boards provider`() {
        val ctx = RuntimeEnvironment.getApplication()
        val real = DeviceStatusSource.provider
        val reading = com.diegonmarcos.superapp.battery.BatteryReading(nowMs = 1L, levelPct = 73, status = android.os.BatteryManager.BATTERY_STATUS_CHARGING, plugged = 2)
        DeviceStatusSource.provider = object : DeviceStatusProvider by real {
            override fun battery(ctx: android.content.Context, sticky: android.content.Intent?) = reading
        }
        try {
            val r = DeviceStatusSource.battery(ctx, null)
            assertEquals(73, StripChipText.batteryPct(r)); assertTrue(StripChipText.batteryCharging(r)); assertEquals(2, r!!.plugged)
            assertFalse(StripChipText.batteryCharging(reading.copy(status = android.os.BatteryManager.BATTERY_STATUS_DISCHARGING)))
            assertTrue(StripChipText.batteryCharging(reading.copy(status = android.os.BatteryManager.BATTERY_STATUS_FULL)))
            // not read: no level, never a 0 %
            assertEquals(-1, StripChipText.batteryPct(null)); assertFalse(StripChipText.batteryCharging(null))
        } finally { DeviceStatusSource.provider = real }
        val strip = File(main, "launcher/LauncherStatusStrip.kt").readText()
        assertTrue(strip.contains("DeviceStatusSource.battery(context, intent)"))
        assertFalse("the strip still reads the battery broadcast's level itself", strip.contains("BatteryManager.EXTRA_LEVEL"))
    }
}
