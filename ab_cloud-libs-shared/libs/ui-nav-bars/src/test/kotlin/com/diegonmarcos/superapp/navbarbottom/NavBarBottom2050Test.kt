package com.diegonmarcos.superapp.navbarbottom

import android.content.ComponentName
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
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import com.diegonmarcos.superapp.bottomnav.BottomNavEntry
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
 * #2050 the paged bottom nav WRAPS and EXPANDS, measured on the real bar (NavBarBottom) under Robolectric: a swipe right on the first page
 * shows the last and a swipe left on the last the first, each settling on a whole page; with page names a swipe up expands the bar to every
 * page, one row per page with its name as a subtitle (an unnamed page reads "Page n"), a tap there selects and folds it, a swipe down folds
 * it, TalkBack gets the same as an action; with no names a swipe up does nothing and the bar draws exactly its #2043 pixels.
 * 360dp at mdpi: 1px = 1dp. Mutations: .github/workflows/bottomnav-2050-mutation.yml.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h640dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NavBarBottom2050Test {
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
    private val split = listOf(listOf("a", "b", "c"), listOf("d", "e"), listOf("f", "g"))
    private lateinit var hostView: View

    private class Mem : NavBarPageStore {
        val map = mutableMapOf<String, Int>()
        override fun read(key: String): Int? = map[key]
        override fun write(key: String, page: Int) { map[key] = page }
    }

    private var selected by mutableStateOf<String?>("a")
    private var names by mutableStateOf<List<String>>(emptyList())
    private var wrap by mutableStateOf(true)

    private fun show(n: List<String> = emptyList(), w: Boolean = true) {
        names = n; wrap = w; selected = "a"
        compose.setContent {
            hostView = LocalView.current
            val icons = listOf(Icons.Filled.Home, Icons.Filled.Mail, Icons.Filled.Person, Icons.Filled.Link, Icons.Filled.Inventory, Icons.Filled.Build, Icons.Filled.Favorite)
            val entries = ids.mapIndexed { i, id -> BottomNavEntry(id, "Item ${id.uppercase()}", rememberVectorPainter(icons[i])) }
            CompositionLocalProvider(LocalNavBarPageStore provides Mem()) {
                NavBarBottom(entries, selected, { selected = it.id }, dark = true, pages = split, pageNames = names, wrap = wrap)
            }
        }
        compose.waitForIdle()
    }

    private fun node(tag: String): SemanticsNode = compose.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode()
    private fun bounds(tag: String): Rect = node(tag).boundsInRoot
    private fun exists(tag: String) = compose.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun displayed(id: String) = compose.onNodeWithTag(BottomTags.item(id)).isDisplayed()
    private fun pageOffset(p: Int): Float = node(BottomTags.page(p)).positionInRoot.x - node(BottomTags.BAR).positionInRoot.x
    private fun swipe(dir: String) {
        compose.onNodeWithTag(BottomTags.BAR).performTouchInput { when (dir) { "left" -> swipeLeft(); "right" -> swipeRight(); "up" -> swipeUp(); else -> swipeDown() } }
        compose.waitForIdle()
    }
    private fun pixels(tag: String): PixelMap {
        val b = bounds(tag)
        val full = compose.runOnUiThread { Bitmap.createBitmap(hostView.width, hostView.height, Bitmap.Config.ARGB_8888).also { hostView.draw(Canvas(it)) } }
        return Bitmap.createBitmap(full, b.left.roundToInt(), b.top.roundToInt(), b.width.roundToInt(), b.height.roundToInt()).asImageBitmap().toPixelMap()
    }

    @Test fun `a swipe right on the first page shows the last, a swipe left on the last shows the first, on a whole page`() {
        show()
        assertTrue(split[0].all { displayed(it) })
        assertTrue("at rest the last page waits to the LEFT of the first", pageOffset(2) < 0f && pageOffset(1) > 0f)
        swipe("right")
        assertTrue("the last page is shown", split[2].all { displayed(it) } && split[0].none { displayed(it) })
        assertEquals("it rests whole in the bar", 0f, pageOffset(2), 1f)
        assertTrue("its dot is the current one", node(BottomTags.dot(2)).config.getOrNull(NavBarPageDotCurrent) == true)
        swipe("left")
        assertTrue("and on from the last page comes the first", split[0].all { displayed(it) })
        assertEquals(0f, pageOffset(0), 1f)
        swipe("left"); swipe("left"); swipe("left")
        assertTrue("three swipes go once round three pages", split[0].all { displayed(it) })
    }

    @Test fun `without wrap the ends hold as in 2043`() {
        show(w = false)
        swipe("right")
        assertTrue("page 1 stays", split[0].all { displayed(it) })
        assertEquals(0f, pageOffset(0), 1f)
    }

    @Test fun `with names a swipe up shows every page in a named row, a tap selects and folds, a swipe down folds`() {
        show(listOf("One", "", "Three"))
        assertFalse(exists(BottomTags.EXPANDED))
        val folded = bounds(BottomTags.BAR)
        swipe("up")
        assertTrue("a swipe up expands the bar", exists(BottomTags.EXPANDED))
        compose.onNodeWithTag(BottomTags.pageName(0), useUnmergedTree = true).assertTextEquals("One")
        compose.onNodeWithTag(BottomTags.pageName(1), useUnmergedTree = true).assertTextEquals("Page 2")
        compose.onNodeWithTag(BottomTags.pageName(2), useUnmergedTree = true).assertTextEquals("Three")
        assertTrue("every item of every page is on screen", ids.all { displayed(it) })
        // one row per page, top to bottom in page order, each name above its icons
        val rows = split.indices.map { bounds(BottomTags.expandedPage(it)) }
        assertTrue("rows stack in page order: $rows", rows.zipWithNext().all { (u, d) -> u.bottom <= d.top + 1f })
        for (p in split.indices) assertTrue("page ${p + 1}'s name sits above its row", bounds(BottomTags.pageName(p)).bottom <= rows[p].top + 1f)
        for ((p, g) in split.withIndex()) for (id in g) assertTrue("$id is in page ${p + 1}'s row", bounds(BottomTags.item(id)).let { it.top >= rows[p].top - 1f && it.bottom <= rows[p].bottom + 1f })
        assertTrue("the expanded bar is taller", bounds(BottomTags.BAR).height > folded.height * 2)
        assertTrue("the bar says it is expanded", node(BottomTags.BAR).config.getOrNull(NavBarExpanded) == true)
        compose.onNodeWithTag(BottomTags.item("f")).performClick()
        compose.waitForIdle()
        assertEquals("f", selected)
        assertFalse("a tap folds the bar", exists(BottomTags.EXPANDED))
        assertTrue("onto the page of the tapped item", split[2].all { displayed(it) })
        swipe("up")
        assertTrue(exists(BottomTags.EXPANDED))
        compose.onNodeWithTag(BottomTags.EXPANDED).performTouchInput { swipeDown() }
        compose.waitForIdle()
        assertFalse("a swipe down folds the bar", exists(BottomTags.EXPANDED))
        assertEquals("back to its folded size", folded.height, bounds(BottomTags.BAR).height, 1f)
    }

    @Test fun `with names the bar shows a grabber handle at its top, and a tap on it expands and folds the bar`() {
        show(listOf("One", "Two", "Three"))
        assertTrue("the swipe-up cue is drawn", exists(BottomTags.HANDLE))
        val bar = bounds(BottomTags.BAR); val h = bounds(BottomTags.HANDLE)
        assertTrue("the handle sits inside the bar, at its top: $h in $bar", h.top >= bar.top - 1f && h.bottom <= bar.top + BottomSpec.HANDLE_ROOM.value + 1f)
        assertEquals("centred", bar.center.x, h.center.x, 1.5f)
        assertEquals("the bar makes room for it above the icons", BottomSpec.HANDLE_ROOM.value + BottomSpec.HEIGHT.value + BottomSpec.PAGER_ROOM.value, bar.height, 0.5f)
        assertEquals("TalkBack reads what it does", listOf("Show all pages"), node(BottomTags.HANDLE).config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.ContentDescription))
        compose.onNodeWithTag(BottomTags.HANDLE).performClick()
        compose.waitForIdle()
        assertTrue("a tap on the handle expands the bar", exists(BottomTags.EXPANDED))
        assertTrue("the expanded bar keeps the handle", exists(BottomTags.HANDLE))
        compose.onNodeWithTag(BottomTags.HANDLE).performClick()
        compose.waitForIdle()
        assertFalse("a second tap folds it", exists(BottomTags.EXPANDED))
    }

    @Test fun `TalkBack can expand and fold the named bar`() {
        show(listOf("One", "Two", "Three"))
        val act = node(BottomTags.BAR).config.getOrNull(SemanticsActions.CustomActions).orEmpty()
        assertEquals(listOf("Show all pages"), act.map { it.label })
        compose.runOnUiThread { act.single().action() }
        compose.waitForIdle()
        assertTrue(exists(BottomTags.EXPANDED))
        assertEquals(listOf("Show one page"), node(BottomTags.BAR).config.getOrNull(SemanticsActions.CustomActions).orEmpty().map { it.label })
    }

    @Test fun `without names a swipe up changes nothing and the bar draws its 2043 pixels`() {
        show()
        val before = pixels(BottomTags.BAR)
        val b0 = bounds(BottomTags.BAR)
        swipe("up")
        assertFalse("no names: no expansion", exists(BottomTags.EXPANDED))
        assertFalse("no names: no swipe-up handle", exists(BottomTags.HANDLE))
        assertTrue("no expand action either", node(BottomTags.BAR).config.getOrNull(SemanticsActions.CustomActions).isNullOrEmpty())
        assertEquals(b0, bounds(BottomTags.BAR))
        assertEquals("the #2043 paged bar: icons plus the dots' room", BottomSpec.HEIGHT.value + BottomSpec.PAGER_ROOM.value, b0.height, 0.5f)
        val after = pixels(BottomTags.BAR)
        var diff = 0
        for (x in 0 until before.width) for (y in 0 until before.height) if (before[x, y] != after[x, y]) diff++
        assertEquals("a swipe up leaves the bar's pixels as they were", 0, diff)
        assertTrue(abs(pageOffset(0)) < 1f)
    }
}
