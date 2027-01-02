package com.diegonmarcos.cloudsearch

import android.content.ComponentName
import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import com.diegonmarcos.cloudlib.web.CloudWeb
import com.diegonmarcos.cloudsearch.ui.NAV
import com.diegonmarcos.cloudsearch.ui.WEB_SEARCH
import com.diegonmarcos.cloudsearch.ui.WebSearchDecl
import com.diegonmarcos.cloudsearch.ui.WebSearchModel
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

/** #2400 the Search tab: its place on the island, its declared host, where links go, the offline fallback, and nothing lost. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WebSearchTest {
    private val declared = JSONObject(File("../build.json").readText())

    private fun activity(): ComponentActivity {
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
        return Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
    }

    private fun request(target: String, mainFrame: Boolean = true) = object : WebResourceRequest {
        override fun getUrl(): Uri = Uri.parse(target)
        override fun isForMainFrame() = mainFrame
        override fun isRedirect() = false
        override fun hasGesture() = true
        override fun getMethod() = "GET"
        override fun getRequestHeaders() = emptyMap<String, String>()
    }

    @Test fun theSearchTabIsTheRaisedCentreOfTheIsland() {
        assertEquals(listOf("scrapers", "cgc", "websearch", "media", "models3d"), NAV.bottomNav)
        assertEquals(WEB_SEARCH, NAV.bottomNav[NAV.bottomNav.size / 2])
        assertEquals("Search", NAV.section(WEB_SEARCH)!!.label)
        assertEquals(listOf(WEB_SEARCH), NAV.sections.filter { it.centerEmphasis }.map { it.id })
        assertEquals(emptyList<String>(), NAV.problems())
        assertEquals("scrapers", NAV.default()!!.id)
    }

    @Test fun thePageAndHostComeFromTheDeclaration() {
        val web = declared.getJSONObject("web_search")
        assertEquals(web.getString("url"), WebSearchDecl.url)
        assertEquals(web.getString("profile"), WebSearchDecl.profile)
        assertEquals(Uri.parse(web.getString("url")).host, WebSearchDecl.host)
        val w = WebSearchModel().view(activity(), null)
        assertEquals(web.getString("url"), shadowOf(w).lastLoadedUrl)
        assertTrue(w.settings.javaScriptEnabled)
        assertTrue(w.settings.domStorageEnabled)
    }

    @Test fun theSameWebViewIsKeptForTheNextVisit() {
        val model = WebSearchModel()
        val ctx = activity()
        val first = model.view(ctx, null)
        assertTrue(first === model.view(ctx, null))
        model.destroy()
        assertNull(model.web)
    }

    @Test fun linksLeavingTheSearchHostGoToCloudBrowser() {
        val ctx = activity()
        val model = WebSearchModel()
        val w = model.view(ctx, null)
        val client = model.client()
        assertFalse(client.shouldOverrideUrlLoading(w, request(WebSearchDecl.url + "/?q=cat")))
        assertFalse(client.shouldOverrideUrlLoading(w, request("https://example.org/frame", mainFrame = false)))
        assertTrue(client.shouldOverrideUrlLoading(w, request("https://example.org/result")))
        val sent = shadowOf(ctx.application).nextStartedActivity
        assertEquals("https://example.org/result", sent.dataString)
        assertEquals(CloudWeb.CLOUD_BROWSER_PACKAGE, sent.`package`)
        // a sub-domain is another host; a non-web scheme is never loaded in the tab
        assertTrue(WebSearchDecl.leaves("https://a." + WebSearchDecl.host + "/"))
        assertTrue(client.shouldOverrideUrlLoading(w, request("intent://scan/#Intent;end")))
    }

    @Test fun aNetworkFailureRetriesThenServesTheCacheThenShowsTheErrorPage() {
        val model = WebSearchModel()
        val w = model.view(activity(), null)
        val url = WebSearchDecl.url
        repeat(3) { model.failed(w, url, WebViewClient.ERROR_HOST_LOOKUP, "lookup"); assertFalse(model.offline) }
        model.failed(w, url, WebViewClient.ERROR_HOST_LOOKUP, "lookup")
        assertTrue(model.offline)
        assertEquals(WebSettings.LOAD_CACHE_ELSE_NETWORK, w.settings.cacheMode)
        model.failed(w, url, WebViewClient.ERROR_HOST_LOOKUP, "lookup")
        assertEquals(WebSettings.LOAD_DEFAULT, w.settings.cacheMode)
        assertTrue(shadowOf(w).lastLoadDataWithBaseURL.data.contains("Could not load " + WebSearchDecl.host))
        model.reload()
        assertEquals(url, shadowOf(w).lastLoadedUrl)
    }

    @Test fun everySectionAndPageDeclaredBeforeIsStillThere() {
        val before = JSONObject(javaClass.getResource("/ui-before-2400.json")!!.readText())
        val ui = declared.getJSONObject("ui")
        fun strings(a: JSONArray) = (0 until a.length()).map { a.getString(it) }
        fun sections(a: JSONArray) = (0 until a.length()).map { a.getJSONObject(it) }
        // owner order: Research left the island, Image and Videos became one Media item
        assertEquals("the old island, in its order", listOf("scrapers", "research", "cgc", "image", "video", "models3d"), strings(before.getJSONArray("bottom_nav")))
        assertEquals(listOf("scrapers", "cgc", "media", "models3d"), strings(ui.getJSONArray("bottom_nav")) - WEB_SEARCH)
        val all = sections(ui.getJSONArray("sections")).filter { it.getString("id") != WEB_SEARCH }
        // #2502 the parked sections of Cloud KG Store's pages come after every one declared before, and nothing else was added
        val kg = com.diegonmarcos.cloudsearch.kg.KgPages.SECTIONS
        assertEquals(kg, all.takeLast(kg.size).map { it.getString("id") })
        val now = all.dropLast(kg.size)
        val old = sections(before.getJSONArray("sections"))
        // Image's and Videos' pages are the first two of Media, whole; Research is parked, whole. Nothing else moved or went.
        fun was(id: String) = old.first { it.getString("id") == id }
        val media = JSONObject(was("media").toString())
        media.put("pages", JSONArray(listOf("image", "video", "media").flatMap { sections(was(it).getJSONArray("pages")) }))
        val expected = listOf(was("scrapers"), was("cgc"), media, was("models3d"), was("research"), was("chat"))
        assertEquals(expected.map { it.getString("id") }, now.map { it.getString("id") })
        // #2502 Scrappers is Web KG Store in two rows: the new label, mode and groups; every page it had is still there
        now.filter { it.getString("id") == "scrapers" }.forEach {
            assertEquals("Web KG Store", it.getString("label"))
            it.put("label", "Scrappers").remove("nav_mode")
            it.remove("groups")
            val pages = it.getJSONArray("pages")
            assertEquals("fetch_all", pages.getJSONObject(pages.length() - 1).getString("id"))
            pages.remove(pages.length() - 1)
        }
        // #2502 CGC Search is Cloud CGC with one added group, Repos; every page and group it had is still there
        now.filter { it.getString("id") == "cgc" }.forEach {
            assertEquals("Cloud CGC", it.getString("label"))
            it.put("label", "CGC Search")
            listOf("groups", "pages").forEach { key ->
                val a = it.getJSONArray(key)
                assertEquals(if (key == "groups") "repos" else "cgc_repos", a.getJSONObject(a.length() - 1).getString("id"))
                a.remove(a.length() - 1)
            }
        }
        expected.zip(now).forEach { (a, b) -> assertEquals(a.getString("id"), canonical(a), canonical(b)) }
    }

    /** A JSON value with its keys sorted, so two declarations compare by content. */
    private fun canonical(v: Any?): String = when (v) {
        is JSONObject -> v.keys().asSequence().sorted().joinToString(",", "{", "}") { "$it:${canonical(v.get(it))}" }
        is JSONArray -> (0 until v.length()).joinToString(",", "[", "]") { canonical(v.get(it)) }
        else -> v.toString()
    }
}
