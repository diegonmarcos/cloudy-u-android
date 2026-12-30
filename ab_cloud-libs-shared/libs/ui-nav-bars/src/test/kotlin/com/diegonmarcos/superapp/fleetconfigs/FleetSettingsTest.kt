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

    @Test fun `view mode sets the placement until one is chosen here, and each value says where it comes from`() {
        fun at(view: String?, place: String?) = resolvePlacement(place, resolveViewMode(view)).let { it.value to it.origin }
        assertEquals(FleetNavPlacement.Bottom to FleetOrigin.FleetDefault, at(null, null))
        assertEquals(FleetNavPlacement.Left to FleetOrigin.ViewMode, at("tablet", null))
        assertEquals(FleetNavPlacement.Left to FleetOrigin.ViewMode, at("desktop", null))
        assertEquals(FleetNavPlacement.Top to FleetOrigin.ThisApp, at("desktop", "top"))
        assertEquals(FleetViewMode.Phone, resolveViewMode("nonsense").value)
    }

    @Test fun `a web build choice survives the store for both web kinds and nothing else is one`() {
        val pub = FleetPublished("x", "https://x/a.zip", "2026-01-01", "0123456789abcdef")
        for (kind in listOf(FleetBuildKind.HtmlWasm, FleetBuildKind.HtmlJs)) {
            val kept = FleetWebChoice.of(buildPref(FleetBuildOption(kind, null), pub))
            assertEquals(kind to "https://x/a.zip", kept?.let { it.kind to it.url })
        }
        assertNull(buildPref(FleetBuildOption(FleetBuildKind.BinApk, FleetArch.Arm), pub))
        for (bad in listOf(null, "", "bin-apk|https://x|s", "html-wasm|http://x|s", "html-wasm")) assertNull(bad, FleetWebChoice.of(bad))
    }

    @Test fun `the web shell unpacks a published Html-Wasm or Html-Js build and refuses an entry outside it`() {
        fun zip(vararg names: String): java.io.InputStream {
            val out = java.io.ByteArrayOutputStream()
            java.util.zip.ZipOutputStream(out).use { z -> names.forEach { z.putNextEntry(java.util.zip.ZipEntry(it)); z.write(1); z.closeEntry() } }
            return out.toByteArray().inputStream()
        }
        val root = java.nio.file.Files.createTempDirectory("shell").toFile()
        val wasm = FleetWebView.unpack(zip("index.html", "app.js", "app.wasm"), java.io.File(root, "wasm"))
        assertTrue(java.io.File(wasm, "app.wasm").isFile)
        val js = FleetWebView.unpack(zip("dist/index.html", "dist/app.js"), java.io.File(root, "js"))
        assertEquals("dist", js.name)
        assertTrue(runCatching { FleetWebView.unpack(zip("../escape"), java.io.File(root, "bad")) }.isFailure)
        assertTrue(!java.io.File(root, "escape").exists())
        root.deleteRecursively()
    }
}
