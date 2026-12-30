@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package com.diegonmarcos.cloudnav.maps

import kotlinx.coroutines.await
import kotlin.js.JsString
import kotlin.js.Promise

// The browser's side of PlaceGateway: fetch and localStorage. The declared providers are public HTTPS APIs that allow any
// origin, so no cookie is sent; a browser sets its own User-Agent.

/** The body of a 2xx answer, else null. */
@JsFun(
    """(url, body) => fetch(url, body === null ? { credentials: 'omit' } :
      { method: 'POST', credentials: 'omit', headers: { 'Content-Type': 'application/x-www-form-urlencoded' }, body: body })
      .then(r => r.ok ? r.text() : null).catch(() => null)""",
)
private external fun jsAsk(url: String, body: String?): Promise<JsString?>

@JsFun("(k) => { try { return window.localStorage.getItem(k); } catch (e) { return null; } }")
private external fun jsRead(key: String): String?

/** A full or refused storage keeps nothing; the next search asks again. */
@JsFun("(k, v) => { try { window.localStorage.setItem(k, v); } catch (e) {} }")
private external fun jsWrite(key: String, value: String)

@JsFun("() => Date.now()")
private external fun jsNow(): Double

class BrowserPlaceHttp : PlaceHttp {
    override suspend fun get(url: String): String? = jsAsk(url, null).await<JsString?>()?.toString()

    override suspend fun postForm(url: String, body: String): String? = jsAsk(url, body).await<JsString?>()?.toString()
}

/** localStorage under `<name>/<key>`. */
class BrowserStore(private val name: String) : SettingsStore {
    override fun get(key: String): String? = jsRead("$name/$key")
    override fun put(key: String, value: String) = jsWrite("$name/$key", value)
}

fun browserSearchCache(): SearchCache = StoredSearchCache(BrowserStore("cloud-nav-places")) { jsNow().toLong() }
