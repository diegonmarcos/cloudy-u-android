package com.diegonmarcos.cloudc3.pages

import android.content.Context
import android.util.Log
import com.diegonmarcos.cloudc3.cloud.NtfyCatalog
import com.diegonmarcos.superapp.ops.dagu.DaguPrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * The phone half of the channel reader: the HTTP transport of [AlertsFeed.sync] (mesh legs without a credential, then the public route with
 * the fleet bearer; Retry-After handed back on a 429) and the two files the reader keeps in the app's private storage: the post cache
 * and the catalogue (the last live answer of GET /alerts/channels, which is where the topics come from). Diagnose with: adb logcat -s C3Alerts
 */
class AlertsFeedClient(private val ctx: Context) {
    private val postsFile get() = File(ctx.filesDir, "c3_alerts_posts.json")
    private val catalogueFile get() = File(ctx.filesDir, "c3_alerts_catalogue.json")

    fun legs(bearer: String): List<AlertsFeed.Leg> =
        NtfyCatalog.meshUrls().map { AlertsFeed.Leg("mesh ${it.substringAfter("://")}", it, false) } +
            listOfNotNull(NtfyCatalog.publicUrl().takeIf { it.isNotEmpty() && bearer.isNotBlank() }?.let { AlertsFeed.Leg("public", it, true) })

    fun loadCache(): AlertsFeed.Cache = AlertsFeed.fromJson(runCatching { postsFile.readText() }.getOrNull())
    fun saveCache(c: AlertsFeed.Cache) = atomic(postsFile, AlertsFeed.toJson(c))
    fun loadCatalogue(): String? = runCatching { catalogueFile.readText() }.getOrNull()
    fun saveCatalogue(body: String) = atomic(catalogueFile, body)

    private fun atomic(f: File, text: String) = runCatching {
        val tmp = File(f.path + ".tmp"); tmp.writeText(text); if (!tmp.renameTo(f)) { f.writeText(text); tmp.delete() }
    }

    /** One sync off the main thread; the result is persisted before it returns. */
    suspend fun sync(cache: AlertsFeed.Cache, topics: List<String>, nowS: Long, force: Boolean): AlertsFeed.SyncResult = withContext(Dispatchers.IO) {
        val bearer = runCatching { DaguPrefs(ctx).bearerToken }.getOrDefault("")
        val r = AlertsFeed.sync(cache, topics, legs(bearer), { leg, url -> get(leg, url, bearer) }, nowS, force)
        Log.i(TAG, "sync: ${r.requests} request(s) via ${r.leg ?: "none"}, rate limited=${r.rateLimited}")
        saveCache(r.cache)
        r
    }

    private fun get(leg: AlertsFeed.Leg, url: String, bearer: String): AlertsFeed.Raw {
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = if (leg.bearer) 8_000 else 4_000   // a dead mesh leg must not hold the next one for long
                readTimeout = 30_000
                instanceFollowRedirects = false
                setRequestProperty("Accept", "application/x-ndjson")
                setRequestProperty("User-Agent", "Cloud-C3-Alerts/2")
                if (leg.bearer) setRequestProperty("Authorization", "Bearer $bearer")
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            return AlertsFeed.Raw(code, stream?.bufferedReader()?.use { it.readText() }.orEmpty().takeIf { code in 200..299 }.orEmpty(), conn.getHeaderField("Retry-After"))
        } finally { conn?.disconnect() }
    }

    companion object { const val TAG = "C3Alerts" }
}
