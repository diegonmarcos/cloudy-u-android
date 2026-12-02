package com.diegonmarcos.superapp.bottomnav

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #2043 the bottom nav in pages of icons: the declaration (`ui.bottom_nav_paging`), its validation (every bar section on exactly
 * one page), the split, and the gesture rules the bar applies (snap to a whole page, one page per swipe, rubber band at the ends).
 * The drawn bar is measured in libs:ui-nav-bars' NavBarBottomPages2043Test. Mutations: .github/workflows/bottomnav-pages-2043-mutation.yml.
 */
class NavBarPages2043Test {
    private val bar = listOf("prof", "proj", "pers", "lnktree", "inventory", "buro", "llc")
    private val me = listOf(listOf("prof", "lnktree", "pers", "proj"), listOf("inventory", "buro", "llc"))
    private fun explicit(pages: List<List<String>>) = NavPaging(pages = pages)

    @Test fun `the declaration validates every section exactly once`() {
        assertEquals(emptyList<String>(), NavBarPages.problems(explicit(me), bar))
        // a section on two pages
        val twice = NavBarPages.problems(explicit(listOf(listOf("prof", "lnktree", "pers", "proj", "llc"), listOf("inventory", "buro", "llc"))), bar)
        assertTrue("a section on two pages passed: $twice", twice.any { "'llc' more than once" in it })
        // a section on no page
        val missing = NavBarPages.problems(explicit(listOf(listOf("prof", "lnktree", "pers", "proj"), listOf("inventory", "buro"))), bar)
        assertTrue("a section on no page passed: $missing", missing.any { "'llc' on no page" in it })
        // an id that is not on the bar (the 'LLCs' of the request names no section)
        val extra = NavBarPages.problems(explicit(listOf(listOf("prof", "llcs", "lnktree", "pers", "proj"), listOf("inventory", "buro", "llc"))), bar)
        assertTrue("an id off the bar passed: $extra", extra.any { "'llcs', which is not a ui.bottom_nav id" in it })
        // an empty page, a zero/negative size, both ways at once, a malformed blob
        assertTrue(NavBarPages.problems(explicit(listOf(bar, emptyList())), bar).any { "pages[1] is empty" in it })
        assertTrue(NavBarPages.problems(NavPaging.parse("""{"icons_per_page": 0}"""), bar).isNotEmpty())
        assertTrue(NavBarPages.problems(NavPaging(iconsPerPage = -2), bar).isNotEmpty())
        assertTrue(NavBarPages.problems(NavPaging(iconsPerPage = 4, pages = me), bar).any { "both" in it })
        assertTrue(NavBarPages.problems(NavPaging.parse("[1,2]"), bar).isNotEmpty())
        assertTrue(NavBarPages.problems(NavPaging.parse("""{"pages": [["prof"], 3]}"""), bar).isNotEmpty())
        // nothing declared is valid (one page)
        assertEquals(emptyList<String>(), NavBarPages.problems(NavPaging.NONE, bar))
        assertEquals(emptyList<String>(), NavBarPages.problems(NavPaging.parse(""), bar))
    }

    @Test fun `pages are declared per page size or explicitly, and a bad split falls back to one page`() {
        assertEquals(listOf(bar.take(4), bar.drop(4)), NavBarPages.resolve(NavPaging.parse("""{"icons_per_page": 4}"""), bar))
        assertEquals(listOf(bar.take(3), bar.subList(3, 6), bar.drop(6)), NavBarPages.resolve(NavPaging(iconsPerPage = 3), bar))
        assertEquals("a page size that holds the whole bar is one page", listOf(bar), NavBarPages.resolve(NavPaging(iconsPerPage = 7), bar))
        assertEquals(me, NavBarPages.resolve(NavPaging.parse("""{"pages": [["prof","lnktree","pers","proj"],["inventory","buro","llc"]]}"""), bar))
        // fail soft: a split that loses or repeats an item is drawn as the one row it always was, never with an item missing
        assertEquals(listOf(bar), NavBarPages.resolve(explicit(listOf(listOf("prof"), listOf("proj"))), bar))
        assertEquals(listOf(bar), NavBarPages.resolve(NavPaging.NONE, bar))
    }

