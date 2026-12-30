package cld.camera

import android.app.Application
import android.content.ComponentName
import android.view.ContextThemeWrapper
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import cld.camera.shared.ScanButton
import cld.camera.shared.TextLink
import cld.camera.shared.scanResultView
import cld.camera.shared.textLinks
import com.google.android.material.dialog.MaterialAlertDialogBuilder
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
 * #2490 field parity of the scan result dialog, whose layout became the shared ScanResultCard. The layout it replaces had: the bold
 * title, copy, share and the kind's own action (hidden for plain text), each with its content description, and the value, selectable,
 * with its addresses, mail addresses and numbers linked.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h800dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ScanResultCardTest {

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

    private val pressed = mutableListOf<String>()

    private fun show(value: String, open: ScanButton?) {
        val activity = compose.activity
        compose.runOnUiThread {
            val builder = MaterialAlertDialogBuilder(ContextThemeWrapper(activity, R.style.Theme_Camera))
            val context = builder.context
            builder.setView(
                scanResultView(
                    context, context.getString(R.string.scan_result), value, android.graphics.Color.WHITE, android.graphics.Color.DKGRAY,
                    ScanButton(context.getString(R.string.copy_to_clipboard), R.drawable.copy_to_clipboard) { pressed += "copy" },
                    ScanButton(context.getString(R.string.share_qr_text), R.drawable.share) { pressed += "share" },
                    open,
                ),
            )
            builder.show()
        }
        compose.waitForIdle()
    }

    @Test
    fun everyFieldOfTheLayoutIsDrawnAndActs() {
        // R.drawable.location is the state list the Wi-Fi kind uses
        show("WIFI home https://example.com", ScanButton("Join network", R.drawable.location) { pressed += "open" })
        compose.onNodeWithText("Scan Result").assertIsDisplayed()
        compose.onNodeWithTag("scan_result_text").assertTextEquals("WIFI home https://example.com")
        // the address inside the value is still a link
        val links = compose.onNodeWithTag("scan_result_text").fetchSemanticsNode().config[SemanticsActions.CustomActions]
        assertEquals(listOf("Open https://example.com"), links.map { it.label })
        compose.runOnUiThread { links.single().action() }
        assertEquals("https://example.com", shadowOf(RuntimeEnvironment.getApplication()).nextStartedActivity.dataString)
        compose.onNodeWithContentDescription("Copy to clipboard").assertIsDisplayed().performClick()
        compose.onNodeWithContentDescription("Share QR Text").assertIsDisplayed().performClick()
        compose.onNodeWithContentDescription("Join network").assertIsDisplayed().performClick()
        assertEquals(listOf("copy", "share", "open"), pressed)
    }

    @Test
    fun plainTextOffersNoActionOfItsOwn() {
        show("just words", null)
        compose.onNodeWithTag("copy_qr_text").assertIsDisplayed()
        compose.onNodeWithTag("share_qr_text").assertIsDisplayed()
        compose.onNodeWithTag("openWith").assertDoesNotExist()
    }

    @Test
    fun addressesMailAndNumbersAreLinked() {
        fun urls(text: String) = textLinks(text).map(TextLink::url)
        assertEquals(listOf("https://example.com/a?b=1"), urls("URL: https://example.com/a?b=1."))
        assertEquals(listOf("http://www.example.org"), urls("see www.example.org"))
        assertEquals(listOf("http://example.io/x"), urls("example.io/x"))
        assertEquals(listOf("mailto:a.b@example.com"), urls("write a.b@example.com today"))
        assertEquals(listOf("tel:+34600123456"), urls("call +34 600 123 456"))
        assertEquals(emptyList<String>(), urls("room 12, floor 3, 2026"))
    }
}
