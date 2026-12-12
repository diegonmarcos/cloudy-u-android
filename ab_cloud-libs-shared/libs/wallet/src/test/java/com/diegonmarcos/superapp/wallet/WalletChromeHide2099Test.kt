package com.diegonmarcos.superapp.wallet

import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import com.diegonmarcos.superapp.bottomnav.BottomNavCollapse
import com.diegonmarcos.superapp.bottomnav.BottomNavTags
import com.diegonmarcos.superapp.bottomnav.ChromeScrollPolicy
import com.diegonmarcos.superapp.bottomnav.LocalNavChromeCollapse
import com.diegonmarcos.superapp.bottomnav.NavDecl
import java.io.File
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

/**
 * #2099 Cloud Wallet's bottom nav and Config gear are on the shared hide state: a downward scroll under the fleet's Hide policy takes
 * them off the screen and the content above them grows by their height; an upward scroll brings them back.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WalletChromeHide2099Test {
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

    private val nav: NavDecl = run {
        val ui = JSONObject(File("../../../ac_cloud-wallet/build.json").readText()).getJSONObject("ui")
        NavDecl.parse(ui.getJSONArray("sections"), ui.getJSONArray("bottom_nav").toString(), ui.getString("default_section"))
    }

    private fun contentHeight() = compose.onNodeWithTag("content", useUnmergedTree = true).fetchSemanticsNode().size.height
    private fun bars() = compose.onAllNodesWithTag(BottomNavTags.ISLAND, useUnmergedTree = true).fetchSemanticsNodes().size

    @Test fun `a downward scroll takes the bar away and the content takes its row`() {
        val collapse = BottomNavCollapse().also { it.policy = ChromeScrollPolicy.Hide }
        compose.setContent {
            CompositionLocalProvider(LocalNavChromeCollapse provides collapse) {
                Column(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(1f).fillMaxWidth().testTag("content"))
                    WalletBottomNav(nav = nav, selected = WalletTab.Pay, onSelect = {}, onOpenMe = {}, collapsed = collapse.collapsed)
                }
            }
        }
        compose.waitForIdle()
        val resting = contentHeight()
        assertEquals("the bar draws at rest", 1, bars())
        compose.runOnUiThread { collapse.onDragDelta(40f) }
        compose.waitForIdle()
        assertTrue("the wallet's bar stayed after a downward scroll", collapse.hidden)
        assertEquals("the bar is still drawn while hidden", 0, bars())
        assertTrue("the content did not take the bar's row: $resting -> ${contentHeight()}", contentHeight() > resting)
        compose.runOnUiThread { collapse.onScrollDelta(-40f) }
        compose.waitForIdle()
        assertEquals("the bar did not come back", 1, bars())
        assertEquals("the content did not give the row back", resting, contentHeight())
    }
}
