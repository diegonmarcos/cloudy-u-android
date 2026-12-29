package com.diegonmarcos.cloudc3

import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.diegonmarcos.cloudc3.pages.HomeGrid
import com.diegonmarcos.superapp.homegrid.HomeGridScreen
import com.diegonmarcos.cloudc3.pages.HomeGridTags
import com.diegonmarcos.cloudc3.pages.ProjectsHome
import com.diegonmarcos.cloudc3.pages.ProjectsHomeScreen
import com.diegonmarcos.cloudlib.projhome.LocalBannerFetch
import com.diegonmarcos.cloudlib.projhome.LocalBannerLoadContext
import com.diegonmarcos.cloudlib.projhome.ProjHomeTags
import com.diegonmarcos.superapp.uikit.CloudKitTheme
import com.diegonmarcos.superapp.uikit.KitPalette
import org.junit.Assert.assertEquals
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

/**
 * #2182 rendered: Projects > Docs > Home draws one tile and icon per Docs project under its group (#2320 the console list, libs:proj-home's tags; a tap opens the page),
 * and the Home grid draws, for EVERY page of the grid, the icon with the name to its RIGHT (never below), section and group titles above.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h6000dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class Home2182ComposeTest {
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

    /** The node's own rectangle in the root, NOT clipped by a scrolling parent (a tile scrolled off the screen keeps its place on the line). */
    private fun androidx.compose.ui.semantics.SemanticsNode.rect() = androidx.compose.ui.geometry.Rect(positionInRoot, size.toSize())

    private val palette = KitPalette(Color.Black, Color.DarkGray, Color.White, Color.LightGray, Color.Cyan, Color.Gray, Color.Black)

    @Test
    fun `Docs Home draws a tile and an icon per Docs project`() {
        var opened = ""
        compose.setContent {
            androidx.compose.runtime.CompositionLocalProvider(LocalBannerLoadContext provides kotlin.coroutines.EmptyCoroutineContext, LocalBannerFetch provides { _: String -> null }) {
                CloudKitTheme(palette) { ProjectsHomeScreen { opened = it } }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithTag(ProjHomeTags.GRID).assertExists()
        val groups = ProjectsHome.groups(Declarations.projectsDocsPages).filter { it.leaves.isNotEmpty() }
        assertTrue(groups.size >= 7)
        val banners = ProjectsHome.banners(com.diegonmarcos.cloudc3.Declarations.decodeChunks(BuildConfig.UI_SECTIONS_B64))
        assertEquals(setOf("pj-unix", "pj-cg", "pj-capital", "pj-hardtech", "pj-wiki", "pj-projects", "pj-lecole42", "pj-repos"), banners.keys)
        for (g in groups) {
            compose.onNodeWithTag(ProjHomeTags.header(g.id)).assertExists()
            // #2436 a banner that cannot be loaded keeps its place as a titled panel, never nothing
            compose.onNodeWithTag(ProjHomeTags.banner(g.id), useUnmergedTree = true).assertExists()
            for (leaf in g.leaves) {
                compose.onNodeWithTag(ProjHomeTags.tile(leaf.id), useUnmergedTree = true).assertExists()
                compose.onNodeWithTag(ProjHomeTags.icon(leaf.id), useUnmergedTree = true).assertExists()
            }
        }
        val first = groups.first().leaves.first().id
        compose.onNodeWithTag(ProjHomeTags.tile(first), useUnmergedTree = true).performClick()
        assertEquals(first, opened)
    }

    @Test
    fun `every tile of the Home grid draws its icon with the name to the right, under its section and group titles`() {
        val grid = HomeGrid.live()
        var opened = ""
        compose.setContent { CloudKitTheme(palette) { HomeGridScreen(grid, HomeGridTags) { opened = it } } }
        compose.waitForIdle()
        var n = 0
        for (s in grid) {
            val sTop = compose.onNodeWithTag(HomeGridTags.section(s.id), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            for (g in s.groups) {
                val gTop = compose.onNodeWithTag(HomeGridTags.group(s.id, g.title), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
                assertTrue("${g.title} sits under ${s.title}", gTop.top >= sTop.bottom - 1f)
                for (t in g.tiles) {
                    val icon = compose.onNodeWithTag(HomeGridTags.icon(s.id, t.page), useUnmergedTree = true).fetchSemanticsNode().rect()
                    val label = compose.onNodeWithTag(HomeGridTags.label(s.id, t.page), useUnmergedTree = true).fetchSemanticsNode().rect()
                    assertTrue("${t.page}: the name starts at ${label.left}, the icon ends at ${icon.right}", label.left >= icon.right - 0.5f)
                    assertTrue("${t.page}: the name is level with its icon, not below it", label.top < icon.bottom && label.bottom > icon.top)
                    assertTrue("${t.page} icon is drawn", icon.width > 5f && icon.height > 5f)
                    assertTrue("${t.page} tile is under its group title", icon.top >= gTop.bottom - 1f)
                    n++
                }
            }
        }
        assertTrue("$n tiles drawn", n > 200)
        val t = grid.first { it.id == "infra" }.groups.first().tiles.first()
        compose.onNodeWithTag(HomeGridTags.tile("infra", t.page), useUnmergedTree = true).performClick()
        assertEquals(t.page, opened)
    }

    @Test
    fun `every group of the Home grid is one single horizontally scrolling row`() {
        val grid = HomeGrid.live()
        compose.setContent { CloudKitTheme(palette) { HomeGridScreen(grid, HomeGridTags) { } } }
        compose.waitForIdle()
        var wide = 0
        for (s in grid) for (g in s.groups) {
            val row = compose.onNodeWithTag(HomeGridTags.row(s.id, g.title), useUnmergedTree = true)
            row.assert(androidx.compose.ui.test.SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsProperties.HorizontalScrollAxisRange))
            val rb = row.fetchSemanticsNode().boundsInRoot
            val tops = g.tiles.map { compose.onNodeWithTag(HomeGridTags.tile(s.id, it.page), useUnmergedTree = true).fetchSemanticsNode().rect() }
            assertEquals("${s.id}/${g.title}: ${g.tiles.size} tiles on one line", 1, tops.map { it.top }.distinct().size)
            assertTrue("${g.title}: tiles stay inside the row vertically", tops.all { it.top >= rb.top - 1f && it.bottom <= rb.bottom + 1f })
            assertTrue("${g.title}: tiles run left to right", tops.zipWithNext().all { (a, b) -> b.left >= a.right - 0.5f })
            if (tops.last().right > rb.right) wide++
        }
        assertTrue("groups wider than the screen scroll sideways: $wide", wide >= 1)
    }
}
