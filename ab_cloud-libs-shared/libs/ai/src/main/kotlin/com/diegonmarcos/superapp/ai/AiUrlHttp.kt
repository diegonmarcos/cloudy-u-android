package com.diegonmarcos.superapp.ai

import java.net.HttpURLConnection
import java.net.URL

/** HttpURLConnection, streaming (so it goes through Android's resolver, the fleet DNS menu applies). */
actual object AiUrlHttp : AiHttp {
    override val streams: Boolean get() = true

    override fun get(url: String, headers: Map<String, String>, timeoutMs: Int): AiHttp.Response {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = timeoutMs; c.readTimeout = timeoutMs
            headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
            val code = c.responseCode
            return AiHttp.Response(code, (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty())
        } finally { c.disconnect() }
    }

    override fun post(url: String, headers: Map<String, String>, body: String, timeoutMs: Int, onChunk: ((String) -> Unit)?): AiHttp.Response {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"; c.doOutput = true
            c.connectTimeout = timeoutMs; c.readTimeout = timeoutMs
            headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
            c.outputStream.use { it.write(body.toByteArray()) }
            val code = c.responseCode
            if (code in 200..299 && onChunk != null) {
                c.inputStream.bufferedReader().use { r ->
                    val buf = CharArray(2048)
                    while (true) {
                        val n = r.read(buf)
                        if (n < 0) break
                        if (n > 0) onChunk(String(buf, 0, n))
                    }
                }
                return AiHttp.Response(code, "")
            }
            return AiHttp.Response(code, (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty())
        } finally { c.disconnect() }
    }
}
