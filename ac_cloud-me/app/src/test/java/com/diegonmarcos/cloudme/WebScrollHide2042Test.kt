package com.diegonmarcos.cloudme

import android.app.Application
import android.content.ComponentName
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import com.diegonmarcos.superapp.bottomnav.ChromeScrollPolicy
import com.diegonmarcos.superapp.bottomnav.ChromeWebScroll
import com.diegonmarcos.superapp.bottomnav.LocalChromeScrollPolicy
import com.diegonmarcos.superapp.bottomnav.TopBarTags
import com.diegonmarcos.superapp.navbarbottom.BottomTags
import com.diegonmarcos.superapp.navbartop2.SecondRowGroupTags
import com.diegonmarcos.superapp.uikit.CloudKitTheme
import com.diegonmarcos.superapp.uikit.KitPalette
import kotlinx.coroutines.CompletableDeferred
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
import org.robolectric.annotation.GraphicsMode

/**
 * #2042 Prof, Pers and Lnktree (web pages under the horizontal_two_rows nav) hide the top bars and the bottom nav on a downward scroll
 * and bring them back on an upward one, like every other page. Root cause: WebPage's pull-to-refresh probe (#1947, 09f753934) was set with
 * view.setOnTouchListener AFTER ChromeWebScroll.attach; a View keeps ONE touch listener, so the bridge never saw a finger, its Feed stayed
 * "untouched" and dropped every scroll delta. The shell is the real one: [MeShell] (first row, MainActivity's) around [SectionScreen]
 * (the two-row groups and the page's own WebView), with the bottom nav; the WebView gets real touch and scroll events through its own
 * listener slots. The page-kind guard below holds every embedded page kind of Cloud Me on the same bridge.
 * Mutations: .github/workflows/me-scroll-2042-mutation.yml; static fleet guard: 1_cicd/src/scripts/cloud-android-webview-chrome-guard.py.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h800dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WebScrollHide2042Test {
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

    /** The first leaf of [sectionId] whose page is an embedded web page (WebPage). */
    private fun webPageOf(sectionId: String): String {
        val ctx = RuntimeEnvironment.getApplication()
        val section = Sections.byId(sectionId)
        assertNotNull("section $sectionId is declared", section)
        return section!!.nav.allPages().filter { it.pages.isEmpty() && it.action.isBlank() }.map { it.id }.firstOrNull { id ->
            val st = Sections.stack(ctx, sectionId, id)
            val b = if (st.length() == 1) st.optJSONObject(0) else null
            b != null && b.optString("kind") == "fragment" && b.optString("id") == "web" && RepoViewerDecl.of(b) == null
        } ?: error("$sectionId declares no web page")
    }

    private fun show(sectionId: String, pageId: String) {
        val never = CompletableDeferred<Result<Unit>>()
        val blocking: suspend (String) -> Result<Unit> = { never.await() }   // the background page queue stays out of the way
        compose.setContent {
            CompositionLocalProvider(LocalPageFetch provides blocking, LocalChromeScrollPolicy provides ChromeScrollPolicy.Hide) {
                CloudKitTheme(KitPalette(Color.Black, Color.DarkGray, Color.White, Color.LightGray, Color.Magenta, Color.Gray, Color.Black)) {
                    MeShell(Sections.byId(sectionId)!!.nav.label, sectionId, onOpen = {}, onTarget = {}) { SectionScreen(sectionId, pageId) }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun webViews(v: View): List<WebView> = when (v) {
        is WebView -> listOf(v)
        is ViewGroup -> (0 until v.childCount).flatMap { webViews(v.getChildAt(it)) }
        else -> emptyList()
    }

    private fun web(): WebView = webViews(compose.activity.window.decorView).also { assertEquals("one page WebView on screen", 1, it.size) }.single()

    /** The listener in the View's own touch slot (View.ListenerInfo): what Android calls on a touch. */
    private fun touchSlot(v: View): Any? {
        val m = View::class.java.getDeclaredMethod("getListenerInfo").apply { isAccessible = true }
        val info = m.invoke(v)
        return info.javaClass.getDeclaredField("mOnTouchListener").apply { isAccessible = true }.get(info)
    }

    private fun count(tag: String) = compose.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().size

    private fun touch(w: WebView, action: Int, y: Float, t0: Long) {
        val e = MotionEvent.obtain(t0, SystemClock.uptimeMillis(), action, 200f, y, 0)
        w.dispatchTouchEvent(e)
        e.recycle()
    }

    /** A finger travelling UP the screen while the page scrolls down (reading down), then lifting. */
    private fun readDown(w: WebView) {
        compose.runOnUiThread {
            val t0 = SystemClock.uptimeMillis()
            touch(w, MotionEvent.ACTION_DOWN, 1200f, t0)
            touch(w, MotionEvent.ACTION_MOVE, 900f, t0)
            w.scrollTo(0, 400)
            touch(w, MotionEvent.ACTION_MOVE, 600f, t0)
            w.scrollTo(0, 800)
            touch(w, MotionEvent.ACTION_UP, 600f, t0)
        }
        compose.waitForIdle()
    }

    /** A new finger travelling DOWN the screen (reading up), the page scrolling back to its top. */
    private fun readUp(w: WebView) {
        compose.runOnUiThread {
            val t0 = SystemClock.uptimeMillis()
            touch(w, MotionEvent.ACTION_DOWN, 600f, t0)
            touch(w, MotionEvent.ACTION_MOVE, 900f, t0)
            w.scrollTo(0, 400)
            touch(w, MotionEvent.ACTION_MOVE, 1200f, t0)
            w.scrollTo(0, 0)
            touch(w, MotionEvent.ACTION_UP, 1200f, t0)
        }
        compose.waitForIdle()
    }

    private fun assertBars(section: String, shown: Boolean, why: String) {
        val n = if (shown) 1 else 0
        assertEquals("$section $why: the first row", n, count(TopBarTags.BAR_SLOT))
        assertEquals("$section $why: the two-row page groups", n, count(SecondRowGroupTags.BOX))
        assertEquals("$section $why: the bottom nav", n, count(BottomTags.BAR))
    }

    private fun scrollHidesAndShows(sectionId: String) {
        assertEquals("$sectionId is a horizontal_two_rows section", com.diegonmarcos.superapp.bottomnav.SecondRowMode.ManyRows, Sections.byId(sectionId)!!.nav.rows)
        show(sectionId, webPageOf(sectionId))
        val w = web()
        assertSame("$sectionId: the WebView's touch slot holds the scroll bridge (a host listener set over it hides nothing)", ChromeWebScroll.bridgeOf(w), touchSlot(w))
        assertBars(sectionId, true, "at rest")
        readDown(w)
        assertBars(sectionId, false, "after a downward scroll")
        readUp(w)
        assertBars(sectionId, true, "after an upward scroll")
    }

    @Test fun `a Prof web page hides the top bars and the bottom nav on a downward scroll and shows them on an upward one`() = scrollHidesAndShows("prof")

    @Test fun `a Pers web page hides the top bars and the bottom nav on a downward scroll and shows them on an upward one`() = scrollHidesAndShows("pers")

    @Test fun `a Lnktree web page hides the top bars and the bottom nav on a downward scroll and shows them on an upward one`() = scrollHidesAndShows("lnktree")

    @Test fun `the pull-to-refresh probe still runs on a finger-down, after the bridge (#1947 kept)`() {
        show("lnktree", webPageOf("lnktree"))
        val w = web()
        val d = w.resources.displayMetrics.density
        compose.runOnUiThread { touch(w, MotionEvent.ACTION_DOWN, 1200f, SystemClock.uptimeMillis()) }
        compose.waitForIdle()
        assertEquals("the inner-scroller probe was asked on touch-down", WebPullRefresh.innerScrolledJs(200f / d, 1200f / d), shadowOf(w).lastEvaluatedJavascript)
        compose.runOnUiThread { touch(w, MotionEvent.ACTION_UP, 1200f, SystemClock.uptimeMillis()) }
    }

    // ---- page-kind guard: every embedded page kind of Cloud Me is on the bridge, every other kind is Compose inside MeBody's nested-scroll box

    private fun src(name: String): String = BuroLlcTestData.text("app/src/main/java/com/diegonmarcos/cloudme/$name")
        .replace(Regex("\"(?:\\\\.|[^\"\\\\\\n])*\""), "\"\"")
        .replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "")
        .replace(Regex("(^|[^:])//.*"), "$1")

    @Test fun `every page kind is wired to the hide-on-scroll controller`() {
        val ctx = RuntimeEnvironment.getApplication()
        val kinds = sortedSetOf<String>()
        for (s in Sections.all()) for (p in s.nav.allPages().filter { it.pages.isEmpty() && it.action.isBlank() }) {
            val st = Sections.stack(ctx, s.id, p.id)
            val b = if (st.length() == 1) st.optJSONObject(0) else null
            kinds += if (b != null && b.optString("kind") == "fragment") b.optString("id") else "stack"
        }
        assertTrue("the declared pages include embedded web pages", "web" in kinds)
        // a Compose page scrolls inside MeBody's box, whose nested-scroll connection IS the chrome's collapse
        assertTrue("MeBody's content box carries the chrome's nested-scroll connection", src("MeBottomNav.kt").contains(".nestedScroll(collapse)"))
        // a View page (WebView) has no nested scroll: each WebView host of the app feeds the bridge and never replaces its listeners
        val hosts = listOf("WebPage.kt", "RepoViewerScreen.kt", "PersCardsScreen.kt")
        for (h in hosts) {
            val s = src(h)
            assertTrue("$h attaches its WebView to the chrome", s.contains("ChromeWebScroll.attach("))
            assertFalse("$h sets a touch listener over the bridge", Regex("\\bsetOnTouchListener\\s*[({]").containsMatchIn(s))
            assertFalse("$h sets a scroll listener over the bridge", Regex("\\bsetOnScrollChangeListener\\s*[({]").containsMatchIn(s))
        }
        assertTrue("WebPage's pull-to-refresh probe runs through the bridge", src("WebPage.kt").contains("ChromeWebScroll.hostTouch("))
        // no other file of the app hosts a WebView page (the offscreen precache pass in LnktreeWeb.kt is never on screen)
        val dir = java.io.File(locate("app/src/main/java/com/diegonmarcos/cloudme"))
        val webHosts = dir.walk().filter { it.isFile && it.name.endsWith(".kt") }
            .filter { f -> val t = f.readText(); t.contains("AndroidView(") && Regex("\\bWebView\\b|CloudWeb\\.create\\(").containsMatchIn(t) }
            .map { it.name }.toSortedSet()
        assertEquals("the WebView page hosts of Cloud Me (add a new one to the bridge and to this list)", hosts.toSortedSet(), webHosts)
    }

    private fun locate(rel: String): String {
        var dir: java.io.File? = java.io.File("").absoluteFile
        while (dir != null) { val f = java.io.File(dir, rel); if (f.isDirectory) return f.path; dir = dir.parentFile }
        error("$rel not found")
    }
}
