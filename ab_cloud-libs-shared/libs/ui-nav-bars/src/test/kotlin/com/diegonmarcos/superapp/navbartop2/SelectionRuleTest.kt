package com.diegonmarcos.superapp.navbartop2

import com.diegonmarcos.superapp.bottomnav.NavPage
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2141 The one selection rule of every strip: the selected page is on at its level, and a container is on while one of its pages (at any depth) is shown. */
class SelectionRuleTest {
    private val releases = NavPage("releases", "Releases", "download_done")
    private val workflow = NavPage("workflow", "Workflow", "account_tree", pages = listOf(NavPage("apps", "Apps", "x"), NavPage("running", "Running", "x"), NavPage("repos", "Repos", "x")))
    private val drive = NavPage("drive", "Drive", "storage", pages = listOf(NavPage("overview", "Overview", "x"), NavPage("processes", "Processes", "x")))
    private val deep = NavPage("outer", "Outer", "x", pages = listOf(NavPage("mid", "Mid", "x", pages = listOf(NavPage("leaf", "Leaf", "x")))))

    @Test fun aLeafSelectionMarksItsContainerAtTheLevelAbove() {
        assertTrue(workflow.isOn("running"))
        assertFalse("another container is not marked", drive.isOn("running"))
        assertFalse(releases.isOn("running"))
        assertTrue(drive.isOn("processes"))
    }

    @Test fun theLeafIsMarkedAtItsOwnLevel() {
        val level2 = workflow.pages
        assertTrue(level2.first { it.id == "running" }.isOn("running"))
        assertFalse(level2.first { it.id == "apps" }.isOn("running"))
    }

    @Test fun aPlainPageAndAContainerSelectedByItsOwnIdAreOn() {
        assertTrue(releases.isOn("releases")); assertTrue(workflow.isOn("workflow")); assertFalse(releases.isOn("workflow"))
    }

    @Test fun theRuleHoldsAtAnyDepthAndNothingSelectedMarksNothing() {
        assertTrue(deep.isOn("leaf")); assertTrue(deep.isOn("mid")); assertFalse(deep.isOn("other"))
        assertFalse(workflow.isOn(null))
    }
}
