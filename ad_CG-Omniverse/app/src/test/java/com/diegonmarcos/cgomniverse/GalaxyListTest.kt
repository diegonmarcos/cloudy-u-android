package com.diegonmarcos.cgomniverse

import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #2501 the galaxy list: what CG-galaxy publishes (test/fixtures/worlds.json, a copy of its generated worlds.json) is what Galaxys
 * and Favs show; it is read at run time (the fleet dataset, else the declared list) and the cache keeps every field.
 */
class GalaxyListTest {
    private val published = File("../test/fixtures/worlds.json").readText()
    private val list = GalaxyList.parse(published)

    @Test fun galaxysAndFavsAreThePublishedDeclarations() {
        assertEquals(listOf("galaxy", "galaxy-earth", "galaxy-gaia", "galaxy-x1"), list.filter { it.group == GalaxyList.GALAXYS }.map { it.id })
        assertEquals(listOf("floor796", "cyber-city-orion"), list.filter { it.group == GalaxyList.FAVS }.map { it.id })
        assertEquals(JSONObject(published).getJSONArray("worlds").length(), list.size)
        // our built sites are bundles; another author's site is only ever a copy the device takes from its origin, and is credited
        assertTrue(list.filter { it.group == GalaxyList.FAVS }.all { it.source == GalaxyList.ORIGIN && !it.isBundle && it.credit.isNotEmpty() })
        assertEquals(listOf("galaxy", "galaxy-earth", "galaxy-x1"), list.filter { it.isBundle }.map { it.id })
    }

    /** Mutant: a new project in the published list appears by itself, with no app change. */
    @Test fun aNewGalaxyAppears() {
        val o = JSONObject(published)
        o.getJSONArray("worlds").put(JSONObject().put("id", "galaxy-new").put("name", "Galaxy New").put("group", "galaxys").put("url", "https://host.example/galaxy-new/").put("source", "origin"))
        val grown = GalaxyList.parse(o.toString())
        assertEquals(list.size + 1, grown.size)
        assertTrue(GalaxyList.catalogue(emptyList(), grown).any { it.id == "galaxy-new" })
    }

    @Test fun theCacheKeepsEveryField() {
        assertEquals(list, GalaxyList.parse(GalaxyList.encode(list)))
    }

    @Test fun aRowThatCouldNameAFolderOrAPlainAddressIsDropped() {
        fun one(id: String, url: String, group: String = "galaxys") =
            GalaxyList.parse(JSONObject().put("worlds", org.json.JSONArray().put(JSONObject().put("id", id).put("url", url).put("group", group))).toString())
        assertEquals(1, one("ok", "https://a.example/").size)
        assertTrue(one("../x", "https://a.example/").isEmpty())
        assertTrue(one("x", "http://a.example/").isEmpty())
        assertTrue(one("x", "https://a.example/", "other").isEmpty())
        assertTrue(GalaxyList.parse("not json").isEmpty())
        assertTrue(GalaxyList.parse(null).isEmpty())
    }

    @Test fun theStoreWorldIsKeptForAFavouriteAndOtherGalaxiesAreAdded() {
        val store = Store.parse(File("../data/store.json").readText())
        val all = GalaxyList.catalogue(store, list)
        assertEquals(all.size, all.map { it.id }.toSet().size)
        assertEquals(store.first { it.id == "floor796" }, all.first { it.id == "floor796" })
        assertEquals(store.size + 4, all.size)
    }

    @Test fun theListIsReadFromTheDatasetElseFromTheDeclaration() {
        val stacks = JSONObject(File("../build.json").readText()).getJSONObject("ui").getJSONObject("stacks").toString()
        val declared = GalaxyList.declared(Pages.entries(stacks, "galaxy"))
        assertEquals(listOf(GalaxyIndex("CG-galaxy", "worlds.json")), declared)
        assertEquals("https://host.example/org/CG-galaxy/raw/main/worlds.json", GalaxyList.address("""{"repo_base":"https://host.example/org/"}""", declared[0]))
        assertNull(GalaxyList.address("""{"repo_base":""}""", declared[0]))
        assertEquals(listOf(GalaxyIndex("A", "w.json"), GalaxyIndex("B", "d/w.json")),
            GalaxyList.indexes("""{"indexes":[{"repo":"A","path":"w.json"},{"repo":"B","path":"d/w.json"},{"repo":"C","path":"../x"}]}"""))
        assertTrue(GalaxyList.indexes(null).isEmpty())
    }

    /** The APK bakes no world list: the only trace of the list in the declarations is where it is published. */
    @Test fun theAppCarriesNoWorldList() {
        val build = File("../build.json").readText()
        listOf("galaxy-earth", "galaxy-x1", "galaxy-gaia").forEach { assertTrue("$it is typed into build.json", it !in build) }
        val kotlin = listOf("src/commonMain", "src/main/java", "src/androidMain").flatMap { File(it).walk().filter { f -> f.extension == "kt" }.toList() }
        kotlin.forEach { f -> assertTrue("${f.name} spells a galaxy", listOf("\"galaxy-earth\"", "\"galaxy-x1\"", "github.io").none { it in f.readText() }) }
    }

    @Test fun aSubPageAddressOpensGalaxyOnThatPage() {
        val pages = mapOf("galaxys" to "galaxy", "favs" to "galaxy")
        assertEquals(Launch.Start("galaxy", null, "favs"), Launch.resolve("favs", null, setOf("galaxy", "store"), emptySet(), "store", pages))
        assertEquals(Launch.Start("galaxy", null, null), Launch.resolve("galaxy", null, setOf("galaxy", "store"), emptySet(), "store", pages))
        assertEquals(Launch.Start("store", null, null), Launch.resolve("nope", null, setOf("galaxy", "store"), emptySet(), "store", pages))
    }
}
