package com.diegonmarcos.superapp.boards

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.core.app.ApplicationProvider
import com.diegonmarcos.superapp.boards.battery.BatteryBoardTable
import com.diegonmarcos.superapp.boards.device.DeviceBoardTable
import com.diegonmarcos.superapp.boards.network.NetworkBoardTable
import com.diegonmarcos.superapp.boards.tasks.TasksBoardTable
import com.diegonmarcos.superapp.bottomnav.PageTabsTags
import com.diegonmarcos.superapp.cal.TaskEvent
import com.diegonmarcos.superapp.cal.TaskTodo
import com.diegonmarcos.superapp.cal.TasksPopup
import com.diegonmarcos.superapp.cal.TasksSource
import com.diegonmarcos.superapp.daytimelines.DataStatus
import com.diegonmarcos.superapp.daytimelines.DayRepo
import com.diegonmarcos.superapp.daytimelines.DayTimelines
import com.diegonmarcos.superapp.daytimelines.DayTimelinesSource
import com.diegonmarcos.superapp.daytimelines.DayTimelinesTags
import com.diegonmarcos.superapp.launcher.BoardDropdowns
import com.diegonmarcos.superapp.launcher.BoardStatusDropdownBody
import com.diegonmarcos.superapp.launcher.BoardStatusTags
import com.diegonmarcos.superapp.launcher.SectionRowStrips
import com.diegonmarcos.superapp.launcher.SectionRowTags
import com.diegonmarcos.superapp.launcher.Sections
import com.diegonmarcos.superapp.launcher.stripShiftPx
import com.diegonmarcos.superapp.network.NetUsageSpan
import com.diegonmarcos.superapp.network.NetValue
import com.diegonmarcos.superapp.network.NetworkInfoPopup
import com.diegonmarcos.superapp.network.PublicIp
import com.diegonmarcos.superapp.network.mesh.FakeHost
import com.diegonmarcos.superapp.network.mesh.FakePort
import com.diegonmarcos.superapp.network.mesh.MESH_BOARD_SUBPAGE
import com.diegonmarcos.superapp.network.mesh.MeshDecl
import com.diegonmarcos.superapp.network.mesh.MeshOverviewBoard
import com.diegonmarcos.superapp.network.mesh.MeshScreen
import com.diegonmarcos.superapp.network.mesh.MeshStore
import com.diegonmarcos.superapp.network.mesh.MeshTags
import com.diegonmarcos.superapp.ui.KitPageHarness
import com.diegonmarcos.superapp.ui.SystemInfoPopup
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs

