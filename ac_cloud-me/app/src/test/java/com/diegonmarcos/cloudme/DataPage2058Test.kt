package com.diegonmarcos.cloudme

import android.app.Application
import android.content.ComponentName
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import org.json.JSONArray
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

/**
 * #2058 every Data subpage, DRAWN (DataPageScreen) on a phone where none of the source apps is installed, no grant is given and no Drive
 * folder was chosen: each source ends in a reason with its route (never an empty page, never stuck on Reading), the missing routes are
 * listed where the page declares them, and the page offers Open in <app>. Screenshots: app/build/reports/data-2058/<page>.png.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h800dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DataPage2058Test {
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

    private lateinit var hostView: View

    private fun count(tag: String) = compose.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().size

    private fun draw(sec: String, id: String): DataDecl.Page {
        val block = JSONArray(BuroLlcTestData.text("data/ui/$sec/$id.json")).getJSONObject(0)
        compose.setContent {
            hostView = LocalView.current
            Box(Modifier.fillMaxSize().background(Color(0xFF0D1020))) { DataPageScreen(block, Modifier.fillMaxSize()) }
        }
        val page = DataDecl.parse(block)
        compose.waitUntil(20_000) {
            compose.onAllNodesWithText(RuntimeEnvironment.getApplication().getString(R.string.data_loading)).fetchSemanticsNodes().isEmpty()
        }
        val full = compose.runOnUiThread { Bitmap.createBitmap(hostView.width, hostView.height, Bitmap.Config.ARGB_8888).also { hostView.draw(Canvas(it)) } }
        File("build/reports/data-2058").apply { mkdirs() }.resolve("$id.png").outputStream().use { full.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return page
    }

    private fun check(sec: String, id: String) {
        val page = draw(sec, id)
        assertEquals("$id: the page is drawn", 1, count("me:data:page"))
        assertEquals("$id: Open in the app", 1, count("me:data:open-app"))
        assertEquals("$id: the missing routes are listed iff declared", if (page.missing.isEmpty()) 0 else 1, count("me:data:missing"))
        page.sources.indices.forEach { i ->
            assertEquals("$id source $i is drawn with its route", 1, count("me:data:source:$i"))
            assertTrue("$id source $i ends in a reason or an answer, never nothing", count("me:data:reason:$i") + count("me:data:empty:$i") == 1)
        }
    }

    @Test fun `Text Browser`() = check("text", "data-browser")
    @Test fun `Text Nav`() = check("text", "data-nav")
    @Test fun `Text Tasks`() = check("text", "data-tasks")
    @Test fun `Text Mail`() = check("text", "data-mail")
    @Test fun `Text Notes has no route and says so`() {
        check("text", "data-notes")
        val why = RuntimeEnvironment.getApplication().getString(R.string.data_missing_notes)
        assertEquals(1, compose.onAllNodesWithText("• $why").fetchSemanticsNodes().size)
    }
    @Test fun `Media Gallery asks for all files access`() {
        check("media", "data-gallery")
        // without the grant the page offers it; with it (the environment's own state) MediaStore was read: rows or the empty line, checked above
        val grant = compose.onAllNodesWithText(RuntimeEnvironment.getApplication().getString(R.string.data_grant_all_files)).fetchSemanticsNodes().size
        assertEquals("the grant button is offered exactly when all files access is off", if (DataRead.allFiles()) 0 else 1, grant)
    }
    /** #1477 (perms guard P7): the grant lives in Configs > Perms; the Data page's button opens that page, never the settings itself. */
    @Test fun `Media Gallery grant opens the declared all files row in Configs Perms`() {
        val ui = org.json.JSONObject(BuroLlcTestData.text("build.json")).getJSONObject("ui")
        val (sec, pid) = DataRead.ALL_FILES_PERMS_TARGET.removePrefix("page:").split("/")
        val configs = (0 until ui.getJSONArray("sections").length()).map { ui.getJSONArray("sections").getJSONObject(it) }.first { it.getString("id") == sec }
        assertTrue("the target names a declared Configs page", (0 until configs.getJSONArray("pages").length()).any { configs.getJSONArray("pages").getJSONObject(it).getString("id") == pid })
        val entries = ui.getJSONObject("permissions").getJSONArray("entries")
        assertTrue("that page lists the all files row", (0 until entries.length()).any { entries.getJSONObject(it).getString("id") == "all_files" })
        if (DataRead.allFiles()) return   // granted in this environment: no button to tap
        val asked = mutableListOf<String>()
        val block = JSONArray(BuroLlcTestData.text("data/ui/media/data-gallery.json")).getJSONObject(0)
        compose.setContent {
            androidx.compose.runtime.CompositionLocalProvider(LocalMeTarget provides { asked += it }) {
                Box(Modifier.fillMaxSize().background(Color(0xFF0D1020))) { DataPageScreen(block, Modifier.fillMaxSize()) }
            }
        }
        val label = RuntimeEnvironment.getApplication().getString(R.string.data_grant_all_files)
        compose.waitUntil(20_000) { compose.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodesWithText(label)[0].performClick()
        compose.waitForIdle()
        assertEquals("the button routes to Configs > Perms", listOf(DataRead.ALL_FILES_PERMS_TARGET), asked)
    }
    @Test fun `Bin Drive asks for the Drive folder`() {
        check("bin", "data-drive")
        assertEquals(1, compose.onAllNodesWithText(RuntimeEnvironment.getApplication().getString(R.string.data_pick_drive)).fetchSemanticsNodes().size)
    }
    @Test fun `Bin Installers`() = check("bin", "data-installers")
}
