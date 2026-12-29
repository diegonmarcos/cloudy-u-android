package com.diegonmarcos.cloudme

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.diegonmarcos.superapp.ui.KitPageHarness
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
