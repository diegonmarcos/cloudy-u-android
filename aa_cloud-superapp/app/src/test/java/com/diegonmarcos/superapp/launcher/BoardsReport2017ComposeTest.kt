package com.diegonmarcos.superapp.launcher

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.diegonmarcos.superapp.boards.DeviceStatusProvider
import com.diegonmarcos.superapp.boards.DeviceStatusSource
import com.diegonmarcos.superapp.boards.ResRow
import com.diegonmarcos.superapp.network.NetUsageSpan
import com.diegonmarcos.superapp.network.NetValue
import com.diegonmarcos.superapp.network.NetworkInfoPopup
import com.diegonmarcos.superapp.network.PublicIp
import com.diegonmarcos.superapp.notificationcenter.BadgeCardData
import com.diegonmarcos.superapp.system.StatusDropdowns
import com.diegonmarcos.superapp.uikit.KitPartTags
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** #2017 The unread report, the shared device table on both surfaces, the badge boards and the Mobility planner draw. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class BoardsReport2017ComposeTest : com.diegonmarcos.superapp.ui.KitPageHarness() {
    private val ctx get() = ApplicationProvider.getApplicationContext<Application>()
    private val realProvider = DeviceStatusSource.provider
    private fun row(tag: String) = KitPartTags.listRow(tag)
    private fun count(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().size
    private fun waitFor(text: String, n: Int) = compose.waitUntil(10_000) { count(text) == n }

    @After fun restore() { DeviceStatusSource.provider = realProvider; BadgeCardData.override = null }

    // ── the unread report: the per-app tables and their deep links are InboxesBoard2017Test ──
    @Test fun `age of the newest unread`() {
        assertEquals("-", unreadAge(0L, 5_000L)); assertEquals("just now", unreadAge(1_000L, 5_000L))
    }

    // ── one provider, two surfaces ──
    private class Fake(private val mark: String) : DeviceStatusProvider {
        override fun rows(ctx: android.content.Context, section: String, limit: Int) = listOf(ResRow("Field $section", "$mark-$section"))
        override fun networkFacts(ctx: android.content.Context, pub: PublicIp.Info?, pubFailed: Boolean): Map<String, List<NetValue>> =
            mapOf("transport" to listOf(NetValue.V("$mark-transport")))
        override fun networkUsage(ctx: android.content.Context): Pair<NetUsageSpan?, NetUsageSpan?> = null to null
    }

    @Test fun `a board card and the status bar group of the same section draw the same provider rows`() {
        DeviceStatusSource.provider = Fake("one")
        showKit { Column { ResourcesBody("memory"); StatusDropdowns.SystemGroupsView(ctx) } }
        // same field id, same value: once on the board card, once in the dropdown's memory group
        waitFor("one-memory", 2)
        compose.onNodeWithTag(row(ResourcesTags.row("memory", "Field memory"))).assertExists()
        compose.onNodeWithTag("sysdd:row:memory:0").assertExists()
        // the dropdown's Battery group (id battery_live) reads the table's battery section, and Device comes from it too
        waitFor("one-battery", 1); waitFor("one-device", 1)
    }

    @Test fun `another provider changes both surfaces (mutation)`() {
        DeviceStatusSource.provider = Fake("two")
        showKit { Column { ResourcesBody("device"); StatusDropdowns.SystemGroupsView(ctx) } }
        waitFor("two-device", 2)
        assertEquals(0, count("one-device"))
    }

    @Test fun `the Network board and the status bar network dropdown draw the same table from the provider`() {
        DeviceStatusSource.provider = Fake("net")
        showKit { Column(androidx.compose.ui.Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())) { BoardStatusDropdownBody("left_network") {}; NetworkInfoPopup.NetworkBubble(ctx, null) {} } }
        waitFor("net-transport", 2)
        compose.onNodeWithTag(BoardStatusTags.dropdown("left_network")).assertExists()
    }

    @Test fun `the Battery board draws the battery dropdown's declared groups`() {
        showKit { BoardStatusDropdownBody("right_battery") {} }
        compose.onNodeWithTag(BoardStatusTags.dropdown("right_battery")).assertExists()
        for (g in StatusDropdowns.groups(StatusDropdowns.BATTERY)) compose.onNodeWithTag("batdd:group:${g.id}").assertExists()
        assertEquals(2, StatusDropdowns.groups(StatusDropdowns.BATTERY).size)
    }

    @Test fun `an undeclared dropdown says so`() {
        showKit { BoardStatusDropdownBody("nope") {} }
        compose.onNodeWithText("The status bar dropdown nope is not declared.").assertExists()
        compose.onNodeWithTag(BoardStatusTags.dropdown("nope")).assertDoesNotExist()
    }

    // ── Markets and AI ──
    @Test fun `Markets and AI draw the badge's own card with the badge's own data`() {
        NotifyFixtures.install()
        showKit { Column { BoardBadgeBody("markets_prices"); BoardBadgeBody("ai_usage") } }
        compose.onNodeWithTag(BoardStatusTags.badge("markets_prices")).assertExists()
        compose.onNodeWithTag(BadgeCardTags.card("markets_prices")).assertExists()
        compose.onNodeWithTag(BoardStatusTags.badge("ai_usage")).assertExists()
        compose.onNodeWithTag(BadgeCardTags.card("ai_usage")).assertExists()
    }

    @Test fun `a badge build_json does not declare says so and draws no card`() {
        showKit { BoardBadgeBody("nope") }
        compose.onNodeWithTag(BoardStatusTags.badgeMissing("nope")).assertExists()
        compose.onNodeWithTag(BadgeCardTags.card("nope")).assertDoesNotExist()
    }

    // ── Mobility ──
    private fun planner(opened: MutableList<String>) = showKit {
        BoardMobilityBody(Sections.byId("boards")!!.stackByPage["mobility"]!!.first { it.kind == "board_mobility" }) { opened += it }
    }

    @Test fun `Mobility shows From, To, swap, use my location, and a mode without a source says so`() {
        val opened = ArrayList<String>()
        planner(opened)
        for (t in listOf(MobilityTags.FROM, MobilityTags.TO, MobilityTags.SWAP, MobilityTags.HERE, MobilityTags.OPEN)) compose.onNodeWithTag(t).assertExists()
        for (m in listOf("Bus", "Train", "Airplane")) compose.onNodeWithTag(row(MobilityTags.mode(m))).assertExists()
        assertEquals(2, count("No timetable source is declared for this mode yet: no departures are shown."))
        assertEquals(1, count("Timetables from Fleet MOTIS (open GTFS: Lanka Metro Transit, CC BY 4.0)"))
        assertEquals(1, count("From and To are sent to the fleet's own server only when tapped."))
        compose.onNodeWithTag(MobilityTags.TIMES).assertIsNotEnabled()
        // nothing is sent while a place is missing
        compose.onNodeWithTag(MobilityTags.OPEN).assertIsNotEnabled()
        compose.onNodeWithTag(MobilityTags.OPEN).performClick()
        assertEquals(emptyList<String>(), opened)
    }

    @Test fun `the trip url needs both places, encodes them, and swap exchanges them`() {
        val t = "https://example.org/map/{from}/{to}"
        assertNull(MobilityModel.tripUrl(t, "Lisbon", " ")); assertNull(MobilityModel.tripUrl(t, "", "Porto")); assertNull(MobilityModel.tripUrl("https://example.org/", "a", "b"))
        assertEquals("https://example.org/map/Lisbon/Porto", MobilityModel.tripUrl(t, " Lisbon ", "Porto"))
        assertEquals("https://example.org/map/S%C3%A3o%20Paulo/38.72000%2C-9.14000", MobilityModel.tripUrl(t, "São Paulo", MobilityModel.place(38.72, -9.14)))
        assertEquals("b" to "a", MobilityModel.swap("a", "b"))
    }
}
