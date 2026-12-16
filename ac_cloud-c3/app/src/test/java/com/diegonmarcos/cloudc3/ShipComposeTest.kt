package com.diegonmarcos.cloudc3

import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.Color
import com.diegonmarcos.superapp.uikit.CloudKitTheme
import com.diegonmarcos.superapp.uikit.KitPalette
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.assertIsDisplayed
import com.diegonmarcos.cloudc3.pages.ShipBuildsScreen
import com.diegonmarcos.cloudc3.pages.ShipInstallsScreen
import com.diegonmarcos.cloudc3.pages.ShipProgress
import com.diegonmarcos.cloudc3.pages.ShipTags
import java.io.File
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

/** #2137 Stores > Builds and Installs over a recorded /ship/progress answer: a row per service with its real state, queued and build time apart, the error lines on red, the refusal reason, the sha and the disk line. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w2000dp-h2000dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ShipComposeTest {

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

    private val palette = KitPalette(Color.Black, Color.DarkGray, Color.White, Color.LightGray, Color.Cyan, Color.Gray, Color.Black)
    private val feed: ShipProgress.Feed by lazy {
        var dir = File("").absoluteFile
        while (dir.parentFile != null && !File(dir, "build.json").isFile) dir = dir.parentFile
        ShipProgress.parse(File(dir, "test/fixtures/ship-progress-answer.json").readText())!!
    }

    @Test
    fun `builds - a row per service, the failing one expanded with its step and error lines, the filters narrow the list`() {
        compose.setContent { CloudKitTheme(palette) { ShipBuildsScreen(feed, "", false, 1L, {}, {}) } }
        compose.waitForIdle()
        listOf("svc-a", "svc-b", "svc-c", "svc-d", "old-svc").forEach { compose.onNodeWithTag(ShipTags.build(it)).assertExists() }
        compose.onNodeWithTag(ShipTags.buildDetail("svc-b")).assertExists()
        compose.onNodeWithText("error: cannot find module x", substring = true).assertExists()
        compose.onNodeWithText("failed in step 2: Ship via cloud-builder", substring = true).assertExists()
        compose.onNodeWithText("queued 1m 00s + 8s slot", substring = true).assertExists()
        assertTrue("a pushed service has no expanded detail until tapped", compose.onAllNodesWithTag(ShipTags.buildDetail("svc-a")).fetchSemanticsNodes().isEmpty())
        compose.onNodeWithTag(ShipTags.filter("failed")).performClick()
        compose.waitForIdle()
        compose.onNodeWithTag(ShipTags.build("svc-b")).assertExists()
        assertTrue("the Failed filter hides a pushed service", compose.onAllNodesWithTag(ShipTags.build("svc-a")).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun `builds - an unreachable server keeps the page and prints the named reason`() {
        compose.setContent { CloudKitTheme(palette) { ShipBuildsScreen(null, "NETWORK: no route", false, 0L, {}, {}) } }
        compose.waitForIdle()
        compose.onNodeWithTag(ShipTags.ERROR).assertTextContains("NETWORK: no route", substring = true)
    }

    @Test
    fun `installs - every VM block, the refusal with the gate's reason, per-service pull recreate healthy, the sha against main and the disk line`() {
        compose.setContent { CloudKitTheme(palette) { ShipInstallsScreen(feed, listOf("oci-apps", "oci-mail", "oci-analytics", "gcp-idle"), "", false, 1L, {}, {}) } }
        compose.waitForIdle()
        listOf("oci-apps", "oci-mail", "oci-analytics", "gcp-idle").forEach { compose.onNodeWithTag(ShipTags.vm(it)).assertExists() }
        compose.onNodeWithTag(ShipTags.refusal("oci-mail")).assertTextContains("before any container was touched", substring = true)
        compose.onNodeWithTag(ShipTags.vmService("oci-analytics", "an-b")).assertTextContains("pull ok > recreate ... > healthy -", substring = true)
        compose.onNodeWithTag(ShipTags.vmService("oci-analytics", "an-c")).assertTextContains("healthy ok", substring = true)
        compose.onNodeWithTag(ShipTags.sha("oci-apps")).assertTextContains("3 commit(s) behind", substring = true)
        compose.onNodeWithTag(ShipTags.disk("oci-mail")).assertTextContains("REFUSED", substring = true)
    }
}
