package cld.camera

import android.app.Application
import android.content.ComponentName
import android.view.ContextThemeWrapper
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import cld.camera.shared.GalleryAction
import cld.camera.shared.deleteConfirmView
import cld.camera.shared.galleryToolbarView
import cld.camera.ui.activities.galleryEntries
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
 * #2490 field parity of the gallery's actions and delete question. The menu they replace had Edit, Delete file, File Info and Share
 * Media in the bar, and Edit with and Scan contents under More; the question had its title, the file's name, Delete and Cancel.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h800dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GalleryActionsTest {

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

    @Test
    fun everyActionOfTheMenuIsOfferedAndActs() {
        val picked = mutableListOf<GalleryAction>()
        val context = themed()
        compose.runOnUiThread {
            compose.activity.setContentView(
                galleryToolbarView(context, galleryEntries(context), android.graphics.Color.WHITE, context.getString(R.string.more_options)) { picked += it },
            )
        }
        listOf("Edit", "Delete file", "File Info", "Share Media").forEach { compose.onNodeWithContentDescription(it).assertIsDisplayed().performClick() }
        listOf("Edit with", "Scan contents").forEach {
            compose.onNodeWithContentDescription("More Options").performClick()
            compose.onNodeWithText(it).assertIsDisplayed().performClick()
            compose.waitForIdle()
        }
        assertEquals(GalleryAction.entries, picked)
    }

    @Test
    fun theDeleteQuestionNamesTheFileAndBothAnswersAct() {
        val pressed = mutableListOf<String>()
        compose.runOnUiThread {
            compose.activity.setContentView(
                deleteConfirmView(
                    themed(), "Are you sure?", "Do you really want to delete this file (IMG_1.jpg)?", "Delete", "Cancel",
                    android.graphics.Color.WHITE, android.graphics.Color.CYAN, { pressed += "delete" }, { pressed += "cancel" },
                ),
            )
        }
        compose.onNodeWithText("Are you sure?").assertIsDisplayed()
        compose.onNodeWithText("Do you really want to delete this file (IMG_1.jpg)?").assertIsDisplayed()
        compose.onNodeWithTag("delete_cancel").assertIsDisplayed().performClick()
        compose.onNodeWithTag("delete_yes").assertIsDisplayed().performClick()
        assertEquals(listOf("cancel", "delete"), pressed)
    }
}
