package com.diegonmarcos.cloudc3.cloud

import com.diegonmarcos.cloudc3.pages.StoresNet

/**
 * #2207 stage B: the one HTTP GET the shared pages make to servers that are not the c3 API (GitHub, GHCR, git-proxy-api): its engine is the platform's, found through
 * [platformHttp] (Android: HttpURLConnection, C3HttpAndroid.kt; the wasm page: fetch, WasmHttp.kt). Never throws: an unreachable server is code -1 with the
 * exception's class as the body, as the Android client always answered.
 */
interface C3HttpEngine {
    suspend fun get(url: String, bearer: String?, accept: String?): StoresNet.Reply
}

object C3Http {
    private val engine: C3HttpEngine by lazy { platformHttp() }
    suspend fun get(url: String, bearer: String? = null, accept: String? = null): StoresNet.Reply = engine.get(url, bearer, accept)
}
