package com.diegonmarcos.cloudme

import android.app.Application
import android.content.ComponentName
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import com.diegonmarcos.superapp.bottomnav.BottomNavTags
import com.diegonmarcos.superapp.bottomnav.NavBarPages
import com.diegonmarcos.superapp.bottomnav.NavPaging
import com.diegonmarcos.superapp.navbarbottom.BottomTags
import com.diegonmarcos.superapp.uikit.CloudKitTheme
import com.diegonmarcos.superapp.uikit.KitPalette
import org.json.JSONObject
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
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * #2043 Cloud Me's bar in pages (build.json::ui.bottom_nav_paging): Page 1 Prof, Lnktree, Pers (#2048: Proj left); Page 2 Inventory, Buro,
 * LLC. Measured on the real shell body (MeBody), and both pages are written as PNG screenshots to
 * app/build/reports/bottomnav-pages-2043/ (the 2043 workflow uploads them). Mutations: .github/workflows/bottomnav-pages-2043-mutation.yml.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h800dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MeBottomNavPages2043Test {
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

    private val page1 = listOf("prof", "lnktree", "pers")   // #2048 Proj left the bar (Lnktree > Projects)
    private val page2 = listOf("inventory", "buro", "llc")
    private val page3 = listOf("id", "secrets", "money")   // #2050 the Vault page
    private val pageData = listOf("text", "media", "bin")   // #2058 the Data page, before Configs
    private val page4 = listOf("cfg-android", "cfg-desktop", "cfg-infra")
    private val page6 = listOf("me-connect", "me-repos", "me-sync")   // #2091 correction: Profile (Connect, Sync) after Configs   // #2050 correction: Buro's Configs row (the declarative files)
    private var selected by mutableStateOf<String?>("lnktree")
    private lateinit var hostView: View

    private fun show(select: String = "lnktree") {
        selected = select
        compose.setContent {
            hostView = LocalView.current
            CloudKitTheme(KitPalette(Color.Black, Color.DarkGray, Color.White, Color.LightGray, Color.Magenta, Color.Gray, Color.Black)) {
                MeBody(selectedSectionId = selected, onOpen = { selected = it }, onTarget = {}) { Box(Modifier.fillMaxSize()) }
            }
        }
        compose.waitForIdle()
    }

    private fun node(tag: String) = compose.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode()
    private fun displayed(id: String) = compose.onNodeWithTag(BottomNavTags.item(id)).isDisplayed()
    private fun x(id: String) = node(BottomNavTags.item(id)).positionInRoot.x

    /** The bottom of the screen (the bar and a margin above it) as drawn, written to app/build/reports/bottomnav-pages-2043/[name]. */
    private fun screenshot(name: String): File {
        val bar = node(BottomTags.BAR).boundsInRoot
        val full = compose.runOnUiThread {
            Bitmap.createBitmap(hostView.width, hostView.height, Bitmap.Config.ARGB_8888).also { it.eraseColor(android.graphics.Color.rgb(13, 16, 32)); hostView.draw(Canvas(it)) }
        }
        val top = (bar.top - bar.height).roundToInt().coerceAtLeast(0)
        val shot = Bitmap.createBitmap(full, 0, top, full.width, full.height - top)
        val dir = File("build/reports/bottomnav-pages-2043").apply { mkdirs() }
        return File(dir, name).also { f -> f.outputStream().use { shot.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    }

    @Test fun `Cloud Me declares Prof Lnktree Pers Proj then Inventory Buro LLC, every bar section exactly once`() {
        assertEquals(listOf(page1, page2, page3, pageData, page4, page6), Sections.bottomPages())   // #2050 four pages; #2058 five (Data before Configs)
        assertEquals(emptyList<String>(), Sections.pagingProblems())
        val bar = Sections.bottom().map { it.id }
        assertEquals("every bar section is on exactly one page", bar.sorted(), Sections.bottomPages().flatten().sorted())
        assertEquals("the bar's membership is unchanged (rule 16)", listOf("prof", "lnktree", "pers", "inventory", "buro", "llc", "id", "secrets", "money", "text", "media", "bin", "cfg-android", "cfg-desktop", "cfg-infra", "me-connect", "me-repos", "me-sync"), bar)   // #2050 ID, Secrets, Money, Configs joined; #2058 Text, Media, Bin
        // the declaration itself, as build.json writes it, passes the shared rule
        val ui = JSONObject(BuroLlcTestData.text("build.json")).getJSONObject("ui")
        val problems = NavBarPages.problems(NavPaging.parse(ui.getJSONObject("bottom_nav_paging").toString()), bar)
        assertEquals(emptyList<String>(), problems)
    }

    @Test fun `the bar shows page 1, a swipe shows page 2, and both pages are photographed`() {
        show("lnktree")
        val xs = page1.map { x(it) }
        assertEquals("page 1 reads Prof, Lnktree, Pers left to right: $xs", xs.sorted(), xs)
        assertTrue("page 1 is on screen", page1.all { displayed(it) })
        assertTrue("page 2 is not", page2.none { displayed(it) })
        for (s in page1 + page2) compose.onNodeWithTag(BottomNavTags.label(s), useUnmergedTree = true).assertTextEquals(Sections.byId(s)!!.label)
        assertTrue("2 pages: the dots are drawn", compose.onAllNodesWithTag(BottomTags.PAGER, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
        val one = screenshot("page-1.png")
        compose.onNodeWithTag(BottomTags.BAR).performTouchInput { swipeLeft() }
        compose.waitForIdle()
        val xs2 = page2.map { x(it) }
        assertEquals("page 2 reads Inventory, Buro, LLC left to right: $xs2", xs2.sorted(), xs2)
        assertTrue("page 2 is on screen", page2.all { displayed(it) })
        assertTrue("page 1 is not", page1.none { displayed(it) })
        val two = screenshot("page-2.png")
        assertTrue(one.length() > 0 && two.length() > 0)
        // a tap on page 2 opens the section, as on any bar
        compose.onNodeWithTag(BottomNavTags.item("buro")).performClick()
        compose.waitForIdle()
        assertEquals("buro", selected)
    }

    @Test fun `opening a section on page 2 from elsewhere turns the bar to page 2`() {
        show("lnktree")
        compose.runOnUiThread { selected = "llc" }
        compose.waitForIdle()
        assertTrue("LLC's page is shown", page2.all { displayed(it) })
        val bar = node(BottomTags.BAR).boundsInRoot
        val inv = node(BottomNavTags.item("inventory")).boundsInRoot
        assertTrue("page 2 rests whole inside the bar", inv.left >= bar.left - 1f && abs(node(BottomTags.page(1)).positionInRoot.x - node(BottomTags.BAR).positionInRoot.x) < 1f)
    }
}
