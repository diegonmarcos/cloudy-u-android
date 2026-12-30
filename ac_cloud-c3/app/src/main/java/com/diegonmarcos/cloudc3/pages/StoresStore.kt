package com.diegonmarcos.cloudc3.pages

import com.diegonmarcos.cloudc3.cloud.OpsOutcome
import com.diegonmarcos.cloudc3.cloud.OpsClient
import android.content.Context
import com.diegonmarcos.cloudc3.Declarations
import com.diegonmarcos.cloudc3.cloud.C3Http
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.diegonmarcos.superapp.ops.dagu.DaguClient
import com.diegonmarcos.superapp.ops.dagu.DaguPrefs
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull

/**
 * #2168 What every Stores page shares: each source's last answer ([reads], by key, [StoresBoard] names the keys), kept across page switches AND across launches.
 * CACHE FIRST: [prime] shows the kept copy with the time it was taken ("as of HH:MM"), [refresh] then asks again; a failed refresh keeps the copy and records the
 * real error beside it ([StoresBoard.keep]); it never blanks a page and never passes an old answer off as new. Nothing here keeps a credential: the c3 API is read
 * on the mesh or with the Authelia bearer the Dagu sign-in stored, GitHub and GHCR anonymously; the tickets (#2327) through [TicketSources].
 */
object StoresStore {
    var reads by mutableStateOf<Map<String, StoresBoard.Read>>(emptyMap())
        private set
    var busy by mutableStateOf(false)
        private set
    private var running = 0

    /** An answer is asked again after this long (Refresh asks at once). */
    const val TTL_MS = 45_000L
    private const val MAX_KEPT = 700_000
    private val answered = HashMap<String, Long>()

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("c3_stores_cache", Context.MODE_PRIVATE)

    /** The kept copy of every source of [keys] that has no read yet. */
    fun prime(ctx: Context, keys: List<String>) {
        val p = prefs(ctx)
        val kept = keys.filter { it !in reads }.mapNotNull { k ->
            p.getString("b:$k", null)?.let { k to StoresBoard.Read(it, p.getLong("t:$k", 0L), source = p.getString("s:$k", "").orEmpty(), etag = p.getString("e:$k", "").orEmpty()) }
        }
        if (kept.isNotEmpty()) reads = reads + kept
    }

    private fun put(ctx: Context, key: String, body: String?, error: String?, source: String = "", etag: String = "", tried: List<String> = emptyList()) {
        val now = com.diegonmarcos.cloudc3.cloud.C3Clock.nowMs()
        val next = StoresBoard.keep(reads[key], body, error, now, source, etag, tried)
        reads = reads + (key to next)
        answered[key] = now
        // #2274 the search text and the asset files are megabytes: kept in memory only
        if (body != null && error == null && body.length < MAX_KEPT && "tickets-text" !in key && StoresTickets.ASSETS !in key) runCatching { prefs(ctx).edit().putString("b:$key", body).putLong("t:$key", now).putString("s:$key", source).putString("e:$key", etag).apply() }
    }

