package com.diegonmarcos.superapp.cgc

import java.net.HttpURLConnection
import java.net.URL

/** The real POST (HttpURLConnection, 30 s timeouts). Call it off the main thread. */
class UrlConnectionHttp : HttpPort {
    override fun post(url: String, headers: Map<String, String>, body: String): HttpReply {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"
            c.connectTimeout = 30_000
            c.readTimeout = 60_000
            c.doOutput = true
            headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
            c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = c.responseCode
            val stream = if (code in 200..299) c.inputStream else c.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            return HttpReply(code, text)
        } finally {
            c.disconnect()
        }
    }
}
