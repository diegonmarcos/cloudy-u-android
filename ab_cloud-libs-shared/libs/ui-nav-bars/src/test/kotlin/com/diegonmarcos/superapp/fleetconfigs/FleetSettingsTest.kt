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

    private val c3 = UpdateDecl("o/r", "latest", mapOf("arm64-v8a" to "Cloud-C3.apk"), "ac_cloud-c3")
    private val c3Assets = listOf("Cloud-C3.apk", "Cloud-C3-x86_64.apk", "Cloud-C3.wasm.zip", "Cloud-C3.html.zip", "Cloud-C3_1.0_amd64.deb", "Cloud-C3_1.0_arm64.deb")
    private fun release(names: List<String>) = names.joinToString(",", "{\"assets\":[", "]}") {
        "{\"name\":\"$it\",\"updated_at\":\"2026-02-03T04:05:06Z\",\"browser_download_url\":\"https://x/$it\"}"
    }

    /** The Source rows of a release holding [names]: what each published row says after every read. */
    private fun rows(names: List<String>, installed: String = "0000000000"): Map<String, Pair<String, String>> {
        val commit = "a".repeat(40)
        val decl = FleetConfigs.parse("""{"sha":"$installed","version":"9.9.9","app":"ac_cloud-c3"}""").copy(update = c3)
        var out = emptyMap<String, Pair<String, String>>()
        kotlinx.coroutines.runBlocking {
            readSources(decl, publishedBuilds(release(names), c3), { commit }, { """{"android":{"version_name":"0.3.0"}}""" }) { p, read ->
                out = p.entries.associate { it.key.label to (commitLabel(it.value, read) to versionLabel(it.value, read)) }
            }
        }
        return out
    }

    @Test fun `every asset kind of a fixture release gets a Published row with its commit and version`() {
        val found = rows(c3Assets + c3Assets.map { "$it.source" })
        assertEquals(setOf("Bin-Apk Arm", "Bin-Apk X86", "Html-Wasm", "Html-Js", "Bin-Deb X86", "Bin-Deb Arm"), found.keys)
        assertEquals(setOf("aaaaaaaaaaaa" to "0.3.0"), found.values.toSet())
        assertEquals("9.9.9", rows(c3Assets + c3Assets.map { "$it.source" }, installed = "a".repeat(12)).getValue("Bin-Apk Arm").second)
    }

    @Test fun `mutant - a missing sidecar and a renamed x86 asset are seen`() {
        val sidecars = (c3Assets - "Cloud-C3.html.zip").map { "$it.source" }
        assertEquals("no .source sidecar", rows(c3Assets + sidecars).getValue("Html-Js").first)
        val renamed = c3Assets.map { if (it == "Cloud-C3-x86_64.apk") "Cloud-C3-WebServer-x86_64.apk" else it }
        assertTrue("Bin-Apk X86" !in rows(renamed))
        val pub = FleetPublished("x", "https://x/x", "d", sidecar = true)
        assertEquals("reading…", commitLabel(pub, FleetRead.Listed))
        assertEquals("could not read .source", commitLabel(pub, FleetRead.Versions))
    }

    @Test fun `Launch renders the local copy, offline after the first open, refreshed when newer`() {
        val home = java.nio.file.Files.createTempDirectory("launch").toFile()
        fun zip(text: String): java.io.InputStream {
            val out = java.io.ByteArrayOutputStream()
            java.util.zip.ZipOutputStream(out).use { z -> z.putNextEntry(java.util.zip.ZipEntry("index.html")); z.write(text.toByteArray()); z.closeEntry() }
            return out.toByteArray().inputStream()
        }
        val js = FleetBuildOption(FleetBuildKind.HtmlJs, null)
        val old = launchChoice(js, FleetPublished("a", "https://x/a.zip", "d1", "1".repeat(40)), null)!!
        val new = launchChoice(js, FleetPublished("a", "https://x/a.zip", "d2", "2".repeat(40)), old)!!
        assertEquals(old, launchChoice(js, null, old))
        fun page(c: FleetWebChoice, body: String?) =
            java.io.File(FleetWebView.fetch(home, c) { body?.let { zip(it) to {} } ?: error("offline") }, "index.html").readText()
        assertEquals("one", page(old, "one"))
        assertEquals("one", page(old, null))
        assertEquals("one", page(new, null))
        assertEquals("two", page(new, "two"))
        assertEquals(1, home.listFiles()!!.size)
        home.deleteRecursively()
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
