package cld.camera

import android.app.Application
import android.content.ComponentName
import android.view.ContextThemeWrapper
import androidx.activity.ComponentActivity
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import cld.camera.shared.ChromeRotation
import cld.camera.ui.CameraOptionsCatalog
import cld.camera.ui.ZoomPresetRow
import cld.camera.ui.buildCameraOptionsRow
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
 * #2490 field parity of the viewfinder chrome that is shared code, through the hosts the app calls: the option row is the declared
 * categories in order, each with its icon, short name, title and tap; the zoom presets follow the camera.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h800dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ViewfinderChromeTest {

    private val compose = createAndroidComposeRule<ComponentActivity>()

    // The app manifest declares no ComponentActivity: register it in Robolectric's package manager instead of shipping ui-test-manifest.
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

    private val app = RuntimeEnvironment.getApplication()
    private val catalog = CameraOptionsCatalog.load(app.resources)

    private fun host(fill: (ComposeView) -> Unit) = compose.runOnUiThread {
        val view = ComposeView(ContextThemeWrapper(compose.activity, R.style.Theme_App))
        compose.activity.setContentView(view)
        fill(view)
    }

    @Test fun rowIsGeneratedFromTheDeclaredCategories() {
        val picked = mutableListOf<String>()
        host { buildCameraOptionsRow(it, catalog, ChromeRotation()) { c -> picked.add(c.id) } }
        var left = Float.NEGATIVE_INFINITY
        for (category in catalog.categories) {
            assertTrue(category.id, category.icon != 0)
            val node = compose.onNodeWithTag("category:${category.id}")
            node.performScrollTo()
            node.assertContentDescriptionEquals(category.title).assertTextEquals(category.short).assertWidthIsEqualTo(56.dp)
            compose.onNodeWithTag("icon:${category.id}", useUnmergedTree = true).assertWidthIsEqualTo(22.dp).assertHeightIsEqualTo(22.dp)
            node.performClick()
        }
        compose.onNodeWithTag("category:${catalog.categories.first().id}").performScrollTo()
        for (category in catalog.categories) {
            val x = compose.onNodeWithTag("category:${category.id}").fetchSemanticsNode().positionInRoot.x
            assertTrue("declared order: ${category.id}", x > left)
            left = x
        }
        assertEquals(catalog.categories.map { it.id }, picked)
    }

    @Test fun zoomRowDisablesUnsupportedAndHighlightsTheActivePreset() {
        val picked = mutableListOf<Float>()
        lateinit var row: ZoomPresetRow
        host { row = ZoomPresetRow(it, catalog.zoomPresets, ChromeRotation()) { z -> picked.add(z) } }
        val tags = listOf("0.5x", "1x", "2x", "4x", "6x")
        tags.forEach { compose.onNodeWithTag("zoom:$it").assertIsNotEnabled().assertContentDescriptionEquals("Zoom $it").assertTextEquals(it) }
        compose.runOnUiThread { row.update(2f, 1f, 5.98f) }
        compose.onNodeWithTag("zoom:0.5x").assertIsNotEnabled()
        tags.drop(1).forEach { compose.onNodeWithTag("zoom:$it").assertIsEnabled().assertWidthIsEqualTo(44.dp).assertHeightIsEqualTo(32.dp) }
        tags.forEach {
            val node = compose.onNodeWithTag("zoom:$it")
            if (it == "2x") node.assertIsSelected() else node.assertIsNotSelected()
        }
        compose.onNodeWithTag("zoom:6x").performClick()
        compose.runOnIdle { assertEquals(listOf(5.98f), picked) }
    }
}
