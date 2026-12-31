@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package com.diegonmarcos.superapp.chat

import com.diegonmarcos.superapp.chat.json.JSONObject
import com.diegonmarcos.superapp.chat.json.put

actual abstract class ChatContext

actual open class ChatIOException actual constructor(message: String?) : Exception(message)

actual class AtomicFlag actual constructor(initialValue: Boolean) { internal var value = initialValue }
actual fun AtomicFlag.get(): Boolean = value
actual fun AtomicFlag.set(newValue: Boolean) { value = newValue }

/** The browser keeps the session in memory only: a token is never written to page storage. */
actual class MattermostPrefs actual constructor(context: ChatContext) {
    actual var serverUrl: String = ""
    actual var token: String = ""
    actual var userId: String = ""
    actual fun isLoggedIn(): Boolean = token.isNotBlank() && userId.isNotBlank()
    actual fun clear() { serverUrl = ""; token = ""; userId = "" }
}

actual class E2eKeyStore actual constructor(context: ChatContext) {
    actual val unsupported: String? = "End-to-end encrypted chats open on the phone only: a browser holds no device key"
}

private external interface XhrReply : JsAny {
    val code: Int
    val text: String
    val token: String?
    val url: String
}

/** A synchronous XMLHttpRequest (the shared client's calls block). Bytes travel as one char per byte, both ways. */
private fun xhr(method: String, url: String, headers: String, body: String?): XhrReply = js("""{
    const x = new XMLHttpRequest();
    x.open(method, url, false);
    x.overrideMimeType('text/plain; charset=x-user-defined');
    for (const line of headers.split('\n')) { const i = line.indexOf(':'); if (i > 0) x.setRequestHeader(line.slice(0, i), line.slice(i + 2)); }
    try { x.send(body === null ? null : Uint8Array.from(body, c => c.charCodeAt(0))); } catch (e) { return { code: 0, text: '', token: null, url: url }; }
    return { code: x.status, text: x.responseText, token: x.getResponseHeader('Token'), url: x.responseURL };
}""")

private fun send(method: String, url: String, headers: List<Pair<String, String>>, body: ByteArray?): XhrReply {
    val r = xhr(method, url, headers.joinToString("\n") { "${it.first}: ${it.second}" }, body?.let { b -> CharArray(b.size) { (b[it].toInt() and 0xff).toChar() }.concatToString() })
    if (r.code == 0) throw ChatIOException("The server did not answer")
    return r
}

private fun XhrReply.bytes(): ByteArray = text.let { t -> ByteArray(t.length) { (t[it].code and 0xff).toByte() } }

internal actual fun restExchange(method: String, url: String, headers: List<Pair<String, String>>, body: ByteArray?): RestReply {
    val r = send(method, url, headers, body)
    return RestReply(r.code, r.bytes(), r.token)
}

/** A browser follows a redirect by itself; a reply from another address is reported as the redirect it was, never read as the feed. */
internal actual fun plainFeedExchange(method: String, url: String, headers: Map<String, String>, body: ByteArray?, contentType: String?, readTimeoutMs: Int): FeedReply {
    val all = headers.toList() + listOfNotNull(contentType?.takeIf { body != null }?.let { "Content-Type" to it })
    val r = send(method, url, all, body)
    return if (moved(url, r.url)) FeedReply(302, ByteArray(0), r.url) else FeedReply(r.code, r.bytes(), "")
}

private fun moved(asked: String, answered: String): Boolean = js("answered !== '' && new URL(asked, location.href).href !== answered")

internal actual fun openPlainStream(url: String, headers: Map<String, String>, onLine: (String) -> Unit): Unit =
    throw ChatIOException("The wake stream is phone only")

internal actual val canHoldStream: Boolean = false

internal actual fun sleepMs(ms: Long): Unit = throw UnsupportedOperationException("A browser cannot block")

internal actual fun formEncode(value: String): String = buildString {
    for (b in value.encodeToByteArray()) {
        val c = (b.toInt() and 0xff).toChar()
        when {
            c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c in ".-*_" -> append(c)
            c == ' ' -> append('+')
            else -> append('%').append((b.toInt() and 0xff).toString(16).uppercase().padStart(2, '0'))
        }
    }
}

private fun socket(url: String, auth: String, onOpen: () -> Unit, onText: (String) -> Unit, onDown: () -> Unit): JsAny = js("""{
    const s = new WebSocket(url);
    s.onopen = () => { s.send(auth); onOpen(); };
    s.onmessage = e => { if (typeof e.data === 'string') onText(e.data); };
    s.onclose = () => onDown();
    return s;
}""")

private fun closeSocket(s: JsAny): Unit = js("s.close(1000)")

private fun later(ms: Int, run: () -> Unit): Unit = js("{ setTimeout(run, ms); }")

/** A browser cannot set the Authorization header on a websocket: it sends Mattermost's `authentication_challenge` frame instead. */
private class BrowserLive(
    private val serverUrl: String, private val token: String,
    private val onEvent: (MattermostEvent) -> Unit, private val onState: (Boolean) -> Unit,
) : ChatLiveSocket {
    private var closed = false
    private var current: JsAny? = null
    private var attempt = 0

    override fun start(): ChatLiveSocket { connect(); return this }

    private fun connect() {
        if (closed) return
        val auth = JSONObject().put("seq", 1).put("action", "authentication_challenge").put("data", JSONObject().put("token", token)).toString()
        current = socket(MattermostJson.websocketUrl(serverUrl), auth,
            { attempt = 0; onState(true) },
            { MattermostJson.event(it)?.let(onEvent) },
            { onState(false); if (!closed) later(liveBackoffMs(attempt++).toInt()) { connect() } })
    }

    override fun close() { closed = true; current?.let { closeSocket(it) }; current = null }
}

actual fun liveSocket(serverUrl: String, token: String, onEvent: (MattermostEvent) -> Unit, onState: (connected: Boolean) -> Unit): ChatLiveSocket =
    BrowserLive(serverUrl, token, onEvent, onState)
