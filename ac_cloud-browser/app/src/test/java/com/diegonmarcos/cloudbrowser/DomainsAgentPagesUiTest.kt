package com.diegonmarcos.cloudbrowser

import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performScrollToNode
import com.diegonmarcos.cloudbrowser.sites.DomainsPage
import com.diegonmarcos.cloudbrowser.sites.SitesDecl
import com.diegonmarcos.superapp.uikit.CloudKitTheme
import com.diegonmarcos.superapp.uikit.KitPalette
import org.json.JSONObject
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

/**
 * #2261 Domains > Headless Browsers and > WebView DRAWN from the shipped build.json. The field parity of the redesigned headless
 * page: every value the previous page drew (title, tagline, each stack line with its label, note, link label, address, detail) is
 * still on screen.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DomainsAgentPagesUiTest {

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

    private val palette = KitPalette.fromArgb(0xFF1A0033.toInt(), 0xFF2D0A55.toInt(), 0xFFFFFFFF.toInt(), 0x99FFFFFF.toInt(), 0xFF7C3AED.toInt(), 0x33FFFFFF, 0xFF000000.toInt())
    private val domains = JSONObject(File("../build.json").readText()).getJSONObject("ui").getJSONObject("domains")

    private fun draw(page: String) = compose.setContent {
        CloudKitTheme(palette) { DomainsPage(page, SitesDecl(JSONObject().put("domains", domains))) }
    }

    private fun shown(text: String) {
        compose.onAllNodes(hasScrollToNodeAction())[0].performScrollToNode(hasText(text, substring = true))
        assertTrue(text, compose.onAllNodesWithText(text, substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
    }

    private fun parity(rows: org.json.JSONArray, keys: List<String>) {
        val t = domains.getJSONObject("texts")
        for (i in 0 until rows.length()) {
            val s = rows.getJSONObject(i)
            shown(s.getString("title")); shown(s.getString("tagline"))
            for (k in keys) { shown(t.getString(k)); shown(s.getJSONObject("stack").getString(k)) }
            s.optString("note").takeIf { it.isNotEmpty() }?.let { shown(it) }
            val link = s.getJSONObject("link")
            shown(link.getString("label")); shown(link.getString("url")); shown(link.getString("detail"))
        }
    }

    @Test fun headlessBrowsersKeepsEveryDeclaredField() {
        draw("headless_browsers")
        parity(domains.getJSONArray("headless"), listOf("engine", "proxy", "stealth", "output"))
    }

    @Test fun webViewShowsBothEnginesAndTheirDoors() {
        draw("webview")
        val engines = domains.getJSONObject("webview").getJSONArray("engines")
        parity(engines, listOf("drive", "sees", "acts", "model", "scope"))
        shown("content://${RuntimeEnvironment.getApplication().packageName}.webbrain")
    }
}