    /**
     * #2480 the Stage switcher: the ticket file of [file] is read from GitHub, its stage written and committed with GH_TOKEN_REPO (the only writer of the address
     * chain), and the switch kept here until the ticket index carries it. Returns what happened, for the page.
     */
    suspend fun switchStage(ctx: Context, id: String, file: String, stage: String): String = withContext(Dispatchers.IO) {
        val app = ctx.applicationContext
        val (token, none) = StoreToken.read(app)
        if (token.isBlank()) return@withContext "stage not switched: $none"
        runCatching {
            val url = TicketSources.githubUrl(StoresTickets.repoPath("${StoresTickets.ROOT}/$file").removePrefix("gp:"))
            fun call(method: String, body: String?): Pair<Int, String> {
                val c = java.net.URL(url).openConnection() as java.net.HttpURLConnection
                c.connectTimeout = 10_000
                c.readTimeout = 30_000
                c.requestMethod = method
                c.setRequestProperty("Authorization", "Bearer $token")
                c.setRequestProperty("Accept", "application/vnd.github+json")
                if (body != null) { c.doOutput = true; c.outputStream.use { it.write(body.encodeToByteArray()) } }
                val code = c.responseCode
                return code to ((if (code in 200..299) c.inputStream else c.errorStream)?.use { it.readBytes().decodeToString() }.orEmpty())
            }
            val (got, current) = call("GET", null)
            if (got != 200) return@runCatching "stage not switched: GitHub HTTP $got reading $file"
            val at = java.time.Instant.ofEpochMilli(com.diegonmarcos.cloudc3.cloud.C3Clock.nowMs()).truncatedTo(java.time.temporal.ChronoUnit.SECONDS).toString()
            val next = StoresTickets.switched(StoresTickets.decode(current), id, stage, at) ?: return@runCatching "stage not switched: $file is not ticket #$id"
            val sha = (Json.parseToJsonElement(current) as JsonObject)["sha"] as JsonPrimitive
            val request = buildJsonObject {
                put("message", JsonPrimitive("#$id stage $stage (switched in Cloud C3)"))
                put("content", JsonPrimitive(android.util.Base64.encodeToString(next.encodeToByteArray(), android.util.Base64.NO_WRAP)))
                put("sha", sha)
            }
            val (written, _) = call("PUT", request.toString())
            if (written !in 200..299) return@runCatching "stage not switched: GitHub HTTP $written writing $file"
            val switched = StoresTickets.withSwitch(reads[StoresTickets.SWITCHED]?.body, id, stage, at)
            withContext(Dispatchers.Main) { put(app, StoresTickets.SWITCHED, switched, null) }
            "#$id switched to $stage"
        }.getOrElse { "stage not switched: ${it.message ?: it.javaClass.simpleName}" }
    }

    /** Ask every source of [keys] that is due ([force] = all of them); each answer lands in [reads] as it arrives. */
    suspend fun refresh(ctx: Context, keys: List<String>, force: Boolean, pull: Boolean = false) {
        val app = ctx.applicationContext
        val now = com.diegonmarcos.cloudc3.cloud.C3Clock.nowMs()
        val due = keys.distinct().filter { force || now - (answered[it] ?: 0L) >= TTL_MS }
        if (due.isEmpty()) return
        running += 1
        busy = true
        try {
            // #2435 Drive's clone first, so a pull or a clone it starts is in what is read next
            if (due.any { StoresTickets.isTicketKey(it) }) put(app, TicketSources.DRIVE_STATE, withContext(Dispatchers.IO) { DriveClone.state(app, pull) }, null)
            coroutineScope {
                // GitHub reads one after the other (the anonymous quota); every other source in parallel
                val gh = async { due.filter { it.startsWith("gh:") || it.startsWith("ghall:") }.forEach { k -> val (b, e) = fetch(app, k, force); put(app, k, b, e) } }
                val tickets = ticketEnv(app)
                val rest = due.filter { !it.startsWith("gh:") && !it.startsWith("ghall:") }.map { k ->
                    async {
                        if (StoresTickets.isTicketKey(k)) {
                            val kept = reads[k]
                            val got = TicketSources.read(tickets, k.removePrefix("gp:"), kept?.body, kept?.source.orEmpty(), kept?.etag.orEmpty())
                            put(app, k, got.body, if (got.body == null) got.tried.joinToString("; ") else null, got.source, got.etag, got.tried)
                        } else if (k.startsWith("am:")) {
                            val (b, e, via) = fetchMemory(app, k.removePrefix("am:"))
                            put(app, k, b, e, via)
                        } else if (k.startsWith("api:")) {
                            // #2496 the route that answered is kept with the answer: the pages say mesh or public
                            when (val r = ApiFleetLive(app).get(k.removePrefix("api:"))) {
                                is FleetLive.Result.Body -> put(app, k, r.text, null, r.via)
                                is FleetLive.Result.Failed -> put(app, k, null, r.why)
                            }
                        } else { val (b, e) = fetch(app, k, force); put(app, k, b, e) }
                    }
                }
                rest.awaitAll()
                gh.await()
            }
        } finally {
            running -= 1
            busy = running > 0
        }
    }

