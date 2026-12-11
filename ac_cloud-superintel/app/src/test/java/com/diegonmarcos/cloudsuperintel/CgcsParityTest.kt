package com.diegonmarcos.cloudsuperintel

import com.diegonmarcos.superapp.bottomnav.SecondRowMode
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #2083 CGCs moved from the bottom bar to the last child page of Context. Rule 16 (never simplify): the move removes no page, group,
 * persona or field. The snapshot is the section as it was declared before the move; the page must equal it field for field, and
 * [CgcLayout] must rebuild from the page the same two-row section the app drew before.
 */
class CgcsParityTest {
    private val snapshot = JSONObject(File("../test/fixtures/cgcs-parity.json").readText()).getJSONObject("section")

    /** Every difference between the old section [a] and the new page [b], recursively (empty = identical). */
    private fun diff(a: Any?, b: Any?, path: String): List<String> = when {
        a is JSONObject && b is JSONObject ->
            (a.keys().asSequence().toSet() + b.keys().asSequence().toSet()).sorted().flatMap { k ->
                when {
                    !b.has(k) -> listOf("$path.$k is gone"); !a.has(k) -> listOf("$path.$k is new"); else -> diff(a.get(k), b.get(k), "$path.$k")
                }
            }
        a is JSONArray && b is JSONArray ->
            (if (a.length() != b.length()) listOf("$path has ${b.length()} entries, was ${a.length()}") else emptyList()) +
                (0 until minOf(a.length(), b.length())).flatMap { diff(a.get(it), b.get(it), "$path[$it]") }
        else -> if (a == b) emptyList() else listOf("$path is $b, was $a")
    }

    @Test fun theContextPageIsTheOldSectionFieldForField() {
        assertEquals(emptyList<String>(), diff(snapshot, Data.cgcsPage(), "cgcs"))
    }

    /** The guard's own proof: each planted defect must be reported, so the parity check cannot pass vacuously. */
    @Test fun everyPlantedDefectIsCaught() {
        fun planted(edit: (JSONObject) -> Unit): List<String> = JSONObject(Data.cgcsPage().toString()).also(edit).let { diff(snapshot, it, "cgcs") }
        assertTrue(planted { it.getJSONArray("pages").remove(11) }.isNotEmpty())
        assertTrue(planted { it.getJSONArray("groups").remove(5) }.isNotEmpty())
        assertTrue(planted { it.getJSONArray("groups").getJSONObject(0).getJSONArray("pages").remove(0) }.isNotEmpty())
        assertTrue(planted { it.getJSONArray("pages").getJSONObject(0).put("icon", "x") }.isNotEmpty())
        assertTrue(planted { it.remove("nav_mode") }.isNotEmpty())
        assertTrue(planted { it.getJSONArray("groups").getJSONObject(1).put("label", "Builders") }.isNotEmpty())
        assertTrue(planted { it.getJSONArray("pages").getJSONObject(2).put("extra", 1) }.isNotEmpty())
    }

    @Test fun cgcsIsAfterSkillsInContextAndNoSectionOrBarItem() {
        val ctx = Data.pages("context")
        assertEquals("skills", ctx[ctx.size - 2]); assertEquals("cgcs", ctx.last())
        val sections = Data.buildJson().getJSONObject("ui").getJSONArray("sections").let { a -> (0 until a.length()).map { a.getJSONObject(it).getString("id") } }
        assertFalse("cgcs" in sections); assertFalse("cgcs" in Data.bottomNav())
        assertTrue("the Context groups hold cgcs (guard N10)", Data.groups("context").any { "cgcs" in it.third })
    }

    /** The app's section for the page: six rows in two-row mode, every persona reachable from its group. */
    @Test fun theLayoutRebuildsTheSixTwoRowGroups() {
        val s = CgcLayout.section(Data.sectionsJson())!!
        assertEquals(SecondRowMode.ManyRows, s.rows)
        assertEquals(snapshot.getJSONArray("pages").length(), s.pages.size)
        assertEquals(6, s.rowGroups().size)
        val personas = Personas.parse(Data.asset("personas.json")).filter { it.group.isNotEmpty() }
        for (p in personas) assertEquals("persona ${p.id} sits in its group's row", p.group, s.rowGroups().first { g -> g.pages.any { it.id == p.id } }.id)
        assertEquals(personas.map { it.id }.toSet(), s.rowGroups().flatMap { g -> g.pages.map { it.id } }.toSet())
    }

    @Test fun noCgcsPageGivesNoLayoutNotACrash() {
        assertEquals(null, CgcLayout.section("[]"))
    }
}
