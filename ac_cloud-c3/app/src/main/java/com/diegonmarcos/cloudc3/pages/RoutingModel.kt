package com.diegonmarcos.cloudc3.pages

/**
 * #2167 Network > Routing > Public and > Private: the rows of the two probed tables and what a probe result means. Pure Kotlin (no Android):
 * the JVM suite runs the exact code the phone runs.
 *
 * Public is Public Auth and Public Open MERGED: every public endpoint, one `auth` column (the declared tier) and the gate as declared (gated or
 * open) next to the gate as observed by a real request with no credential. The rows are the public services of data/services_public.json plus the
 * c3 endpoints (data/api_providers.json fleet_endpoints, the former Network > C3 page) that have a public URL and are not already a row. Private is
 * the same table over the mesh-only endpoints: data/services_private.json plus the c3 endpoints with a mesh URL. Nothing here names a service.
 */
object RoutingModel {

    enum class Kind { PUBLIC, PRIVATE, DNS, CADDY }

    /** One declared public service (data/services_public.json). */
    data class PubIn(val name: String, val service: String, val vm: String, val publicUrl: String, val auth: String, val privateDns: String, val category: String, val port: String = "")

    /** One declared private service (data/services_private.json). */
    data class PrivIn(val name: String, val service: String, val vm: String, val privateDns: String, val protocol: String, val category: String, val dbEngine: String)

    /** One table row: [url] is what the probe requests; [gated] is the DECLARED gate (true gated, false open, null = not declared). */
    data class Row(
        val key: String,
        val name: String,
        val url: String,
        val host: String,
        val auth: String,
        val gated: Boolean?,
        val vm: String,
        val category: String,
        val protocol: String,
        val meshName: String,
        val sources: List<String>,
        val details: List<Pair<String, String>>,
    )

    /** The declared tiers that put a gate in front of a public service (Public Auth); every other tier is open (Public Open). */
    val GATED_TIERS = setOf("two_factor", "bearer", "ntfy-3tier")
    val OPEN_TIERS = setOf("none", "bypass")

    fun tierGated(tier: String): Boolean? = when (tier.trim().lowercase()) {
        in GATED_TIERS -> true
        in OPEN_TIERS -> false
        else -> null
    }

    private fun strip(url: String) = url.trim().removePrefix("https://").removePrefix("http://").trimEnd('/')

    /** The host of a url-ish text ("https://a.b/x", "a.b:443", "a.b/x"). */
    fun hostOf(url: String): String = strip(url).substringBefore('/').substringBefore(':').lowercase()

    /** Public Auth + Public Open as ONE list: the declared public services, then the c3 endpoints with a public URL that no row already carries. */
    fun publicRows(pub: List<PubIn>, endpoints: FleetEndpoints.Decl): List<Row> {
        val byUrl = endpoints.services.filter { it.publicUrl != null }.associateBy { strip(it.publicUrl.orEmpty()) }
        val rows = pub.sortedBy { it.name }.map { s ->
            val ep = byUrl[strip(s.publicUrl)]
            val url = "https://" + strip(s.publicUrl) + healthPath(ep)
            Row(
                key = "pub:" + s.name, name = s.name, url = url, host = hostOf(s.publicUrl), auth = s.auth, gated = tierGated(s.auth), vm = s.vm, category = s.category,
                protocol = "https", meshName = s.privateDns, sources = listOf("services_public.json") + (if (ep != null) listOf("c3 endpoints") else emptyList()),
                details = listOf("Public URL" to s.publicUrl, "Declared auth tier" to s.auth, "Declared gate" to gateWord(tierGated(s.auth)), "Service" to s.service, "VM" to s.vm,
                    "Category" to s.category, "Mesh name" to s.privateDns) + endpointDetails(ep),
            )
        }
        val have = pub.map { strip(it.publicUrl) }.toSet()
        val extra = endpoints.services.filter { it.publicUrl != null && strip(it.publicUrl.orEmpty()) !in have }.sortedBy { it.id }.map { e ->
            val pu = e.publicUrl.orEmpty()
            Row(
                key = "ep:" + e.id, name = if (pub.any { it.name == e.id }) "${e.id} (c3 endpoint)" else e.id, url = "https://" + strip(pu) + healthPath(e), host = hostOf(pu), auth = e.auth.ifBlank { "not declared" },
                gated = null, vm = "", category = e.kind, protocol = "https", meshName = e.meshUrl.orEmpty(), sources = listOf("c3 endpoints"),
                details = listOf("Public URL" to pu, "Declared gate" to gateWord(null)) + endpointDetails(e),
            )
        }
        return rows + extra
    }

