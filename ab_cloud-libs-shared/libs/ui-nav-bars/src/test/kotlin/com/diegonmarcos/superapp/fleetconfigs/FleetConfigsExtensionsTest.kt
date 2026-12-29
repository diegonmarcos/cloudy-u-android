package com.diegonmarcos.superapp.fleetconfigs

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The opt-in Configs tab registry (#1443): registration order, idempotency, and that it never shadows a base page. */
class FleetConfigsExtensionsTest {

    @Before fun clean() = FleetConfigsExtensions.clearForTest()
    @After fun reset() = FleetConfigsExtensions.clearForTest()

    @Test fun base_pages_are_general_perms_about_in_order() {
        // The per-app guard (configs-pages.json::tabs.shared) rests on this staying exactly three.
        assertEquals(listOf("general", "perms", "about"), FleetConfigsPage.entries.map { it.id })
    }

    @Test fun registers_in_order_and_is_found_by_id() {
        FleetConfigsExtensions.register(FleetConfigsTab("logcat", "Logcat", "code") { })
        FleetConfigsExtensions.register(FleetConfigsTab("xray", "X-Ray", "insights") { })
        assertEquals(listOf("logcat", "xray"), FleetConfigsExtensions.all().map { it.id })
        assertEquals("X-Ray", FleetConfigsExtensions.byId("xray")?.label)
        assertNull(FleetConfigsExtensions.byId("nope"))
    }

    @Test fun re_registering_the_same_id_replaces_not_duplicates() {
        FleetConfigsExtensions.register(FleetConfigsTab("logcat", "Logcat", "code") { })
        FleetConfigsExtensions.register(FleetConfigsTab("logcat", "Logs", "terminal") { })
        assertEquals(1, FleetConfigsExtensions.all().size)
        assertEquals("Logs", FleetConfigsExtensions.byId("logcat")?.label)
    }

    @Test fun a_base_page_id_is_never_registered_as_an_extra() {
        FleetConfigsExtensions.register(FleetConfigsTab("about", "Fake About", "info") { })
        assertTrue(FleetConfigsExtensions.all().isEmpty())
    }

    @Test fun isFleetConfigsPage_covers_base_and_registered_extras() {
        assertTrue(isFleetConfigsPage("general"))
        FleetConfigsExtensions.register(FleetConfigsTab("logcat", "Logcat", "code") { })
        assertTrue(isFleetConfigsPage("logcat"))
        assertTrue(!isFleetConfigsPage("logcat-not-registered-xyz"))
    }

    // #1852 the strip is {own tabs} | General, Agents, Perms, Logcat, X-Ray App, About. FIELD PARITY (rule 16): no tab of the previous
    // shape ([General + own tabs] | Agents, Perms, Logcat, X-Ray App, About) is lost, whatever an app registers.
    private fun reg(id: String, label: String = id) = FleetConfigsExtensions.register(FleetConfigsTab(id, label, "code") { })

    @Test fun the_shared_tail_is_exactly_the_declared_order() {
        // configs-pages.json::tabs.tail.ids; the guard reads the same list from FleetConfigsExtensions.TAIL_IDS
        assertEquals(listOf("general", "notifications", "agents", "cache", "perms", "logcat", "xray", "remote", "about"), FleetConfigsExtensions.TAIL_IDS)
        // #2301 Remote Control sits right beside X-Ray App once it registered
        reg("xray", "X-Ray App"); reg("remote", "Remote Control")
        assertEquals(listOf("general", "notifications", "cache", "perms", "xray", "remote", "about"), old(FleetConfigsExtensions.stripOrder()))
    }

    // #2271 two rows: the app's own tabs, then the default row starting at General; Notifications is there with no registration
    @Test fun the_default_row_starts_on_general_and_carries_notifications() {
        reg("own", "Own")
        val s = FleetConfigsExtensions.stripOrder()
        assertEquals(listOf("general"), s.filter { it.rowBreakBefore }.map { it.id })
        assertEquals(listOf("own", "general", "notifications"), s.take(3).map { it.id })
        assertTrue(FleetConfigsExtensions.isOptInTail("notifications"))
    }

    // #2031 Cache & Data: every app, right before Perms, with no registration; FIELD PARITY (rule 16): the six tabs of the former tail
    // are all still there, in their former relative order.
    @Test fun cache_and_data_sits_right_before_perms_and_the_former_tail_is_intact() {
        val t = FleetConfigsExtensions.TAIL_IDS
        assertEquals(t.indexOf("perms") - 1, t.indexOf("cache"))
        assertEquals(listOf("general", "notifications", "agents", "perms", "logcat", "xray", "remote", "about"), t - "cache")
        reg("xray", "X-Ray App"); reg("logcat"); reg("agents")
        val s = old(FleetConfigsExtensions.stripOrder())
        assertEquals(s.indexOf("perms") - 1, s.indexOf("cache"))
        assertEquals(listOf("general", "notifications", "agents", "perms", "logcat", "xray", "about"), s - "cache")
    }

    @Test fun cache_and_data_is_drawn_for_every_app_with_no_registration() {
        val tab = FleetConfigsExtensions.byId("cache")
        assertEquals("Cache & Data", tab?.label)
        assertTrue(FleetConfigsExtensions.all().isEmpty())            // it is no registered extra: it needs none
        assertTrue(isFleetConfigsPage("cache"))
        assertTrue(FleetConfigsExtensions.isOptInTail("cache"))       // a host that keeps opt-in tail ids draws it through FleetConfigsPageBody
        assertEquals("Cache & Data", FleetConfigsExtensions.stripOrder().first { it.id == "cache" }.label)
        assertTrue("cache" in FleetConfigs.tabOwnedIds())             // General never draws a section with that id
    }

    @Test fun an_app_page_registered_as_cache_replaces_the_generic_one_and_keeps_the_place() {
        FleetConfigsExtensions.register(FleetConfigsTab("cache", "Cache & Data (pages)", "folder") { })
        assertEquals("Cache & Data (pages)", FleetConfigsExtensions.byId("cache")?.label)
        val s = FleetConfigsExtensions.stripOrder()
        assertEquals(listOf("general", "notifications", "cache", "perms", "about"), old(s))
        assertEquals("Cache & Data (pages)", s[2].label)
        assertEquals(1, s.count { it.id == "cache" })
    }

    @Test fun a_host_page_cache_is_moved_before_perms_and_stays_the_hosts_own_page() {
        // Cloud Me declares Navigation, Apps, Cache & Data, General, Perms, About: its own page keeps its label and icon, in the tail place
        val host = listOf(np("nav"), np("apps"), com.diegonmarcos.superapp.bottomnav.NavPage("cache", "Cache & Data", "folder"), np("general"), np("perms"), np("about"))
        val s = FleetConfigsExtensions.withTail(host)
        assertEquals(listOf("nav", "apps", "general", "notifications", "cache", "perms", "about"), old(s))
        assertEquals("folder", s.first { it.id == "cache" }.icon)
        assertEquals(listOf("general"), s.filter { it.separatorBefore }.map { it.id })
        assertTrue(s.map { it.id }.containsAll(host.map { it.id }))
        // the host draws that page itself: the lib does not claim the id
        assertTrue(!FleetConfigsExtensions.isOptInTail("cache"))
        assertNull(FleetConfigsExtensions.byId("cache"))
        assertTrue(!isFleetConfigsPage("cache"))
    }

    @Test fun strip_with_no_own_tab_and_no_opt_in_is_the_default_row_without_a_leading_divider() {
        val s = FleetConfigsExtensions.stripOrder()
        assertEquals(listOf("general", "notifications", "cache", "perms", "about"), old(s))
        assertEquals(0, s.count { it.separatorBefore })
    }

    @Test fun strip_puts_the_six_shared_tabs_in_exact_order_whatever_the_registration_order() {
        reg("xray", "X-Ray App"); reg("logcat"); reg("agents")
        val s = FleetConfigsExtensions.stripOrder()
        assertEquals(listOf("general", "notifications", "agents", "cache", "perms", "logcat", "xray", "about"), old(s))
        assertEquals(0, s.count { it.separatorBefore })   // no own tab: nothing to divide from
    }

    @Test fun app_own_tabs_come_first_then_the_divider_then_the_shared_tabs_and_none_is_lost() {
        reg("media"); reg("logcat"); reg("events")
        val s = FleetConfigsExtensions.stripOrder()
        assertEquals(listOf("media", "events", "general", "notifications", "cache", "perms", "logcat", "about"), old(s))
        val oldShape = listOf("general", "media", "events", "perms", "logcat", "about")   // the pre-#1852 strip
        assertTrue(s.map { it.id }.containsAll(oldShape))
        assertEquals(listOf("general"), s.filter { it.separatorBefore }.map { it.id })
    }

    @Test fun custom_xray_hook_registers_the_tab_when_the_lib_is_not_linked() {
        FleetConfigsExtensions.registerXrayPage { }
        assertEquals("X-Ray App", FleetConfigsExtensions.byId("xray")?.label)
        assertEquals(listOf("general", "notifications", "cache", "perms", "xray", "about"), old(FleetConfigsExtensions.stripOrder()))
    }
    // #1852 a host that draws its own strip (Dialer, Drive, News, ...) runs its declared pages through withTail: same order, same `|`.
    /** The strip without the #2461 pages: what every strip held before them, in the same order (field parity). */
    private fun old(s: List<com.diegonmarcos.superapp.bottomnav.NavPage>) = s.map { it.id } - FleetConfigsExtensions.PAGE_IDS.toSet()

    @Test fun every_app_gets_the_whole_default_set_and_a_hosts_own_page_keeps_its_id() {
        val all = FleetConfigsExtensions.stripOrder().map { it.id }
        assertTrue(all.containsAll(FleetConfigsExtensions.PAGE_IDS))
        assertEquals(all.size, all.toSet().size)
        assertTrue(FleetConfigsExtensions.PAGE_IDS.all { FleetConfigsExtensions.isOptInTail(it) && isFleetConfigsPage(it) })
        val host = FleetConfigsExtensions.withTail(listOf(np("update"), np("own")))
        assertEquals(1, host.count { it.id == "update" })
        assertEquals("Update", host.first { it.id == "update" }.label)
        assertTrue(!FleetConfigsExtensions.isOptInTail("update"))
        assertNull(FleetConfigsExtensions.byId("update"))
    }

    private fun np(id: String) = com.diegonmarcos.superapp.bottomnav.NavPage(id, id.replaceFirstChar { it.uppercase() }, "code")

    @Test fun host_strip_gets_the_tail_in_exact_order_and_keeps_every_own_tab() {
        reg("xray", "X-Ray App"); reg("logcat"); reg("agents")
        val host = listOf("general", "perms", "about", "sim", "status", "usage").map { np(it) }   // Dialer's former declared order
        val s = FleetConfigsExtensions.withTail(host)
        assertEquals(listOf("sim", "status", "usage", "general", "notifications", "agents", "cache", "perms", "logcat", "xray", "about"), old(s))
        assertEquals(listOf("general"), s.filter { it.separatorBefore }.map { it.id })
        assertTrue(s.map { it.id }.containsAll(host.map { it.id }))
    }

    @Test fun host_strip_already_in_the_new_order_is_unchanged() {
        reg("logcat")
        val host = listOf("media", "events", "news", "apify", "general", "perms", "about").map { np(it) }   // News's declared order
        val s = FleetConfigsExtensions.withTail(host)
        assertEquals(listOf("media", "events", "news", "apify", "general", "notifications", "cache", "perms", "logcat", "about"), old(s))
        assertEquals("general", s.first { it.separatorBefore }.id)
    }

    @Test fun host_strip_without_general_perms_or_about_gets_them_added() {
        val s = FleetConfigsExtensions.withTail(listOf(np("own")))
        assertEquals(listOf("own", "general", "notifications", "cache", "perms", "about"), old(s))
        assertEquals(listOf("general"), s.filter { it.separatorBefore }.map { it.id })
    }

    @Test fun host_strip_with_no_own_tab_has_no_divider() {
        val s = FleetConfigsExtensions.withTail(listOf(np("general"), np("perms"), np("about")))
        assertEquals(listOf("general", "notifications", "cache", "perms", "about"), old(s))
        assertEquals(0, s.count { it.separatorBefore })
    }
}
