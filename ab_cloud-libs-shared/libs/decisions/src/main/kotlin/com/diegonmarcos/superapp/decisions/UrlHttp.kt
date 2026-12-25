package com.diegonmarcos.superapp.decisions

import java.net.HttpURLConnection
import java.net.URL

/** The JVM / Android transport of [Decisions]; the protocol is src/commonMain (#2350: it compiles for Kotlin/Wasm too). */
object UrlHttp : Http {
    override fun send(url: String, token: String?, body: String?, timeoutMs: Int): Http.Response =
        sendWith(url, token, body, timeoutMs, emptyMap())

    override fun sendWith(url: String, token: String?, body: String?, timeoutMs: Int, headers: Map<String, String>): Http.Response {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = timeoutMs
            c.readTimeout = timeoutMs
            c.setRequestProperty("Accept", "application/json")
            for ((k, v) in headers) c.setRequestProperty(k, v)
            if (token != null) c.setRequestProperty("Authorization", "Bearer $token")
            if (body != null) {
                c.requestMethod = "POST"
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val code = c.responseCode
            val text = (if (code in 200..299) c.inputStream else c.errorStream)?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
            return Http.Response(code, text)
        } finally {
            c.disconnect()
        }
    }
}