    /** #2327 the ticket chain of one refresh: the bearer and the token are asked at most once, and only when the mesh did not answer. */
    private fun ticketEnv(ctx: Context): TicketSources.Env {
        val bearer = lazy { com.diegonmarcos.cloudc3.cloud.C3Bearer.token(ctx) }
        val gh = lazy { StoreToken.read(ctx) }
        return TicketSources.Env(
            meshBase = GitProxy.meshBase(Declarations.fleetEndpoints),
            publicBase = TicketSources.publicBase(Declarations.routes),
            bearer = { withContext(Dispatchers.IO) { bearer.value } },
            ghToken = { withContext(Dispatchers.IO) { gh.value } },
            get = { url, token, accept, etag -> C3Http.get(url, token, accept, etag) },
            drive = { rel -> withContext(Dispatchers.IO) { DriveClone.read(ctx, rel) } },
        )
    }

    private suspend fun fetch(ctx: Context, key: String, force: Boolean): Pair<String?, String?> = when {
        key.startsWith("api:") -> when (val r = ApiFleetLive(ctx).get(key.removePrefix("api:"))) {
            is FleetLive.Result.Body -> r.text to null
            is FleetLive.Result.Failed -> null to r.why
        }
        key.startsWith("gp:") -> StoresNet.gitProxyText(key.removePrefix("gp:")).let { (b, why) -> b to why.ifBlank { null } }
        key.startsWith("ghall:") -> StoresNet.allReleasesText(key.removePrefix("ghall:"), force).let { (b, why) -> b to why.ifBlank { null } }
        key.startsWith("gh:") -> StoresNet.githubText(key.removePrefix("gh:"), force).let { (b, why) -> b to why.ifBlank { null } }
        key.startsWith("ghcr:") -> StoresBoard.encodeTags(StoresNet.ghcrTags(key.removePrefix("ghcr:"))) to null
        key.startsWith("src:") -> C3Http.get(key.removePrefix("src:"), null, null).let { r -> if (r.code in 200..299) r.body to null else null to StoresNet.whyFailed(r) }
        key.startsWith("am:") -> fetchMemory(ctx, key.removePrefix("am:")).let { it.first to it.second }
        key == StoresBoard.DAGU -> fetchDagu(ctx)
        key == StoresBoard.PHONES -> fetchPhones(ctx)
        else -> null to "unknown source $key"
    }

