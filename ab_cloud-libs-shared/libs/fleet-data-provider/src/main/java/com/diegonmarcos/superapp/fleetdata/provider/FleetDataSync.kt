package com.diegonmarcos.superapp.fleetdata.provider

import com.diegonmarcos.superapp.fleetdata.FleetDataRouting
import com.diegonmarcos.superapp.fleetdata.SchemaCheck
import java.security.MessageDigest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** One conditional GET. [code] 200 with a body, 304 not modified, anything else a failure. */
data class Reply(val code: Int, val body: ByteArray?, val etag: String?)
fun interface Fetcher { fun get(url: String, etag: String?, headers: Map<String, String>): Reply }
data class Req(val url: String, val headers: Map<String, String> = emptyMap())

/** Where a provider pulls from: the manifest request, one dataset request, and the tiers it may ever serve. */
interface RemoteSource {
    val tiers: Set<Int>
    fun manifest(): Req?
    /** #2306 the hash index (name -> sha256, size) of a source whose datasets are content-addressed; null = the source has none. */
    fun index(): Req? = null
    fun dataset(dataset: String, pkg: String?, entry: ManifestEntry?, sha: String? = null): Req?
}

/**
 * The sync, free of Android and of WorkManager (the worker only calls [run]): manifest first, then each dataset of a tier this provider may
 * serve, with If-None-Match. A body replaces the copy only after it parses and its schemaVersion is accepted; otherwise the copy stays (the
 * last-known-good) and the failure is reported. A source with a hash index ([RemoteSource.index]) is verified: a dataset whose copy already
 * has the listed hash is not downloaded, and a body that does not hash to it never replaces the copy (#2306). A run inside [minGapMs] of the previous one is refused (the 30 s retry floor).
 */
