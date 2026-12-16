package com.diegonmarcos.cloudc3

import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.diegonmarcos.cloudc3.pages.FactoryData
import com.diegonmarcos.cloudc3.pages.FactoryTags
import com.diegonmarcos.cloudc3.pages.ShipProgress
import com.diegonmarcos.cloudc3.pages.StoresFactory
import com.diegonmarcos.cloudc3.pages.StoresFactoryScreen
import com.diegonmarcos.superapp.uikit.CloudKitTheme
import com.diegonmarcos.superapp.uikit.KitPalette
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

/** #2149 the factory floor on screen: the host bar with every host, the stage header, an artifact card that fans out per host with the refusal reason, the registry, the matrix, the stale error beside the old answer. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w2000dp-h2000dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StoresFactoryComposeTest {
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
    private fun data(error: String = ""): FactoryData {
        var dir = File("").absoluteFile
        while (dir.parentFile != null && !File(dir, "build.json").isFile) dir = dir.parentFile
        val feed = ShipProgress.parse(File(dir, "test/fixtures/ship-progress-answer.json").readText().replace("an-a", "svc-a").replace("an-b", "svc-b").replace("an-c", "old-svc"))!!
        val hosts = listOf(StoresFactory.Host("oci-apps", "oci-apps", StoresFactory.HostKind.VM), StoresFactory.Host("oci-mail", "oci-mail", StoresFactory.HostKind.VM),
            StoresFactory.Host("oci-analytics", "oci-analytics", StoresFactory.HostKind.VM), StoresFactory.Host("samsung-a37", "samsung-a37", StoresFactory.HostKind.PHONE))
        val decls = listOf(StoresFactory.Decl("svc-a", "ghcr.io/x/svc-a", "all"), StoresFactory.Decl("svc-a", "ghcr.io/x/svc-a", "samsung-a37"), StoresFactory.Decl("svc-b", "ghcr.io/x/svc-b", "oci-analytics"), StoresFactory.Decl("svc-c", "ghcr.io/x/svc-c", "oci-apps"))
        val running = mapOf<String, List<StoresFactory.Running>?>("oci-analytics" to listOf(StoresFactory.Running("svc-a", "latest", "Up 2 hours")), "oci-apps" to emptyList(), "oci-mail" to null)
        return FactoryData(feed, error, 1_000L, false, hosts, decls, running, emptyList(), "")
    }

    @Test
    fun `floor - host bar chips for every host, the six stage headers, a card per built service, the refusal reason on the mail host, the phone not reported`() {
        compose.setContent { CloudKitTheme(palette) { StoresFactoryScreen(data(), null, {}, {}, {}) } }
        compose.waitForIdle()
        listOf("all", "oci-apps", "oci-mail", "oci-analytics", "samsung-a37").forEach { compose.onNodeWithTag(FactoryTags.host(it)).assertExists() }
        compose.onNodeWithTag(FactoryTags.STAGES).assertExists()
        listOf("1 Build", "2 Registry", "3 Fetch", "4 Download", "5 Install", "6 Verify").forEach { compose.onNodeWithText(it).assertExists() }
        compose.onNodeWithTag(FactoryTags.artifact("svc-a")).assertExists()
        compose.onNodeWithTag(FactoryTags.artifact("svc-b")).assertExists()
        // the failed build is expanded by itself; open the healthy one
        compose.onNodeWithTag(FactoryTags.artifact("svc-a")).performClick()
        compose.waitForIdle()
        compose.onNodeWithTag(FactoryTags.cell("svc-a", "oci-mail", "download")).assertExists()
        compose.onNodeWithText("before any container was touched", substring = true).assertExists()
        compose.onNodeWithTag(FactoryTags.cell("svc-a", "samsung-a37", "install")).assertExists()
        assertTrue("the phone cells name Cloud Store as the missing source", compose.onAllNodesWithText("Cloud Store", substring = true).fetchSemanticsNodes().size >= 4)
        compose.onNodeWithText("error: cannot find module x", substring = true).assertExists()
    }

    @Test
    fun `host filter narrows the floor, the matrix and the registry views draw, and a stale answer shows its real error`() {
        compose.setContent { CloudKitTheme(palette) { StoresFactoryScreen(data("NETWORK: no route"), null, {}, {}, {}) } }
        compose.waitForIdle()
        compose.onNodeWithTag(FactoryTags.STALE).assertExists()
        compose.onNodeWithText("NETWORK: no route", substring = true).assertExists()
        compose.onNodeWithTag(FactoryTags.host("oci-apps")).performClick(); compose.waitForIdle()
        assertTrue("svc-b is not deployed to oci-apps", compose.onAllNodesWithTag(FactoryTags.artifact("svc-b")).fetchSemanticsNodes().isEmpty())
        compose.onNodeWithTag(FactoryTags.host("all")).performClick(); compose.waitForIdle()
        compose.onNodeWithTag(FactoryTags.view("registry")).performClick(); compose.waitForIdle()
        compose.onNodeWithTag(FactoryTags.registry("svc-a")).assertExists()
        compose.onNodeWithTag(FactoryTags.legacy("stores_ghcr")).assertExists(); compose.onNodeWithTag(FactoryTags.legacy("stores_gh_releases")).assertExists()
        compose.onNodeWithTag(FactoryTags.view("matrix")).performClick(); compose.waitForIdle()
        compose.onNodeWithTag(FactoryTags.matrix("svc-a", "oci-analytics")).assertExists()
        compose.onNodeWithTag(FactoryTags.view("host")).performClick(); compose.waitForIdle()
        compose.onNodeWithText("pick a host in the bar above").assertExists()
        assertEquals(1, compose.onAllNodesWithTag(FactoryTags.HOSTBAR).fetchSemanticsNodes().size)
    }
}
