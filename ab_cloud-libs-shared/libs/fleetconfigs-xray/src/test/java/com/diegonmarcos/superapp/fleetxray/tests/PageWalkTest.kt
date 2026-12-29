package com.diegonmarcos.superapp.fleetxray.tests

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

/** #2300 the walk against a fake app: two sections, one with a strip of its own, behind the Configs screen Run Tests sits on. */
class PageWalkTest {
    private val sections = mapOf("home" to listOf("home.a", "home.b"), "files" to emptyList())
    private var configs = true
    private var section = "home"
    private var sub = "home.a"
    private val captured = ArrayList<String>()

    private fun screen(): WalkScreen {
        if (configs) return WalkScreen(emptyList(), "back", 3)
        val tabs = sections.keys.map { WalkNode(it, it, it == section) } + sections.getValue(section).map { WalkNode(it, it, it == sub) }
        return WalkScreen(tabs, null, 10)
    }

    private fun click(ref: String): Boolean {
        when {
            ref == "back" -> configs = false
            ref in sections -> { section = ref; sub = sections.getValue(ref).firstOrNull().orEmpty() }
            else -> sub = ref
        }
        return true
    }

    @Test fun every_tab_is_walked_and_captured_once() = runBlocking {
        val r = PageWalk.walk({ screen() }, { click(it) }, { captured += it; null })
        assertEquals(emptyList<String>(), r.failures)
        assertEquals(4, r.pages)
        assertEquals(listOf("files", "home", "home.a", "home.b"), captured.sorted())
    }

    @Test fun a_page_that_cannot_be_captured_is_reported() = runBlocking {
        val r = PageWalk.walk({ screen() }, { click(it) }, { if (it == "home.b") "no window" else null })
        assertEquals(listOf("home.b: no window"), r.failures)
    }
}
