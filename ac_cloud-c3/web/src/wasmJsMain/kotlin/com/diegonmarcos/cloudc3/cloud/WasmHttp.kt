package com.diegonmarcos.cloudc3.cloud

import kotlinx.coroutines.await
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.js.JsString
import kotlin.js.Promise

@JsFun("(url, bearer, accept, etag) => { const h = {}; if (etag) h['If-None-Match'] = etag; if (bearer) h['Authorization'] = 'Bearer ' + bearer; if (accept) h['Accept'] = accept; return fetch(url, { headers: h }).then(r => r.text().then(t => { const hs = {}; r.headers.forEach((v, k) => { hs[k] = v; }); return JSON.stringify({ code: r.status, body: t, headers: hs }); })).catch(e => JSON.stringify({ code: -1, body: String(e && e.name ? e.name : e), headers: {} })); }")
private external fun fetchReply(url: String, bearer: String, accept: String, etag: String): Promise<JsString>

/** #2207 the wasm engine of [C3Http]: fetch; an unreachable or blocked request is code -1 with the error name as the body, like the Android client. */
fun platformHttp(): C3HttpEngine = object : C3HttpEngine {
    override suspend fun get(url: String, bearer: String?, accept: String?, ifNoneMatch: String?): C3Reply {
        val j = Json.parseToJsonElement(fetchReply(url, bearer.orEmpty(), accept.orEmpty(), ifNoneMatch.orEmpty()).await<JsString>().toString()).jsonObject
        val hs = (j["headers"] as? JsonObject).orEmpty().mapValues { it.value.jsonPrimitive.content }
        return C3Reply(j.getValue("code").jsonPrimitive.content.toInt(), j.getValue("body").jsonPrimitive.content, hs)
    }
}
