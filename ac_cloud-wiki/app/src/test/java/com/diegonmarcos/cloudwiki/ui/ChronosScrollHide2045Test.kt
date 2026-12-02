package com.diegonmarcos.cloudwiki.ui

import android.app.Application
import android.content.ComponentName
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.diegonmarcos.cloudwiki.Chronos
import com.diegonmarcos.superapp.bottomnav.BottomNavCollapse
import com.diegonmarcos.superapp.bottomnav.ChromeScrollPolicy
import com.diegonmarcos.superapp.bottomnav.ChromeWebScroll
import com.diegonmarcos.superapp.bottomnav.LocalNavChromeCollapse
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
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
import java.io.File

/**
 * #2045 (follow-up of #2042) a Chronos page (the simulators, the Sacred Geometry explorer) hides the nav chrome on a downward scroll and
 * brings it back on an upward one, like every other page of the fleet. The page is a WebView: its scroll reaches no Compose nested-scroll
 * connection, so [ChronosWeb] bridges it to the shell's ONE collapse with libs:bottomnav ChromeWebScroll. The real [ChronosWeb] runs here
 * under the collapse the shell provides; touch and scroll events go through the WebView's own listener slots.
 * Mutations: .github/workflows/webview-chrome-2045-mutation.yml (wiki-unbridged); fleet guard: cloud-android-webview-chrome-guard.py.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ChronosScrollHide2045Test {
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

    private val tree = Chronos.parse(JSONObject(File("../build.json").readText()).getJSONObject("ui").getJSONArray("sections").toString())

    private fun webViews(v: View): List<WebView> = when (v) {
        is WebView -> listOf(v)
        is ViewGroup -> (0 until v.childCount).flatMap { webViews(v.getChildAt(it)) }
        else -> emptyList()
    }

    private fun web(): WebView = webViews(compose.activity.window.decorView).also { assertEquals("one Chronos WebView on screen", 1, it.size) }.single()

    private fun touchSlot(v: View): Any? {
        val info = View::class.java.getDeclaredMethod("getListenerInfo").apply { isAccessible = true }.invoke(v)
        return info.javaClass.getDeclaredField("mOnTouchListener").apply { isAccessible = true }.get(info)
    }

    private fun touch(w: WebView, action: Int, y: Float, t0: Long) {
        val e = MotionEvent.obtain(t0, SystemClock.uptimeMillis(), action, 200f, y, 0)
        w.dispatchTouchEvent(e)
        e.recycle()
    }

    /** A finger travelling UP the screen while the page scrolls down (reading down), then lifting. */
    private fun readDown(w: WebView) {
        compose.runOnUiThread {
            val t0 = SystemClock.uptimeMillis()
            touch(w, MotionEvent.ACTION_DOWN, 1200f, t0); touch(w, MotionEvent.ACTION_MOVE, 900f, t0)
            w.scrollTo(0, 400); touch(w, MotionEvent.ACTION_MOVE, 600f, t0); w.scrollTo(0, 800)
            touch(w, MotionEvent.ACTION_UP, 600f, t0)
        }
        compose.waitForIdle()
    }

    /** A new finger travelling DOWN the screen (reading up), the page scrolling back to its top. */
    private fun readUp(w: WebView) {
        compose.runOnUiThread {
            val t0 = SystemClock.uptimeMillis()
            touch(w, MotionEvent.ACTION_DOWN, 600f, t0); touch(w, MotionEvent.ACTION_MOVE, 900f, t0)
            w.scrollTo(0, 400); touch(w, MotionEvent.ACTION_MOVE, 1200f, t0); w.scrollTo(0, 0)
            touch(w, MotionEvent.ACTION_UP, 1200f, t0)
        }
        compose.waitForIdle()
    }

    private fun hiding() = BottomNavCollapse().apply { policy = ChromeScrollPolicy.Hide }

    @Test fun `a Chronos page hides the nav chrome on a downward scroll and shows it on an upward one`() {
        val root = tree.root
        assertNotNull("the Chronos tree is declared", root)
        val c = hiding()
        val held = HeldView()
        compose.setContent {
            CompositionLocalProvider(LocalNavChromeCollapse provides c) {
                MaterialTheme { ChronosWeb(tree, root!!, held, onShown = { _, _ -> }, modifier = Modifier.fillMaxSize()) }
            }
        }
        compose.waitForIdle()
        val w = web()
        assertSame("the WebView's touch slot holds the scroll bridge", ChromeWebScroll.bridgeOf(w), touchSlot(w))
        assertFalse("the chrome is full at rest", c.collapsed)
        readDown(w)
        assertTrue("a downward scroll hides the chrome", c.hidden)
        readUp(w)
        assertFalse("an upward scroll brings the chrome back", c.collapsed)
    }

    @Test fun `another Chronos page opens with the chrome in full`() {
        val pages = tree.pages
        assertTrue("the tree has more than one page", pages.size > 1)
        val c = hiding()
        val shown = mutableStateOf(pages[0])
        val held = HeldView()
        compose.setContent {
            CompositionLocalProvider(LocalNavChromeCollapse provides c) {
                MaterialTheme { ChronosWeb(tree, shown.value, held, onShown = { _, _ -> }, modifier = Modifier.fillMaxSize()) }
            }
        }
        compose.waitForIdle()
        readDown(web())
        assertTrue("the first page's scroll hid the chrome", c.hidden)
        compose.runOnUiThread { shown.value = pages[1] }
        compose.waitForIdle()
        assertFalse("the next page starts with every bar shown", c.collapsed)
    }

    @Test fun `the Chronos page never sets a listener over the bridge`() {
        val src = File("src/main/java/com/diegonmarcos/cloudwiki/ui/ChronosPage.kt").readText()
            .replace(Regex("\"(?:\\\\.|[^\"\\\\\\n])*\""), "\"\"")
            .replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "")
            .replace(Regex("(^|[^:])//.*"), "$1")
        assertTrue("ChronosPage attaches its WebView to the chrome", src.contains("ChromeWebScroll.attach("))
        assertTrue("a recovered WebView is attached too", Regex("onRecover\\s*=\\s*\\{[^}]*ChromeWebScroll\\.attach\\(").containsMatchIn(src))
        assertFalse(Regex("\\bsetOnTouchListener\\s*[({]").containsMatchIn(src))
        assertFalse(Regex("\\bsetOnScrollChangeListener\\s*[({]").containsMatchIn(src))
    }
}
