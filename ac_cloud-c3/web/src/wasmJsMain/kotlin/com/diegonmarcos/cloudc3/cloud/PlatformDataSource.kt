package com.diegonmarcos.cloudc3.cloud

import kotlinx.coroutines.await
import kotlin.js.JsString
import kotlin.js.Promise

@JsFun("(url) => fetch(url, { credentials: 'include' }).then(r => r.ok ? r.text() : Promise.reject(new Error('HTTP ' + r.status + ' ' + url)))")
private external fun fetchText(url: String): Promise<JsString>

/**
 * #2203 the wasm source of [C3Data]: each document is read from the declared fleet route (the C3 API base in
 * build.json::ui.c3_ops, path per document) before the first frame, then served to the shared models synchronously.
 */
object WasmC3Data : C3DataSource {
    /** The route each document comes from: the same paths the Android app asks (ContainersSource.refresh). */
    private val routes = mapOf(C3Doc.CONTAINERS_DECLARED to "/configs/containers")
    private val loaded = HashMap<C3Doc, String>()

    suspend fun preload(base: String) {
        for ((doc, path) in routes) loaded[doc] = fetchText(base.trimEnd('/') + path).await<JsString>().toString()
    }

    override fun document(doc: C3Doc): String = loaded[doc] ?: error("$doc was not preloaded from its declared route")
}

fun platformDataSource(): C3DataSource = WasmC3Data
