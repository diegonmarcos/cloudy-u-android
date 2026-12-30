package com.diegonmarcos.cloudwebserver

import com.diegonmarcos.cloudwebserver.json.JSONArray
import com.diegonmarcos.cloudwebserver.json.JSONObject
import com.diegonmarcos.cloudwebserver.json.parseJson
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLDecoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

actual fun apiCall(method: String, path: String, body: String?, origin: String): Api.Reply = try {
    val c = URL(origin + path).openConnection() as HttpURLConnection
    try {
        c.requestMethod = method
        c.connectTimeout = 3000
        // #2156 the exposure route connects to every address of the phone and, on POST, waits for the rebind to show
        c.readTimeout = if (path == Api.EXPOSURE) 25000 else 8000
        c.useCaches = false
        c.setRequestProperty("cache-control", "no-store")
        if (body != null) {
            c.doOutput = true
            c.setRequestProperty("content-type", "application/json")
            c.setRequestProperty("x-c3-write", "1")
            c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        }
        val code = c.responseCode
        val text = (if (code in 200..299) c.inputStream else c.errorStream)?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
        val parsed = runCatching { parseJson(text) }.getOrNull()
        when {
            code !in 200..299 -> Api.Reply.Err((parsed as? JSONObject)?.optString("error")?.takeIf { it.isNotBlank() } ?: "$code $path")
            parsed is JSONObject || parsed is JSONArray -> Api.Reply.Ok(parsed)
            else -> Api.Reply.Err("$path answered no JSON")
        }
    } finally {
        c.disconnect()
    }
} catch (e: Exception) {
    Api.Reply.Err(
        if (e is java.net.ConnectException) "the server is not answering on 127.0.0.1:${device.port} (${e.message ?: "refused"})"
        else e.message ?: e.javaClass.simpleName,
    )
}

actual val ioDispatcher: CoroutineDispatcher get() = Dispatchers.IO

actual fun resolveUrl(base: String, href: String): String = runCatching { URI(base).resolve(href.trim()).toString() }.getOrDefault(href)

actual fun parseUri(url: String): UriParts? = runCatching { URI(url) }.getOrNull()?.let { UriParts(it.scheme, it.userInfo, it.host, it.port, it.path, it.query, it.fragment) }

actual fun buildUri(parts: UriParts): String? =
    runCatching { URI(parts.scheme, parts.userInfo, parts.host, parts.port, parts.path, parts.query, parts.fragment).toString() }.getOrNull()

actual fun urlDecode(text: String): String = URLDecoder.decode(text, "UTF-8")

actual fun formatTime(pattern: String, ms: Long): String = SimpleDateFormat(pattern, Locale.US).format(Date(ms))

actual fun nowMs(): Long = System.currentTimeMillis()
