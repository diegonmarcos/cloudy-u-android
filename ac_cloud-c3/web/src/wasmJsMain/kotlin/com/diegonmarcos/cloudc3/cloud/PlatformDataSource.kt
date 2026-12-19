package com.diegonmarcos.cloudc3.cloud

import com.diegonmarcos.cloudc3.web.generated.Res
import kotlinx.coroutines.await
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.js.JsString
import kotlin.js.Promise

@JsFun("(url) => fetch(url, { credentials: 'include' }).then(r => r.ok ? r.text() : Promise.reject(new Error('HTTP ' + r.status + ' ' + url)))")
private external fun fetchText(url: String): Promise<JsString>

/**
 * #2207 the wasm source of [C3Data]: every document the shared pages read by name ([C3Doc]) comes from the bundle the page's build wrote (c3-docs.json,
 * web/build.gradle.kts genDocs: the same build.json parts and data files app/build.gradle bakes into BuildConfig, so the two targets read the same text), preloaded
 * before the first frame. [refreshContainers] then replaces the baked containers document with the live one from the declared fleet route, as the Android app does.
 */
object WasmC3Data : C3DataSource {
    private val loaded = HashMap<String, String>()

    suspend fun preload() {
        val all = Json.parseToJsonElement(Res.readBytes("files/c3-docs.json").decodeToString()).jsonObject
        for ((k, v) in all) loaded[k] = v.jsonPrimitive.content
    }

    /** The live containers document (c3-infra-api GET /configs/containers over [base], build.json::ui.c3_ops.base_url); a failure keeps the baked one. */
    suspend fun refreshContainers(base: String) {
        runCatching { fetchText(base.trimEnd('/') + "/configs/containers").await<JsString>().toString() }
            .onSuccess { loaded[C3Doc.CONTAINERS_DECLARED.name] = it }
    }

    override fun document(doc: C3Doc): String = loaded[doc.name] ?: error("$doc was not preloaded from the page's document bundle")
}

fun platformDataSource(): C3DataSource = WasmC3Data
