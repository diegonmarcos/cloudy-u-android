package com.diegonmarcos.superapp.chat

import com.diegonmarcos.superapp.chat.e2e.DeviceKeyStore
import com.diegonmarcos.superapp.chat.e2e.KeystoreDeviceKeyStore
import java.net.HttpURLConnection
import java.net.URL

actual typealias ChatContext = android.content.Context

actual typealias ChatIOException = java.io.IOException

actual typealias AtomicFlag = java.util.concurrent.atomic.AtomicBoolean
actual fun AtomicFlag.get(): Boolean = get()
actual fun AtomicFlag.set(newValue: Boolean) { set(newValue) }

actual fun liveSocket(serverUrl: String, token: String, onEvent: (MattermostEvent) -> Unit, onState: (connected: Boolean) -> Unit): ChatLiveSocket =
    MattermostLive(serverUrl, token, onEvent, onState)

actual class E2eKeyStore actual constructor(private val context: ChatContext) {
    actual val unsupported: String? = null
    fun open(): DeviceKeyStore = KeystoreDeviceKeyStore(context)
}

internal actual fun restExchange(method: String, url: String, headers: List<Pair<String, String>>, body: ByteArray?): RestReply {
    val conn = URL(url).openConnection() as HttpURLConnection
    try {
        conn.requestMethod = method
        conn.connectTimeout = 15_000
        conn.readTimeout = 15_000
        headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
        if (body != null) {
            conn.doOutput = true
            conn.outputStream.use { it.write(body) }
        }
        val code = conn.responseCode
        val bytes = (if (code in 200..299) conn.inputStream else conn.errorStream)?.use { it.readBytes() } ?: ByteArray(0)
        return RestReply(code, bytes, conn.getHeaderField("Token"))
    } finally { conn.disconnect() }
}

/** #2103 redirects off: HttpURLConnection follows them by default and would read a sign-in page. */
internal actual fun plainFeedExchange(method: String, url: String, headers: Map<String, String>, body: ByteArray?, contentType: String?, readTimeoutMs: Int): FeedReply {
    val c = URL(url).openConnection() as HttpURLConnection
    try {
        c.instanceFollowRedirects = false
        c.requestMethod = method; c.connectTimeout = 8_000; c.readTimeout = readTimeoutMs
        headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
        if (body != null) {
            c.doOutput = true; c.setFixedLengthStreamingMode(body.size)
            if (contentType != null) c.setRequestProperty("Content-Type", contentType)
            c.outputStream.use { it.write(body) }
        }
        val code = c.responseCode
        val bytes = (if (code in 200..299) c.inputStream else c.errorStream)?.use { it.readBytes() } ?: ByteArray(0)
        return FeedReply(code, bytes, c.getHeaderField("Location").orEmpty())
    } finally { c.disconnect() }
}

internal actual fun openPlainStream(url: String, headers: Map<String, String>, onLine: (String) -> Unit) {
    val c = URL(url).openConnection() as HttpURLConnection
    try {
        c.instanceFollowRedirects = false; c.connectTimeout = 10_000; c.readTimeout = NtfyWake.READ_TIMEOUT_MS
        headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
        val code = c.responseCode
        if (code != 200) throw ChatIOException("wake stream HTTP $code")
        c.inputStream.bufferedReader(Charsets.UTF_8).useLines { lines -> lines.forEach(onLine) }
    } finally { c.disconnect() }
}

internal actual val canHoldStream: Boolean = true

internal actual fun sleepMs(ms: Long) = Thread.sleep(ms)

internal actual fun formEncode(value: String): String = java.net.URLEncoder.encode(value, "UTF-8")
