package com.diegonmarcos.cloudme

import android.app.Application
import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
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
 * #2035 what an embedded page draws over itself: the message of a link no app opens (with Copy and Close) and the Back control of a page
 * reached from the declared one. The rules that decide when they show are in ExternalLinks2035Test.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h800dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WebUi2035Test {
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

    private val ctx get() = RuntimeEnvironment.getApplication()

    @Test fun `a link no app opens is shown with Copy, which puts it on the clipboard, and Close`() {
        var closed = 0
        compose.setContent { ExternalLinkNotice("whatsapp://send?phone=15555550100", { closed++ }) }
        compose.waitForIdle()
        assertTrue("the message is empty", compose.onNodeWithTag("me:web:noapp").fetchSemanticsNode().boundsInRoot.height > 40f)
        compose.onNodeWithTag("me:web:noapp:url").assertTextEquals("whatsapp://send?phone=15555550100")
        compose.onNodeWithTag("me:web:noapp:copy").performClick()
        compose.waitForIdle()
        val clip = (ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager).primaryClip
        assertEquals("whatsapp://send?phone=15555550100", clip!!.getItemAt(0).text.toString())
        compose.onNodeWithTag("me:web:noapp:close").performClick()
        assertEquals(1, closed)
    }

    @Test fun `the Back control is a visible button that calls back`() {
        var back = 0
        compose.setContent { WebBackButton({ back++ }) }
        compose.waitForIdle()
        val box = compose.onNodeWithTag("me:web:back").fetchSemanticsNode().boundsInRoot
        assertTrue("the Back control is too small to tap (${box.width} x ${box.height})", box.width >= 100f && box.height >= 100f)   // 40 dp at xxhdpi = 120 px
        compose.onNodeWithTag("me:web:back").performClick()
        assertEquals(1, back)
    }
}
