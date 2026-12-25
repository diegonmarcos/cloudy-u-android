package com.diegonmarcos.superapp.fleetconfigs

import com.diegonmarcos.superapp.bottomnav.NavPage
import com.diegonmarcos.superapp.navbartop2.secondRowLines
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/** #2406 Default configs grouping: declared once, identical for every app, and no page of any app is lost by it. */
class FleetConfigsGroupsTest {

    @Before fun clean() = FleetConfigsExtensions.clearForTest()
    @After fun done() = FleetConfigsExtensions.clearForTest()

    private fun np(id: String) = NavPage(id, id, "code")
    private fun allOptIns() = listOf("agents", "logcat", "xray", "remote").forEach { FleetConfigsExtensions.register(FleetConfigsTab(it, it, "code") { }) }
    private fun rows(pages: List<NavPage>) = secondRowLines(pages).map { r -> r.first().rowLabel to r.map { it.id } }

    private val shared = listOf(
        "General" to listOf("general", "notifications"),
        "Data" to listOf("cache"),
        "Perms" to listOf("perms"),
        "Tools" to listOf("agents", "logcat", "xray", "remote"),
        "About" to listOf("about"),
    )

    @Test fun every_shared_tab_is_in_exactly_one_group() {
        val grouped = FleetConfigsExtensions.GROUPS.flatMap { it.second }
        assertEquals(grouped.size, grouped.toSet().size)
        assertEquals(emptyList<String>(), FleetConfigsExtensions.TAIL_IDS - grouped.toSet())
        assertEquals(listOf("General", "Data", "Perms", "Tools", "About"), FleetConfigsExtensions.GROUPS.map { it.first })
    }

    @Test fun the_shared_screen_and_every_host_draw_the_same_grouping_and_keep_every_page() {
        allOptIns()
        assertEquals(shared, rows(FleetConfigsExtensions.stripOrder()))
        // hosts that draw their own strip: no own page, own pages, their own cache page, the shared ids declared up front
        val hosts = listOf(emptyList(), listOf("sim", "status"), listOf("nav", "apps", "cache", "general", "perms", "about"), listOf("general", "perms", "about", "media"))
        for (host in hosts) {
            val pages = FleetConfigsExtensions.withTail(host.map(::np))
            val drawn = secondRowLines(pages).flatten().map { it.id }
            assertEquals("a page was lost or doubled for $host", pages.map { it.id }.sorted(), drawn.sorted())
            assertEquals(emptyList<String>(), host - drawn.toSet())
            val own = host.filter { it !in FleetConfigsExtensions.TAIL_IDS }
            assertEquals((if (own.isEmpty()) emptyList() else listOf("" to own)) + shared, rows(pages))
        }
    }

    @Test fun a_host_page_that_shares_a_group_id_but_is_no_shared_tab_stays_on_the_hosts_row() {
        val pages = FleetConfigsExtensions.withTail(listOf(np("storage"), np("health")))
        assertEquals(listOf("storage", "health"), rows(pages).first().second)
    }
}