    /** The mesh-only endpoints as the same row: data/services_private.json, then the c3 endpoints with a mesh URL that no row already carries. */
    fun privateRows(priv: List<PrivIn>, endpoints: FleetEndpoints.Decl): List<Row> {
        val byMesh = endpoints.services.filter { it.meshUrl != null }.associateBy { hostOf(it.meshUrl.orEmpty()) + ":" + portOf(it.meshUrl.orEmpty()) }
        val rows = priv.sortedBy { it.name }.map { s ->
            val ep = byMesh[hostOf(s.privateDns) + ":" + portOf(s.privateDns)]
            val proto = s.protocol.ifBlank { "tcp" }
            val scheme = if (proto == "https") "https" else "http"
            Row(
                key = "priv:" + s.name, name = s.name, url = (if (proto == "http" || proto == "https") "$scheme://" else "$proto://") + strip(s.privateDns) + healthPath(ep),
                host = hostOf(s.privateDns), auth = "mesh", gated = null, vm = s.vm, category = s.category, protocol = proto, meshName = s.privateDns,
                sources = listOf("services_private.json") + (if (ep != null) listOf("c3 endpoints") else emptyList()),
                details = listOf("Mesh name" to s.privateDns, "Protocol" to proto, "Service" to s.service, "VM" to s.vm, "Category" to s.category, "DB engine" to s.dbEngine.ifBlank { "-" }) + endpointDetails(ep),
            )
        }
        val have = priv.map { hostOf(it.privateDns) + ":" + portOf(it.privateDns) }.toSet()
        val extra = endpoints.services.filter { it.meshUrl != null && hostOf(it.meshUrl.orEmpty()) + ":" + portOf(it.meshUrl.orEmpty()) !in have }.sortedBy { it.id }.map { e ->
            val mu = e.meshUrl.orEmpty()
            val scheme = if (mu.startsWith("https://")) "https" else "http"
            Row(
                key = "epm:" + e.id, name = if (priv.any { it.name == e.id }) "${e.id} (c3 endpoint)" else e.id, url = "$scheme://" + strip(mu) + healthPath(e), host = hostOf(mu), auth = "mesh (${e.policy.ifBlank { "declared" }})", gated = null, vm = "",
                category = e.kind, protocol = scheme, meshName = mu, sources = listOf("c3 endpoints"),
                details = listOf("Mesh URL" to mu) + endpointDetails(e),
            )
        }
        return rows + extra
    }

    fun portOf(url: String): String = strip(url).substringBefore('/').substringAfter(':', "")

    private fun healthPath(e: FleetEndpoints.Service?): String = e?.health?.takeIf { it.startsWith("/") }.orEmpty()

    private fun gateWord(g: Boolean?) = when (g) { true -> "gated"; false -> "open"; null -> "not declared" }

    /** Every field of a c3 endpoint, so the sheet carries all of what the former Network > C3 page listed. */
    private fun endpointDetails(e: FleetEndpoints.Service?): List<Pair<String, String>> =
        if (e == null) emptyList() else listOf(
            "c3 endpoint" to e.id, "Kind" to e.kind, "Policy" to e.policy, "Health path" to e.health.ifBlank { "not declared" },
            "Endpoint public URL" to (e.publicUrl ?: "none (mesh only)"), "Endpoint mesh URL" to (e.meshUrl ?: "none"), "Endpoint auth" to e.auth.ifBlank { "not declared" },
            "Aliases" to e.aliases.joinToString(", ").ifBlank { "-" }, "Routes" to e.routePaths.joinToString(", ").ifBlank { "-" }, "Declared in" to e.source.ifBlank { "-" },
        )

    // ───────────────────────── what a probe result means ─────────────────────────

    /** The gate as observed by one request with no credential. */
    enum class Observed(val word: String) {
        GATED("gated"), OPEN("open"), REDIRECT("redirect"), DOWN("down"), NONE("not probed")
    }

