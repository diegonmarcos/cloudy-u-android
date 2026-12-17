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
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import com.diegonmarcos.superapp.bottomnav.BottomNavTags
import com.diegonmarcos.superapp.navbarbottom.BottomTags
import com.diegonmarcos.superapp.uikit.CloudKitTheme
import com.diegonmarcos.superapp.uikit.KitPalette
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
import java.io.File
import kotlin.math.roundToInt

/**
 * #2050 Cloud Me's bar is FOUR named pages (build.json::ui.bottom_nav_paging): Lnktree (Prof, Lnktree, Pers) | Buro (Inventory, Buro, LLC) |
 * Vault (ID, Secrets, Money) | Configs. The pages wrap around (a swipe right on page 1 shows Configs, the last), and a swipe UP on the bar
 * expands it to every page, one row per page with its name as a subtitle; a tap there opens the section and folds the bar back, a swipe down
 * folds it. Measured on the real shell body (MeBody); the wrapped page and the expanded bar are written as PNG screenshots to
 * app/build/reports/bottomnav-2050/. Mutations: .github/workflows/bottomnav-2050-mutation.yml.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h800dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MeBottomNav2050Test {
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

    private val pages = listOf(listOf("prof", "lnktree", "pers"), listOf("inventory", "buro", "llc"), listOf("id", "secrets", "money"), listOf("text", "media", "bin"), listOf("cfg-android", "cfg-desktop", "cfg-infra"), listOf("me-connect", "me-repos", "me-sync"))   // #2058 the Data page before Configs
    private val names = listOf("Lnktree", "Buro", "Vault", "Data", "Configs", "Profile")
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

    private fun displayed(id: String) = compose.onNodeWithTag(BottomNavTags.item(id)).isDisplayed()
    private fun exists(tag: String) = compose.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun bar() = compose.onNodeWithTag(BottomTags.BAR)

    private fun screenshot(name: String): File {
        val b = compose.onNodeWithTag(BottomTags.BAR, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val full = compose.runOnUiThread {
            Bitmap.createBitmap(hostView.width, hostView.height, Bitmap.Config.ARGB_8888).also { it.eraseColor(android.graphics.Color.rgb(13, 16, 32)); hostView.draw(Canvas(it)) }
        }
        val top = (b.top - 72f).roundToInt().coerceAtLeast(0)
        val shot = Bitmap.createBitmap(full, 0, top, full.width, full.height - top)
        val dir = File("build/reports/bottomnav-2050").apply { mkdirs() }
        return File(dir, name).also { f -> f.outputStream().use { shot.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    }

    @Test fun `the bar is six named pages that wrap`() {
        assertEquals(pages, Sections.bottomPages())
        assertEquals(names, Sections.bottomPageNames())
        assertTrue("the pages wrap (ui.bottom_nav_paging.wrap absent = true)", Sections.bottomPagesWrap())
        assertEquals(emptyList<String>(), Sections.pagingProblems())
        assertEquals("eighteen sections on the bar, eight at most per page", 18, Sections.bottom().size)   // #2058 Text, Media, Bin
    }

    @Test fun `a swipe right on page 1 shows the last page, and swiping on from the last page comes back to page 1`() {
        show("lnktree")
        assertTrue("page 1 is shown", pages[0].all { displayed(it) })
        bar().performTouchInput { swipeRight() }
        compose.waitForIdle()
        assertTrue("a swipe right on page 1 shows Profile (Connect, Sync), the last page", displayed("me-sync"))
        assertTrue("page 1 is gone", pages[0].none { displayed(it) })
        assertTrue(screenshot("wrap-to-last.png").length() > 0)
        bar().performTouchInput { swipeLeft() }
        compose.waitForIdle()
        assertTrue("a swipe left on the last page shows page 1", pages[0].all { displayed(it) })
        repeat(6) { bar().performTouchInput { swipeLeft() }; compose.waitForIdle() }
        assertTrue("six swipes left go once round the six pages", pages[0].all { displayed(it) })
    }

    private fun storePage(page: Int, selectedThen: String) {
        val key = com.diegonmarcos.superapp.bottomnav.NavBarPages.key(pages)
        RuntimeEnvironment.getApplication().getSharedPreferences(com.diegonmarcos.superapp.navbarbottom.PAGE_PREFS, android.content.Context.MODE_PRIVATE)
            .edit().putInt(key, page).putString(key + MeBottomNav.SelectionPageStore.SEL, selectedThen).commit()
    }

    @Test fun `a cold start on a section of another page opens the bar on that page, the remembered page is not used for another selection`() {
        // the bar was left on page 1 with Lnktree selected; the app is opened by the old link page:buro/ids, which lands on ID (Vault page)
        storePage(0, "lnktree")
        show("id")
        assertTrue("the Vault page holding the selected ID is shown", pages[2].all { displayed(it) })
    }

    @Test fun `the remembered page wins while the section it was stored with is still selected`() {
        // #2043: the bar comes back on the page it was swiped to
        storePage(1, "lnktree")
        show("lnktree")
        assertTrue("the remembered Buro page is shown", pages[1].all { displayed(it) })
    }

    @Test fun `the bar shows the swipe-up handle and a tap on it shows every page`() {
        show("lnktree")
        assertTrue("the grabber is drawn on Cloud Me's named bar", exists(BottomTags.HANDLE))
        compose.onNodeWithTag(BottomTags.HANDLE).performClick()
        compose.waitForIdle()
        assertTrue("a tap on the handle expands the bar", exists(BottomTags.EXPANDED))
        assertTrue(screenshot("handle-expanded.png").length() > 0)
    }

    @Test fun `a swipe up shows every page by name, a tap opens a section and folds the bar, a swipe down folds it`() {
        show("lnktree")
        assertFalse("the bar starts folded", exists(BottomTags.EXPANDED))
        bar().performTouchInput { swipeUp() }
        compose.waitForIdle()
        assertTrue("a swipe up expands the bar", exists(BottomTags.EXPANDED))
        for ((i, n) in names.withIndex()) {
            compose.onNodeWithTag(BottomTags.pageName(i), useUnmergedTree = true).assertTextEquals(n)
            assertTrue("page ${i + 1} is a row", exists(BottomTags.expandedPage(i)))
        }
        assertTrue("every section of every page is on screen", pages.flatten().all { displayed(it) })
        assertTrue(screenshot("expanded.png").length() > 0)
        compose.onNodeWithTag(BottomNavTags.item("money")).performClick()
        compose.waitForIdle()
        assertEquals("a tap in the expanded bar opens the section", "money", selected)
        assertFalse("and folds the bar", exists(BottomTags.EXPANDED))
        assertTrue("the folded bar shows the Vault page", pages[2].all { displayed(it) })
        bar().performTouchInput { swipeUp() }
        compose.waitForIdle()
        assertTrue(exists(BottomTags.EXPANDED))
        compose.onNodeWithTag(BottomTags.EXPANDED).performTouchInput { swipeDown() }
        compose.waitForIdle()
        assertFalse("a swipe down folds the bar", exists(BottomTags.EXPANDED))
    }
}
