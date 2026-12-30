package com.diegonmarcos.cloudnews

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import android.webkit.WebView
import android.webkit.WebViewClient
import com.diegonmarcos.cloudlib.web.CloudWeb
import com.diegonmarcos.cloudlib.web.CloudWebClient
import com.diegonmarcos.cloudlib.web.WebProfile
import com.diegonmarcos.superapp.core.Telemetry
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** The retired page's localStorage, open for reading. */
interface PageStore {
    suspend fun get(key: String): String?
    fun close()
}

/**
 * #2490 the reader's choices. The page that came before the Compose tabs kept them in its WebView's localStorage; they are copied
 * under the same keys into this app's own store before the first read, once. A copy that could not run leaves the flag unset, so
 * the next start tries again. Remove the copy only in a later ticket, once telemetry shows no device still needs it.
 */
class ChoiceStore(
    private val prefs: SharedPreferences,
    private val openPage: suspend () -> PageStore?,
    private val report: (Int) -> Unit = {},
) : PageKeys {
    private val copying = Mutex()
    private var tried = false
    private val native = object : PageKeys {
        override suspend fun stored(key: String): String? = prefs.getString(key, null)
        override suspend fun store(key: String, value: String) { prefs.edit().putString(key, value).apply() }
    }

    override suspend fun stored(key: String): String? {
        copyOnce()
        return native.stored(key)
    }

    override suspend fun store(key: String, value: String) {
        copyOnce()
        native.store(key, value)
    }

    private suspend fun copyOnce() = copying.withLock {
        if (tried || prefs.getBoolean(COPIED, false)) return@withLock
        tried = true
        val page = openPage() ?: return@withLock
        try {
            var copied = 0
            PageStorage.copy({ key -> page.get(key)?.also { copied++ } }, native)
            prefs.edit().putBoolean(COPIED, true).apply()
            report(copied)
        } finally {
            page.close()
        }
    }

    companion object {
        const val STORE = "news_page"
        const val COPIED = "copied_from_page"
    }
}

private const val MIGRATION_PAGE = "file:///android_asset/migrate.html"
private const val LOAD_TIMEOUT_MS = 10_000L

/** A WebView that is never attached to a window, on the one empty page of the retired page's storage origin. null: it did not load. */
suspend fun openMigrationPage(context: Context): PageStore? = withContext(Dispatchers.Main) {
    var web: WebView? = null
    val loaded = runCatching {
        val view = CloudWeb.create(context, WebProfile.APP_PAGE)
        web = view
        val done = CompletableDeferred<Unit>()
        view.webViewClient = object : CloudWebClient(WebProfile.APP_PAGE) {
            override fun onPageFinished(view: WebView, url: String?) { done.complete(Unit) }
        }
        view.loadUrl(MIGRATION_PAGE)
        withTimeoutOrNull(LOAD_TIMEOUT_MS) { done.await() } != null
    }.onFailure { Log.w("NewsMigration", "the page store did not open: ${it.message}") }.getOrDefault(false)
    val view = web
    if (!loaded || view == null) {
        view?.destroy()
        return@withContext null
    }
    object : PageStore {
        override suspend fun get(key: String): String? = withContext(Dispatchers.Main) {
            suspendCoroutine { done ->
                view.evaluateJavascript("localStorage.getItem(${org.json.JSONObject.quote(key)})") { v ->
                    done.resume(org.json.JSONTokener(v ?: "null").nextValue() as? String)
                }
            }
        }

        override fun close() { view.destroy() }
    }
}

/** One event per device, when its copy ran: what says whether any device still needs the copy. */
fun reportMigration(context: Context, copied: Int) =
    Telemetry.post(context, "log", "news_page_migrated", "page choices copied: $copied", mapOf("copied" to copied.toString()))
