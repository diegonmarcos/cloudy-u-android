package com.diegonmarcos.cloudme

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.diegonmarcos.superapp.ui.KitPageHarness
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** #2467 Pers > Profiles > Heritage over a fictional family: the three views, the JSON round trip and the edits. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w420dp-h900dp")
class HeritageTest : KitPageHarness() {
    private val fixture = javaClass.getResource("/heritage/family.json")!!.readText()
    private fun doc() = HeritageDoc.parse(fixture)

    /** A source that serves [text] (null = unreachable) and remembers what was cached. */
    private class Served(private val text: String?, var cache: String? = null) {
        val source = HeritageSource({ cache }, { text ?: error("HTTP 404") }, { cache = it })
    }

    private fun drawnFamilies(d: HeritageDoc) = treeLayout(d).edges.map { it.family }.toSet()

    /** The fixture with its last family gone: the mutant the family check must catch. */
    private fun familyDropped(): String {
        val root = parseJson(fixture) as JsonObject
        val trees = root["trees"] as JsonObject
        val (id, tree) = trees.entries.first()
        val families = (tree as JsonObject)["families"] as JsonObject
        val cut = JsonObject(tree + ("families" to JsonObject(families - families.keys.last())))
        return prettyJson(JsonObject(root + ("trees" to JsonObject(trees + (id to cut)))))
    }

    @Test fun `the document round trips with no field lost`() {
        val d = doc()
        assertEquals(78, d.people.size)
        assertEquals(36, d.families.size)
        assertEquals(parseJson(fixture), parseJson(d.encode()))
        val extra = fixture.replaceFirst("\"id\": \"p_focus\",", "\"id\": \"p_focus\", \"nickname\": \"kept\",")
        val read = HeritageDoc.parse(extra)
        val saved = read.save("p_focus", HeritageEdit.of(read.person("p_focus")!!).copy(birthCountry = "es", deathYear = "2000"))
        val p = saved.person("p_focus")!!
        assertEquals("kept", p.json.str("nickname"))
        assertEquals("ES", p.birthCountry)
        assertEquals("a living person has no death year", "", p.deathYear)
    }

    @Test fun `a file that is not a family tree is refused`() {
        for (bad in listOf("nope", "{}", """{"trees":{}}""", fixture.replaceFirst("\"heritage\"", "\"health\""))) {
            assertTrue(bad.take(20), runCatching { HeritageDoc.parse(bad) }.isFailure)
        }
    }

    @Test fun `add parent, spouse and child, and delete all but the focus`() {
        val d = doc()
        val parent = d.addParent("a32", false)
        assertEquals(parent.id, parent.doc.parentFamily("a32")!!.father)
        val spouse = parent.doc.addSpouse(parent.id)
        assertTrue(spouse.doc.person(spouse.id)!!.female)
        val child = spouse.doc.addChild(parent.id)
        assertTrue(child.id in child.doc.spouseFamilies(parent.id).flatMap { it.children })
        val gone = child.doc.delete(child.id)!!
        assertNull(gone.person(child.id))
        assertTrue(gone.families.none { child.id in it.children })
        assertNull(d.delete(d.focusId))
        assertEquals(1, HeritageDoc.blank().people.size)
    }

    @Test fun `every person has a place in the tree and the fan has six generations`() {
        val d = doc()
        val tree = treeLayout(d)
        assertEquals(d.people.keys, tree.nodes.keys)
        assertTrue(tree.nodes.getValue("a2").y < tree.nodes.getValue(d.focusId).y)
        val slots = fanSlots(d, 6)
        assertEquals(47, slots.size)
        assertEquals("a2", slots[2])
        assertEquals(1, fanHit(10f, 0f, 6))
        assertEquals(2, fanHit(120f, FAN_START + 10, 6))
        assertEquals(3, fanHit(120f, FAN_START + FAN_SPAN - 10, 6))
        assertNull("below the fan", fanHit(120f, 90f, 6))
    }

