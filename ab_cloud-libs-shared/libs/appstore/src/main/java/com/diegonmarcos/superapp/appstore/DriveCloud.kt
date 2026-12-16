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
    class Fallback(val id: String, val pkg: String, val op: String, val timeoutMs: Long)
    class Decl(val path: String, val bases: List<Base>, val connectMs: Int, val readMs: Int, val fallbacks: List<Fallback> = emptyList())

    fun parseDecl(text: String): Decl {
        val o = JSONObject(text)
        val a = o.getJSONArray("bases")
        return Decl(o.optString("path", "/fleet/resources"), (0 until a.length()).map { a.getJSONObject(it).let { b -> Base(b.getString("url").trimEnd('/'), b.optBoolean("bearer")) } },
            o.optInt("connect_ms", 3000), o.optInt("read_ms", 30000),
            o.optJSONArray("fallbacks")?.let { f -> (0 until f.length()).map { f.getJSONObject(it).let { x -> Fallback(x.getString("id"), x.getString("pkg"), x.getString("op"), x.optLong("timeout_ms", 60_000L)) } } }.orEmpty())
    }

    fun decl(ctx: Context): Decl = com.diegonmarcos.superapp.fleetdata.FleetData.get(ctx.applicationContext, DATASET) { parseDecl(it) }
        ?: throw IOException("the Drive declaration ($DATASET) is not served on this device yet: Cloud Store's data provider has not answered")

    /** Which leg served the last answer on screen (the mesh name, an address, the public route, or a fleet terminal); null before any. */
    @Volatile var servedBy: String? = null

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
                servedBy = hostOf(b.url) + if (b.bearer) " (public route, bearer)" else " (mesh, no bearer)"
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

    /** The command a terminal runs: curl of each no-bearer leg in order, the first answer wins. Pure so a test pins it. */
    fun terminalCommand(d: Decl): String = d.bases.filter { !it.bearer }.joinToString(" || ") { "curl -fsS -m 12 '${it.url}${d.path}'" }

    /** The stdout of one `terminal/exec` answer (JSON with stdout/ok), or null when it ran nothing useful. */
    fun terminalOutput(reply: String): String? =
        runCatching { JSONObject(reply).takeIf { it.optBoolean("ok") }?.optString("stdout")?.trim()?.takeIf { it.startsWith("{") } }.getOrNull()

    /**
     * #2141 USER-INITIATED fallback when every direct leg failed: ask a fleet terminal (its own uid, shell and network; no ADB) to fetch the same
     * answer over the fleet IPC door (op terminal/exec), the members in the dataset's order. Never called by a timer: starting a terminal costs
     * battery (#1487). Throws with each member's reason when none worked.
     */
    fun viaTerminal(ctx: Context, clock: () -> Long = GhActions.clock): GhActions.Stamped<DriveModel.Cloud> {
        val d = decl(ctx)
        val why = ArrayList<String>()
        for (f in d.fallbacks) {
            if (!com.diegonmarcos.superapp.devtools.FleetIpc.hasDoor(ctx, f.pkg)) { why += "${f.id}: not installed"; continue }
            val r = com.diegonmarcos.superapp.devtools.FleetIpc.call(ctx, f.pkg, f.op, mapOf("cmd" to terminalCommand(d), "timeout" to f.timeoutMs.toString()),
                timeoutMs = f.timeoutMs + 10_000, httpFallback = false)
            if (!r.ok) { why += "${f.id}: ${r.status} ${r.note.ifBlank { r.body.take(80).trim() }}"; continue }
            val out = terminalOutput(r.body)
            if (out == null) { why += "${f.id}: ran, but curl returned no fleet answer (${r.body.take(120).replace('\n', ' ')})"; continue }
            val cloud = runCatching { DriveModel.parseCloud(out) }.getOrNull()
            if (cloud == null) { why += "${f.id}: the answer was not readable"; continue }
            val now = clock()
            RemoteCache.put(KEY, null, out, now)
            servedBy = "${f.id} (fleet terminal, curl)"
            return GhActions.Stamped(cloud, now)
        }
        throw IOException("no fleet terminal could fetch it: " + why.joinToString("; ").ifBlank { "none declared" })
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