/**
 * #2033 Notify > Boards: Network, Device, Battery and Tasks ARE the status bar dropdown tables, and Mesh is Configs > VPN > Overview.
 *
 *   T1 each board and its status bar dropdown draw the same table: identical field ids (test tags) from the same fake provider
 *   T2 mutation: a surface that leaves a part of the table out (the Battery table without its declared groups) is told apart
 *   T3 the Mesh board draws the Overview subpage of Configs > VPN with the same field ids
 *   T4 the first chip of every Notify strip (Cards, Boards A, Boards B) starts at the same x; the lib's centring (align off) does not
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class Boards2033ComposeTest : KitPageHarness() {
    private val ctx get() = ApplicationProvider.getApplicationContext<Application>()
    private val realProvider = DeviceStatusSource.provider
    private val realBattery = BatteryBoardTable.reportSource
    private val realProbe = StatusGroups.probeSource

    /**
     * Both surfaces read ONE snapshot: the ADB probes answer from this fake at once (no channel: "needs ADB" rows), instead of
     * each surface racing its own live shell probe, which made the board and the dropdown differ by when a probe returned.
     */
    @org.junit.Before fun oneProbeSnapshot() { StatusGroups.probeSource = { _, _ -> null } }

    @After fun restore() { DeviceStatusSource.provider = realProvider; BatteryBoardTable.reportSource = realBattery; StatusGroups.probeSource = realProbe; DayTimelinesSource.load = DayTimelinesSource.DEFAULT }

    /** One day-timelines snapshot for both surfaces: the real load lands off the main thread, so a surface could be read while still loading. */
    private fun oneDaySnapshot() {
        val zone = ZoneId.systemDefault(); val noon = ms(today, 12)
        val hours = (0 until 24).map { com.diegonmarcos.superapp.daytimelines.Hour(ms(today, it) / 3_600_000L, 5.0 + it, if (it < 12) "cloudy" else "rain") }
        val snap = DayRepo.Snapshot(DayTimelines.build(today, zone, "Berlin", 52.52, 13.405, hours, noon), DataStatus(DataStatus.Kind.LIVE, 0L), null)
        DayTimelinesSource.load = { _, _ -> snap }
    }

    private class Fake(private val mark: String) : DeviceStatusProvider {
        override fun rows(ctx: android.content.Context, section: String, limit: Int) = listOf(ResRow("Field $section", "$mark-$section"))
        override fun networkFacts(ctx: android.content.Context, pub: PublicIp.Info?, pubFailed: Boolean): Map<String, List<NetValue>> =
            mapOf("transport" to listOf(NetValue.V("$mark-transport")))
        override fun networkUsage(ctx: android.content.Context): Pair<NetUsageSpan?, NetUsageSpan?> = null to null
    }

    private val today = LocalDate.of(2026, 10, 30)
    private fun ms(d: LocalDate, h: Int) = d.atTime(h, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private val tasks = object : TasksSource {
        override fun events(fromMs: Long, toMs: Long) = listOf(TaskEvent("Dentist", ms(today, 10), ms(today, 11), false))
        override fun todos() = listOf(TaskTodo("Buy milk", "NEEDS-ACTION", null))
    }

    /** Every test tag drawn under the node tagged [root] (the surface's wrapper tags left out: they name the surface, not a field). */
    private fun fieldIds(root: String): Set<String> =
        compose.onAllNodes(hasAnyAncestor(hasTestTag(root)), useUnmergedTree = true).fetchSemanticsNodes()
            .mapNotNull { it.config.getOrNull(SemanticsProperties.TestTag) }
            .filterNot { it.startsWith("board:") || it.endsWith(":bubble") }
            .toSet()

    private fun waitText(text: String) = compose.waitUntil(10_000) {
        compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
    }

    /**
     * Draws surface 0 (the board), reads its field ids once [ready] holds, then surface 1 (the dropdown) and reads its ids;
     * [roots] are the two surfaces' outer tags.
     */
    private fun bothSurfaces(roots: Pair<String, String>, ready: () -> Unit, surface: @androidx.compose.runtime.Composable (Int) -> Unit): Pair<Set<String>, Set<String>> {
        var which by mutableIntStateOf(0)
        showKit { Column(Modifier.verticalScroll(rememberScrollState())) { surface(which) } }
        compose.waitForIdle(); ready()
        val board = fieldIds(roots.first)
        compose.runOnUiThread { which = 1 }
        compose.waitForIdle(); ready()
        // the group rows (adb probes) arrive asynchronously: give the second surface the same time the first had to fill in;
        // a surface that really lacks a field still differs after the wait and the assertEquals below goes red
        runCatching { compose.waitUntil(10_000) { fieldIds(roots.second).containsAll(board) } }
        val dropdown = fieldIds(roots.second)
        return board to dropdown
    }

    // ── T1 / T2 ──
    @Test fun `T1 the Network board and the network dropdown draw the same field ids`() {
        DeviceStatusSource.provider = Fake("net")
        val (board, dd) = bothSurfaces(BoardStatusTags.dropdown(BoardDropdowns.NETWORK) to "netpop:bubble", { waitText("net-transport") }) { w ->
            if (w == 0) BoardStatusDropdownBody(BoardDropdowns.NETWORK) {} else NetworkInfoPopup.NetworkBubble(ctx, null) {}
        }
        assertTrue("the Network table draws every section", board.containsAll(com.diegonmarcos.superapp.network.NetworkSections.ORDER.map { "netpop:section:$it" }))
        assertEquals(dd, board)
    }

    @Test fun `T1 the Device board and the System dropdown draw the same field ids`() {
        DeviceStatusSource.provider = Fake("dev")
        val (board, dd) = bothSurfaces(BoardStatusTags.dropdown(BoardDropdowns.DEVICE) to "sysinfo:bubble", { waitText("dev-memory") }) { w ->
            if (w == 0) BoardStatusDropdownBody(BoardDropdowns.DEVICE) {} else SystemInfoPopup.SystemInfoBubble(ctx)
        }
        assertTrue(board.containsAll(DeviceBoardTable.HEADER_FIELDS.map { "devtable:label:$it" }))
        assertTrue(board.containsAll(StatusGroups.groups(StatusGroups.SYSTEM).map { "sysdd:group:${it.id}" }))
        assertEquals(dd, board)
    }

    @Test fun `T1 the Battery board and the battery dropdown draw the same field ids`() {
        BatteryBoardTable.reportSource = { null }
        val (board, dd) = bothSurfaces(BoardStatusTags.dropdown(BoardDropdowns.BATTERY) to "batpop:bubble", {
            waitText("Battery state unavailable")
            // the since-charge rows come from the (fake, instant) probe snapshot: wait until the surface has drawn them
            compose.waitUntil(10_000) { compose.onAllNodesWithTag("batdd:row:since_charge_apps:0", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        }) { w ->
            if (w == 0) BoardStatusDropdownBody(BoardDropdowns.BATTERY) {} else BatteryBoardTable.Bubble(openStats = {})
        }
        assertTrue(board.containsAll(listOf("battable:title", "battable:stats", "battable:unavailable")))
        assertTrue(board.containsAll(StatusGroups.groups(StatusGroups.BATTERY).map { "batdd:group:${it.id}" }))
        assertEquals(dd, board)
    }

    @Test fun `T1 the Tasks board and the clock dropdown draw the same field ids`() {
        TasksPopup.resetStopwatchForTest(ctx)
        oneDaySnapshot()
        val (board, dd) = bothSurfaces(TasksBoardTable.BOARD_TAG to "cal:bubble", { waitText("Dentist") }) { w ->
            if (w == 0) TasksBoardTable.TasksBoard(tasks, today) else TasksPopup.TasksBubble(tasks, today)
        }
        assertTrue(board.containsAll(listOf("cal:title", "cal:months", "cal:stopwatch:time", "cal:table:timelines")))
        assertTrue("the day timelines are loaded, not loading: $board", board.containsAll(listOf(DayTimelinesTags.HEADER, DayTimelinesTags.LANES)))
        assertEquals(dd, board)
        // the Notify board routes tasks_popup to this very table
        assertTrue(BoardDropdowns.TASKS in BoardDropdowns.ALL)
    }

    @Test fun `T2 a surface that drops part of the table is told apart (mutation)`() {
        BatteryBoardTable.reportSource = { null }
        var which by mutableIntStateOf(0)
        showKit { Column(Modifier.verticalScroll(rememberScrollState())) {
            if (which == 0) BatteryBoardTable.Bubble(openStats = {})
            else androidx.compose.foundation.layout.Box(Modifier.testTag("mut")) { Column { BatteryBoardTable.BatteryTable(openStats = {}, groups = false) } }
        } }
        compose.waitForIdle(); waitText("Battery state unavailable")
        val full = fieldIds("batpop:bubble")
        compose.runOnUiThread { which = 1 }
        compose.waitForIdle(); waitText("Battery state unavailable")
        val dropped = fieldIds("mut")
        assertNotEquals(full, dropped)
        assertTrue(full.any { it.startsWith("batdd:group:") }); assertTrue(dropped.none { it.startsWith("batdd:group:") })
    }

    // ── T3 ──
    @Test fun `T3 the Mesh board is Configs VPN Overview`() {
        val decl = MeshDecl.baked
        val store = MeshStore(FakePort(up = true), decl, FakeHost(), exec = { it.run() })
        store.poll()
        assertEquals("the board mirrors a declared subpage", MESH_BOARD_SUBPAGE, decl.resolve(MESH_BOARD_SUBPAGE)?.second?.id)
        var which by mutableIntStateOf(0)
        showKit { if (which == 0) MeshScreen(store, ticker = false) else MeshOverviewBoard(store, ticker = false) }
        compose.runOnUiThread { store.open(MESH_BOARD_SUBPAGE) }
        compose.waitForIdle()
        val page = fieldIds(MeshTags.sub(MESH_BOARD_SUBPAGE))
        compose.runOnUiThread { which = 1 }
        compose.waitForIdle()
        compose.onNodeWithTag(MeshTags.BOARD).assertExists()
        compose.onNodeWithTag(MeshTags.sub(MESH_BOARD_SUBPAGE)).assertExists()
        val board = fieldIds(MeshTags.sub(MESH_BOARD_SUBPAGE))
        assertTrue(page.isNotEmpty())
        assertEquals(page, board)
        // the board has no tab strips of its own
        for (t in decl.tabs) assertEquals(0, compose.onAllNodesWithTag(PageTabsTags.tab(t.id)).fetchSemanticsNodes().size)
    }

    // ── T4 ──
    private val notify get() = Sections.byId("communication")!!

    private fun firstChipLefts(): List<Float> = notify.rowGroups.map { g ->
        compose.onNodeWithTag(PageTabsTags.tab(g.pageIds.first()), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.left
    }

    private fun showStrips(align: Boolean) {
        val pages = notify.allPages.filter { !it.hidden }
        showKit { SectionRowStrips(notify.rowGroups, pages, null, onTab = {}, align = align) }
        compose.waitForIdle()
    }

    @Test fun `T4 the first chip of every strip is on one vertical line`() {
        assertEquals(listOf("cards", "boards_a", "xray_device"), notify.rowGroups.map { it.id })   // #2053 row B is the X-Ray Device subsection
        showStrips(align = true)
        for (g in notify.rowGroups) compose.onNodeWithTag(SectionRowTags.strip(g.id)).assertExists()
        val lefts = firstChipLefts()
        assertTrue("first chips at $lefts", lefts.all { abs(it - lefts[0]) <= 1f })
    }

    @Test @Config(qualifiers = "w1400dp-h900dp")
    fun `T4 on a wide screen the narrower strips are not centred`() {
        showStrips(align = true)
        val lefts = firstChipLefts()
        assertTrue("first chips at $lefts", lefts.all { abs(it - lefts[0]) <= 1f })
    }

    @Test @Config(qualifiers = "w384dp-h832dp-450dpi")
    fun `T4 on the phone, whichever page is selected, the first chips stay on one line`() {
        val pages = notify.allPages.filter { !it.hidden }
        for (sel in notify.rowGroups.map { it.pageIds.last() }) {
            showKit { SectionRowStrips(notify.rowGroups, pages, sel, onTab = {}, align = true) }
            compose.waitForIdle()
            val lefts = firstChipLefts()
            assertTrue("selected $sel: first chips at $lefts", lefts.all { abs(it - lefts[0]) <= 1f })
        }
    }

    @Test @Config(qualifiers = "w1400dp-h900dp")
    fun `T4 mutation - the lib's own centring puts the first chips apart`() {
        showStrips(align = false)
        val lefts = firstChipLefts()
        assertTrue("first chips at $lefts", lefts.any { abs(it - lefts[0]) > 1f })
    }

    @Test fun `T4 the shift is the free half less the start inset, never negative`() {
        assertEquals(43, stripShiftPx(stripWidthPx = 200, pillsSpanPx = 100, startInsetPx = 7))
        assertEquals(0, stripShiftPx(stripWidthPx = 200, pillsSpanPx = 200, startInsetPx = 7))
        assertEquals(0, stripShiftPx(stripWidthPx = 200, pillsSpanPx = 260, startInsetPx = 7))
    }
}
