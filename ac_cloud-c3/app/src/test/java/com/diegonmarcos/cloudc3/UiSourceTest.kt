package com.diegonmarcos.cloudc3

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.diegonmarcos.cloudc3.pages.c3KitPalette
import com.diegonmarcos.cloudc3.pages.UiSourcePage
import com.diegonmarcos.cloudc3.pages.UiSourceStore
import com.diegonmarcos.cloudc3.pages.UiSourceStrip
import com.diegonmarcos.cloudc3.pages.UiSourceWeb
import com.diegonmarcos.cloudlib.web.CloudWeb
import com.diegonmarcos.superapp.uikit.CloudKitTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.junit.runners.model.Statement
import org.robolectric.Shadows.shadowOf
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/** #2472 Configs > Source: the remembered switch, the declared asset, and the locked-down web view of html-js. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UiSourceTest {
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

    private val context: Context get() = RuntimeEnvironment.getApplication()
    /** The dataset the fleet serves, as the app parses it. */
    private val decl: UiSourceDecl by lazy {
        var dir = File("").absoluteFile
        while (dir.parentFile != null && !File(dir, "data/fleet/manifest.json").isFile) dir = dir.parentFile
        UiSourceDecl.parse(File(dir, "data/fleet/app/com.diegonmarcos.cloudc3/${UiSourceDecl.DATASET}.json").readText())
    }

    @Test
    fun `the source is remembered and an unknown one is the APK`() {
        assertEquals(UiSource.APK, UiSourceStore.load(context))
        for (source in UiSource.entries) {
            UiSourceStore.save(context, source)
            assertEquals(source, UiSourceStore.load(context))
        }
        assertEquals(UiSource.APK, UiSource.of("flutter"))
    }

    @Test
    fun `the source replaces the UI except over native Configs and after a deep link`() {
        val state = UiSourceState(UiSource.APK)
        assertFalse(state.shown("home"))
        state.choose(UiSource.JS)
        assertTrue("choosing from Configs shows it at once", state.shown("configs"))
        state.opened = false
        assertFalse(state.shown("configs"))
        assertTrue(state.shown("network"))
        state.apkForLink = true
        assertFalse(state.shown("network"))
        state.choose(UiSource.WASM)
        assertTrue(state.shown("network"))
        state.choose(UiSource.APK)
        assertFalse(state.shown("configs"))
    }

    @Test
    fun `the page is the declared bytes and calls nothing outside itself`() {
        assertEquals(decl.sha256, UiSourceWeb.assetSha(context))
        val html = context.assets.open("c3src/${UiSourceWeb.FILE}").bufferedReader().use { it.readText() }
        assertFalse(Regex("(src|href)=[\"']https?://|fetch\\(|XMLHttpRequest|WebSocket|localStorage").containsMatchIn(html))
    }

    @Test
    fun `with nothing fetched the page still opens, at its own start`() {
        assertEquals(UiSourceDecl.NONE, UiSourceWeb.decl(context))
        assertEquals("", UiSourceDecl.NONE.route("network"))
        assertNull(UiSourceDecl.NONE.section(UiSourceWeb.pageUrl("network/home/readme")))
    }

    @Test
    fun `sections and page hashes map both ways, Configs to settings`() {
        assertEquals("settings", decl.route("configs"))
        assertEquals("home", decl.route("topology"))
        for ((section, route) in decl.routes) assertEquals(section, decl.section(UiSourceWeb.pageUrl(route)))
        assertEquals("configs", decl.section(UiSourceWeb.pageUrl("settings/infra/general")))
        assertEquals("network", decl.section(UiSourceWeb.pageUrl("network/vpn/t0-underlay")))
        assertNull(decl.section(UiSourceWeb.pageUrl("page1")))
        Declarations.nav.bottomNav.forEach { assertTrue("$it has no page", it in decl.routes) }
    }

    @Test
    fun `the web view runs the page's script and has no file, content or storage access`() {
        val s = UiSourceWeb.webView(context, "home") {}.settings
        assertTrue(s.javaScriptEnabled)
        assertFalse(s.allowFileAccess)
        assertFalse(s.allowContentAccess)
        assertFalse(s.domStorageEnabled)
        @Suppress("DEPRECATION") assertFalse(s.allowFileAccessFromFileURLs)
        @Suppress("DEPRECATION") assertFalse(s.allowUniversalAccessFromFileURLs)
    }

    @Test
    fun `only the declared asset is served, with a policy that forbids connections`() {
        val client = UiSourceWeb.Client(context) {}
        val view = WebView(context)
        fun get(url: String): WebResourceResponse = client.shouldInterceptRequest(view, request(url))
        val page = get("https://${CloudWeb.ASSET_HOST}/assets/c3src/${UiSourceWeb.FILE}")
        assertEquals(UiSourceWeb.CSP, page.responseHeaders["Content-Security-Policy"])
        assertTrue(page.data.readBytes().isNotEmpty())
        assertEquals(404, get("https://${CloudWeb.ASSET_HOST}/assets/c3src/other.html").statusCode)
        assertEquals(403, get("https://example.com/x.js").statusCode)
        assertEquals(403, get("file:///data/data/x").statusCode)
        assertTrue(client.shouldOverrideUrlLoading(view, request("https://example.com/")))
        assertFalse(client.shouldOverrideUrlLoading(view, request(UiSourceWeb.pageUrl("home"))))
    }

    @Test
    fun `the Source page switches and states what each source is`() {
        var picked: UiSource? = null
        compose.setContent { CloudKitTheme(c3KitPalette(context)) { UiSourcePage(decl, UiSource.APK, decl.sha256) { picked = it } } }
        compose.onNodeWithText("no wasm build").assertIsDisplayed()
        compose.onNodeWithText("bundled, matches its declaration").assertIsDisplayed()
        compose.onNodeWithTag("kit:segment:source:pick:html-js").performClick()
        assertEquals(UiSource.JS, picked)
    }

    @Test
    fun `the strip goes to Configs and switches`() {
        var configs = 0
        var picked: UiSource? = null
        compose.setContent { CloudKitTheme(c3KitPalette(context)) { UiSourceStrip(UiSource.JS, { configs++ }) { picked = it } } }
        compose.onNodeWithTag("source:configs").performClick()
        compose.onNodeWithTag("kit:segment:source:strip:pick:apk").performClick()
        assertEquals(1, configs)
        assertEquals(UiSource.APK, picked)
    }

    private fun request(url: String) = object : WebResourceRequest {
        override fun getUrl(): Uri = Uri.parse(url)
        override fun isForMainFrame() = true
        override fun isRedirect() = false
        override fun hasGesture() = false
        override fun getMethod() = "GET"
        override fun getRequestHeaders(): Map<String, String> = emptyMap()
    }
}
