package com.diegonmarcos.cloudc3.cloud

import com.diegonmarcos.cloudc3.pages.StoresNet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/** #2207 stage B: the Android engine of [C3Http], moved unchanged out of StoresNet.get (same timeouts, same user agent). */
fun platformHttp(): C3HttpEngine = object : C3HttpEngine {
    override suspend fun get(url: String, bearer: String?, accept: String?): StoresNet.Reply = withContext(Dispatchers.IO) {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 6_000; c.readTimeout = 8_000
            c.setRequestProperty("User-Agent", "Cloud-C3")
            if (bearer != null) c.setRequestProperty("Authorization", "Bearer $bearer")
            if (accept != null) c.setRequestProperty("Accept", accept)
            val code = c.responseCode
            val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
            StoresNet.Reply(code, text, c.headerFields.entries.filter { it.key != null }.associate { it.key!!.lowercase() to it.value.firstOrNull().orEmpty() })
        } catch (t: Throwable) {
            StoresNet.Reply(-1, t.javaClass.simpleName, emptyMap())
        } finally { c.disconnect() }
    }
}
