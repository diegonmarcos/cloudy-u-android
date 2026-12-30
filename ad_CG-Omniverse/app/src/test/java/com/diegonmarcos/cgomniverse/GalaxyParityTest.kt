package com.diegonmarcos.cgomniverse

import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2501 parity with the Galaxy page before the two sub-pages: the tabs, the tools row and Messenger are all still there. */
class GalaxyParityTest {
    private fun source(p: String) = File(p).readText()

    @Test fun theDefaultTabsStillOpenInTheirOrder() {
        val build = JSONObject(source("../build.json"))
        val tabs = build.getJSONArray("galaxy_tabs").let { a -> (0 until a.length()).map { a.getString(it) } }
        assertEquals(listOf("cyber-city-orion", "floor796", "messenger"), tabs)
        val worlds = Store.parse(source("../data/store.json"))
        assertEquals(tabs, Tabs.default(worlds, tabs).open)
    }

    @Test fun theStripTheToolsRowAndTheSubPagesAreDrawn() {
        val strip = source("src/commonMain/kotlin/com/diegonmarcos/cgomniverse/ui/GalaxyTabsPage.kt")
        listOf("Tags.GALAXY_TABS", "Tags.galaxyTab(w.id)", "Tags.galaxyTabClose(w.id)", "Tags.GALAXY_ADD", "Tags.GALAXY_EMPTY", "NavBarTopSecondRow(galaxy.pages",
            "ModelView(cur, model").forEach { assertTrue("the page lost $it", strip.contains(it)) }
        val view = source("src/main/java/com/diegonmarcos/cgomniverse/ui/GalaxyPage.kt")
        listOf("WORLD_DESKTOP", "WORLD_DIAG", "WORLD_STATS", "WORLD_RELOAD", "WORLD_BROWSER", "WORLD_VR")
            .forEach { assertTrue("the tools row lost $it", view.contains("testTag(Tags.$it)")) }
        val pages = JSONObject(source("../build.json")).getJSONObject("ui").getJSONArray("sections").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
            .first { it.getString("id") == "galaxy" }.getJSONArray("pages")
        assertEquals(listOf("galaxys" to "Galaxys", "favs" to "Favs"), (0 until pages.length()).map { pages.getJSONObject(it).let { p -> p.getString("id") to p.getString("label") } })
    }
}
