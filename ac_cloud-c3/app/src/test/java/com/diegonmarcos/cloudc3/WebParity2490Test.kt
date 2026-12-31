package com.diegonmarcos.cloudc3

import com.diegonmarcos.cloudc3.pages.AnalyticsConsole
import com.diegonmarcos.cloudc3.pages.formEncode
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
        assertTrue("the declaration lost Stores pages: $pages", pages.containsAll(listOf("stores_tickets_summary", "stores_roadmap_items", "stores_commits", "stores_releases", "stores_bin_apk")))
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

    @Test
    fun `every Obsv Health page and view is drawn in the browser, and Home Health Containers`() {
        val pages = under("ops", "ops_health").filterNot { it.startsWith("ops_health_apps_") }
        assertTrue("the declaration lost a Health page: $pages", pages.containsAll(listOf("ops_health_summary", "ops_health_infra_overview", "ops_health_infra_profiler",
            "ops_health_network_topology", "ops_health_network_paths", "ops_health_stores", "ops_health_containers", "ops_health_engines")))
        drawn(pages + "net_health_containers")
        assertEquals("Apps by Proj and Apps by Host are the catalogue, not a board", null, healthPage("ops_health_apps_proj"))
        assertEquals("infra" to "host", healthPage("ops_health_infra_host"))
    }

    @Test
    fun `the down-containers card of the browser draws every line the phone's card draws`() {
        val dir = generateSequence(java.io.File("").absoluteFile) { it.parentFile }.first { java.io.File(it, "build.json").isFile }
        val web = java.io.File(dir, "app/src/wasmJsMain/kotlin/com/diegonmarcos/cloudc3/pages/DownContainersCardPlatform.kt").readText()
        val phone = java.io.File(dir, "app/src/main/java/com/diegonmarcos/cloudc3/pages/DownContainersCard.kt").readText()
        val strings = Regex("R\\.string\\.(down_[a-z_]+)").findAll(phone).map { it.groupValues[1] }.toSet()
        assertTrue("$strings", strings.size >= 12)
        assertEquals("lines the phone draws and the browser does not", emptyList<String>(), strings.filterNot { "\"$it\"" in web })
        val reports = Regex("FleetDown\\.Report\\.(\\w+)\\s*->").findAll(phone).map { it.groupValues[1] }.toSet()
        assertEquals("outcomes the browser's card drops", emptyList<String>(), reports.filterNot { Regex("FleetDown\\.Report\\.$it\\s*->").containsMatchIn(web) })
    }

    @Test
    fun `Obsv Analytics is drawn in the browser, one page for both targets`() {
        drawn(listOf("analytics"))
        val dir = generateSequence(java.io.File("").absoluteFile) { it.parentFile }.first { java.io.File(it, "build.json").isFile }
        val phone = java.io.File(dir, "app/src/main/java/com/diegonmarcos/cloudc3/pages/AnalyticsFragment.kt").readText()
        val web = java.io.File(dir, "app/src/commonMain/kotlin/com/diegonmarcos/cloudc3/AppRoot.kt").readText()
        assertTrue("the phone hosts the shared page", "AnalyticsPage(" in phone)
        assertTrue("the browser hosts the shared page", "\"analytics\" -> AnalyticsPage(" in web)
    }

    @Test
    fun `the browser's Analytics names countries and encodes rows as the phone's java does`() {
        val dir = generateSequence(java.io.File("").absoluteFile) { it.parentFile }.first { java.io.File(it, "build.json").isFile }
        val web = java.io.File(dir, "app/src/wasmJsMain/kotlin/com/diegonmarcos/cloudc3/pages/AnalyticsPlatform.kt").readText()
        val list = web.substringAfter("ISO_COUNTRIES =").substringBefore("internal actual fun")
        assertEquals(java.util.Locale.getISOCountries().toList(), Regex("[A-Z]{2}").findAll(list).map { it.value }.toList())
        listOf("/blog/a b?q=1&r=%C3", "Zürich, CH", "a-b_c.d*e~f+g", "🇩🇪").forEach { assertEquals(java.net.URLEncoder.encode(it, "UTF-8"), formEncode(it)) }
        val de = String(Character.toChars(0x1F1E6 + 3)) + String(Character.toChars(0x1F1E6 + 4))
        assertEquals(de, AnalyticsConsole.flag("DE"))
    }
}
