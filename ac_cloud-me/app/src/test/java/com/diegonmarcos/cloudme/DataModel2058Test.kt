package com.diegonmarcos.cloudme

import android.app.Application
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * #2058 the Data page's declarations and the pure row rules (DataModel.kt): every Data subpage file of build.json's text, media and bin
 * sections is one valid `fleet_data` block that is never empty, its routes are the apps' real ones, and an answer of each route shape
 * (a list, a list under a key, a cursor's rows) becomes the right lines. Mutations: test/test-data-page-2058.sh.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class DataModel2058Test {

    private val ui = JSONObject(BuroLlcTestData.text("build.json")).getJSONObject("ui")
    private fun section(id: String) = (0 until ui.getJSONArray("sections").length()).map { ui.getJSONArray("sections").getJSONObject(it) }.first { it.getString("id") == id }
    private fun pageIds(id: String) = section(id).getJSONArray("pages").let { a -> (0 until a.length()).map { a.getJSONObject(it).getString("id") } }
    private fun page(sec: String, id: String): DataDecl.Page {
        val arr = JSONArray(BuroLlcTestData.text("data/ui/$sec/$id.json"))
        assertEquals("$sec/$id is one block", 1, arr.length())
        assertEquals("$sec/$id is a fleet_data page", DataDecl.FRAGMENT, arr.getJSONObject(0).getString("id"))
        return DataDecl.parse(arr.getJSONObject(0))
    }
    private fun all() = listOf("text", "media", "bin").flatMap { s -> pageIds(s).filter { it != "data-repo" }.map { s to it } }   // #2172 data-repo is the repo viewer, not a fleet_data page

    @Test fun `the Data page holds Text, Media and Bin before Configs`() {
        val paging = ui.getJSONObject("bottom_nav_paging")
        val pages = paging.getJSONArray("pages").let { a -> (0 until a.length()).map { i -> a.getJSONArray(i).let { p -> (0 until p.length()).map { p.getString(it) } } } }
        val names = paging.getJSONArray("names").let { a -> (0 until a.length()).map { a.getString(it) } }
        assertEquals(listOf("Lnktree", "Buro", "Vault", "Data", "Configs", "Profile"), names)
        assertEquals(listOf("text", "media", "bin"), pages[names.indexOf("Data")])
        assertEquals(listOf("me-connect", "me-repos", "me-sync"), pages.last())   // #2172
        assertEquals(listOf("cfg-android", "cfg-desktop", "cfg-infra"), pages[pages.size - 2])
        assertEquals(listOf("data-browser", "data-nav", "data-tasks", "data-mail", "data-notes", "data-repo"), pageIds("text"))   // #2172 data-repo is the repo viewer
        assertEquals(listOf("data-gallery"), pageIds("media"))
        assertEquals(listOf("data-drive", "data-installers"), pageIds("bin"))
    }

    @Test fun `every Data subpage is a valid fleet_data page that is never empty`() {
        val apps = ui.getJSONArray("external_apps").let { a -> (0 until a.length()).map { a.getJSONObject(it).getString("id") }.toSet() }
        for ((s, id) in all()) {
            val p = page(s, id)
            assertEquals("$s/$id: ${DataDecl.problems(p)}", emptyList<String>(), DataDecl.problems(p))
            assertTrue("$s/$id names app ${p.app}, which ui.external_apps does not declare", p.app in apps)
            p.sources.filter { it.app.isNotBlank() }.forEach { assertTrue("$s/$id: ${it.app} is not declared", it.app in apps) }
        }
    }

    @Test fun `each subpage reads its app through the app's own route`() {
        fun routes(s: String, id: String) = page(s, id).sources.map { it.via + ":" + it.op }
        assertEquals(listOf("ipc:browser/history", "ipc:browser/bookmarks", "ipc:browser/downloads"), routes("text", "data-browser"))
        assertEquals(listOf("ipc:tracker/timeline", "ipc:tracker/places", "ipc:tracker/trips"), routes("text", "data-nav"))
        assertEquals(listOf("ipc:projects/list", "engine:cal/todos"), routes("text", "data-tasks"))
        assertEquals(listOf("provider:messages"), routes("text", "data-mail"))
        assertEquals("agentmail", page("text", "data-mail").sources[0].authority)
        assertEquals(listOf("mediastore:media"), routes("media", "data-gallery"))
        assertEquals(listOf("drive_tree:files"), routes("bin", "data-drive"))
        assertEquals(listOf("drive_tree:files", "downloads:files", "ipc:store/cache"), routes("bin", "data-installers"))
        assertEquals("cloud-store", page("bin", "data-installers").sources[2].app)
        for (src in page("bin", "data-installers").sources.take(2)) assertTrue("installers are cut to installer files", "apk" in src.ext)
    }

    @Test fun `a source app without a route says so on its page`() {
        assertEquals(listOf("data_missing_notes"), page("text", "data-notes").missing)
        assertTrue(page("text", "data-notes").sources.isEmpty())
        assertEquals(listOf("data_missing_tasks_items"), page("text", "data-tasks").missing)
        assertEquals(listOf("data_missing_gallery"), page("media", "data-gallery").missing)
        assertEquals(listOf("data_missing_drive"), page("bin", "data-drive").missing)
        assertEquals(listOf("data_missing_store_files"), page("bin", "data-installers").missing)
        val en = BuroLlcTestData.text("app/src/main/res/values/strings.xml"); val es = BuroLlcTestData.text("app/src/main/res/values-es/strings.xml")
        for ((s, id) in all()) for (m in page(s, id).missing) {
            assertTrue("$m is not in values/", "name=\"$m\"" in en)
            assertTrue("$m is not in values-es/", "name=\"$m\"" in es)
        }
    }

    @Test fun `an empty declaration is refused`() {
        val p = DataDecl.parse(JSONObject("""{"kind":"fragment","id":"fleet_data","title":"X","app":"cloud-notes"}"""))
        assertTrue(p.empty)
        assertTrue(DataDecl.problems(p).any { "empty" in it })
        val bad = DataDecl.parse(JSONObject("""{"title":"X","app":"a","sources":[{"label":"L","via":"telepathy","op":"x","title":["t"]}]}"""))
        assertTrue(DataDecl.problems(bad).any { "telepathy" in it })
        val noLink = DataDecl.parse(JSONObject("""{"title":"X","app":"a","sources":[{"label":"L","via":"ipc","op":"x","title":["t"],"open":"url"}]}"""))
        assertTrue(DataDecl.problems(noLink).any { "link" in it })
    }

    @Test fun `browser history, a bare list, becomes one line per visit with its url and time`() {
        val s = page("text", "data-browser").sources[0]
        val rows = DataRows.rows("""[{"url":"https://a.example/x","title":"A page","ts":1733400000000},{"url":"https://b.example","title":"","ts":1733300000}]""", s)
        assertEquals(2, rows.size)
        assertEquals(DataRow("A page", "https://a.example/x", 1733400000000, "https://a.example/x"), rows[0])
        assertEquals("a blank title falls back to the url", "https://b.example", rows[1].title)
        assertEquals("seconds are read as seconds", 1733300000000, rows[1].time)
    }

    @Test fun `nav timeline, a list under a key, and trips with their cities`() {
        val p = page("text", "data-nav")
        val seg = DataRows.rows("""{"now":1,"hours":72,"segments":[{"kind":"stay","start":1733400000000,"end":1733403600000,"place":"Home","steps":10,"distance_m":0}]}""", p.sources[0])
        assertEquals("Home", seg.single().title)
        assertTrue(seg.single().subtitle.startsWith("stay"))
        val trips = DataRows.rows("""{"version":1,"home":"Paris","trips":[{"start":"2026-11-01","end":"2026-11-03","nights":2,"cities":["Lyon","Nice"]}]}""", p.sources[2])
        assertEquals("Lyon, Nice", trips.single().title)
        assertEquals(java.time.LocalDate.of(2026, 11, 1).atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli(), DataRows.time("2026-11-01"))
    }

    @Test fun `the Store cache keeps only installers and tasks list their projects`() {
        val store = page("bin", "data-installers").sources[2]
        val rows = DataRows.rows("""{"ok":true,"entries":[{"file":"fleet-mail-release.apk","bytes":10,"pkg":"com.x","versionCode":3,"shaState":"ok","modifiedAt":1733400000000}]}""", store)
        assertEquals("fleet-mail-release.apk", rows.single().title)
        assertTrue(rows.single().subtitle.contains("com.x"))
        val inst = page("bin", "data-installers").sources[1]
        val files = DataRows.fromArray(JSONArray("""[{"name":"a.apk","path":"Download","size":"1 KB","time":1},{"name":"notes.txt","path":"Download","size":"1 KB","time":1},{"name":"setup.MSI","path":"x","size":"2 KB","time":2}]"""), inst)
        assertEquals(listOf("a.apk", "setup.MSI"), files.map { it.title })
        val tasks = DataRows.rows("""{"projects":[{"id":"p1","name":"House","open":3,"done":1,"next_due_name":"Pay rent","next_due":"2026-12-10"}]}""", page("text", "data-tasks").sources[0])
        assertEquals("House", tasks.single().title)
        assertTrue(tasks.single().subtitle.contains("Pay rent"))
    }

    @Test fun `a broken answer is an error, never an empty list`() {
        val s = page("text", "data-nav").sources[0]
        assertTrue(runCatching { DataRows.rows("""{"other":[]}""", s) }.isFailure)
        assertTrue(runCatching { DataRows.rows("not found", s) }.isFailure)
    }

    @Test fun `the filter, the sizes and the array text`() {
        val rows = listOf(DataRow("Alpha", "x", 0, ""), DataRow("Beta", "alpha-sub", 0, ""), DataRow("Gamma", "", 0, "https://alpha"))
        assertEquals(3, DataRows.filter(rows, " ALPHA ").size)
        assertEquals(1, DataRows.filter(rows, "gam").size)
        assertEquals(rows, DataRows.filter(rows, ""))
        assertEquals("1.5 KB", DataRows.size(1536))
        assertEquals("1, 2, 3, 4, 5, 6 +2", DataRows.text(JSONArray("[1,2,3,4,5,6,7,8]")))
        assertEquals("", DataRows.text(JSONObject.NULL))
    }
}