    @Test fun `NavDecl reads the pages and keeps the bar's membership order`() {
        val sections = bar.joinToString(",", "[", "]") { id -> "{\"id\":\"" + id + "\",\"label\":\"" + id + "\",\"icon\":\"home\"}" }
        val paged = NavDecl.parse(sections, bar.joinToString(","), "lnktree", paging = """{"pages":[["prof","lnktree","pers","proj"],["inventory","buro","llc"]]}""")
        assertEquals(me, paged.bottomPageIds())
        assertEquals("the membership order is ui.bottom_nav's", bar, paged.bottomSections().map { it.id })
        assertEquals(emptyList<String>(), paged.problems())
        val bad = NavDecl.parse(sections, bar.joinToString(","), "lnktree", paging = """{"pages":[["prof"],["llc","llc"]]}""")
        assertTrue("NavDecl.problems names the bad split", bad.problems().any { "bottom_nav_paging" in it })
        assertEquals(listOf(bar), bad.bottomPageIds())
        // one-page parity: an app that declares nothing gets exactly what it had
        val plain = NavDecl.parse(sections, bar.joinToString(","), "lnktree")
        assertEquals(listOf(bar), plain.bottomPageIds())
        assertEquals(bar, plain.bottomSections().map { it.id })
        assertEquals(emptyList<String>(), plain.problems())
    }

    @Test fun `a swipe snaps to the next page, one page at a time, and a short one snaps back`() {
        val w = 1000f; val fling = 1000f
        assertEquals("a drag left past 18% shows the next page", 1, NavBarPages.settle(0, -200f, 0f, w, fling, 2))
        assertEquals("a drag right past 18% shows the previous page", 0, NavBarPages.settle(1, 200f, 0f, w, fling, 2))
        assertEquals("a short drag snaps back", 0, NavBarPages.settle(0, -150f, 0f, w, fling, 2))
        assertEquals("a short fast fling turns the page", 1, NavBarPages.settle(0, -40f, -1500f, w, fling, 2))
        assertEquals("never more than one page per swipe", 1, NavBarPages.settle(0, -900f, -9000f, w, fling, 3))
        assertEquals("never past the last page", 1, NavBarPages.settle(1, -900f, 0f, w, fling, 2))
        assertEquals("never before the first page", 0, NavBarPages.settle(0, 900f, 0f, w, fling, 2))
        assertEquals("one page never turns", 0, NavBarPages.settle(0, -900f, -9000f, w, fling, 1))
    }

    @Test fun `past either end the row follows the finger at a third (rubber band), elsewhere one to one`() {
        val w = 1000f
        assertEquals(30f, NavBarPages.dragOffset(0, 90f, w, 2), 0.01f)
        assertEquals(-30f, NavBarPages.dragOffset(1, -90f, w, 2), 0.01f)
        assertEquals(-90f, NavBarPages.dragOffset(0, -90f, w, 2), 0.01f)
        assertEquals(90f, NavBarPages.dragOffset(1, 90f, w, 2), 0.01f)
        assertEquals("never more than a page width", -w, NavBarPages.dragOffset(0, -5000f, w, 2), 0.01f)
    }

    @Test fun `the bar opens on the remembered page, else on the selected section's`() {
        assertEquals(1, NavBarPages.initial(me, 1, "prof"))
        assertEquals(1, NavBarPages.initial(me, null, "llc"))
        assertEquals(0, NavBarPages.initial(me, null, "lnktree"))
        assertEquals("a remembered page that no longer exists is ignored", 1, NavBarPages.initial(me, 5, "buro"))
        assertEquals(0, NavBarPages.initial(me, null, null))
        assertEquals(1, NavBarPages.pageOf(me, "inventory"))
        assertEquals(-1, NavBarPages.pageOf(me, "configs"))
        assertTrue("the key follows the split", NavBarPages.key(me) != NavBarPages.key(listOf(bar.take(4), bar.drop(4))))
    }

    @Test fun `the bar draws pages only when 2+ pages name every entry exactly once`() {
        assertEquals(listOf(listOf(0, 3, 2, 1), listOf(4, 5, 6)), NavBarPages.group(bar, me))
        assertNull("no pages = one row", NavBarPages.group(bar, emptyList()))
        assertNull("one page = one row", NavBarPages.group(bar, listOf(bar)))
        assertNull("a stale split that misses an entry = one row", NavBarPages.group(bar, listOf(bar.take(3), bar.drop(4))))
        assertNull("an empty page = one row", NavBarPages.group(bar, listOf(bar, emptyList())))
    }
}
