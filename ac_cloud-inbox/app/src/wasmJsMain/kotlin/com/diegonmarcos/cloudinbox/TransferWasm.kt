@file:OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)

package com.diegonmarcos.cloudinbox

import kotlin.io.encoding.Base64
import kotlin.js.Promise
import kotlinx.coroutines.await

@JsFun(
    "(u, t, b, c) => { const o = {headers: {Authorization: 'Bearer ' + t}, credentials: 'omit'};" +
        " if (b !== null) { o.method = 'POST'; o.headers['Content-Type'] = c; o.body = Uint8Array.from(atob(b), x => x.charCodeAt(0)); }" +
        " return fetch(u, o).then(r => r.ok ? r.arrayBuffer().then(a => { const d = new Uint8Array(a); let s = '';" +
        " for (let i = 0; i < d.length; i++) s += String.fromCharCode(d[i]); return '+' + btoa(s); }) : '').catch(() => ''); }",
)
private external fun jsTransfer(url: String, token: String, body: String?, contentType: String): Promise<JsString>

internal actual suspend fun transfer(url: String, token: String, body: ByteArray?, contentType: String): ByteArray? {
    val reply = jsTransfer(url, token, body?.let { Base64.encode(it) }, contentType).await<JsString>().toString()
    return if (reply.isEmpty()) null else Base64.decode(reply.drop(1))
}
