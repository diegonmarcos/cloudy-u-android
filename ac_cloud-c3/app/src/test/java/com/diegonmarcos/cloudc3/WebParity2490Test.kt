package com.diegonmarcos.cloudc3

import com.diegonmarcos.cloudc3.agents.MorpheusTab
import com.diegonmarcos.superapp.bottomnav.NavPage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * #2490 field parity of the web build with the APK: the pages a ported group declares (build.json::ui, the list the APK's tabs draw) are all drawn
 * by AppRoot, none left saying it is on the APK only. A group is added here by the slice that ports it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WebParity2490Test {
    private fun leaves(p: NavPage): List<String> = if (p.pages.isEmpty()) listOf(p.id) else p.pages.flatMap { leaves(it) }

    private fun under(section: String, page: String): List<String> {
        fun find(ps: List<NavPage>): NavPage? = ps.firstNotNullOfOrNull { if (it.id == page) it else find(it.pages) }
        val root = find(Declarations.nav.section(section)?.pages.orEmpty())
        assertTrue("$section declares no page $page", root != null)
        return leaves(root!!)
    }

    private fun drawn(pages: List<String>) = assertEquals("pages the APK draws and the web build does not", emptyList<String>(), pages.filterNot { webDraws(it) })

    @Test
    fun `every AGI page is drawn in the browser`() {
        val pages = Declarations.nav.section("agi")?.pages.orEmpty().flatMap { leaves(it) }
        assertTrue("the declaration lost AGI pages: $pages", pages.containsAll(listOf("agi_claude", "agi_skills", "agi_memory", "agi_agents_active", "agi_agents_history")))
        drawn(pages)
    }

    @Test
    fun `every Stores page is drawn in the browser`() {
        val pages = Declarations.nav.section("stores")?.pages.orEmpty().flatMap { leaves(it) }
        assertTrue("the declaration lost Stores pages: $pages", pages.containsAll(listOf("stores_tickets_open", "stores_commits", "stores_releases", "stores_bin_apk")))
        drawn(pages)
    }

    @Test
    fun `every Self Healing subpage is drawn in the browser`() {
        val pages = under("agi", "agi_self_healing")
        assertTrue("the declaration lost a Self Healing subpage: $pages", pages.containsAll(MorpheusTab.entries.map { it.page } + listOf("agi_healing_system", "agi_healing_watchdog", "agi_healing_watchtower")))
        drawn(pages)
    }

    @Test
    fun `every Configs page is drawn in the browser`() {
        val pages = Declarations.nav.section("configs")?.pages.orEmpty().flatMap { leaves(it) }
        assertTrue("the declaration lost Configs pages: $pages", pages.containsAll(listOf("build", "source", "plugins", "general", "perms", "about")))
        drawn(pages)
    }

    @Test
    fun `every Obsv Alerts channel page is drawn in the browser`() {
        val pages = under("ops", "alerts")
        assertTrue("the declaration lost a Channels page: $pages", pages.containsAll(listOf("alerts_apps", "alerts_websites", "alerts_infra", "alerts_network", "alerts_stores", "alerts_obsv")))
        drawn(pages)
    }
}
