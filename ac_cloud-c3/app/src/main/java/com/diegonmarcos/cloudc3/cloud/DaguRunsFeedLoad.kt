package com.diegonmarcos.cloudc3.cloud

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** #2207 stage B: the Android half of [DaguRunsFeed] (HttpURLConnection). The run type and its parser are in DaguRunsFeed.kt, shared with the wasm page. */
object DaguRunsFeedLoad {
    suspend fun recentRuns(serverUrl: String, token: String, limit: Int): List<DaguRunsFeed.Run> =
        withContext(Dispatchers.IO) {
            val base = serverUrl.trimEnd('/')
            val conn = (URL("$base/api/v1/dag-runs?limit=$limit")
                .openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 15_000
                readTimeout = 15_000
                setRequestProperty("Accept", "application/json")
                if (token.isNotBlank()) setRequestProperty("Authorization", "Bearer $token")
            }
            try {
                val code = conn.responseCode
                if (code !in 200..299) {
                    val err = conn.errorStream?.bufferedReader()?.readText().orEmpty()
                    throw IOException("GET /api/v1/dag-runs failed: HTTP $code · $err")
                }
                val body = conn.inputStream.bufferedReader().readText()
                DaguRunsFeed.parseRuns(body)
            } finally { conn.disconnect() }
        }
}