    @Test fun `the Tree, Fan and JSON views render the family`() {
        var saved = ""
        showKit { HeritageScreen({ fixture }, { saved = it }, {}, {}, null) }
        compose.onNodeWithTag(HeritageTags.TREE).assertIsDisplayed()
        compose.onNodeWithText("78 people").assertExists()
        compose.onNodeWithTag(HeritageTags.card("p_focus")).assertExists()
        compose.onNodeWithTag(HeritageTags.tab("fan")).performClick()
        compose.onNodeWithTag(HeritageTags.FAN).assertIsDisplayed()
        compose.onNodeWithText("Classic").assertExists()
        compose.onNodeWithTag(HeritageTags.tab("json")).performClick()
        compose.onNodeWithTag(HeritageTags.EDITOR).assertExists()
        compose.onNodeWithText("Valid JSON · 78 people").assertExists()
        assertEquals("looking changes nothing", "", saved)
    }

    @Test fun `the published tree loads at start with no import`() {
        val served = Served(fixture)
        var saved: String? = null
        var picked = false
        showKit { HeritageScreen({ null }, { saved = it }, { picked = true }, {}, null, source = served.source) }
        compose.onNodeWithText("78 people").assertExists()
        for (id in doc().people.keys) compose.onNodeWithTag(HeritageTags.card(id)).assertExists()
        compose.onNodeWithTag(HeritageTags.EMPTY).assertDoesNotExist()
        assertEquals(fixture, served.cache)
        assertNull("nothing edited, nothing stored as an edit", saved)
        assertTrue(!picked)
    }

