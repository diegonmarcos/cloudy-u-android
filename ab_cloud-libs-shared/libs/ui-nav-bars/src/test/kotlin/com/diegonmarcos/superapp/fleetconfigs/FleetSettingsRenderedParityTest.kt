package com.diegonmarcos.superapp.fleetconfigs

import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.onRoot
import kotlinx.coroutines.runBlocking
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
 * #2484 rendered-field parity: every text the Configs pages draw on their own (the pages from before Settings) is drawn by the
 * same page inside Settings, inline and as Default Configs. Digits are not compared (ages and sizes move between two draws).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h640dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FleetSettingsRenderedParityTest {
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

    private fun fields(): Set<String> {
        fun walk(n: SemanticsNode): List<String> =
            n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + n.children.flatMap(::walk)
        return walk(compose.onRoot(useUnmergedTree = true).fetchSemanticsNode())
            .map { it.replace(Regex("\\d+"), "#") }.filter { it.isNotBlank() }.toSet()
    }

    private fun missing(before: Set<String>, after: Set<String>): Set<String> = before - after

    private fun parity(page: FleetConfigsPage, inline: Boolean) {
        // the release facts both pages draw are read once, before either is drawn: a load that lands between the two draws
        // would leave the first one's "Loading" line with nothing to match
        runBlocking { FleetReleases.load(FleetConfigs.current) }
        var inSettings by mutableStateOf(false)
        compose.setContent {
            key(inSettings) {
                if (inSettings) {
                    val request = if (inline) FleetInlineConfigs(page, page.id, {}, {}) else null
                    FleetSettingsBody(FleetSettingsPage.DefaultConfigs, request, emptyList(), true, {})
                } else {
                    FleetConfigsPageBody(page.id, true)
                }
            }
        }
        compose.waitForIdle()
        Thread.sleep(500)
        compose.waitForIdle()
        val before = fields()
        assertTrue("the ${page.id} page draws fields", before.size > 3)
        inSettings = true
        compose.waitUntil(10_000) { missing(before, fields()).isEmpty() }
        val after = fields()
        assertEquals(emptySet<String>(), missing(before, after))
        // mutant: Settings without one of the page's fields is seen
        val dropped = before.first()
        assertEquals(setOf(dropped), missing(before, after - dropped))
    }

    @Test fun `General inline under Settings draws every field of the General page`() = parity(FleetConfigsPage.General, inline = true)

    @Test fun `General as Default Configs draws every field of the General page`() = parity(FleetConfigsPage.General, inline = false)

    /** The walk's C4: deep in General under Settings, the title takes the reader back to the anchor grid. */
    private fun titleReturns(inline: Boolean) {
        val request = if (inline) FleetInlineConfigs(FleetConfigsPage.General, FleetConfigsPage.General.id, {}, {}) else null
        compose.setContent { FleetSettingsBody(FleetSettingsPage.DefaultConfigs, request, emptyList(), true, {}) }
        val anchor = FleetConfigsTags.anchor(FleetConfigs.UPDATE_SECTION)
        compose.onNodeWithTag(anchor).assertIsDisplayed()
        repeat(4) { compose.onNodeWithTag(FleetConfigsTags.GENERAL).performTouchInput { swipeUp() } }
        compose.onNodeWithTag(anchor).assertIsNotDisplayed()
        compose.onNodeWithTag(FleetConfigsTags.TITLE).performClick()
        compose.onNodeWithTag(anchor).assertIsDisplayed()
    }

    @Test fun `the General title under Settings returns to the anchors, inline`() = titleReturns(inline = true)

    @Test fun `the General title under Settings returns to the anchors, as Default Configs`() = titleReturns(inline = false)

    @Test fun `About inline under Settings draws every field of the About page`() = parity(FleetConfigsPage.About, inline = true)
}
