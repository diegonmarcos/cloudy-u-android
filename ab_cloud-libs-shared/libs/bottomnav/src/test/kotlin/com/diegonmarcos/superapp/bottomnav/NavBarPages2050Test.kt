package com.diegonmarcos.superapp.bottomnav

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #2050 the bottom nav pages WRAP around and EXPAND: the declaration's `names` (one per page; any name turns the swipe-up expansion on)
 * and `wrap` (default true), the wrap rules the bar applies (a swipe past the last page shows the first and back, each page drawn the
 * short way round, no rubber band), the swipe-up / swipe-down rule of the expanded bar, and a paged bar holding more than [MAX_BOTTOM]
 * ids in all (at most [MAX_BOTTOM] per page). The drawn bar is measured in libs:ui-nav-bars' NavBarBottom2050Test.
 * Mutations: .github/workflows/bottomnav-2050-mutation.yml.
 */
class NavBarPages2050Test {
    private val bar = listOf("prof", "lnktree", "pers", "inventory", "buro", "llc", "id", "secrets", "money", "configs")
    private val me = listOf(listOf("prof", "lnktree", "pers"), listOf("inventory", "buro", "llc"), listOf("id", "secrets", "money"), listOf("configs"))
    private val json = """{"pages":[["prof","lnktree","pers"],["inventory","buro","llc"],["id","secrets","money"],["configs"]],"names":["Lnktree","Buro","Vault","Configs"]}"""

    @Test fun `names and wrap are read from the declaration, wrap is on unless declared off`() {
        val p = NavPaging.parse(json)
        assertEquals(me, p.pages)
        assertEquals(listOf("Lnktree", "Buro", "Vault", "Configs"), p.names)
        assertTrue("absent wrap = the pages wrap", p.wrap)
        assertTrue("names turn the expansion on", p.expandable)
        assertEquals(emptyList<String>(), NavBarPages.problems(p, bar))
        assertFalse(NavPaging.parse("""{"pages":[["a"],["b"]],"wrap":false}""").wrap)
        assertFalse("no names: no expansion (the bar as before)", NavPaging.parse("""{"pages":[["a"],["b"]]}""").expandable)
        assertFalse("blank names: no expansion", NavPaging.parse("""{"pages":[["a"],["b"]],"names":["",""]}""").expandable)
        assertEquals(listOf("A", ""), NavBarPages.names(NavPaging.parse("""{"pages":[["a"],["b"]],"names":["A"]}"""), 2))
    }

    @Test fun `bad names, a bad wrap and a page over eight are problems`() {
        assertTrue(NavBarPages.problems(NavPaging.parse("""{"pages":[["a"],["b"]],"names":["A"]}"""), listOf("a", "b")).any { "one name per page" in it })
        assertTrue(NavBarPages.problems(NavPaging.parse("""{"pages":[["a"],["b"]],"names":["A",2]}"""), listOf("a", "b")).any { "names[1] is not a string" in it })
        assertTrue(NavBarPages.problems(NavPaging.parse("""{"pages":[["a"],["b"]],"wrap":"yes"}"""), listOf("a", "b")).any { "wrap is not true or false" in it })
        val nine = (1..9).map { "s$it" }
        assertTrue(NavBarPages.problems(NavPaging(pages = listOf(nine, listOf("x"))), nine + "x").any { "page 1 holds 9 ids, a page holds at most 8" in it })
        assertTrue(NavBarPages.problems(NavPaging(iconsPerPage = 9), nine + "x").any { "page 1 holds 9 ids" in it })
    }

    @Test fun `a paged bar holds more than eight sections, at most eight per page`() {
        val sections = bar.joinToString(",", "[", "]") { """{"id":"$it","label":"${it.uppercase()}","icon":"x","pages":[]}""" }
        val d = NavDecl.parse(sections, bar.joinToString(","), "lnktree", paging = json)
        assertEquals(emptyList<String>(), d.problems())
        assertEquals(bar, d.bottomSections().map { it.id })
        assertEquals(me, d.bottomPageIds())
        assertEquals(listOf("Lnktree", "Buro", "Vault", "Configs"), d.bottomPageNames())
        assertTrue(d.bottomPagesWrap())
        // without a valid split the island still holds eight (the one-row cap), and says so
        val flat = NavDecl.parse(sections, bar.joinToString(","), "lnktree")
        assertEquals(bar.take(MAX_BOTTOM), flat.bottomSections().map { it.id })
        assertEquals(listOf("ui.bottom_nav has 10 ids, the island holds at most 8"), flat.problems())
    }

