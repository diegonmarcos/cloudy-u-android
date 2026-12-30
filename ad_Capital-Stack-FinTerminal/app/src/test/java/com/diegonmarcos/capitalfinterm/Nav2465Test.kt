package com.diegonmarcos.capitalfinterm

import com.diegonmarcos.capitalfinterm.json.JSONArray
import com.diegonmarcos.capitalfinterm.json.JSONObject
import com.diegonmarcos.superapp.bottomnav.NavDecl
import com.diegonmarcos.superapp.bottomnav.SecondRowMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #2465 the bar is CB, PM, News, Home, PR, VL, MK; PM holds the former FI, EQ, HG and PM pages as four labelled rows; Home lists every page. Parity is
 * held against src/test/resources/nav-parity-baseline-2465.json: no page, entry field or redirect is dropped.
 */
class Nav2465Test {
    private val ui = JSONObject(DataFiles.buildJson).getJSONObject("ui")
    private val base = JSONObject(DataFiles.resource("nav-parity-baseline-2465.json"))
    private val nav = NavDecl.parse(ui.getJSONArray("sections").toString(), ui.getJSONArray("bottom_nav").toString(), ui.getString("default_section"))
    private val rows = NavRows.parse(ui.getJSONObject("rows").toString())
    private val stacks = ui.getJSONObject("stacks").toString()
    private fun arr(a: JSONArray): List<JSONObject> = (0 until a.length()).map { a.getJSONObject(it) }
    private val shown = BarSections.shown(nav, rows)

    @Test fun theBarIsInTheAskedOrderWithTheAskedNames() {
        assertEquals(listOf("cb", "pm", "nw", "start", "pr", "vl", "markz"), nav.bottomNav)
        assertEquals(listOf("CB", "PM", "News", "Home", "PR", "VL", "MK"), nav.bottomNav.map { nav.section(it)!!.label })
    }

    @Test fun pmHoldsTheFourRowsWithEveryOldPage() {
        val pm = shown.first { it.id == "pm" }
        assertEquals(SecondRowMode.ManyRows, pm.rows)
        assertEquals(listOf("Fixed Income", "Equity", "Hedge", "Portfolios"), pm.groups.map { it.label })
        val old = arr(base.getJSONArray("sections")).associate { s -> s.getString("id") to arr(s.getJSONArray("pages")) }
        for ((group, id) in pm.groups.zip(listOf("fi", "eq", "hg", "pm"))) {
            assertEquals(id, old.getValue(id).map { it.getString("id") to it.getString("label") }, group.pages.map { it.id to it.label })
        }
        assertTrue(shown.none { it.id == "fi" || it.id == "eq" || it.id == "hg" })
        for (id in listOf("fi", "eq", "hg", "pm")) assertEquals("pm", rows.host(id))
        assertEquals("eq", rows.owner("pm", "eq-growth") { s -> nav.section(s)?.pages.orEmpty().map { it.id } })
    }

    @Test fun everyStackEntryIsUnchangedAndNoRedirectIsDropped() {
        val was = base.getJSONObject("stacks")
        for (k in was.keys()) assertEquals(k, arr(was.getJSONArray(k)).map { it.toString() }, arr(ui.getJSONObject("stacks").getJSONArray(k)).map { it.toString() })
        val now = arr(ui.getJSONArray("redirects")).map { it.toString() }.toSet()
        for (r in arr(base.getJSONArray("redirects"))) assertTrue(r.toString(), r.toString() in now)
    }

    @Test fun homeListsEveryPageAndTheAppPages() {
        val tiles = BarSections.home(nav, stacks, rows).flatMap { s -> s.groups.flatMap { it.tiles } }.map { it.page }
        val pages = nav.sections.filter { it.id != "start" }.flatMap { s -> s.pages.map { it.id } } + listOf("about", "config")
        assertEquals(pages.sorted(), tiles.sorted())
    }
}