class FleetDataSync(
    private val store: FleetDataStore,
    private val source: RemoteSource,
    private val fetcher: Fetcher,
    private val supportedSchema: Int = 1,
    private val minGapMs: Long = 30_000,
    private val now: () -> Long = { System.currentTimeMillis() },
    private val changed: (String) -> Unit = {},
    private val verify: (ByteArray, String) -> Boolean = { body, sha -> sha256(body) == sha },
) {
    data class Report(val updated: List<String>, val notModified: List<String>, val failed: Map<String, String>, val throttled: Boolean = false, val at: Long = 0)

    @Volatile var last: Report? = null; private set
    private var lastRunAt = Long.MIN_VALUE / 2

    /** #2306 what a client shows: the manifest held here (a hash of its bytes), when the network last confirmed it, and why the last run failed. */
    data class State(val manifestVersion: String, val syncedAt: Long, val error: String) {
        fun json(): String = buildJsonObject { put("manifestVersion", manifestVersion); put("syncedAt", syncedAt); put("error", error) }.toString()
    }

    companion object {
        private val SHA = Regex("[0-9a-f]{64}")
        fun sha256(b: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

        /** `{"schemaVersion":1,"files":{"shared/<name>":{"sha256":..,"size":..},"app/<pkg>/<name>":..}}` -> name to hash; null when it is not that. */
        fun parseIndex(text: String): Map<String, String>? = runCatching {
            val files = (Json.parseToJsonElement(text) as JsonObject)["files"] as JsonObject
            files.mapValues { (_, v) -> (((v as JsonObject)["sha256"] as JsonPrimitive).content).also { require(SHA.matches(it)) } }
        }.getOrNull()

        fun state(store: FleetDataStore, failed: Map<String, String>): State {
            val r = Route.Shared(FleetManifest.DATASET)
            val version = store.read(r)?.let { sha256(it).take(12) }.orEmpty()
            // a tier this provider never serves is policy, not a failure of the sync
            val bad = failed.filterValues { !it.startsWith("tier ") }.map { (k, v) -> "$k: $v" }
            val error = bad.take(3).joinToString("; ") + if (bad.size > 3) "; +${bad.size - 3} more" else ""
            return State(version, store.meta(r)?.checkedAt ?: 0L, error)
        }
    }

    /** [force]: the user's own Sync, which the retry floor does not refuse. */
    @Synchronized fun run(force: Boolean = false): Report {
        val t = now()
        if (!force && t - lastRunAt < minGapMs) return Report(emptyList(), emptyList(), emptyMap(), throttled = true, at = t)
        lastRunAt = t
        val updated = ArrayList<String>(); val same = ArrayList<String>(); val failed = LinkedHashMap<String, String>()
        fun pull(r: Route, req: Req?, label: String, sha: String? = null, validate: (String) -> String?) {
            if (req == null) { failed[label] = "no credential or url"; return }
            val have = store.meta(r)?.takeIf { store.file(r)?.isFile == true }
            // a hashed URL is immutable: there is no ETag to revalidate, the hash already said the copy differs
            val reply = try { fetcher.get(req.url, if (sha == null) have?.etag else null, req.headers) } catch (e: Exception) { failed[label] = e.javaClass.simpleName; return }
            when {
                reply.code == 304 -> { store.touch(r, reply.etag, t); same += label }
                reply.code == 200 && reply.body != null -> {
                    if (sha != null && !verify(reply.body, sha)) { failed[label] = "hash mismatch, last verified copy kept"; return }
                    val text = String(reply.body, Charsets.UTF_8)
                    val bad = (SchemaCheck.check(text, supportedSchema) as? SchemaCheck.Result.Bad)?.why ?: validate(text)
                    if (bad != null) { failed[label] = bad; return }
                    val v = (SchemaCheck.check(text, supportedSchema) as SchemaCheck.Result.Ok).schemaVersion
                    try {
                        if (store.replace(r, reply.body, reply.etag, v, t)) { updated += label; changed(Route.path(r)) } else same += label
                    } catch (e: Exception) { failed[label] = "write: ${e.javaClass.simpleName}" }
                }
                else -> failed[label] = "HTTP ${reply.code}"
            }
        }
        pull(Route.Shared(FleetManifest.DATASET), source.manifest(), FleetManifest.DATASET) { if (FleetManifest.parse(it) == null) "manifest has no shared/apps" else null }
        val manifest = store.read(Route.Shared(FleetManifest.DATASET))?.let { FleetManifest.parse(String(it)) } ?: FleetManifest.EMPTY
        val index = source.index()
        val hashes = index?.let { req ->
            val reply = try { fetcher.get(req.url, null, req.headers) } catch (e: Exception) { failed["hashes"] = e.javaClass.simpleName; null }
            val parsed = reply?.takeIf { it.code == 200 }?.body?.let { parseIndex(String(it, Charsets.UTF_8)) }
            if (reply != null && parsed == null) failed["hashes"] = if (reply.code == 200) "not a hash index" else "HTTP ${reply.code}"
            parsed
        }
        // one dataset: with an index, only a listed hash is fetched and accepted; a copy that already has it needs no download
        fun dataset(r: Route, label: String, name: String, pkg: String?, e: ManifestEntry?) {
            if (index == null) return pull(r, source.dataset(name, pkg, e), label) { null }
            if (hashes == null) return   // the index itself failed (reported once): every copy stays
            val sha = hashes[Route.path(r)] ?: run { failed[label] = "not in the hash index"; return }
            if (store.meta(r) != null && store.read(r)?.let { sha256(it) } == sha) { store.touch(r, null, t); same += label; return }
            pull(r, source.dataset(name, pkg, e, sha), label, sha) { null }
        }
        for ((name, e) in manifest.shared) {
            // A tier this provider may not serve is never fetched, even when the manifest lists it (tiers 1-2 never come from the public repo).
            if (e.tier !in source.tiers) { failed[name] = "tier ${e.tier} not served here"; continue }
            if (!FleetDataRouting.validDataset(name)) { failed[name] = "bad dataset name"; continue }
            dataset(Route.Shared(name), name, name, null, e)
        }
        for ((pkg, names) in manifest.apps) for (name in names) {
            if (!FleetDataRouting.validPackage(pkg) || !FleetDataRouting.validDataset(name)) { failed["$pkg/$name"] = "bad name"; continue }
            dataset(Route.App(pkg, name), "$pkg/$name", name, pkg, null)
        }
        return Report(updated, same, failed, at = t).also { last = it }
    }
}
