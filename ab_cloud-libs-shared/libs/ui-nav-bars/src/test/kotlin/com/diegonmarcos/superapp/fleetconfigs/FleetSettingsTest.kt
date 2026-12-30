package com.diegonmarcos.superapp.fleetconfigs

import com.diegonmarcos.superapp.bottomnav.NavGroup
import com.diegonmarcos.superapp.bottomnav.NavPage
import com.diegonmarcos.superapp.bottomnav.NavSection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** #2484 the Settings parents, the Home grid generated from the declaration, and the Source compatibility matrix. */
@RunWith(RobolectricTestRunner::class)
class FleetSettingsTest {

    @Test fun `the Settings parents run Profile, Apps Configs, Default Configs, Source, UI with their separators`() {
        assertEquals(
            "Profile || Apps Configs Default Configs | Source UI",
            FleetSettingsPage.entries.joinToString(" ") { (if (it.before.isEmpty()) "" else it.before + " ") + it.label },
        )
    }

    private val sections = listOf(
        NavSection("files", "Files", "folder", listOf(
            NavPage("recent", "Recent", "history"),
            NavPage("shared", "Shared", "groups", pages = listOf(NavPage("links", "Links", "link"))),
        )),
        NavSection("tools", "Tools", "build", listOf(NavPage("a", "A", "a"), NavPage("b", "B", "b")), groups = listOf(NavGroup("g", "Group", listOf(NavPage("a", "A", "a"))))),
        NavSection("news", "News", "rss_feed"),
    )

    @Test fun `the Home grid is one tile per declared page, grouped by parent`() {
        val grid = homeSections(sections)
        assertEquals(listOf("files", "tools", "news"), grid.map { it.id })
        assertEquals(listOf("Files" to listOf("recent"), "Shared" to listOf("shared", "links")), grid[0].groups.map { g -> g.title to g.tiles.map { it.page } })
        assertEquals(listOf("Group" to listOf("a"), "Tools" to listOf("b")), grid[1].groups.map { g -> g.title to g.tiles.map { it.page } })
        assertEquals(listOf("news"), grid[2].groups.single().tiles.map { it.page })
        assertEquals("Links", grid[0].groups[1].tiles[1].label)
        assertEquals("link", grid[0].groups[1].tiles[1].icon)
    }

    @Test fun `an app with its own Home keeps it`() {
        assertNull(appHomeSection(sections))
        assertNotNull(appHomeSection(sections + NavSection("home", "Home", "home")))
    }

    private val hosts = listOf(
        FleetHost(FleetOs.Android, FleetArch.Arm), FleetHost(FleetOs.Android, FleetArch.X86),
        FleetHost(FleetOs.Linux, FleetArch.X86), FleetHost(FleetOs.Linux, FleetArch.Arm), FleetHost(FleetOs.Browser, null),
    )

    @Test fun `every platform times every build kind matches the matrix, each refusal with a reason`() {
        val web = listOf("Html-Wasm", "Html-Js")
        val expected = mapOf(
            "Android Arm" to listOf("Bin-Apk Arm") + web, "Android X86" to listOf("Bin-Apk X86") + web,
            "Linux X86" to web + "Bin-Deb X86", "Linux Arm" to web + "Bin-Deb Arm", "Browser Wasm" to web,
        )
        for (host in hosts) {
            assertEquals(host.label, expected.getValue(host.label), FleetBuildOption.ALL.filter { incompatibleReason(host, it) == null }.map { it.label })
            for (o in FleetBuildOption.ALL) incompatibleReason(host, o)?.let { assertTrue("${host.label} ${o.label} states why", it.length > 10) }
        }
    }

    @Test fun `an unpublished build and a web build without the shell cannot be selected`() {
        val phone = hosts[0]
        val apk = FleetBuildOption(FleetBuildKind.BinApk, FleetArch.Arm)
        val wasm = FleetBuildOption(FleetBuildKind.HtmlWasm, null)
        val pub = FleetPublished("x", "u", "2026-01-01")
        assertNull(unavailableReason(phone, apk, pub))
        assertNotNull(unavailableReason(phone, apk, null))
        assertNotNull(unavailableReason(phone, wasm, null, webShell = true))
        assertNotNull(unavailableReason(phone, wasm, pub))
        assertNull(unavailableReason(phone, wasm, pub, webShell = true))
        assertNotNull(unavailableReason(phone, FleetBuildOption(FleetBuildKind.BinApk, FleetArch.X86), pub))
    }

    @Test fun `the published list is read from the release, never baked, and another app's assets are not taken`() {
        val update = UpdateDecl("o/r", "latest", mapOf("arm64-v8a" to "Cloud-Calc.apk", "x86_64" to "Cloud-Calc-x86_64.apk"), "ac_cloud-calc")
        assertTrue(publishedBuilds("""{"assets":[]}""", update).isEmpty())
        val names = listOf("Cloud-Calc.apk", "Cloud-Calc-x86_64.apk", "Cloud-Calc.wasm.zip", "Cloud-Calc-Pro.wasm.zip", "Cloud-News.apk", "Cloud-Calc_1.0_amd64.deb")
        val json = names.joinToString(",", "{\"assets\":[", "]}") { "{\"name\":\"$it\",\"updated_at\":\"2026-02-03T04:05:06Z\",\"browser_download_url\":\"https://x/$it\"}" }
        val found = publishedBuilds(json, update)
        assertEquals(listOf("Bin-Apk Arm", "Bin-Apk X86", "Html-Wasm", "Bin-Deb X86"), found.keys.map { it.label })
        assertEquals("2026-02-03", found.values.first().date)
    }
}