    @Test fun `the public source loads with no credential on the phone`() {
        val block = org.json.JSONArray(java.io.File("../data/ui/pers/heritage.json").readText()).getJSONObject(0)
        val url = block.getString("url")
        LnktreeCache.store(androidx.test.core.app.ApplicationProvider.getApplicationContext()).clearPage("heritage")
        val asked = java.util.concurrent.CopyOnWriteArrayList<String>()
        showKit { HeritagePage(url, get = { asked += it; Fetched("application/json", null, 200, fixture.toByteArray()) }) }
        compose.waitUntil(10_000) { compose.onAllNodesWithTag(HeritageTags.card("p_focus")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag(HeritageTags.STATUS).assertDoesNotExist()
        assertEquals(listOf(url), asked.toList())
    }

    /** True when a page file declares what the sibling Profiles pages declare: a file of the published site that the page cache holds. */
    private fun followsSiblings(page: String, block: String): Boolean {
        val cfg = LnktreeCacheConfig.parse(org.json.JSONObject(java.io.File("../build.json").readText()).getJSONObject("ui").getJSONObject("lnktree_cache"))
        val got = LnktreePages.fromStack(page, org.json.JSONArray(block), cfg)
        return got != null && got.url.startsWith("https://diegonmarcos.github.io/")
    }

    @Test fun `heritage has the source and loader of its sibling pages`() {
        fun block(id: String) = java.io.File("../data/ui/pers/$id.json").readText()
        for (id in listOf("astro", "prakriti", "heritage")) assertTrue(id, followsSiblings(id, block(id)))
        val mutant = block("heritage").replace("https://diegonmarcos.github.io/", "https://raw.githubusercontent.com/diegonmarcos/cloud-me-pub-shared/main/b_MyData/")
        assertTrue("the old raw source must be caught", !followsSiblings("heritage", mutant))

        // the loader: LnktreeResolver.serve over a LnktreeCacheStore; a young copy is served with no request
        val cfg = LnktreeCacheConfig.parse(org.json.JSONObject(java.io.File("../build.json").readText()).getJSONObject("ui").getJSONObject("lnktree_cache"))
        val store = LnktreeCacheStore(java.nio.file.Files.createTempDirectory("heritage").toFile())
        val url = "https://diegonmarcos.github.io/myheritage/heritage.data.json"
        var asked = 0
        val get = { _: String -> asked++; Fetched("application/json", null, 200, fixture.toByteArray()) }
        repeat(2) { assertEquals(fixture, heritageRead(url, cfg, store, get) { asked += 100 }) }
        assertEquals(1, asked)
        assertEquals(fixture, heritageRead(url, cfg, store, { null }) {})
    }

    @Test fun `unreachable shows the cached copy, and says so`() {
        showKit { HeritageScreen({ null }, {}, {}, {}, null, source = Served(null, cache = fixture).source) }
        compose.onNodeWithTag(HeritageTags.card("p_focus")).assertExists()
        compose.onNodeWithTag(HeritageTags.STATUS).assertExists()
    }

    @Test fun `unreachable with no copy keeps Import and Create`() {
        showKit { HeritageScreen({ null }, {}, {}, {}, null, source = Served(null).source) }
        compose.onNodeWithTag(HeritageTags.EMPTY).assertExists()
        compose.onNodeWithTag(HeritageTags.STATUS).assertExists()
        compose.onNodeWithText("Create New Family").assertExists()
        compose.onNodeWithText("78 people").assertDoesNotExist()
    }

    @Test fun `phone edits stay over a newer published tree`() {
        val base = doc()
        val mine = base.save("p_focus", HeritageEdit.of(base.person("p_focus")!!).copy(birthCity = "Phone City")).addChild("p_focus")
        val theirs = base.save("a2", HeritageEdit.of(base.person("a2")!!).copy(birthCity = "New City")).delete("a32")!!
        val merged = HeritageDoc.merge(base, mine.doc, theirs)
        assertEquals("Phone City", merged.person("p_focus")!!.birthCity)
        assertEquals("New City", merged.person("a2")!!.birthCity)
        assertNotNull(merged.person(mine.id))
        assertNull(merged.person("a32"))
        assertEquals(parseJson(theirs.encode()), parseJson(HeritageDoc.merge(base, base, theirs).encode()))
        var saved: String? = null
        showKit { HeritageScreen({ mine.doc.encode() }, { saved = it }, {}, {}, null, source = Served(theirs.encode(), cache = fixture).source) }
        compose.onNodeWithTag(HeritageTags.card(mine.id)).assertExists()
        assertEquals(parseJson(merged.encode()), parseJson(saved!!))
    }

    @Test fun `every person, family and the isUnknownAncestor key reach the three views`() {
        val d = doc()
        val ids = d.families.map { it.id }.toSet()
        assertEquals(36, ids.size)
        assertEquals(ids, drawnFamilies(d))
        assertTrue("a dropped family is caught", drawnFamilies(HeritageDoc.parse(familyDropped())) != ids)
        val unknown = d.people.values.filter { it.unknownAncestor }.map { it.id }
        assertTrue(unknown.isNotEmpty())
        assertTrue("unknown ancestors are on the fan", fanSlots(d, 7).values.containsAll(unknown))
        showKit { HeritageScreen({ null }, {}, {}, {}, null, source = Served(fixture).source) }
        for (id in d.people.keys) compose.onNodeWithTag(HeritageTags.card(id)).assertExists()
        compose.onNodeWithTag(HeritageTags.tab("fan")).performClick()
        compose.onNodeWithTag(HeritageTags.FAN).assertIsDisplayed()
        compose.onNodeWithTag(HeritageTags.tab("json")).performClick()
        val json = compose.onNodeWithTag(HeritageTags.EDITOR).fetchSemanticsNode().config[SemanticsProperties.EditableText].text
        assertEquals(78, json.split("\"isUnknownAncestor\"").size - 1)
        for (id in d.people.keys + ids) assertTrue(id, "\"$id\"" in json)
    }

    @Test fun `an empty phone says so, imports a file and refuses a bad one`() {
        var saved: String? = null
        var incoming by mutableStateOf<HeritageIncoming?>(null)
        showKit { HeritageScreen({ null }, { saved = it }, {}, {}, incoming) }
        compose.onNodeWithTag(HeritageTags.EMPTY).assertExists()
        compose.runOnUiThread { incoming = HeritageIncoming("{}", false) }
        compose.onNodeWithTag(HeritageTags.STATUS).assertExists()
        assertNull(saved)
        compose.runOnUiThread { incoming = HeritageIncoming(fixture, false) }
        compose.onNodeWithTag(HeritageTags.card("p_focus")).assertExists()
        assertNotNull(saved)
        assertEquals(parseJson(fixture), parseJson(saved!!))
    }
}
