package com.diegonmarcos.capitalfinterm

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * The real GET: HttpURLConnection, so names are resolved by Android's own resolver (the SuperApp's Configs > Mesh > DNS choice applies,
 * no resolver of our own), https only, bounded size and time. It carries no credential and logs nothing.
 */
class UrlHttp(
    private val connectMs: Int = 10_000,
    private val readMs: Int = 25_000,
    private val maxBytes: Int = 4_000_000,
    /** Hosts allowed over plain http: the private mesh names (WireGuard encrypts the hop), taken from the baked fleet declaration. */
    private val cleartextHosts: Set<String> = emptySet(),
) : Http {
    override suspend fun get(url: String): String = call("GET", url)

    override suspend fun post(url: String): String = call("POST", url)

    override suspend fun send(url: String, headers: Map<String, String>, body: String?): String = call(if (body == null) "GET" else "POST", url, headers, body)

    private fun call(method: String, url: String, headers: Map<String, String> = emptyMap(), body: String? = null): String {
        val u = URL(url)
        val plain = u.protocol == "http" && u.host in cleartextHosts
        if (u.protocol != "https" && !plain) throw IOException("https only")
        val c = u.openConnection() as HttpURLConnection
        try {
            c.connectTimeout = connectMs
            c.readTimeout = readMs
            c.requestMethod = method
            c.instanceFollowRedirects = false
            c.setRequestProperty("User-Agent", AGENT)
            c.setRequestProperty("Accept", "application/json, text/csv, application/xml, */*")
            headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
            if (method == "POST") {
                c.doOutput = true
                c.outputStream.use { it.write((body ?: "").toByteArray(Charsets.UTF_8)) }
            }
            val code = c.responseCode
            if (code !in 200..299) throw IOException("HTTP $code")
            c.inputStream.use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    if (out.size() > maxBytes) throw IOException("answer too large")
                }
                return out.toString("UTF-8")
            }
        } finally {
            c.disconnect()
        }
    }

    companion object {
        const val AGENT = FIN_AGENT
    }
}