    /** One raw answer: the status (null = no HTTP answer), where a redirect points, the certificate's end, the whole time and the real error. */
    data class Raw(val status: Int?, val location: String = "", val tlsNotAfterMs: Long? = null, val ms: Long = 0, val error: String = "", val dns: String = "", val tcpOnly: Boolean = false)

    /** What the table shows for a row. */
    data class Result(
        val status: Int?, val ms: Long?, val tlsDays: Int?, val observed: Observed, val error: String, val atMs: Long, val location: String = "", val note: String = "",
    )

    /** The observed gate from a status and a redirect target: 401 and 403, and a redirect to the sign-in portal, are a gate; any other answer reached the service. */
    fun classify(status: Int?, location: String = ""): Observed = when {
        status == null -> Observed.DOWN
        status == 401 || status == 403 -> Observed.GATED
        status in 300..399 -> {
            val h = hostOf(location)
            if (h.startsWith("auth.") || h.contains("authelia") || location.contains("/login") || location.contains("rd=")) Observed.GATED else Observed.REDIRECT
        }
        status in 500..599 -> Observed.DOWN
        status in 200..499 -> Observed.OPEN
        else -> Observed.DOWN
    }

    fun tlsDays(notAfterMs: Long?, nowMs: Long): Int? = notAfterMs?.let { Math.floorDiv(it - nowMs, 86_400_000L).toInt() }

    fun result(raw: Raw, nowMs: Long): Result {
        if (raw.tcpOnly) return Result(null, raw.ms, null, if (raw.error.isBlank()) Observed.NONE else Observed.DOWN, raw.error, nowMs, note = if (raw.error.isBlank()) "tcp port open (no HTTP asked)" else "")
        val obs = classify(raw.status, raw.location)
        val note = when {
            raw.status != null && raw.status in 500..599 -> "the service answered ${raw.status}"
            raw.status == 404 -> "404: a path or host the edge does not serve"
            else -> ""
        }
        return Result(raw.status, if (raw.status == null && raw.error.isNotBlank()) null else raw.ms, tlsDays(raw.tlsNotAfterMs, nowMs), obs, raw.error, nowMs, raw.location, note)
    }

    enum class Verdict(val word: String) {
        MATCH("as declared"), LEAK("declared gated, observed OPEN"), STRICTER("declared open, observed gated"), UNKNOWN("not comparable"), NOT_RUN("not run")
    }

    /** Declared vs observed. A leak (a declared gate that the request went through) is the verdict that matters; an unreachable row proves nothing either way. */
    fun verdict(row: Row, r: Result?): Verdict {
        if (r == null) return Verdict.NOT_RUN
        val g = row.gated ?: return Verdict.UNKNOWN
        return when (r.observed) {
            Observed.GATED -> if (g) Verdict.MATCH else Verdict.STRICTER
            Observed.OPEN -> if (g) Verdict.LEAK else Verdict.MATCH
            else -> Verdict.UNKNOWN
        }
    }

    /** "3d" / "expired" / "-" for the TLS column. */
    fun tlsText(days: Int?): String = when {
        days == null -> "-"
        days < 0 -> "expired ${-days}d ago"
        else -> "${days}d"
    }

    /** The age of a check, told against [nowMs]: "12s ago", "4 min ago", "never". */
    fun ago(atMs: Long, nowMs: Long): String {
        if (atMs <= 0L) return "never"
        val s = ((nowMs - atMs) / 1000).coerceAtLeast(0)
        return when {
            s < 90 -> "${s}s ago"
            s < 5400 -> "${s / 60} min ago"
            else -> "${s / 3600} h ago"
        }
    }

    /** The counts of the header: rows, probed, per verdict. */
    data class Tally(val rows: Int, val probed: Int, val match: Int, val leak: Int, val stricter: Int, val down: Int)

    fun tally(rows: List<Row>, results: Map<String, Result>): Tally {
        val probed = rows.count { results[it.key] != null }
        val v = rows.map { verdict(it, results[it.key]) }
        return Tally(rows.size, probed, v.count { it == Verdict.MATCH }, v.count { it == Verdict.LEAK }, v.count { it == Verdict.STRICTER }, rows.count { results[it.key]?.observed == Observed.DOWN })
    }

    /** The auth/open column text of a row. */
    fun authColumn(row: Row): String = when (row.gated) { true -> "auth"; false -> "open"; null -> "-" }
}