    @Test fun `on a wrapping bar a swipe past the last page shows the first and back, one page per swipe`() {
        val w = 360f; val fling = 1000f
        assertEquals(0, NavBarPages.settle(3, -w * 0.5f, 0f, w, fling, 4, wrap = true))
        assertEquals(3, NavBarPages.settle(0, w * 0.5f, 0f, w, fling, 4, wrap = true))
        assertEquals(1, NavBarPages.settle(0, -w * 0.5f, 0f, w, fling, 4, wrap = true))
        assertEquals("a short drag stays", 0, NavBarPages.settle(0, w * 0.05f, 0f, w, fling, 4, wrap = true))
        assertEquals("a fling turns one page, never two", 3, NavBarPages.settle(0, w * 0.9f, fling * 5, w, fling, 4, wrap = true))
        // without wrap the ends hold (#2043)
        assertEquals(3, NavBarPages.settle(3, -w * 0.5f, 0f, w, fling, 4))
        assertEquals(0, NavBarPages.settle(0, w * 0.5f, 0f, w, fling, 4))
    }

    @Test fun `each page is drawn the short way round and the finger is followed one to one`() {
        // at rest on page 1 of 4: page 2 right of it, the last page left of it
        assertEquals(0f, NavBarPages.rowOffset(0, 0f, 4, true), 1e-4f)
        assertEquals(1f, NavBarPages.rowOffset(1, 0f, 4, true), 1e-4f)
        assertEquals(-1f, NavBarPages.rowOffset(3, 0f, 4, true), 1e-4f)
        // dragging right on page 1 brings the last page in from the left
        assertEquals(-0.7f, NavBarPages.rowOffset(3, -0.3f, 4, true), 1e-4f)
        // two pages: the other page comes from the side the finger opens
        assertEquals(-0.8f, NavBarPages.rowOffset(1, -0.2f, 2, true), 1e-4f)
        assertEquals(0.8f, NavBarPages.rowOffset(1, 0.2f, 2, true), 1e-4f)
        assertEquals("no wrap: the plain distance", 3f, NavBarPages.rowOffset(3, 0f, 4, false), 1e-4f)
        assertEquals("no rubber band on a wrapping bar", -100f, NavBarPages.dragOffset(3, -100f, 360f, 4, wrap = true), 1e-4f)
        assertEquals("the rubber band on a non-wrapping bar", -100f / NavBarPages.RUBBER_BAND, NavBarPages.dragOffset(3, -100f, 360f, 4), 1e-4f)
        // settling across the seam takes the short way: from 3.2 (past the last page) to page 0 is from -0.8
        assertEquals(-0.8f, NavBarPages.nearest(3.2f, 0, 4, true), 1e-4f)
        assertEquals(3.9f, NavBarPages.nearest(-0.1f, 3, 4, true), 1e-4f)
        assertEquals(3.2f, NavBarPages.nearest(3.2f, 0, 4, false), 1e-4f)
    }

    @Test fun `a swipe up expands the bar, a swipe down folds it, a short one changes nothing`() {
        val h = 64f; val fling = 1000f
        assertTrue(NavBarPages.expandSettle(false, -h * 0.5f, 0f, h, fling))
        assertTrue("a flick up", NavBarPages.expandSettle(false, -5f, -fling * 2, h, fling))
        assertFalse("a short drag", NavBarPages.expandSettle(false, -h * 0.1f, 0f, h, fling))
        assertFalse("a swipe down does not expand", NavBarPages.expandSettle(false, h, 0f, h, fling))
        assertFalse(NavBarPages.expandSettle(true, h * 0.5f, 0f, h, fling))
        assertTrue("a swipe up on the expanded bar keeps it", NavBarPages.expandSettle(true, -h, 0f, h, fling))
    }
}
