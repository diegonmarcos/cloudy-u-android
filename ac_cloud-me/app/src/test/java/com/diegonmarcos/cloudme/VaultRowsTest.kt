package com.diegonmarcos.cloudme

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import android.app.Application

/**
 * #1398 Tasks rows, checked on what the build actually baked (BuildConfig.UI_SECTIONS_B64), with the chips #2475 builds at
 * runtime from a SYNTHETIC vault (test/fixtures/vault): Inboxes | Backlogs | RoadMaps | Library | Projects, each vault chip a
 * page, Projects being the very pages of Lnktree's Proj row, and no vault folder baked into the app.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class VaultRowsTest {
    private val raw = JSONArray(String(java.util.Base64.getMimeDecoder().decode(BuildConfig.UI_SECTIONS_B64)))
    private val rows = VaultRows.parse(BuroLlcTestData.text("test/fixtures/vault/repos-vault-rows.json"))
    private val expanded = VaultNav.expand(raw, rows, VaultData.READY)

    private fun byId(a: JSONArray) = (0 until a.length()).map { a.getJSONObject(it) }.associateBy { it.getString("id") }
    private val baked = byId(expanded.first)

    private fun groups(s: String, of: Map<String, JSONObject> = baked) = of.getValue(s).getJSONArray("groups").let { g -> (0 until g.length()).map { g.getJSONObject(it) } }
    private fun ids(a: JSONArray) = (0 until a.length()).map { a.getString(it) }
    private fun pages(s: String, of: Map<String, JSONObject> = baked) = byId(of.getValue(s).getJSONArray("pages"))

    @Test fun `Tasks rows are Inboxes Backlogs RoadMaps Library Projects on the many-rows nav`() {
        assertEquals("horizontal_two_rows", baked.getValue("tasks").getString("nav_mode"))
        assertEquals(listOf("Inboxes", "Backlogs", "RoadMaps", "Library", "Projects"), groups("tasks").map { it.getString("label") })
    }

    @Test fun `the build bakes one placeholder per row and no vault chip`() {
        val b = byId(raw)
        for (id in listOf("inboxes", "backlogs", "roadmaps", "library")) {
            val lead = listOfNotNull(mapOf("backlogs" to "backlogs", "roadmaps" to "roadmaps")[id])
            assertEquals(lead + "vr-$id", ids(groups("tasks", b).first { it.getString("id") == id }.getJSONArray("pages")))
        }
        assertEquals("Loading…", pages("tasks", b).getValue("vr-inboxes").getString("label"))
    }

    @Test fun `every vault chip is a page of its row, in the served order, with its label`() {
        val g = groups("tasks").associateBy { it.getString("id") }
        val p = pages("tasks")
        assertEquals(4, rows.size)
        for (r in rows) {
            val lead = listOfNotNull(mapOf("backlogs" to "backlogs", "roadmaps" to "roadmaps")[r.id])
            assertEquals(r.id, lead + r.chips.map { it.page }, ids(g.getValue(r.id).getJSONArray("pages")))
            r.chips.forEach { assertEquals(it.label, p.getValue(it.page).getString("label")); assertEquals(it.path, expanded.second[it.page]) }
        }
        assertTrue(rows.first { it.id == "inboxes" }.chips.size >= 10)
    }

    @Test fun `with no data each row keeps one chip that says why, never a folder`() {
        for (state in listOf(VaultData.LOADING, VaultData.EMPTY, VaultData.ERROR)) {
            val (out, paths) = VaultNav.expand(raw, emptyList(), state)
            assertTrue(paths.isEmpty())
            assertEquals(state.chip, pages("tasks", byId(out)).getValue("vr-library").getString("label"))
        }
        assertEquals("the baked blob is not modified", "Loading…", pages("tasks", byId(raw)).getValue("vr-library").getString("label"))
    }

    @Test fun `the APK ships no vault document and the sync asks cloud-me-api for both`() {
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        for (a in CloudMeApiData.PRIVATE_ASSETS) {
            assertTrue(a, runCatching { ctx.assets.open(a).close() }.isFailure)
            assertEquals("", CloudMeApiData.text(ctx, a))
            assertTrue(a in CloudMeApiData.mappedAssets(ctx))
        }
    }

    @Test fun `Projects is the Proj row of the Lnktree bottom-nav section (#1914 Proj became Home and its groups)`() {
        // #2048 the Lnktree row is Projects now (the former Proj pages, then the area trees): Tasks > Projects takes its area trees (vault_rows.projects.pages)
        val proj = groups("lnktree").first { it.getString("id") == "projects" }
        val mine = groups("tasks").first { it.getString("id") == "projects" }
        val areas = ids(proj.getJSONArray("pages")).filter { it.startsWith("lt-area-") }
        assertEquals(6, areas.size)
        assertEquals(areas, ids(mine.getJSONArray("pages")))
        val lp = pages("lnktree"); val tp = pages("tasks")
        areas.forEach { assertEquals(lp.getValue(it).toString(), tp.getValue(it).toString()) }
    }

    @Test fun `a chip path finds its folder, a Library sub-folder too, and a bad file is no rows`() {
        val lib = rows.first { it.id == "library" }.chips.first { it.children.isNotEmpty() }
        assertNotNull(VaultRows.find(rows, lib.children.first().path))
        assertEquals(lib, VaultRows.find(rows, lib.path))
        assertEquals(emptyList<VaultRow>(), VaultRows.parse(JSONObject().put("_schema", "x").toString()))
        assertEquals(emptyList<VaultRow>(), VaultRows.parse("{"))
    }
}
