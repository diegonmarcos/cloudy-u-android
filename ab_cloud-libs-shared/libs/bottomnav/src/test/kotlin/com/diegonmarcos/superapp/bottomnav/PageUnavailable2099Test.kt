package com.diegonmarcos.superapp.bottomnav

import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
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
import org.robolectric.shadows.ShadowToast

/**
 * #2099 CAM4 a page the device cannot run is declared, listed and DIMMED (spoken as disabled, with its reason), never dropped; a tap on it
 * selects nothing and toasts the reason. The parity half: NavPage keeps every field it had before the change (a reorg adds, never removes).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h640dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PageUnavailable2099Test {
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

    private val pages = listOf(
        NavPage("auto", "Auto", "auto_awesome"),
        NavPage("night", "Night", "bedtime", enabled = false, unavailableReason = "Night needs a vendor extension this phone lacks"),
        NavPage("hdr", "HDR", "hdr_on"),
    )

    @Test fun `NavPage keeps every field it had and gains the unavailable state`() {
        val names = NavPage::class.java.declaredFields.map { it.name }.toSet()
        for (old in listOf("id", "label", "icon", "action", "pages", "background", "separatorBefore", "emojiOnly")) assertTrue("NavPage lost $old", old in names)
        assertTrue("enabled" in names && "unavailableReason" in names)
        val plain = NavPage("a", "A", "x")
        assertTrue("a page is available unless declared otherwise", plain.enabled && plain.unavailableReason == null)
    }

    @Test fun `an unavailable page stays on the strip, disabled, with the others untouched`() {
        compose.setContent { PageTabs(pages, "auto", {}, underTopChrome = false, flushTop = true) }
        compose.waitForIdle()
        for (p in pages) compose.onNodeWithTag(PageTabsTags.tab(p.id), useUnmergedTree = true).assertExists()
        compose.onNodeWithTag(PageTabsTags.tab("night"), useUnmergedTree = true).assertIsNotEnabled()
    }

    @Test fun `the strip view toasts the reason on a tap and selects nothing`() {
        val picked = mutableListOf<String>(); val refused = mutableListOf<String>()
        lateinit var view: PageTabsView
        compose.setContent {
            androidx.compose.ui.viewinterop.AndroidView(factory = { ctx ->
                PageTabsView(ctx).also { v ->
                    view = v; v.underTopChrome = false; v.pages = pages; v.selectedId = "auto"
                    v.onSelect = { picked += it.id }; v.onUnavailable = { refused += it.id }
                }
            })
        }
        compose.waitForIdle()
        compose.onNodeWithTag(PageTabsTags.tab("night"), useUnmergedTree = true).performClick()
        compose.waitForIdle()
        assertEquals(emptyList<String>(), picked)
        assertEquals(listOf("night"), refused)
        assertEquals("Night needs a vendor extension this phone lacks", ShadowToast.getTextOfLatestToast())
        compose.onNodeWithTag(PageTabsTags.tab("hdr"), useUnmergedTree = true).performClick()
        compose.waitForIdle()
        assertEquals(listOf("hdr"), picked)
    }
}
