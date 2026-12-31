package cld.camera

import android.app.Application
import android.content.ComponentName
import android.view.ContextThemeWrapper
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import cld.camera.shared.OptionState
import cld.camera.shared.choiceListView
import cld.camera.shared.optionListView
import cld.camera.ui.CameraOptionsCatalog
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

/** #2490 field parity of the tool dialogs, whose lists became the shared OptionList and ChoiceList. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h800dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class OptionListTest {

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

    private val picked = mutableListOf<Int>()

    private fun themed() = ContextThemeWrapper(compose.activity, R.style.Theme_Camera)

    @Test
    fun everyDeclaredOptionIsARowWithItsStatus() {
        val catalog = CameraOptionsCatalog.load(RuntimeEnvironment.getApplication().resources)
        // every category in one list: every option of camera_options.xml, the odd ones switched off
        val names = catalog.categories.flatMap { c -> c.options.map { it.name } }.distinct()
        val rows = names.mapIndexed { i, name -> OptionState(name, "status $i", i % 2 == 0) }
        compose.runOnUiThread { compose.activity.setContentView(optionListView(themed(), rows, android.graphics.Color.WHITE) { picked += it }) }
        rows.forEach { row ->
            val node = compose.onNodeWithTag("option:${row.name}").performScrollTo()
            if (row.enabled) node.assertIsEnabled() else node.assertIsNotEnabled()
            val text = node.fetchSemanticsNode().config.toString()
            assertEquals(row.name, true, row.name in text && row.status in text)
            node.performClick()
        }
        assertEquals(rows.indices.filter { rows[it].enabled }, picked)
    }

    @Test
    fun everyChoiceIsListedAndTheCurrentOneMarked() {
        val items = listOf("Off", "3s", "10s")
        compose.runOnUiThread { compose.activity.setContentView(choiceListView(themed(), items, 1, android.graphics.Color.WHITE) { picked += it }) }
        compose.onNodeWithTag("choice:0").assertIsNotSelected()
        compose.onNodeWithTag("choice:1").assertIsSelected()
        compose.onNodeWithTag("choice:2").assertIsNotSelected().performClick()
        assertEquals(listOf(2), picked)
        items.forEachIndexed { i, item -> assertEquals(true, item in compose.onNodeWithTag("choice:$i").fetchSemanticsNode().config.toString()) }
    }
}
