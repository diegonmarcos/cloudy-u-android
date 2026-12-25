package com.diegonmarcos.cloudlib.webengine

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebStorage
import android.webkit.WebView
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.diegonmarcos.cloudlib.web.CloudWeb
import com.diegonmarcos.cloudlib.web.CloudWebClient
import com.diegonmarcos.cloudlib.web.WebProfile
import org.json.JSONObject

/**
 * #2359 the hidden measurement page of the `webapps` profile (assets/c3-webapps/measure.html), served to the web apps' own origin from
 * the APK so it reads their caches, storage and private files. One command at a time; the answer comes back on an origin-restricted
 * web message listener. The last status is kept in SharedPreferences so a reader gets an answer at once.
 */
object WebAppsRuntime {
    private const val TAG = "WebApps"
    private const val PREFS = "c3_webapps"
    private const val PAGE = "${WebAppPolicy.ORIGIN}/cloud-web/__c3__/measure.html"
    private const val TIMEOUT_MS = 10 * 60_000L
    private const val MIGRATED = "profile_migrated"
    private const val MIGRATE_TIMEOUT_MS = 20_000L

    private val main by lazy { Handler(Looper.getMainLooper()) }
    private var web: WebView? = null
    private val queue = ArrayDeque<JSONObject>()
    @Volatile var busy: String = ""
        private set
    @Volatile private var error: String = ""

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun status(ctx: Context): String {
        val saved = prefs(ctx).getString("status", null)?.let { runCatching { JSONObject(it) }.getOrNull() } ?: JSONObject()
        return saved.put("busy", busy).put("error", error).toString()
    }

    /** [op] = measure | update | clear_cache | clear_data; [app] = a slug, or "*" (update: every outdated one). */
    fun run(ctx: Context, op: String, app: String = "*") {
        val c = ctx.applicationContext
        busy = "$op $app"   // set before the post, so the caller's next status read sees it
        main.post {
            queue.addLast(JSONObject().put("op", op).put("app", app))
            if (queue.size == 1) next(c)
        }
    }

    private fun next(ctx: Context) {
        val cmd = queue.firstOrNull() ?: run { busy = ""; return }
        busy = "${cmd.getString("op")} ${cmd.getString("app")}"
        val wv = web ?: open(ctx)
        if (wv == null) { fail(ctx, "this WebView cannot measure (no web message listener)"); return }
        if (wv.tag == READY) wv.evaluateJavascript("c3run($cmd)", null)
        main.removeCallbacksAndMessages(TOKEN)
        main.postAtTime({ web?.destroy(); web = null; fail(ctx, "no answer from the measurement page") }, TOKEN, android.os.SystemClock.uptimeMillis() + TIMEOUT_MS)
    }

    private fun fail(ctx: Context, why: String) {
        Log.w(TAG, why)
        error = why
        queue.removeFirstOrNull()
        next(ctx)
    }

    private val TOKEN = Any()
    private const val READY = "ready"

    private fun open(ctx: Context): WebView? =
        hidden(ctx, NamedProfiles.WEBAPPS, { onReply(ctx, it) }) { view ->
            view.tag = READY
            queue.firstOrNull()?.let { view.evaluateJavascript("c3run($it)", null) }
        }?.also { web = it }

    /** A hidden view of [profile] on the measurement page; [reply] hears its messages, [ready] runs once it has loaded. */
    private fun hidden(ctx: Context, profile: String?, reply: (String) -> Unit, ready: (WebView) -> Unit): WebView? {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) return null
        val wv = CloudWeb.create(ctx, WebProfile.APP_PAGE, prepare = { if (NamedProfiles.supported()) NamedProfiles.bind(it, profile) })
        ServiceWorkers.configure(profile)
        WebViewCompat.addWebMessageListener(wv, "c3host", setOf(WebAppPolicy.ORIGIN)) { _, message, _, isMainFrame, _ ->
            if (isMainFrame) reply(message.data.orEmpty())
        }
        wv.webViewClient = object : CloudWebClient(WebProfile.APP_PAGE) {
            override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest): WebResourceResponse? =
                if (request.url == Uri.parse(PAGE)) WebResourceResponse("text/html", "utf-8", ctx.assets.open("c3-webapps/measure.html")) else null

            override fun onPageFinished(view: WebView, url: String?) = ready(view)
        }
        wv.loadUrl(PAGE)
        return wv
    }

    /**
     * Once, before the first web app loads in the `webapps` profile: what the web apps had saved in the default profile (localStorage
     * and private files of their origin) is copied over, so moving profile loses nothing. [done] always runs, exactly once.
     */
    fun migrate(context: Context, done: () -> Unit) {
        val ctx = context.applicationContext
        if (!NamedProfiles.supported() || prefs(ctx).getBoolean(MIGRATED, false)) { done(); return }
        var from: WebView? = null
        var to: WebView? = null
        var finished = false
        fun finish(ok: Boolean) {
            if (finished) return
            finished = true
            if (ok) prefs(ctx).edit().putBoolean(MIGRATED, true).apply()
            main.post { from?.destroy(); to?.destroy() }
            done()
        }
        from = hidden(ctx, null, { dump ->
            to = hidden(ctx, NamedProfiles.WEBAPPS, { finish(it == "ok") }) { v -> v.evaluateJavascript("c3import($dump)", null) }
        }) { v -> v.evaluateJavascript("c3export()", null) }
        if (from == null) finish(false) else main.postDelayed({ finish(false) }, MIGRATE_TIMEOUT_MS)
    }

    private fun onReply(ctx: Context, data: String) {
        val reply = runCatching { JSONObject(data) }.getOrNull() ?: return
        error = reply.optString("error")
        reply.optJSONObject("raw")?.let { raw ->
            val previous = prefs(ctx).getString("status", null)?.let { runCatching { JSONObject(it) }.getOrNull() }
            val status = WebAppsModel.status(raw, previous, System.currentTimeMillis())
            // the origin-level figure the platform itself keeps for this profile
            val origins = if (NamedProfiles.supported()) ProfileStore.getInstance().getOrCreateProfile(NamedProfiles.WEBAPPS).webStorage else WebStorage.getInstance()
            origins.getOrigins { map ->
                val usage = map?.values?.filterIsInstance<WebStorage.Origin>()?.firstOrNull { it.origin.startsWith(WebAppPolicy.ORIGIN) }?.usage ?: 0L
                prefs(ctx).edit().putString("status", status.put("origin_bytes", usage).toString()).apply()
                main.removeCallbacksAndMessages(TOKEN)
                queue.removeFirstOrNull()
                next(ctx)
            }
        } ?: fail(ctx, error.ifBlank { "empty answer" })
    }
}
