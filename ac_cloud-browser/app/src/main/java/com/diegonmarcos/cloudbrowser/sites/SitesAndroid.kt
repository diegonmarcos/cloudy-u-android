package com.diegonmarcos.cloudbrowser.sites

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.diegonmarcos.cloudlib.browsercore.BrowserCore
import com.diegonmarcos.superapp.browser.BrowserClearCategories
import com.diegonmarcos.superapp.browser.BrowserHistory
import com.diegonmarcos.superapp.browser.BrowserListMigration
import com.diegonmarcos.superapp.browser.BrowserSitePermissions
import com.diegonmarcos.superapp.browser.BrowserStorage
import com.diegonmarcos.superapp.browser.BrowserVisit
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** The visit log (`browser_visit_log` prefs, content): every page the browser's history ever showed, kept past its own cap. */
class VisitLogStore(context: Context) {
    private val ctx = context.applicationContext
    private val sp = ctx.getSharedPreferences("browser_visit_log", Context.MODE_PRIVATE)

    fun all(): List<BrowserVisit> = VisitLog.fromJson(sp.getString(KEY, null))

    /** Fold the browser's history in and return the log. BLOCKING: off the main thread. */
    fun sync(): List<BrowserVisit> = synchronized(LOCK) {
        // #1841 the merge (no repeated page+time, newest first, capped) is the browser core's: both lists go in as their stored text
        BrowserListMigration.ensure(ctx, "visitlog", "browser_visit_log", KEY)
        val r = BrowserCore.lists("visitlog_merge", JSONObject().put("log_raw", sp.getString(KEY, null) ?: "[]").put("history_raw", BrowserHistory(ctx).rawJson()))
        sp.edit().putString(KEY, r.getString("raw")).apply()
        val a = r.optJSONArray("visits") ?: JSONArray()
        (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map { BrowserVisit(it.optString("url"), it.optString("title"), it.optLong("ts")) }
    }

    private companion object { const val KEY = "log_json"; val LOCK = Any() }
}

/** The site actions on this phone. Cookies, storage and permissions go through the browser's own per-site calls; MAIN THREAD. */
class AndroidSiteExec(context: Context) : SiteExec {
    private val ctx = context.applicationContext
    override fun deleteFiles(paths: List<String>) { paths.forEach { File(it).delete() } }
    override fun cookies(host: String) = BrowserStorage.clearSiteCookies("https://$host/") { }
    override fun storage(host: String) = BrowserStorage.clearSiteData("https://$host/", setOf(BrowserClearCategories.SITE_STORAGE)) { }
    override fun resetPerms(host: String) = BrowserSitePermissions(ctx).forget(host)
}

/** The last pages.json answer (`cloudy_cache` prefs, device): Cloudy shows it at once and refreshes it when the network answers. */
class CloudyCache(context: Context) {
    private val sp = context.applicationContext.getSharedPreferences("cloudy_cache", Context.MODE_PRIVATE)
    fun pagesJson(): String? = sp.getString(KEY, null)

    /** #1842 the cloudy-h-webapps-mob app-links.json, kept the same way. */
    fun linksJson(): String? = sp.getString(LINKS, null)

    /** GET [url] (https) and keep the answer; null when the network says no. BLOCKING. */
    fun refresh(url: String, timeoutMs: Int): String? = fetch(url, timeoutMs, KEY)

    fun refreshLinks(url: String, timeoutMs: Int): String? = fetch(url, timeoutMs, LINKS)

    /** #1856 the diegonmarcos.github.io repo's front-topology.json (its full page list), kept the same way. */
    fun topologyJson(): String? = sp.getString(TOPOLOGY, null)

    fun refreshTopology(url: String, timeoutMs: Int): String? = fetch(url, timeoutMs, TOPOLOGY)

    /** #2368 one kept answer per [key]: the last text, and a refresh that keeps it. */
    fun text(key: String): String? = sp.getString(key, null)

    fun fetch(url: String, timeoutMs: Int, key: String): String? = twice {
        runCatching {
            val c = URL(url).openConnection() as HttpURLConnection
            c.connectTimeout = timeoutMs; c.readTimeout = timeoutMs
            c.inputStream.bufferedReader().use { it.readText() }
        }.getOrNull()
    }?.also { sp.edit().putString(key, it).apply() }

    private companion object { const val KEY = "pages_json"; const val LINKS = "app_links_json"; const val TOPOLOGY = "front_topology_json" }
}

/** #2402 one retry: the answer of the first try that has one; null = both failed. */
fun <T> twice(attempt: () -> T?): T? = attempt() ?: attempt()

/** #1531 one GET of a site's public icon or page (at most [max] bytes) with the WebView's own user agent; null when the network or the site says no. BLOCKING. */
fun iconGet(url: String, max: Int, userAgent: String): ByteArray? = runCatching {
    val c = URL(url).openConnection() as HttpURLConnection
    c.connectTimeout = 4000; c.readTimeout = 6000; c.instanceFollowRedirects = true
    if (userAgent.isNotEmpty()) c.setRequestProperty("User-Agent", userAgent)
    if (c.responseCode !in 200..299) return@runCatching null
    c.inputStream.use { ins ->
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (out.size() < max) { val n = ins.read(buf); if (n < 0) break; out.write(buf, 0, n) }
        out.toByteArray()
    }
}.getOrNull()

private val main = Handler(Looper.getMainLooper())

/** Run [f] on the main thread. */
fun onMain(f: () -> Unit) { main.post(f) }

/** #1634 the launchable apps on this phone (Weby's catalogue joins them to the SuperApp's Phone-apps folders) and the launch of one. */
object WebyInstalledApps {
    fun read(ctx: android.content.Context): List<WebyInstalled> = runCatching {
        val pm = ctx.packageManager
        val q = android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_LAUNCHER)
        pm.queryIntentActivities(q, 0).mapNotNull { ri ->
            val pkg = ri.activityInfo?.packageName ?: return@mapNotNull null
            WebyInstalled(pkg, runCatching { ri.loadLabel(pm).toString() }.getOrDefault(pkg))
        }.distinctBy { it.pkg }
    }.getOrDefault(emptyList())

    fun launch(ctx: android.content.Context, pkg: String): Boolean = runCatching {
        val i = ctx.packageManager.getLaunchIntentForPackage(pkg) ?: return false
        ctx.startActivity(i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)); true
    }.getOrDefault(false)
}

/** #2368 the real reachability check of a tile's address, direct (never through a proxy). BLOCKING: off the main thread. */
object Reach {
    fun check(url: String, private_: Boolean, timeoutMs: Int): Boolean = runCatching {
        val u = URL(url)
        if (private_) {
            // a mesh address is a host and a port, often not HTTP at all: something must accept the connection
            java.net.Socket(java.net.Proxy.NO_PROXY).use { it.connect(java.net.InetSocketAddress(u.host, if (u.port > 0) u.port else u.defaultPort), timeoutMs) }
            true
        } else {
            val c = u.openConnection(java.net.Proxy.NO_PROXY) as HttpURLConnection
            c.connectTimeout = timeoutMs; c.readTimeout = timeoutMs; c.requestMethod = "HEAD"
            // an auth wall (401/403) or a missing root path is still an answer; a gateway error or no answer is not
            c.responseCode < 500
        }
    }.getOrDefault(false)
}
