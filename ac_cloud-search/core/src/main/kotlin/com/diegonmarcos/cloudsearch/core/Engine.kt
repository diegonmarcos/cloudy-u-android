package com.diegonmarcos.cloudsearch.core

import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest

/**
 * HttpURLConnection over Android's own resolver, so every lookup goes through the SuperApp's DNS
 * menu (#741: no resolver, DoH client or pinned DNS server of this app's own).
 */
class UrlHttp(private val userAgent: String) : Http {
    override fun get(url: String, headers: Map<String, String>, timeoutMs: Int): Http.Response = call(url, "GET", headers, null, timeoutMs)
    override fun post(url: String, headers: Map<String, String>, body: String, timeoutMs: Int): Http.Response = call(url, "POST", headers, body, timeoutMs)

    private fun call(url: String, method: String, headers: Map<String, String>, body: String?, timeoutMs: Int): Http.Response {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.requestMethod = method
            c.connectTimeout = timeoutMs
            c.readTimeout = timeoutMs
            c.setRequestProperty("User-Agent", userAgent)
            c.setRequestProperty("Accept", "application/json, application/rss+xml, text/xml;q=0.9, */*;q=0.5")
            headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
            if (body != null) {
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val code = c.responseCode
            val stream = if (code in 200..299) c.inputStream else c.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            val hs = c.headerFields.entries.filter { it.key != null }.associate { it.key!!.lowercase() to it.value.firstOrNull().orEmpty() }
            return Http.Response(code, text, hs)
        } finally {
            c.disconnect()
        }
    }
}

/** Raw responses on disk, keyed by what was asked: the offline last-results view and the TTL both read it. */
class Cache(private val dir: File) {
    data class Entry(val body: String, val at: Long)

    fun put(key: String, body: String, at: Long) {
        dir.mkdirs()
        File(dir, name(key)).writeText(JSONObject().put("at", at).put("body", body).toString())
    }

    fun get(key: String): Entry? = runCatching {
        val o = JSONObject(File(dir, name(key)).readText())
        Entry(o.getString("body"), o.getLong("at"))
    }.getOrNull()

    private fun name(key: String): String =
        MessageDigest.getInstance("SHA-256").digest(key.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) } + ".json"
}

/** Templates.enc on the JVM (the browser's half is PlatformWasm.kt). */
internal fun urlEncode(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