    /**
     * #2219 #2496 am-api, GET only, over the one fleet chain of the ops API ([OpsClient.chain]): mesh first without a credential, then the public route
     * with the fleet bearer; every leg says why it failed. Entries are sanitised before anything keeps them. Answers (body, error, route).
     */
    private suspend fun fetchMemory(ctx: Context, path: String): Triple<String?, String?, String> = withContext(Dispatchers.IO) {
        if (path !in StoresMemory.PATHS) return@withContext Triple(null, "not a read path: $path", "")
        val api = Declarations.fleetEndpoints.services.firstOrNull { it.id == StoresMemory.SERVICE } ?: return@withContext Triple(null, "am-api is not declared", "")
        val out = OpsClient.chain(OpsClient.legs(api.publicUrl.orEmpty(), api.meshUrl.orEmpty()), "GET", path, com.diegonmarcos.cloudc3.cloud.C3Bearer.token(ctx), "am-api $path", null) { _, url, _, token, _ ->
            val c = java.net.URL(url).openConnection() as java.net.HttpURLConnection
            try {
                c.connectTimeout = 8_000
                c.readTimeout = 30_000
                c.instanceFollowRedirects = false
                c.setRequestProperty(StoresMemory.CLIENT_HEADER, StoresMemory.CLIENT)
                c.setRequestProperty("Accept", "application/json")
                if (token != null) c.setRequestProperty("Authorization", "Bearer $token")
                val code = c.responseCode
                OpsClient.Raw(code, (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty())
            } finally {
                c.disconnect()
            }
        }
        when (out) {
            is OpsOutcome.Ok -> {
                val body = if (path == "/entries") StoresMemory.sanitize(out.body) else out.body
                if (body == null) Triple(null, "am-api: the answer is not an entries answer", out.via) else Triple(body, null, out.via)
            }
            is OpsOutcome.Failed -> Triple(null, out.kind.name + ": " + out.message, "")
        }
    }

    /** The phones that report, then each one's Cloud Store state, as one JSON object (host to the raw state text). */
    private suspend fun fetchPhones(ctx: Context): Pair<String?, String?> {
        val live = ApiFleetLive(ctx)
        val list = when (val r = live.get("/stores/phone")) {
            is FleetLive.Result.Body -> r.text
            is FleetLive.Result.Failed -> return null to "/stores/phone: ${r.why}"
        }
        val hosts = runCatching { ((Json.parseToJsonElement(list) as JsonObject)["phones"] as JsonArray).mapNotNull { ((it as JsonObject)["host"] as? JsonPrimitive)?.contentOrNull } }.getOrNull()
            ?: return null to "/stores/phone: unreadable answer"
        val out = LinkedHashMap<String, JsonElement>()
        val errs = mutableListOf<String>()
        for (h in hosts) when (val s = live.get("/stores/phone/$h/state")) {
            is FleetLive.Result.Body -> out[h] = JsonPrimitive(s.text)
            is FleetLive.Result.Failed -> errs += "$h: ${s.why}"
        }
        return JsonObject(out).toString() to errs.joinToString("; ").ifBlank { null }
    }

    /** The Dagu DAG list with each DAG's last run and the recent runs, as one JSON object; needs the Dagu sign-in (DaguPrefs). */
    /** #2208 the Dagu route is declared in data/orch_flow.json (dagu_route, a caddy route of data/routing_decl.json): its mesh upstream is the first leg, tried with NO token (the server trusts the WireGuard source). */
    /** The legs to read Dagu from, mesh first with no bearer, then the public server with the bearer the app already holds (when it holds one). */
    fun daguLegs(upstream: String?, publicUrl: String, bearer: String): List<Pair<String, String>> =
        listOfNotNull(upstream?.takeIf { it.isNotBlank() }?.let { "http://$it" to "" }, publicUrl.takeIf { it.isNotBlank() && bearer.isNotBlank() }?.let { it to bearer })

    private suspend fun fetchDagu(ctx: Context): Pair<String?, String?> = withContext(Dispatchers.IO) {
        val p = DaguPrefs(ctx)
        val upstream = runCatching { Declarations.routingDecl.caddy.routes.firstOrNull { it.host == Declarations.orchFlow.daguRoute }?.upstream }.getOrNull()
        val bearer = com.diegonmarcos.cloudc3.cloud.C3Bearer.token(ctx)
        val legs = daguLegs(upstream, p.serverUrl, bearer)
        if (legs.isEmpty()) return@withContext null to "Dagu: no route declared and not signed in"
        val why = mutableListOf<String>()
        for ((url, token) in legs) {
            try {
                val dags = DaguClient(ctx, url, token).listDags().dags
                val runs = runCatching { com.diegonmarcos.cloudc3.cloud.DaguRunsFeedLoad.recentRuns(url, token, 50) }.getOrDefault(emptyList())
                val body = buildJsonObject {
                    put("dags", JsonArray(dags.map { d ->
                        buildJsonObject {
                            put("name", JsonPrimitive(d.name)); put("file", JsonPrimitive(d.fileName)); put("schedule", JsonPrimitive(d.schedule)); put("description", JsonPrimitive(d.description))
                            d.lastRun?.let { r -> put("status", JsonPrimitive(r.status)); put("startedMs", JsonPrimitive(r.startedAtMs)); put("finishedMs", JsonPrimitive(r.finishedAtMs)) }
                        }
                    }))
                    put("runs", JsonArray(runs.map { r -> buildJsonObject { put("name", JsonPrimitive(r.name)); put("status", JsonPrimitive(r.status)); put("startedMs", JsonPrimitive(r.startedAtMs)); put("finishedMs", JsonPrimitive(r.finishedAtMs)) } }))
                }.toString()
                return@withContext body to null
            } catch (t: Throwable) {
                why += (if (token.isBlank()) "mesh" else "public") + ": " + (t.message ?: t.javaClass.simpleName)
            }
        }
        null to "Dagu: " + why.joinToString("; ") + (if (bearer.isBlank()) "; the public route needs the bearer this app does not hold" else "")
    }
}
