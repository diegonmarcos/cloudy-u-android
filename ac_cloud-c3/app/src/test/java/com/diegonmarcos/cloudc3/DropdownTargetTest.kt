package com.diegonmarcos.cloudc3

import com.diegonmarcos.superapp.bottomnav.NavPage
import com.diegonmarcos.superapp.bottomnav.NavSection
import com.diegonmarcos.superapp.navbartop1.HierarchyEntry
import org.junit.Assert.assertEquals
import org.junit.Test

/** #2449 the section named in the title path opens its first page, so it can be reached from a page inside it. */
class DropdownTargetTest {
    private val tree = listOf(NavSection("projects", "Projects", "p", listOf(NavPage("prj-home", "Home", "h"), NavPage("prj-x", "X", "x"))), NavSection("home", "Home", "h"))

    @Test fun `a section entry names its first page`() =
        assertEquals(C3Nav.Target("projects", "prj-home"), dropdownTarget(tree, HierarchyEntry("projects", "Projects", 0, "projects", true)))

    @Test fun `a section with no pages names none`() =
        assertEquals(C3Nav.Target("home", null), dropdownTarget(tree, HierarchyEntry("home", "Home", 0, "home", false)))

    @Test fun `a page entry names itself`() =
        assertEquals(C3Nav.Target("projects", "prj-x"), dropdownTarget(tree, HierarchyEntry("prj-x", "X", 1, "projects", false)))
}
