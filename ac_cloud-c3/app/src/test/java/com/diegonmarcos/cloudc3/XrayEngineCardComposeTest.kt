package com.diegonmarcos.cloudc3

import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.diegonmarcos.cloudc3.pages.EngineItem
import com.diegonmarcos.cloudc3.pages.EngineTags
import com.diegonmarcos.cloudc3.pages.EnginesBody
import com.diegonmarcos.cloudc3.pages.EnginesModel
import com.diegonmarcos.superapp.uikit.CloudKitTheme
import com.diegonmarcos.superapp.uikit.KitPalette
import java.io.File
import org.junit.Assert.assertEquals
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

/** #1978 The cloud-xray card: its verdict from the c3-report body, Run sends xray-full, and the open card runs one declared VM or service. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w1200dp-h900dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class XrayEngineCardComposeTest {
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
    private val text = File(FleetFixtures.moduleDir(), "test/fixtures/cloud_xray_full-1978.json").readText()

    @Test fun `the cloud-xray card shows its verdict, runs xray-full, and runs one VM or one service from the open card`() {
        val ran = mutableListOf<String>()
        val subjectRuns = mutableListOf<Pair<String, String>>()
        val items = EnginesModel.ENGINES.filter { it.dir == "cloud-xray" }.map { e ->
            EngineItem(e, null, if (e.id == "xray") EnginesModel.Body.Got(EnginesModel.parse(e, text)!!) else EnginesModel.Body.Why(EnginesModel.NOT_PUBLISHED))
        }
        compose.setContent {
            CloudKitTheme(palette) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    EnginesBody(items, emptyList(), "n/a", subjects = mapOf("xray-vm" to listOf("oci-apps", "gcp-proxy"), "xray-service" to listOf("c3-api")),
                        onRunSubject = { k, s -> subjectRuns += k to s }) { ran += it.kind.orEmpty() }
                }
            }
        }
        compose.onNodeWithTag(EngineTags.card("xray")).assertExists()
        compose.onNodeWithTag(EngineTags.card("xray-layers")).assertExists()
        compose.onNodeWithText("last run 2026-12-04T06:01:30Z · 90.0 s · pass 1 · warn 1 · fail 2").assertExists()
        compose.onNodeWithText("no verdict: ${EnginesModel.NOT_PUBLISHED}").assertExists()
        // closed: no per-subject chips
        compose.onNodeWithTag(EngineTags.runSubject("xray-vm", "oci-apps")).assertDoesNotExist()
        compose.onNodeWithTag(EngineTags.run("xray")).performClick()
        assertEquals(listOf("xray-full"), ran)
        compose.onNodeWithText("cloud-xray  [rust]").performClick()
        compose.onNodeWithTag(EngineTags.runSubject("xray-vm", "gcp-proxy")).performScrollTo().performClick()
        compose.onNodeWithTag(EngineTags.runSubject("xray-service", "c3-api")).performScrollTo().performClick()
        assertEquals(listOf("xray-vm" to "gcp-proxy", "xray-service" to "c3-api"), subjectRuns)
        // the layer card opens without per-subject chips (they belong to the X-ray C3 full card)
        compose.onNodeWithTag(EngineTags.phase("xray", "vms")).assertExists()
        compose.onNodeWithText("cloud-xray · cloud_health_layers  [rust]").performClick()
        compose.onAllNodes(hasTestTag(EngineTags.runSubject("xray-vm", "oci-apps"))).assertCountEquals(1)
    }
}
