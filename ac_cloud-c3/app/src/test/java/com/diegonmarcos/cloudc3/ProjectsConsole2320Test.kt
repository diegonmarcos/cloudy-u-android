package com.diegonmarcos.cloudc3

import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.toSize
import com.diegonmarcos.cloudc3.pages.ProjectsHome
import com.diegonmarcos.cloudc3.pages.ProjectsHomeScreen
import com.diegonmarcos.cloudc3.pages.ProjectsNav
import com.diegonmarcos.cloudlib.projhome.LocalBannerFetch
import com.diegonmarcos.cloudlib.projhome.LocalBannerLoadContext
import com.diegonmarcos.cloudlib.projhome.ProjHomeTags
import com.diegonmarcos.cloudlib.projhome.ProjTileIcons
import com.diegonmarcos.superapp.uikit.CloudKitTheme
import com.diegonmarcos.superapp.uikit.KitPalette
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.junit.runners.model.Statement
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * #2320 Projects > Home redesign against the page it replaces (resources/projects/home_2320_before.json, taken from build.json before the change):
 * no group, banner, project, service or destination is lost; one leading column and one icon size; every service draws its declared icon. Each rule is
 * also run on a broken copy and must fail there.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h6000dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ProjectsConsole2320Test {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(TestRule { base, _ ->
        object : Statement() {
            override fun evaluate() {
                val app = RuntimeEnvironment.getApplication()
                shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
                base.evaluate()
            }
        }
    }).around(compose)

    private fun JSONArray.objects(): List<JSONObject> = (0 until length()).map { getJSONObject(it) }
    private fun JSONArray.strings(): List<String> = (0 until length()).map { getString(it) }
    private val before = notify2436(JSONArray(javaClass.getResource("/projects/home_2320_before.json")!!.readText()).objects())
    private val projects = before.flatMap { it.getJSONArray("projects").objects() }
    private val services = projects.flatMap { it.getJSONArray("services").objects() }
    private val sections by lazy { Declarations.decodeChunks(BuildConfig.UI_SECTIONS_B64) }
    private val icons by lazy { ProjectsHome.tileIcons(sections) }
    private val groups by lazy { ProjectsHome.groups(Declarations.projectsDocsPages) { ProjectsNav.str(ProjectsNav.attrs(it), "short_label") } }

    /** #2436 the one declared move since: ntfy leaves FinTerm's row for Cloudy-C3's, under Obsv, as Notify (with its own Docs inside). */
    private fun notify2436(groups: List<JSONObject>): List<JSONObject> {
        val all = groups.flatMap { it.getJSONArray("projects").objects() }.associateBy { it.getString("id") }
        val from = all.getValue("prj-capital-finterm").getJSONArray("services")
        val at = from.objects().indexOfFirst { it.getString("id") == Notify2436.ID }
        val notify = from.remove(at) as JSONObject
        notify.put("label", "Notify").put("pages", JSONArray(listOf(Notify2436.ID + "_docs", Notify2436.ID + "_containers")))
        val to = all.getValue("prj-unix-cloudy").getJSONArray("services")
        to.objects().first { it.getString("id") == "svc_obsv" }.getJSONArray("pages").put(Notify2436.ID)
        to.put(notify)
        return groups
    }

    /** The ids of [ids] with no declared drawable in [declared]. */
    private fun iconless(ids: List<String>, declared: Map<String, String>): List<String> {
        val app = RuntimeEnvironment.getApplication()
        return ids.filter { id -> declared[id]?.let { app.resources.getIdentifier(it, "drawable", app.packageName) }.let { it == null || it == 0 } }
    }

    /** The rectangles that leave the one column or are not the one [size]. */
    private fun ragged(rects: List<Rect>, size: Float): List<Rect> = rects.filter { it.width != size || it.height != size || it.left != rects.first().left }

    @Test
    fun `no group, banner, project, service or service page is lost`() {
        val banners = ProjectsHome.banners(sections)
        val now = groups.filter { it.leaves.isNotEmpty() || it.bannerKey in banners }
        assertEquals(before.map { it.getString("id") }, now.map { it.id })
        fun walk(n: com.diegonmarcos.superapp.bottomnav.NavPage): List<com.diegonmarcos.superapp.bottomnav.NavPage> = listOf(n) + n.pages.flatMap { walk(it) }
        val all = Declarations.projectsPages.flatMap { walk(it) }
        for ((b, g) in before.zip(now)) {
            assertEquals(b.getString("label"), g.label)
            assertEquals(b.getString("banner"), banners[g.bannerKey]?.url.orEmpty())
            val was = b.getJSONArray("projects").objects()
            assertEquals(was.map { it.getString("id") to it.getString("label") }, g.leaves.map { it.id to it.label })
            for ((w, l) in was.zip(g.leaves)) {
                assertEquals(w.getString("tile_icon"), icons[l.id])
                val sv = w.getJSONArray("services").objects()
                assertEquals(sv.map { it.getString("id") to it.getString("label") }, l.services.map { it.id to it.label })
                for (s in sv) assertEquals(s.getString("id"), s.getJSONArray("pages").strings(), all.first { it.id == s.getString("id") }.pages.map { it.id })
            }
        }
    }

    @Test
    fun `every service declares a real icon`() {
        val ids = services.map { it.getString("id") }
        assertTrue(ids.size >= 11)
        assertEquals(emptyList<String>(), iconless(ids, icons))
        for ((id, icon) in mapOf("svc_network" to "ic_row_network", "svc_agi" to "ic_row_agi", "svc_stores" to "ic_row_store", "svc_obsv" to "ic_row_monitoring",
            "prj-unix-superapp_apks" to "ic_row_android", "prj-unix-superapp_svc_infra-api-cloud-superapp-mcp" to "ic_row_mcp", "prj-unix-cloudme_svc_infra-api-cloud-me-api" to "ic_row_api")) assertEquals(id, icon, icons[id])
        // broken copies: an undeclared service and a drawable that is not bundled are both caught
        assertEquals(listOf("svc_agi"), iconless(ids, icons - "svc_agi"))
        assertEquals(listOf("svc_obsv"), iconless(ids, icons + ("svc_obsv" to "ic_row_nothing")))
    }

    @Test
    fun `every item is drawn in one column with one icon size and opens its page`() {
        val png = java.io.ByteArrayOutputStream().also { android.graphics.Bitmap.createBitmap(8, 8, android.graphics.Bitmap.Config.ARGB_8888).compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        val opened = mutableListOf<String>()
        compose.setContent {
            androidx.compose.runtime.CompositionLocalProvider(LocalBannerLoadContext provides kotlin.coroutines.EmptyCoroutineContext, LocalBannerFetch provides { _: String -> png }) {
                CloudKitTheme(KitPalette(Color.Black, Color.DarkGray, Color.White, Color.LightGray, Color.Cyan, Color.Gray, Color.Black)) { ProjectsHomeScreen { opened += it } }
            }
        }
        compose.waitForIdle()
        fun node(tag: String) = compose.onNodeWithTag(tag, useUnmergedTree = true)
        fun rect(tag: String) = node(tag).fetchSemanticsNode().let { Rect(it.positionInRoot, it.size.toSize()) }
        val want = mutableListOf<String>()
        fun tap(tag: String, id: String) { val r = rect(tag); assertTrue("$tag is a 48dp target: $r", r.width >= 48f && r.height >= 48f); node(tag).performClick(); want += id }
        for (g in before) {
            val id = g.getString("id")
            node(ProjHomeTags.header(id)).assertExists().assert(hasAnyDescendant(hasText(ProjTileIcons.plainLabel(g.getString("label")))))
            val banner = rect(ProjHomeTags.banner(id))
            assertEquals("$id banner is full height (#2436)", 140f, banner.height, 0f)
            if (g.getJSONArray("projects").length() == 0) tap(ProjHomeTags.tile(id), id)
        }
        for (p in projects + services) {
            val id = p.getString("id")
            val tag = if (p.has("tile_icon")) ProjHomeTags.tile(id) else ProjHomeTags.service(id)
            node(tag).assert(hasAnyDescendant(hasText(ProjTileIcons.plainLabel(p.getString("label")))))
            node(ProjHomeTags.icon(id)).assertExists()
            tap(tag, id)
        }
        assertEquals(want, opened)
        val column = projects.map { rect(ProjHomeTags.icon(it.getString("id"))) }
        assertEquals(emptyList<Rect>(), ragged(column, 48f))
        assertEquals(1, projects.map { rect(ProjHomeTags.tile(it.getString("id"))).width }.distinct().size)
        // #2270 the main project first: each service sits to its right, on the shared grid of four columns
        for (p in projects) for (s in p.getJSONArray("services").objects()) assertTrue(rect(ProjHomeTags.service(s.getString("id"))).left >= rect(ProjHomeTags.tile(p.getString("id"))).right - 0.5f)
        assertTrue(services.map { rect(ProjHomeTags.service(it.getString("id"))).left }.distinct().size <= 4)
        // broken copies: one bigger icon and one indented row are both caught
        assertEquals(1, ragged(column + Rect(column.first().left, 0f, column.first().left + 56f, 56f), 48f).size)
        assertEquals(1, ragged(column + Rect(column.first().left + 8f, 0f, column.first().left + 56f, 48f), 48f).size)
    }
}
