package com.diegonmarcos.superapp.bottomnav

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2400 `ui.sections[].center_emphasis`: read off the declaration, off by default, valid only on the centre of an odd bar. */
class CenterEmphasisTest {
    private fun sections(marked: String?) = listOf("a", "b", "c").joinToString(",", "[", "]") {
        """{"id":"$it","label":"$it","icon":"search"${if (it == marked) ""","center_emphasis":true""" else ""}}"""
    }

    @Test fun `only a declared section is emphasised`() {
        assertTrue(NavDecl.parse(sections(null)).sections.none { it.centerEmphasis })
        val d = NavDecl.parse(sections("b"))
        assertEquals(listOf("b"), d.sections.filter { it.centerEmphasis }.map { it.id })
        assertEquals(emptyList<String>(), d.problems())
    }

    @Test fun `emphasis off the centre or on an even bar is a problem`() {
        assertTrue(NavDecl.parse(sections("a")).problems().any { "center_emphasis" in it })
        assertTrue(NavDecl.parse(sections("b"), "a,b").problems().any { "center_emphasis" in it })
    }
}
