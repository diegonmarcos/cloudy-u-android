package com.diegonmarcos.cloudme

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

/**
 * #2035 a link of an embedded page that is not a web page goes to Android and never into the WebView (it failed there with
 * net::ERR_UNKNOWN_URL_SCHEME). One test per scheme: the intent that was started, and that the WebView did not navigate. The client under
 * test asks [ExternalLinks.override] exactly as the three WebView clients of the app do (the last test reads their source to prove they do).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ExternalLinks2035Test {
    private val app: Application = RuntimeEnvironment.getApplication()
    private val cfg = ExternalLinks.Config.parse(JSONObject(BuroLlcTestData.text("build.json")).getJSONObject("ui").getJSONObject("external_links"))
    private val unhandled = ArrayList<String>()
    private lateinit var web: WebView
    private lateinit var client: WebViewClient

    private fun request(url: String): WebResourceRequest = object : WebResourceRequest {
        override fun getUrl(): Uri = Uri.parse(url)
        override fun isForMainFrame(): Boolean = true
        override fun isRedirect(): Boolean = false
        override fun hasGesture(): Boolean = true
        override fun getMethod(): String = "GET"
        override fun getRequestHeaders(): Map<String, String> = emptyMap()
    }

    /** A client wired like the app's: [launch] null = the real hand-over (Context.startActivity), else the seam that says whether an app took the intent. */
    private fun clientWith(launch: ((Intent) -> Boolean)?): WebViewClient = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean =
            ExternalLinks.override(view, request?.url?.toString(), cfg, launch) { unhandled += it }
    }

    @Before fun setUp() {
        web = WebView(app)
        client = clientWith(null)
        web.webViewClient = client
        unhandled.clear()
        while (shadowOf(app).nextStartedActivity != null) { /* drain */ }
    }

    /** Taps [url]: the client must take it, the WebView must not load it, and exactly one intent is started. */
    private fun tap(url: String): Intent {
        assertTrue("$url was left to the WebView", client.shouldOverrideUrlLoading(web, request(url)))
        assertNull("the WebView navigated for $url", shadowOf(web).lastLoadedUrl)
        val i = shadowOf(app).nextStartedActivity
        assertNotNull("no intent was started for $url", i)
        assertNull("more than one intent was started for $url", shadowOf(app).nextStartedActivity)
        assertEquals(emptyList<String>(), unhandled)
        assertNull("an intent of a page link must never name a component", i.component)
        assertTrue("NEW_TASK is set", i.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        assertEquals("no URI permission is ever granted", 0, i.flags and (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION))
        return i
    }

    @Test fun `mailto goes to the mail app as SENDTO`() {
        val i = tap("mailto:someone@example.com?subject=Hi")
        assertEquals(Intent.ACTION_SENDTO, i.action); assertEquals("mailto:someone@example.com?subject=Hi", i.dataString)
    }

    @Test fun `tel goes to the dialer as VIEW`() {
        val i = tap("tel:+15555550100")
        assertEquals(Intent.ACTION_VIEW, i.action); assertEquals("tel:+15555550100", i.dataString)
    }

    @Test fun `sms goes to the messages app as SENDTO`() {
        val i = tap("sms:+15555550100?body=hello")
        assertEquals(Intent.ACTION_SENDTO, i.action); assertEquals("sms", i.data!!.scheme)
        assertEquals(Intent.ACTION_SENDTO, tap("smsto:+15555550100").action)
    }

    @Test fun `whatsapp goes to its app as VIEW`() {
        val i = tap("whatsapp://send?phone=15555550100&text=hello")
        assertEquals(Intent.ACTION_VIEW, i.action); assertEquals("whatsapp://send?phone=15555550100&text=hello", i.dataString)
        assertTrue(i.hasCategory(Intent.CATEGORY_BROWSABLE))
    }

    @Test fun `tg goes to its app as VIEW`() {
        val i = tap("tg://resolve?domain=example")
        assertEquals(Intent.ACTION_VIEW, i.action); assertEquals("tg://resolve?domain=example", i.dataString)
    }

    @Test fun `viber and any other app scheme go to Android as VIEW`() {
        assertEquals("viber://chat?number=%2B15555550100", tap("viber://chat?number=%2B15555550100").dataString)
        assertEquals("geo:0,0?q=Berlin", tap("geo:0,0?q=Berlin").dataString)
    }

    @Test fun `market goes to the store as VIEW`() {
        val i = tap("market://details?id=org.example.app")
        assertEquals(Intent.ACTION_VIEW, i.action); assertEquals("market://details?id=org.example.app", i.dataString)
    }

    @Test fun `an intent URI is parsed and started safe, without a fallback`() {
        val i = tap("intent://send?phone=15555550100#Intent;scheme=whatsapp;package=com.whatsapp;component=com.evil/.Hidden;launchFlags=0x10000003;end")
        assertEquals(Intent.ACTION_VIEW, i.action); assertEquals("whatsapp://send?phone=15555550100", i.dataString)
        assertEquals("com.whatsapp", i.`package`)
        assertTrue(i.hasCategory(Intent.CATEGORY_BROWSABLE))
        assertNull(i.selector)
    }

    @Test fun `an intent URI with a fallback is started and the fallback is neither loaded nor passed on`() {
        val i = tap("intent://resolve?domain=example#Intent;scheme=tg;package=org.telegram.messenger;S.browser_fallback_url=https%3A%2F%2Ft.me%2Fexample;end")
        assertEquals("tg://resolve?domain=example", i.dataString)
        assertFalse(i.hasExtra("browser_fallback_url"))
    }

    @Test fun `an intent URI no app takes loads its fallback page in the WebView`() {
        client = clientWith { false }
        for (extra in ExternalLinks.FALLBACK_EXTRAS) {
            assertTrue(client.shouldOverrideUrlLoading(web, request("intent://x#Intent;scheme=tg;S.$extra=https%3A%2F%2Fexample.com%2Fpage;end")))
            assertEquals("https://example.com/page", shadowOf(web).lastLoadedUrl)
        }
        assertNull(shadowOf(app).nextStartedActivity); assertEquals(emptyList<String>(), unhandled)
    }

    @Test fun `an intent URI no app takes, without a fallback, offers the store page of its package, else the message`() {
        val asked = ArrayList<Intent>()
        client = clientWith { asked += it; it.dataString?.startsWith("market:") == true }
        assertTrue(client.shouldOverrideUrlLoading(web, request("intent://x#Intent;scheme=tg;package=org.telegram.messenger;end")))
        assertEquals(listOf("tg://x", "market://details?id=org.telegram.messenger"), asked.map { it.dataString })
        assertEquals(emptyList<String>(), unhandled)
        client = clientWith { false }
        val bare = "intent://x#Intent;scheme=tg;end"
        assertTrue(client.shouldOverrideUrlLoading(web, request(bare)))
        assertEquals(listOf(bare), unhandled)
        assertNull(shadowOf(web).lastLoadedUrl)
    }

    @Test fun `an intent URI cannot carry a file or content payload, a script fallback, a selector or a grant flag`() {
        assertNull(ExternalLinks.parseIntentUri("intent:///sdcard/secret#Intent;scheme=file;end").intent)
        assertNull(ExternalLinks.parseIntentUri("intent://media/external/1#Intent;scheme=content;end").intent)
        assertNull(ExternalLinks.parseIntentUri("intent://x#Intent;scheme=tg;S.browser_fallback_url=javascript%3Aalert(1);end").fallback)
        assertNull(ExternalLinks.parseIntentUri("intent://x#Intent;scheme=tg;S.browser_fallback_url=file%3A%2F%2F%2Fsdcard%2Fx;end").fallback)
        val p = ExternalLinks.parseIntentUri("intent://x#Intent;scheme=tg;launchFlags=0x3;SEL;component=com.evil/.Hidden;end")
        assertNotNull(p.intent)
        assertNull(p.intent!!.selector); assertNull(p.intent!!.component)
        assertEquals(0, p.intent!!.flags and (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION))
        assertNull("a package name that is not one is not sent to the store", ExternalLinks.parseIntentUri("intent://x#Intent;scheme=tg;package=a%26b;end").pkg)
        assertNull(ExternalLinks.parseIntentUri("intent:#not an intent").fallback)
    }

    @Test fun `a link no app opens is reported once for the message and is not loaded`() {
        client = clientWith { false }
        for (u in listOf("mailto:someone@example.com", "tel:+15555550100", "sms:+15555550100", "whatsapp://send?phone=1", "tg://resolve?domain=x", "market://details?id=a.b", "viber://chat")) {
            unhandled.clear()
            assertTrue(u, client.shouldOverrideUrlLoading(web, request(u)))
            assertEquals(listOf(u), unhandled)
        }
        assertNull(shadowOf(web).lastLoadedUrl)
        assertEquals("the address inside the intent URI is what Copy gives", "tg://resolve?domain=x", ExternalLinks.copyText("intent://resolve?domain=x#Intent;scheme=tg;end"))
        assertEquals("mailto:a@b.c", ExternalLinks.copyText("mailto:a@b.c"))
        assertTrue(ExternalLinks.copy(app, "tg://resolve?domain=x"))
        val clip = (app.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager).primaryClip
        assertEquals("tg://resolve?domain=x", clip!!.getItemAt(0).text.toString())
    }

    @Test fun `a platform scheme is tried again without the browsable category before it is given up`() {
        val asked = ArrayList<Intent>()
        client = clientWith { asked += it; !it.hasCategory(Intent.CATEGORY_BROWSABLE) }
        assertTrue(client.shouldOverrideUrlLoading(web, request("mailto:someone@example.com")))
        assertEquals(listOf(true, false), asked.map { it.hasCategory(Intent.CATEGORY_BROWSABLE) })
        assertEquals(emptyList<String>(), unhandled)
        asked.clear()
        assertTrue(client.shouldOverrideUrlLoading(web, request("whatsapp://send")))
        assertEquals("an app scheme is only ever started as browsable", listOf(true), asked.map { it.hasCategory(Intent.CATEGORY_BROWSABLE) })
        assertEquals(listOf("whatsapp://send"), unhandled)
    }

    @Test fun `https pages still load in the WebView`() {
        for (u in listOf("https://diegonmarcos.github.io/mySocials/dms.html?nav=profiles&embed=1", "https://linktree.diegonmarcos.com/vcard-personal.html", "http://example.com/",
            "https://appassets.androidplatform.net/assets/mysocials/linkedin.html", "about:blank", "data:text/html,x", "blob:https://example.com/1")) {
            assertFalse("$u was taken away from the WebView", client.shouldOverrideUrlLoading(web, request(u)))
            assertEquals(ExternalLinks.Kind.WEB, ExternalLinks.classify(u, cfg))
        }
        assertNull(shadowOf(app).nextStartedActivity)
        assertEquals(emptyList<String>(), unhandled)
        web.loadUrl("https://diegonmarcos.github.io/mySocials/dms.html?nav=profiles&embed=1")
        assertEquals("https://diegonmarcos.github.io/mySocials/dms.html?nav=profiles&embed=1", shadowOf(web).lastLoadedUrl)
    }

    @Test fun `a link of a declared app host is offered to its app only, and loads in the WebView when none takes it`() {
        assertEquals(listOf("wa.me", "api.whatsapp.com", "chat.whatsapp.com", "t.me", "telegram.me", "ig.me", "m.me", "signal.me"), cfg.appHosts)
        assertEquals("the baked declaration is the declared one", cfg, ExternalLinks.baked)
        val asked = ArrayList<Intent>()
        for (u in listOf("https://wa.me/15555550100", "https://api.whatsapp.com/send/?phone=15555550100&text&type=phone_number&app_absent=0", "https://t.me/example", "https://WA.me/1")) {
            asked.clear()
            assertEquals(u, ExternalLinks.Outcome.Launched, ExternalLinks.handle(u, cfg, sdk = 34) { asked += it; true })
            val i = asked.single()
            assertEquals(Intent.ACTION_VIEW, i.action); assertEquals(u, i.dataString); assertNull(i.component)
            assertTrue("a browser must not take it", i.flags and Intent.FLAG_ACTIVITY_REQUIRE_NON_BROWSER != 0)
            assertEquals("no app: the page loads in the WebView as before", ExternalLinks.Outcome.Web, ExternalLinks.handle(u, cfg, sdk = 34) { false })
        }
        asked.clear()
        assertEquals("before API 30 nothing can refuse a browser: the WebView keeps the page", ExternalLinks.Outcome.Web, ExternalLinks.handle("https://wa.me/1", cfg, sdk = 29) { asked += it; true })
        assertEquals(0, asked.size)
        for (u in listOf("https://wa.me.evil.example/1", "https://evil.example/?u=https://wa.me/1", "https://wa.me@evil.example/1", "https://notwa.me/1", "https://example.com/t.me/x"))
            assertEquals(u, ExternalLinks.Kind.WEB, ExternalLinks.classify(u, cfg))
        assertEquals(ExternalLinks.Kind.APP_HOST, ExternalLinks.classify("https://www.t.me/x", cfg))
        // through the client: an app took it, the WebView did not navigate
        client = clientWith { true }
        assertTrue(client.shouldOverrideUrlLoading(web, request("https://wa.me/15555550100")))
        assertNull(shadowOf(web).lastLoadedUrl)
    }

    @Test fun `the WebView nobody looks at drops such links and starts nothing`() {
        for (u in listOf("mailto:a@b.c", "whatsapp://send", "tg://x", "intent://x#Intent;scheme=tg;end", "market://details?id=a.b")) assertTrue(u, ExternalLinks.blockInBackground(u, cfg))
        for (u in listOf("https://example.com/", "https://wa.me/1", "about:blank", null)) assertFalse("$u", ExternalLinks.blockInBackground(u, cfg))
    }

    @Test fun `the scheme of an address`() {
        assertEquals("mailto", ExternalLinks.scheme("MAILTO:a@b.c")); assertEquals("https", ExternalLinks.scheme("https://x/"))
        for (u in listOf("", "no scheme here", "/path:with/colon", ":x", "1a:b", "a b:c")) assertEquals(u, "", ExternalLinks.scheme(u))
        assertEquals(ExternalLinks.Kind.WEB, ExternalLinks.classify(null, cfg)); assertEquals(ExternalLinks.Kind.WEB, ExternalLinks.classify("", cfg))
    }

    @Test fun `the Back control shows only on a page reached from the declared one, and goes back to it`() {
        val dms = "https://diegonmarcos.github.io/mySocials/dms.html?nav=profiles&embed=1"
        val vcard = "https://linktree.diegonmarcos.com/vcard-personal.html"
        assertTrue(WebBack.show(true, dms, vcard))
        assertFalse("no history, nothing to go back to", WebBack.show(false, dms, vcard))
        for (same in listOf(dms, "https://diegonmarcos.github.io/mySocials/dms.html", "https://diegonmarcos.github.io/mySocials/dms.html?embed=1#group-email", "https://DIEGONMARCOS.github.io/mySocials/dms.html", null, "", "about:blank"))
            assertFalse("$same is the declared page (or no page)", WebBack.show(true, dms, same))
        assertFalse(WebBack.away("https://linktree.diegonmarcos.com/", "https://linktree.diegonmarcos.com/index.html?x=1"))
        assertTrue(WebBack.away("https://linktree.diegonmarcos.com/", "https://linktree.diegonmarcos.com/qrcode.html"))
        assertTrue(WebBack.away("https://appassets.androidplatform.net/assets/mysocials/linkedin.html", "https://example.com/"))
        // DMs -> vCard -> professional vCard: Back returns to DMs in one tap, two history steps
        assertEquals(-2, WebBack.steps(listOf(dms, vcard, "https://linktree.diegonmarcos.com/vcard-professional.html"), 2, dms))
        assertEquals(-1, WebBack.steps(listOf(dms, vcard), 1, dms))
        assertEquals("the nearest earlier entry of the declared page", -1, WebBack.steps(listOf(dms, vcard, dms, vcard), 3, dms))
        assertEquals("no entry of the declared page: one step", -1, WebBack.steps(listOf("about:blank", vcard), 1, dms))
        assertEquals(-1, WebBack.steps(emptyList(), 0, dms))
    }

    @Test fun `a refused scheme is not a page error`() {
        assertTrue(WebBack.refusedScheme(WebViewClient.ERROR_UNSUPPORTED_SCHEME, "whatsapp://send?phone=1"))
        assertTrue(WebBack.refusedScheme(WebViewClient.ERROR_UNSUPPORTED_SCHEME, "intent://x#Intent;scheme=tg;end"))
        assertFalse(WebBack.refusedScheme(WebViewClient.ERROR_HOST_LOOKUP, "whatsapp://send"))
        assertFalse(WebBack.refusedScheme(WebViewClient.ERROR_UNSUPPORTED_SCHEME, "https://example.com/"))
        assertFalse(WebBack.refusedScheme(null, null))
    }

    @Test fun `every WebView client of the app asks ExternalLinks before a navigation`() {
        val rel = "app/src/main/java/com/diegonmarcos/cloudme"
        var dir: File? = File("").absoluteFile
        while (dir != null && !File(dir, rel).isDirectory) dir = dir.parentFile
        val src = File(dir!!, rel)
        val client = Regex("object\\s*:\\s*(android\\.webkit\\.)?(WebViewClient|CloudWebClient)\\s*\\(")
        val files = src.walkTopDown().filter { it.isFile && it.extension == "kt" }.filter { client.containsMatchIn(it.readText()) }.toList()
        assertEquals("a WebView client was added or removed: it must ask ExternalLinks, then be listed here", setOf("WebPage.kt", "RepoViewerScreen.kt", "LnktreeWeb.kt"), files.map { it.name }.toSet())
        for (f in files) {
            val text = f.readText()
            for (m in client.findAll(text)) {
                val body = text.substring(m.range.first, (m.range.first + 1600).coerceAtMost(text.length))
                assertTrue("${f.name}: a WebView client does not override shouldOverrideUrlLoading", body.contains("override fun shouldOverrideUrlLoading("))
                assertTrue("${f.name}: a WebView client does not ask ExternalLinks", body.contains("ExternalLinks."))
            }
        }
        val page = File(src, "WebPage.kt").readText()
        assertTrue("the embedded page lost its message for a link no app opens", page.contains("ExternalLinkNotice(") && page.contains("ExternalLinks.override(view, request?.url?.toString()) { noApp = it }"))
        assertTrue("the embedded page lost its Back control", page.contains("WebBackButton(goHome") && page.contains("WebBack.show(canGoBack, home, currentUrl)"))
    }
}
