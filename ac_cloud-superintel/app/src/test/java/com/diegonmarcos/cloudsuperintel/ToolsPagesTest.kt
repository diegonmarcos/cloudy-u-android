package com.diegonmarcos.cloudsuperintel

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import com.diegonmarcos.cloudsuperintel.ui.SiApps
import com.diegonmarcos.cloudsuperintel.ui.SiTheme
import com.diegonmarcos.cloudtoolssmallllms.core.MlCatalogue
import com.diegonmarcos.cloudtoolssmallllms.data.ModelsData
import com.diegonmarcos.cloudtoolssmallllms.ui.AppsPage
import com.diegonmarcos.cloudtoolssmallllms.ui.MlsPage
import com.diegonmarcos.cloudtoolssmallllms.ui.ModelsPage
import com.diegonmarcos.cloudtoolssmallllms.ui.ModelsView
import com.diegonmarcos.cloudtoolssmallllms.ui.Tags
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** #2503 The Tools section against the Tools app: its declared pages, and its shared pages drawn here over its own data. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-port-420dpi")
class ToolsPagesTest {
    @get:org.junit.Rule val resourcesContext = com.diegonmarcos.cloudsuperintel.ComposeResourcesContext()
    @get:Rule val compose = createComposeRule()

    private val toolsApp = JSONObject(File("../../ac_cloud-tools-small-llms/build.json").readText())
    private val ui = toolsApp.getJSONObject("ui")
    private val decl = ToolsDecl.fromSections(Data.sectionsJson())
    private fun data() = ModelsData(File("../../data/fleet/app/com.diegonmarcos.cloudtoolssmallllms/tools-models.json").readText())

    private fun entry(id: String): JSONObject = ui.getJSONArray("sections").let { a -> (0 until a.length()).map { a.getJSONObject(it) }.first { it.getString("id") == id } }

    @Test fun everyToolsBarPageButTheChatIsHereInOrder() {
        val bar = ui.getJSONArray("bottom_nav").let { a -> (0 until a.length()).map { a.getString(it) } }.filter { it != "ai" }
        assertEquals(bar.map { entry(it).getString("label") }, decl.entries.map { it.label })
        assertEquals(bar.map { "cloudtools://page/$it" }, decl.entries.map { it.link.link })
        assertEquals(listOf(ToolsDecl.KIND_MODELS, ToolsDecl.KIND_MLS, ToolsDecl.KIND_APPS, ToolsDecl.KIND_LINK, ToolsDecl.KIND_LINK), decl.entries.map { it.kind })
        assertEquals(toolsApp.getJSONObject("android").getString("application_id"), decl.app)
        assertEquals(MlCatalogue.pages(ui.getJSONObject("ml_pages").toString()), decl.mlPages)
    }

    @Test fun theModelsTableShowsEveryColumnAndRow() {
        val d = data()
        compose.setContent { SiTheme { ModelsPage(d, "small", ModelsView.TABLE, onView = {}) } }
        compose.onNodeWithTag(Tags.TABLE).assertIsDisplayed()
        for (c in listOf("role", "macro", "model", "task", "params", "disk", "ram16", "ram8", "ram4")) compose.onNodeWithTag(Tags.header(c)).assertExists()
        compose.onNodeWithTag(Tags.OVERHEAD).assertIsDisplayed()
    }

    @Test fun theAppsListDrawsTheFiltersAndRows() {
        val d = data()
        val apps = SiApps(d, "not run") {}
        compose.setContent { SiTheme { AppsPage(apps, "apps_list") } }
        compose.onNodeWithTag(Tags.APPS_LIST).assertIsDisplayed()
        for (f in d.appFilters) compose.onNodeWithTag(Tags.appFilter(f.id)).assertExists()
        assertTrue(compose.onAllNodesWithTag(Tags.APP_TOTALS, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
    }

    @Test fun aRunSaysItDidNotRun() {
        val d = data()
        val apps = SiApps(d, "not run") {}
        apps.runApp(d.apps.first(), "text")
        assertEquals(d.apps.first().pipeline.size, apps.appRun!!.steps.size)
        assertEquals(listOf("not run"), apps.appRun!!.steps.map { it.status }.distinct())
        assertNull(apps.appRun!!.output)
    }

    @Test fun theMlsPageListsTheStoresGroup() {
        val groups = MlCatalogue.parse(File("../../aa_cloud-superapp/data/constellation-fleet.json").readText(), decl.mlPages)
        compose.setContent { SiTheme { MlsPage(groups, "ml_lite") } }
        compose.onNodeWithTag(Tags.MLS).assertIsDisplayed()
        compose.onNodeWithTag(Tags.mlRow(groups.first { it.page == "ml_lite" }.libs.first().id)).assertExists()
    }
}
