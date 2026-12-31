package cld.camera

import android.app.Application
import android.content.ComponentName
import android.view.ContextThemeWrapper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import cld.camera.shared.QualityEdit
import cld.camera.shared.confirmView
import cld.camera.shared.modelPickerView
import cld.camera.shared.photoQualityEdit
import cld.camera.shared.photoQualityView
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

/** #2490 the photo quality, model and storage revert dialogs, drawn by the shared composables. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h800dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ToolDialogsTest {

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

    private fun themed() = ContextThemeWrapper(compose.activity, R.style.Theme_Camera)

    private fun show(view: () -> View) = compose.runOnUiThread { compose.activity.setContentView(view()) }

    @Test
    fun theFieldTakesDeletionsAndQualitiesOnly() {
        assertEquals(QualityEdit.TAKEN, photoQualityEdit("10", "0"))
        assertEquals(QualityEdit.TAKEN, photoQualityEdit("95", ""))
        assertEquals(QualityEdit.TAKEN, photoQualityEdit("9", "95"))
        assertEquals(QualityEdit.OUT_OF_RANGE, photoQualityEdit("95", "950"))
        assertEquals(QualityEdit.OUT_OF_RANGE, photoQualityEdit("", "0"))
        assertEquals(QualityEdit.REFUSED, photoQualityEdit("95", "a"))
        assertEquals(QualityEdit.REFUSED, photoQualityEdit("9", "9."))
    }

    @Test
    fun theQualityDialogReportsAcceptedValuesAndRefusesTheRest() {
        val typed = mutableListOf<String>()
        var refused = 0
        show { photoQualityView(themed(), "95", android.graphics.Color.WHITE, { refused++ }) { typed += it } }
        compose.onNodeWithTag("photo_quality_field").assertTextContains("95")
        compose.onNodeWithTag("photo_quality_field").performTextInput("0")
        assertEquals(1, refused)
        compose.onNodeWithTag("photo_quality_field").performTextReplacement("77")
        assertEquals("77", typed.last())
        compose.onNodeWithTag("photo_quality_field").assertTextContains("77")
    }

    @Test
    fun aModelIsTappedFromTheCatalogueOrTyped() {
        val picked = mutableListOf<String>()
        show { modelPickerView(themed(), "b/two", listOf("a/one", "b/two"), android.graphics.Color.WHITE) { picked += it } }
        compose.onNodeWithTag("choice:1").assertIsSelected()
        compose.onNodeWithTag("choice:0").performClick()
        compose.onNodeWithTag("model_field").assertTextContains("a/one")
        compose.onNodeWithTag("model_field").performTextReplacement("any/slug")
        assertEquals(listOf("a/one", "any/slug"), picked)
    }

    @Test
    fun theRevertQuestionAnswersYesOrNo() {
        val answers = mutableListOf<Boolean>()
        show {
            confirmView(
                themed(), "revert", "Are you sure?", "Revert?", "Yes", "No", android.graphics.Color.WHITE, android.graphics.Color.GREEN,
                onYes = { answers += true }, onNo = { answers += false },
            )
        }
        compose.onNodeWithTag("revert_cancel").performClick()
        compose.onNodeWithTag("revert_yes").performClick()
        assertEquals(listOf(false, true), answers)
    }
}
