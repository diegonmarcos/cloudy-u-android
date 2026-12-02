package com.diegonmarcos.superapp.navbarbottom

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Inventory
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Mail
import androidx.compose.material.icons.filled.Person
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import com.diegonmarcos.superapp.bottomnav.BottomNavEntry
import com.diegonmarcos.superapp.bottomnav.NavBarPages
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.junit.runners.model.Statement
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * #2043 the bottom nav in PAGES, measured on the real bar (NavBarBottom) under Robolectric: paging and snapping (a whole page,
 * never half an icon, a rubber band at the ends), the dot indicator only with 2+ pages, selection across pages, the remembered
 * page, and one-page parity (a bar with no pages, or one page, draws the same pixels as before). 360dp at mdpi: 1px = 1dp.
 * Mutations: .github/workflows/bottomnav-pages-2043-mutation.yml.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h640dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NavBarBottomPages2043Test {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(TestRule { base, _ ->
        object : Statement() {
            override fun evaluate() {
                val app = RuntimeEnvironment.getApplication()
                shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
                base.evaluate()
            }
        }
    }).around(compose)

    private val ids = listOf("a", "b", "c", "d", "e", "f", "g")
    private val split = listOf(listOf("a", "d", "c", "b"), listOf("e", "f", "g"))
    private lateinit var hostView: View

    private class Mem : NavBarPageStore {
        val map = mutableMapOf<String, Int>()
        override fun read(key: String): Int? = map[key]
        override fun write(key: String, page: Int) { map[key] = page }
    }

    private var selected by mutableStateOf<String?>("a")
    private var pages by mutableStateOf<List<List<String>>>(emptyList())
    private var shown by mutableStateOf(true)
    private val picked = mutableListOf<String>()

    private fun show(p: List<List<String>>, store: NavBarPageStore? = Mem(), select: String? = "a") {
        pages = p
        selected = select
        compose.setContent {
            hostView = LocalView.current
            val icons = listOf(Icons.Filled.Home, Icons.Filled.Mail, Icons.Filled.Person, Icons.Filled.Link, Icons.Filled.Inventory, Icons.Filled.Build, Icons.Filled.Favorite)
            val entries = ids.mapIndexed { i, id -> BottomNavEntry(id, "Item ${id.uppercase()}", rememberVectorPainter(icons[i])) }
            CompositionLocalProvider(LocalNavBarPageStore provides store) {
                if (shown) NavBarBottom(entries, selected, { picked += it.id; selected = it.id }, dark = true, pages = pages)
            }
        }
        compose.waitForIdle()
    }

    private fun node(tag: String): SemanticsNode = compose.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode()
    private fun bounds(tag: String): Rect = node(tag).boundsInRoot
    private fun exists(tag: String) = compose.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    /** Where page [p]'s row is drawn relative to the bar (unclipped): 0 = the page fills the bar. */
    private fun pageOffset(p: Int): Float = node(BottomTags.page(p)).positionInRoot.x - node(BottomTags.BAR).positionInRoot.x
    private fun barWidth() = bounds(BottomTags.BAR).width
    private fun displayed(id: String) = compose.onNodeWithTag(BottomTags.item(id)).isDisplayed()
    private fun currentDot(i: Int) = node(BottomTags.dot(i)).config.getOrNull(NavBarPageDotCurrent) == true

    private fun pixels(tag: String): PixelMap {
        val b = bounds(tag)
        val full = compose.runOnUiThread {
            Bitmap.createBitmap(hostView.width, hostView.height, Bitmap.Config.ARGB_8888).also { hostView.draw(Canvas(it)) }
        }
        return Bitmap.createBitmap(full, b.left.roundToInt(), b.top.roundToInt(), b.width.roundToInt(), b.height.roundToInt())
            .asImageBitmap().toPixelMap()
    }

    private fun swipeBar(left: Boolean) {
        compose.onNodeWithTag(BottomTags.BAR).performTouchInput { if (left) swipeLeft() else swipeRight() }
        compose.waitForIdle()
    }

    @Test fun `a swipe slides the whole row and snaps to the next page, never half an icon`() {
        show(split)
        assertEquals("page 1 fills the bar", 0f, pageOffset(0), 1f)
        assertTrue("page 1's icons are shown", listOf("a", "d", "c", "b").all { displayed(it) })
        assertTrue("page 2's icons are not", listOf("e", "f", "g").none { displayed(it) })
        swipeBar(left = true)
        assertEquals("page 2 fills the bar after the swipe", 0f, pageOffset(1), 1f)
        assertEquals("page 1 left whole", -barWidth(), pageOffset(0), 1f)
        assertTrue(listOf("e", "f", "g").all { displayed(it) })
        assertTrue(listOf("a", "d", "c", "b").none { displayed(it) })
        // a short slow drag snaps back to the page it started on: the row never rests between two pages
        compose.onNodeWithTag(BottomTags.BAR).performTouchInput {
            swipe(Offset(centerX, centerY), Offset(centerX + width * 0.08f, centerY), durationMillis = 800)
        }
        compose.waitForIdle()
        assertEquals("a short drag snapped back to page 2", 0f, pageOffset(1), 1f)
        swipeBar(left = false)
        assertEquals("a swipe right shows page 1 again", 0f, pageOffset(0), 1f)
        for (p in 0..1) {
            val off = pageOffset(p)
            assertTrue("page $p rests at a whole page ($off of ${barWidth()})", abs(off) < 1f || abs(abs(off) - barWidth()) < 1f)
        }
    }

    @Test fun `past the first and the last page the row gives a little and springs back`() {
        show(split)
        compose.onNodeWithTag(BottomTags.BAR).performTouchInput { down(center); moveBy(Offset(40f, 0f)); moveBy(Offset(40f, 0f)); moveBy(Offset(40f, 0f)) }
        compose.waitForIdle()
        val pulled = pageOffset(0)
        assertTrue("the first page follows a drag right a little: $pulled", pulled > 3f)
        assertTrue("but at a fraction of the finger's 120px (rubber band): $pulled", pulled < 60f)
        compose.onNodeWithTag(BottomTags.BAR).performTouchInput { up() }
        compose.waitForIdle()
        assertEquals("released, it springs back to page 1", 0f, pageOffset(0), 1f)
        swipeBar(left = true)
        swipeBar(left = true)
        assertEquals("a swipe past the last page stays on it", 0f, pageOffset(1), 1f)
    }

    @Test fun `the indicator is a row of dots below the icons, only with 2+ pages, the current one brighter, no text`() {
        show(split)
        assertTrue(exists(BottomTags.PAGER))
        assertEquals("one dot per page", 2, (0..5).count { exists(BottomTags.dot(it)) })
        val bar = bounds(BottomTags.BAR)
        assertEquals("a paged bar has room for the dots", (BottomSpec.HEIGHT + BottomSpec.PAGER_ROOM).value, bar.height, 1f)
        val d0 = bounds(BottomTags.dot(0)); val d1 = bounds(BottomTags.dot(1))
        assertEquals("the dots are one horizontal row", d0.center.y, d1.center.y, 0.5f)
        assertTrue("the dots run left to right", d0.center.x < d1.center.x)
        val pager = bounds(BottomTags.PAGER)
        assertEquals("the row is centred in the bar", bar.center.x, pager.center.x, 1f)
        val iconsBottom = listOf("a", "d", "c", "b").maxOf { bounds(BottomTags.icon(it)).bottom }
        val labelsBottom = listOf("a", "d", "c", "b").maxOf { bounds(BottomTags.label(it)).bottom }
        assertTrue("the dots sit below the icons and labels ($pager vs $labelsBottom)", pager.top >= iconsBottom && pager.top >= labelsBottom - 0.5f)
        assertTrue("inside the bar", pager.bottom <= bar.bottom && pager.top >= bar.top)
        assertTrue(currentDot(0)); assertFalse(currentDot(1))
        val p = pixels(BottomTags.BAR)
        fun lum(r: Rect): Float { val c = p[(r.center.x - bar.left).roundToInt(), (r.center.y - bar.top).roundToInt()]; return c.red + c.green + c.blue }
        assertTrue("the current dot is brighter (${lum(d0)} vs ${lum(d1)})", lum(d0) > lum(d1) + 0.3f)
        for (tag in listOf(BottomTags.PAGER, BottomTags.dot(0), BottomTags.dot(1))) {
            val cfg = node(tag).config
            assertTrue("$tag carries no text", cfg.getOrNull(SemanticsProperties.Text).isNullOrEmpty() && cfg.getOrNull(SemanticsProperties.ContentDescription).isNullOrEmpty())
        }
        swipeBar(left = true)
        assertTrue("after the swipe the second dot is current", currentDot(1) && !currentDot(0))
        val p2 = pixels(BottomTags.BAR)
        fun lum2(r: Rect): Float { val c = p2[(r.center.x - bar.left).roundToInt(), (r.center.y - bar.top).roundToInt()]; return c.red + c.green + c.blue }
        assertTrue("the second dot is now the brighter one", lum2(d1) > lum2(d0) + 0.3f)
    }

    @Test fun `one page draws no indicator and exactly the pixels of today's bar`() {
        show(emptyList())
        assertFalse("no pages: no indicator", exists(BottomTags.PAGER))
        val bar0 = bounds(BottomTags.BAR)
        assertEquals("today's height", BottomSpec.HEIGHT.value, bar0.height, 0.5f)
        val items0 = ids.map { bounds(BottomTags.item(it)) }
        val pix0 = pixels(BottomTags.BAR)
        for ((what, p) in listOf("one declared page" to listOf(ids), "a stale split that misses an item" to listOf(ids.take(3), ids.drop(4)))) {
            pages = p
            compose.waitForIdle()
            assertFalse("$what: no indicator", exists(BottomTags.PAGER))
            assertEquals("$what: the bar keeps its bounds", bar0, bounds(BottomTags.BAR))
            assertEquals("$what: every item keeps its place", items0, ids.map { bounds(BottomTags.item(it)) })
            val pix = pixels(BottomTags.BAR)
            var diff = 0
            for (x in 0 until pix0.width) for (y in 0 until pix0.height) if (pix0[x, y] != pix[x, y]) diff++
            assertEquals("$what: the bar draws the same pixels", 0, diff)
            assertTrue("$what: every item is on screen", ids.all { displayed(it) })
        }
    }

    @Test fun `selecting a section on another page moves the bar there, and a tap there selects as always`() {
        show(split)
        compose.runOnUiThread { selected = "g" }
        compose.waitForIdle()
        assertEquals("the selection on page 2 turned the bar to page 2", 0f, pageOffset(1), 1f)
        assertTrue(currentDot(1))
        compose.runOnUiThread { selected = "c" }
        compose.waitForIdle()
        assertEquals("and back to page 1 for a section there", 0f, pageOffset(0), 1f)
        swipeBar(left = true)
        compose.onNodeWithTag(BottomTags.item("f")).performClick()
        compose.waitForIdle()
        assertEquals("a tap on page 2 selects its item", listOf("f"), picked)
        assertTrue("the tapped item is shown selected", node(BottomTags.item("f")).config.getOrNull(SemanticsProperties.Selected) == true)
        assertEquals("a tap on the shown page does not move the bar", 0f, pageOffset(1), 1f)
        // the item's tab position is where it is drawn: page 1 left to right, then page 2
        assertEquals(5, node(BottomTags.item("f")).config[SemanticsProperties.CollectionItemInfo].columnIndex)
        assertEquals(1, node(BottomTags.item("d")).config[SemanticsProperties.CollectionItemInfo].columnIndex)
    }

    @Test fun `the page shown is remembered when the bar comes back`() {
        val store = Mem()
        show(split, store)
        swipeBar(left = true)
        assertEquals(1, store.map[NavBarPages.key(split)])
        shown = false
        compose.waitForIdle()
        assertFalse(exists(BottomTags.BAR))
        shown = true
        compose.waitForIdle()
        assertEquals("the bar came back on the page it showed", 0f, pageOffset(1), 1f)
        assertTrue(currentDot(1))
    }

    @Test fun `by default the page is remembered in the app's preferences`() {
        show(split, store = null)
        swipeBar(left = true)
        val prefs = RuntimeEnvironment.getApplication().getSharedPreferences(PAGE_PREFS, Context.MODE_PRIVATE)
        assertEquals(1, prefs.getInt(NavBarPages.key(split), -1))
    }
}
