package com.diegonmarcos.superapp.fleetconfigs

import com.diegonmarcos.superapp.bottomnav.NavPage
import com.diegonmarcos.superapp.navbartop2.secondRowLines
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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
        "General" to listOf("general", "notifications", "privacy", "update", "health"),
        "Data" to listOf("storage", "cache", "backup", "export"),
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

    // #2461 App configs | Default configs: every page of the strip is under exactly one of the two, nothing is dropped
    @Test fun the_switcher_splits_without_losing_a_page() {
        allOptIns()
        val pages = FleetConfigsExtensions.withTail(listOf(np("sim"), np("status")))
        val (own, def) = com.diegonmarcos.superapp.navbartop2.configsSplit(pages)!!
        assertEquals(listOf("sim", "status"), own.map { it.id })
        assertEquals(pages.map { it.id }.sorted(), (own + def).map { it.id }.sorted())
        assertEquals(null, com.diegonmarcos.superapp.navbartop2.configsSplit(FleetConfigsExtensions.stripOrder()))
    }

    // #2461 alignment: a strip with named rows starts every row at the left
    @Test fun rows_of_a_configs_strip_start_at_the_left() {
        val src = java.io.File("").absoluteFile.let { d -> generateSequence(d) { it.parentFile }.first { java.io.File(it, "ab_cloud-libs-shared").isDirectory } }
            .resolve("ab_cloud-libs-shared/libs/ui-nav-bars/src/commonMain/kotlin/com/diegonmarcos/superapp/navbartop2/NavBarTopSecondRow.kt").readText()
        assertTrue("val fromStart = rows.any { it.first().rowLabel.isNotEmpty() }" in src)
        assertTrue("if (fromStart) Arrangement.Start else Arrangement.SpaceEvenly" in src)
        allOptIns()
        assertTrue(secondRowLines(FleetConfigsExtensions.stripOrder()).all { it.first().rowLabel.isNotEmpty() })
    }

    @Test fun a_host_page_that_shares_a_group_id_but_is_no_shared_tab_stays_on_the_hosts_row() {
        val pages = FleetConfigsExtensions.withTail(listOf(np("storage"), np("health")))
        assertEquals(1, pages.count { it.id == "storage" })
        assertEquals(listOf("storage", "health"), rows(pages).first().second)
    }
}
