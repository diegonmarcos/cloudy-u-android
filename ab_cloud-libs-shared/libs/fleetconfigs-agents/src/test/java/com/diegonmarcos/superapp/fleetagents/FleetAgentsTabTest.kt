package com.diegonmarcos.superapp.fleetagents

import com.diegonmarcos.superapp.fleetconfigs.FleetConfigsExtensions
import com.diegonmarcos.superapp.fleetconfigs.FleetConfigsTab
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNotEquals
import org.junit.Before
import org.junit.Test

class FleetAgentsTabTest {
    @Before fun clean() = FleetConfigsExtensions.clearForTest()
    @After fun reset() = FleetConfigsExtensions.clearForTest()

    @Test fun registers_the_agents_tab_second_in_the_shared_tail_after_general() {
        FleetAgentsTab.register()
        assertEquals("Agents", FleetConfigsExtensions.byId("agents")?.label)
        val strip = FleetConfigsExtensions.stripOrder()
        assertEquals(listOf("general", "notifications", "agents", "cache", "perms", "about"), strip.map { it.id } - FleetConfigsExtensions.PAGE_IDS.toSet())   // #2031 Cache & Data sits right before Perms
        assertEquals(false, strip.any { it.separatorBefore })
    }

    /** #2271 the default row starts General, Notifications, Agents: Agents right after Notifications, so never first. */
    private fun agentsInPlace(ids: List<String>) = ids.indexOf("general") >= 0 &&
        ids.indexOf("notifications") == ids.indexOf("general") + 1 && ids.indexOf("agents") == ids.indexOf("notifications") + 1

    @Test fun agents_is_never_first_and_the_separator_follows_the_own_tabs() {
        FleetAgentsTab.register()
        val strip = FleetConfigsExtensions.stripOrder().map { it.id }
        assertNotEquals("agents", strip.first())
        assertEquals(listOf("general", "notifications", "agents"), strip.take(3))
        assertTrue(agentsInPlace(strip))
        // planted orders the rule must reject: Agents first, Agents before Notifications, the former General-then-Agents
        assertFalse(agentsInPlace(listOf("agents", "general", "notifications")))
        assertFalse(agentsInPlace(listOf("general", "agents", "notifications")))
        assertFalse(agentsInPlace(listOf("general", "agents", "cache")))
        FleetConfigsExtensions.register(FleetConfigsTab("own", "Own", "code") { })
        val two = FleetConfigsExtensions.stripOrder()
        assertEquals(listOf("own", "general", "notifications", "agents"), two.take(4).map { it.id })
        assertEquals(listOf("general"), two.filter { it.separatorBefore }.map { it.id })
        assertEquals(listOf("general"), two.filter { it.rowBreakBefore }.map { it.id })
    }
}
