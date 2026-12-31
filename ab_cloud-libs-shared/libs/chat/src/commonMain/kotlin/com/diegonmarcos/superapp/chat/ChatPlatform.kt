package com.diegonmarcos.superapp.chat

/* The platform seams of the shared chat code: Android's halves are src/main (ChatPlatformAndroid.kt), the browser's src/wasmJsMain. */

/** The host context a hook or a store takes: android.content.Context itself on Android. */
expect abstract class ChatContext

/** An I/O failure the shared code throws and catches: java.io.IOException on Android. */
expect open class ChatIOException(message: String?) : Exception

/** The stop switch of [NtfyWake.Client]: java.util.concurrent.atomic.AtomicBoolean on Android. */
expect class AtomicFlag(initialValue: Boolean)
expect fun AtomicFlag.get(): Boolean
expect fun AtomicFlag.set(newValue: Boolean)

/** The stored chat session (server, token, user id). */
expect class MattermostPrefs(context: ChatContext) {
    var serverUrl: String
    var token: String
    var userId: String
    fun isLoggedIn(): Boolean
    fun clear()
}

/** A live event socket; [start] returns itself, [close] ends the reconnecting. */
interface ChatLiveSocket : AutoCloseable {
    fun start(): ChatLiveSocket
}

/** The Mattermost websocket of this platform ([MattermostLive] on Android). */
expect fun liveSocket(serverUrl: String, token: String, onEvent: (MattermostEvent) -> Unit, onState: (connected: Boolean) -> Unit = {}): ChatLiveSocket

/** 1 s, 2 s, 4 s ... capped at 30 s. */
internal fun liveBackoffMs(attempt: Int): Long = minOf(30_000L, 1_000L shl attempt.coerceIn(0, 5))

/**
 * This device's end-to-end key store. Android holds it under an Android Keystore key; the browser has none, so [unsupported] carries the
 * line to show and nothing is encrypted or decrypted there.
 */
expect class E2eKeyStore(context: ChatContext) {
    /** null when this platform holds device keys. */
    val unsupported: String?
}

/** One REST exchange: the whole body (the error body on a refusal) and the `Token` response header of a login. */
internal class RestReply(val code: Int, val body: ByteArray, val token: String?)

internal expect fun restExchange(method: String, url: String, headers: List<Pair<String, String>>, body: ByteArray?): RestReply
internal expect fun plainFeedExchange(method: String, url: String, headers: Map<String, String>, body: ByteArray?, contentType: String?, readTimeoutMs: Int): FeedReply
internal expect fun openPlainStream(url: String, headers: Map<String, String>, onLine: (String) -> Unit)
/** False where a blocking stream loop cannot run (the browser). */
internal expect val canHoldStream: Boolean
internal expect fun sleepMs(ms: Long)
/** application/x-www-form-urlencoded, UTF-8 (java.net.URLEncoder's rules). */
internal expect fun formEncode(value: String): String
