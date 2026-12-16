package com.diegonmarcos.superapp.appstore

import android.content.Context
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * #2141 The cloud half of Drive: cloudy-c3-api GET /fleet/resources (every VM's real CPU, memory and disk, and every container's state, image,
 * writable layer, volume, memory and CPU), read mesh first and public second ([DATASET] declares the bases; only the public one gets the fleet
 * bearer, [FeedViewer.fleetBearer]), conditional on the stored ETag and kept on disk in [RemoteCache]. A page shows the last stored answer at
 * once and keeps it, with the real error, when every base fails.
 */
internal object DriveCloud {
    /** #2141 the declaration is a served fleet dataset (data/fleet/appstore-drive.json), never baked in the APK. */
    const val DATASET = "appstore-drive"
    const val KEY = "drive-cloud"

    class Base(val url: String, val bearer: Boolean)
    class Decl(val path: String, val bases: List<Base>, val connectMs: Int, val readMs: Int)

    fun parseDecl(text: String): Decl {
        val o = JSONObject(text)
        val a = o.getJSONArray("bases")
        return Decl(o.optString("path", "/fleet/resources"), (0 until a.length()).map { a.getJSONObject(it).let { b -> Base(b.getString("url").trimEnd('/'), b.optBoolean("bearer")) } },
            o.optInt("connect_ms", 3000), o.optInt("read_ms", 30000))
    }

    fun decl(ctx: Context): Decl = com.diegonmarcos.superapp.fleetdata.FleetData.get(ctx.applicationContext, DATASET) { parseDecl(it) }
        ?: throw IOException("the Drive declaration ($DATASET) is not served on this device yet: Cloud Store's data provider has not answered")

    /** The stored answer, no network; [GhActions.NotCached] when none was ever read. */
    fun cached(): GhActions.Stamped<DriveModel.Cloud> {
        val e = RemoteCache.get(KEY) ?: throw GhActions.NotCached(KEY)
        return GhActions.Stamped(DriveModel.parseCloud(e.body), e.fetchedAt)
    }

    /** One live read: each base in order until one answers; a 304 confirms the stored body. Throws the last failure with the others suppressed. */
    fun live(ctx: Context, clock: () -> Long = GhActions.clock): GhActions.Stamped<DriveModel.Cloud> {
        val d = decl(ctx)
        val prev = RemoteCache.get(KEY)
        var failure: Exception? = null
        for (b in d.bases) {
            try {
                val bearer = if (b.bearer) runCatching { FeedViewer.fleetBearer() }.getOrDefault("").trim() else ""
                if (b.bearer && bearer.isEmpty()) throw IOException("no fleet bearer on this device for ${hostOf(b.url)}")
                val (code, body, etag) = get(b.url + d.path, bearer, prev?.etag, d.connectMs, d.readMs)
                val now = clock()
                if (code == 304 && prev != null) { RemoteCache.touch(KEY, now); return GhActions.Stamped(DriveModel.parseCloud(prev.body), now) }
                RemoteCache.put(KEY, etag, body, now)
                return GhActions.Stamped(DriveModel.parseCloud(body), now)
            } catch (e: Exception) {
                val tagged = if (e is SourceResolver.HttpStatus || e is IOException && e.message?.startsWith("no fleet bearer") == true) e
                else IOException("${hostOf(b.url)}: ${e.javaClass.simpleName}: ${e.message.orEmpty()}")
                if (failure == null) failure = tagged else failure.addSuppressed(tagged)
            }
        }
        throw failure ?: IOException("no base declared in $DATASET")
    }

    private fun hostOf(url: String) = runCatching { URL(url).host }.getOrDefault(url)

    private fun get(url: String, bearer: String, etag: String?, connectMs: Int, readMs: Int): Triple<Int, String, String?> {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.instanceFollowRedirects = false; c.connectTimeout = connectMs; c.readTimeout = readMs
            c.setRequestProperty("Accept", "application/json")
            if (bearer.isNotEmpty()) c.setRequestProperty("Authorization", "Bearer $bearer")
            if (etag != null) c.setRequestProperty("If-None-Match", etag)
            val code = c.responseCode
            if (code == 304) return Triple(304, "", etag)
            if (code !in 200..299) {
                val why = runCatching { c.errorStream?.bufferedReader()?.use { it.readText() }?.let { JSONObject(it).optString("error").ifEmpty { JSONObject(it).optString("message") } } }.getOrNull()?.takeIf { it.isNotEmpty() }
                throw SourceResolver.HttpStatus(code, url, if (why == null) "HTTP $code from $url" else "HTTP $code from $url — $why")
            }
            return Triple(code, c.inputStream.bufferedReader().use { it.readText() }, c.getHeaderField("ETag"))
        } finally { c.disconnect() }
    }
}
