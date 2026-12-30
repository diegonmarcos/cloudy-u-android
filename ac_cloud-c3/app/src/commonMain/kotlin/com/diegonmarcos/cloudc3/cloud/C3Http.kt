package com.diegonmarcos.cloudc3.cloud

/**
 * #2207 stage B: the one HTTP GET the shared pages make to servers that are not the c3 API (GitHub, GHCR, git-proxy-api): its engine is the platform's, found through
 * [platformHttp] (Android: HttpURLConnection, C3HttpAndroid.kt; the wasm page: fetch, WasmHttp.kt). Never throws: an unreachable server is code -1 with the
 * exception's class as the body, as the Android client always answered.
 */
/** One answer: the HTTP code (-1 = unreachable), the body, the response headers (lower-cased names). */
data class C3Reply(val code: Int, val body: String, val headers: Map<String, String>)

interface C3HttpEngine {
    suspend fun get(url: String, bearer: String?, accept: String?, ifNoneMatch: String?): C3Reply
}

/** The engine of this target (Android: C3HttpAndroid.kt; the browser: src/wasmJsMain). */
expect fun platformHttp(): C3HttpEngine

object C3Http {
    private val engine: C3HttpEngine by lazy { platformHttp() }
    suspend fun get(url: String, bearer: String? = null, accept: String? = null, ifNoneMatch: String? = null): C3Reply = engine.get(url, bearer, accept, ifNoneMatch)
}
