package com.diegonmarcos.cgomniverse

import com.diegonmarcos.superapp.bottomnav.NavGroup
import com.diegonmarcos.superapp.bottomnav.NavPage
import com.diegonmarcos.superapp.bottomnav.NavSection
import com.diegonmarcos.superapp.bottomnav.SecondRowMode
import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2501, #2510 parity of the Galaxy, Store and Voxelverse pages across the move to the fleet card: every world, filter, subpage and control is still there. */
class GalaxyParityTest {
    private fun source(p: String) = File(p).readText()
    private fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }
    private fun galaxy() = JSONObject(source("../build.json")).getJSONObject("ui").getJSONArray("sections").objects().first { it.getString("id") == "galaxy" }

    @Test fun theDefaultTabsStillOpenInTheirOrder() {
        val build = JSONObject(source("../build.json"))
        val tabs = build.getJSONArray("galaxy_tabs").let { a -> (0 until a.length()).map { a.getString(it) } }
        assertEquals(listOf("cyber-city-orion", "floor796", "messenger"), tabs)
        val worlds = Store.parse(source("../data/store.json"))
        assertEquals(tabs, Tabs.default(worlds, tabs).open)
    }

    @Test fun theCardDeclaresGalaxiesAndFavsAndNoOtherRow() {
        val s = galaxy()
        assertEquals("horizontal_two_rows", s.getString("nav_mode"))
        val labels = s.getJSONArray("pages").objects().associate { it.getString("id") to it.getString("label") }
        val rows = s.getJSONArray("groups").objects().map { g ->
            Triple(g.getString("id"), g.getString("label"), g.getJSONArray("pages").let { a -> (0 until a.length()).map { labels.getValue(a.getString(it)) } })
        }
        assertEquals(listOf(
            Triple("galaxys", "Galaxies", listOf("Galaxy", "Galaxy Earth", "Galaxy Gaia", "Galaxy X1")),
            Triple("favs", "Favs", listOf("Cyber City Orion", "floor796", "Messenger")),
        ), rows)
        // every world the published list names has a declared tab in its own group, with its name
        GalaxyList.parse(source("../test/fixtures/worlds.json")).filter { it.id in labels }.forEach { assertEquals(it.name, labels[it.id]) }
        listOf("galaxy", "galaxy-earth", "galaxy-gaia", "galaxy-x1", "floor796", "cyber-city-orion").forEach { assertTrue(it, it in labels) }
    }

    @Test fun aWorldTheListAddsJoinsItsRow() {
        val a = NavPage("galaxy", "Galaxy", "public")
        val s = NavSection("galaxy", "Galaxy", "public", listOf(a), rows = SecondRowMode.ManyRows, groups = listOf(NavGroup("galaxys", "Galaxies", listOf(a))))
        val list = listOf(GalaxyWorld("galaxy", "Galaxy", "galaxys", "https://h.example/a/", "origin"), GalaxyWorld("new", "New", "galaxys", "https://h.example/n/", "origin"))
        val rows = GalaxyRows.section(s, list)
        assertEquals(listOf("galaxy", "new"), rows.groups.single().pages.map { it.id })
        assertEquals(listOf("galaxy", "new"), rows.pages.map { it.id })
    }

    @Test fun everyStoreFilterIsATabOfItsRow() {
        var sel = Store.allSelected()
        FilterGroup.entries.forEach { g ->
            assertEquals(listOf("All") + g.chips, Store.tabs(g).map { it.second })
            Store.tabs(g).forEach { assertTrue(it.first in Store.picked(sel)) }
            g.chips.forEach { chip -> assertEquals(Store.toggle(sel, g, chip), Store.pick(sel, "chip:${g.name}:$chip")) }
            assertEquals(Store.toggleAll(sel, g), Store.pick(sel, "chip:${g.name}:All"))
        }
        sel = Store.pick(sel, "chip:TYPE:All")
        assertFalse("chip:TYPE:All" in Store.picked(sel))
        assertEquals(sel, Store.pick(sel, "nope"))
    }

    @Test fun theCardsTheStripAndTheToolsRowAreDrawn() {
        val common = "src/commonMain/kotlin/com/diegonmarcos/cgomniverse/ui/"
        val strip = source(common + "GalaxyTabsPage.kt")
        listOf("Tags.GALAXY_TABS", "Tags.galaxyTab(w.id)", "Tags.galaxyTabClose(w.id)", "Tags.GALAXY_ADD", "Tags.GALAXY_EMPTY", "NavBarTopSecondRows(rows",
            "onGroupIndex = { g -> galaxy.showPage(g.id); true }", "GalaxyListing(galaxy", "ModelView(cur, model", "PlatformWorldView(cur")
            .forEach { assertTrue("the page lost $it", strip.contains(it)) }
        assertTrue("the card lost the offline copy", source(common + "GalaxyListing.kt").contains("PlatformWorldOffline(g)"))
        assertTrue(source("src/main/java/com/diegonmarcos/cgomniverse/ui/GalaxyWorlds.kt").contains("R.string.galaxy_download"))
        assertTrue(source(common + "StorePage.kt").contains("NavBarTopSecondRows("))
        val vox = source(common + "VoxelversePage.kt")
        listOf("NavBarTopSecondRows(", "\"plan\" to", "\"viewer\" to").forEach { assertTrue("Voxelverse lost $it", vox.contains(it)) }
        val view = source("src/main/java/com/diegonmarcos/cgomniverse/ui/GalaxyPage.kt")
        listOf("WORLD_DESKTOP", "WORLD_DIAG", "WORLD_STATS", "WORLD_RELOAD", "WORLD_VR", "WORLD_GPU", "WORLD_OFFLINE_WAYBACK")
            .forEach { assertTrue("the tools row lost $it", view.contains("testTag(Tags.$it)")) }
    }
}
