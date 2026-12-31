package com.diegonmarcos.cloudc3.pages

import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal actual fun isoCountryCodes(): List<String> = Locale.getISOCountries().toList()

internal actual fun englishCountryName(code: String): String = Locale("", code).getDisplayCountry(Locale.ENGLISH)

internal actual suspend fun analyticsPost(url: String, headers: Map<String, String>, body: String): McpReply = withContext(Dispatchers.IO) {
    val c = (URL(url).openConnection() as HttpURLConnection).apply {
        requestMethod = "POST"; doOutput = true; connectTimeout = 6_000; readTimeout = 30_000; instanceFollowRedirects = false
        headers.forEach { (name, value) -> setRequestProperty(name, value) }
    }
    try {
        c.outputStream.use { it.write(body.toByteArray()) }
        val code = c.responseCode
        val answer = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
        McpReply(code, answer, c.getHeaderField("Mcp-Session-Id") ?: c.getHeaderField("mcp-session-id"))
    } finally { c.disconnect() }
}
