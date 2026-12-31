package cld.camera

import android.app.Application
import android.content.ComponentName
import android.view.ContextThemeWrapper
import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import cld.camera.identify.BoxMapping
import cld.camera.shared.IdentifyMode
import cld.camera.shared.IdentifyState
import cld.camera.shared.SeenBox
import cld.camera.shared.boxCaption
import cld.camera.shared.identifyView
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

/**
 * #2490 field parity of the Identify viewfinder's chrome, which replaced its Views and DetectionOverlay: the status line, a button
 * per mode with the chosen one marked, the shutter, each box's caption and a tap on a box.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h800dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class IdentifyScreenTest {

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

    private val state = IdentifyState()
    private val seen = mutableListOf<String>()

    private fun open() {
        val modes = listOf(IdentifyMode("objects", "Objects"), IdentifyMode("sound", "Sound"))
        compose.runOnUiThread {
            state.status = "Looking"
            state.mode = "objects"
            val context = ContextThemeWrapper(compose.activity, R.style.Theme_Camera)
            compose.activity.setContentView(
                identifyView(
                    context, state, modes, "Snapshot", -0x1, -0x1000000,
                    onMode = { seen += "mode $it"; state.mode = it }, onShutter = { seen += "shutter" }, onBox = { seen += "box $it" },
                ),
            )
        }
        compose.waitForIdle()
    }

    @Test
    fun theStatusTheModesAndTheShutterAreOnScreenAndAct() {
        open()
        compose.onNodeWithTag("identify_status").assertTextEquals("Looking")
        compose.onNodeWithTag("identify_mode:objects").assertIsSelected()
        compose.onNodeWithTag("identify_mode:sound").assertIsNotSelected().performClick()
        compose.onNodeWithTag("identify_mode:sound").assertIsSelected()
        compose.onNodeWithTag("identify_shutter").performClick()
        assertEquals(listOf("mode sound", "shutter"), seen)
    }

    @Test
    fun aTapOnABoxGivesItsIndexAndTheCaptionKeepsItsFields() {
        open()
        compose.runOnUiThread { state.show(listOf(SeenBox("suit", 0.7, 0, 0, 100, 100, 7), SeenBox("tie", 0.5, 40, 40, 20, 20)), 100, 200) }
        compose.waitForIdle()
        val node = compose.onNodeWithTag("identify_boxes")
        val size = node.fetchSemanticsNode().size
        val r = BoxMapping.toView(40, 40, 20, 20, 100, 200, size.width, size.height)
        node.performTouchInput { click(Offset((r[0] + r[2]) / 2f, (r[1] + r[3]) / 2f)) }
        compose.waitForIdle()
        // the innermost box wins
        assertEquals(listOf("box 1"), seen)
        assertEquals("suit 70% #7", boxCaption(SeenBox("suit", 0.7, 0, 0, 1, 1, 7)))
        assertEquals("tie 50%", boxCaption(SeenBox("tie", 0.5, 0, 0, 1, 1)))
    }
}
