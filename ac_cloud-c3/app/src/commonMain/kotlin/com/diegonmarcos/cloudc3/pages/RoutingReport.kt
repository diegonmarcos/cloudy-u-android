package com.diegonmarcos.cloudc3.pages

import com.diegonmarcos.cloudc3.Declarations
import com.diegonmarcos.cloudc3.cloud.Services

/**
 * #2167 The Routing report: ONE Markdown document of the four Network > Routing pages (Public, Private, DNS, Caddy), built through the shared [ReportMd].
 * The rows, the probe results, the live DNS answers and the staged edits are the very ones the pages hold; the detail sheets of the pages are drawn
 * from the same builders as the report ([probeSheet], [recordSheet], [routeSheet], [settingSheet]), so a field cannot be on a page and missing here.
 * A probe that never ran, a live answer that was never read: "Not read" with its error, never up and never down.
 */
object RoutingReport {
    const val KIND = "routing"
    const val TITLE = "Cloud C3 Routing report"

    /** One field of a sheet; [tone] is the page's colour for it (0 neutral, 1 ok, 2 warn, 3 bad), -1 = the default ink. */
    data class F(val key: String, val value: String, val tone: Int = -1)

    /** One block of a sheet: a heading (blank = none), its fields, a note under them, and a verbatim block (the generated Caddyfile route). */
    data class Sec(val title: String, val facts: List<F>, val note: String = "", val code: String = "")

    // ── the rows of the probed pages, as the pages build them ──

    fun publicRows(): List<RoutingModel.Row> =
        RoutingModel.publicRows(Services.publicServices().map { RoutingModel.PubIn(it.name, it.service, it.vm, it.publicUrl, it.auth, it.privateDns, it.category) }, Declarations.fleetEndpoints)

    fun privateRows(): List<RoutingModel.Row> =
        RoutingModel.privateRows(Services.privateServices().map { RoutingModel.PrivIn(it.name, it.service, it.vm, it.privateDns, it.protocol, it.category, it.dbEngine) }, Declarations.fleetEndpoints)

    /** The Caddy page's probe rows: every route and path of the declaration, probed for its live status. */
    fun caddyRows(caddy: DeclEdit.Caddy): List<RoutingModel.Row> =
        caddy.routes.filter { it.kind in setOf("route", "path") }.map { r ->
            RoutingModel.Row(r.id, r.host + r.basePath, "https://" + r.host + r.basePath, r.host, r.auth ?: "default", if (r.wgOnly) null else RoutingModel.tierGated(r.auth ?: "two_factor"), "", r.kind, "https", r.upstream, listOf("caddy"), emptyList())
        }

    fun publicTopology(decl: DeclEdit.Decl, rows: List<RoutingModel.Row>, res: Map<String, RoutingModel.Result>): List<TopoLayer> =
        RoutingTopo.publicTopology(rows, res, decl.dns.settings.firstOrNull { it.id == "cloudflare.proxy_ip" }?.value.orEmpty())

    fun privateTopology(vd: VpnFramework.Decl, rows: List<RoutingModel.Row>, res: Map<String, RoutingModel.Result>): List<TopoLayer> =
        RoutingTopo.privateTopology(rows, res, vd.meshes.firstOrNull()?.hubAlias.orEmpty(), vd.meshes.map { "${it.id} ${it.cidr}" })

    /** The tone of a probed row: what the Public and Private tables colour it by. */
    fun verdictTone(v: RoutingModel.Verdict, r: RoutingModel.Result?): Int = when {
        r == null -> 0
        v == RoutingModel.Verdict.LEAK -> 3
        r.observed == RoutingModel.Observed.DOWN -> 3
        v == RoutingModel.Verdict.STRICTER -> 2
        v == RoutingModel.Verdict.MATCH -> 1
        r.observed == RoutingModel.Observed.OPEN || r.observed == RoutingModel.Observed.GATED -> 1
        else -> 2
    }

    /** The line a probed table row draws under its name. */
    fun probeLine(kind: RoutingModel.Kind, row: RoutingModel.Row, r: RoutingModel.Result?, now: Long): String =
        (if (kind == RoutingModel.Kind.PUBLIC) "${RoutingModel.authColumn(row)} ${row.auth} | " else "") + row.host + " | " +
            (r?.let { "observed ${it.observed.word}" } ?: "not probed") + (r?.let { " | ${RoutingModel.verdict(row, r).word}" } ?: "") + (r?.let { " | ${RoutingModel.ago(it.atMs, now)}" } ?: "")

    // ── the sheets ──

    /** The detail sheet of a Public or Private row. */
    fun probeSheet(row: RoutingModel.Row, r: RoutingModel.Result?, now: Long): List<Sec> {
        val v = RoutingModel.verdict(row, r)
        return listOf(
            Sec("", listOfNotNull(
                F("Verdict", v.word, verdictTone(v, r)),
                F("Probe URL", row.url),
                F("HTTP status", r?.status?.toString() ?: (r?.note?.takeIf { it.isNotBlank() } ?: "no HTTP answer")),
                F("Latency", r?.ms?.let { "$it ms" } ?: "-"),
                F("TLS days left", RoutingModel.tlsText(r?.tlsDays)),
                F("Gate declared", when (row.gated) { true -> "gated (${row.auth})"; false -> "open (${row.auth})"; null -> "not declared (${row.auth})" }),
                F("Gate observed", r?.observed?.word ?: "not probed"),
                F("Checked at", if (r == null) "never" else "${RK.at(r.atMs)} (${RoutingModel.ago(r.atMs, now)})"),
                r?.takeIf { it.location.isNotBlank() }?.let { F("Redirects to", it.location) },
                r?.takeIf { it.error.isNotBlank() }?.let { F("Error", it.error, 3) },
                r?.takeIf { it.note.isNotBlank() }?.let { F("Note", it.note) },
            )),
            Sec("Declaration", row.details.map { (k, x) -> F(k, x) } + F("Declared in", row.sources.joinToString(", "))),
        )
    }

    /** The live answers of the DNS records and what they say against the declaration. */
    fun drifts(dns: DeclEdit.Dns, answers: Map<String, List<String>>): Map<String, DeclEdit.Drift> = dns.records.associate { r ->
        val l = if (r.id in answers) answers[r.id] else null
        val declaredValue = if (r.value.startsWith("->")) dns.settings.firstOrNull { it.id == "cloudflare.proxy_ip" }?.value.orEmpty() else r.value
        r.id to DeclEdit.drift(r.type, declaredValue, l)
    }

    fun driftTone(d: DeclEdit.Drift): Int = when (d) { DeclEdit.Drift.MATCH -> 1; DeclEdit.Drift.DRIFT -> 3; else -> 0 }

    /** The detail sheet of a DNS record. */
    fun recordSheet(r: DeclEdit.Record, z: DeclEdit.Zone?, d: DeclEdit.Drift, live: List<String>?, liveWhy: String?): List<Sec> = listOf(
        Sec("", listOfNotNull(
            F("Declared value", r.value),
            F("TTL", r.ttl?.toString() ?: "-"),
            F("Origin", if (r.origin == "derived") "derived: ${r.note.ifBlank { "generated by the engine" }}" else "declared"),
            F("Generated zone", DeclEdit.generatedDrift(r)),
            F("Live answer", live?.joinToString(", ")?.ifBlank { "no answer" } ?: "${ReportMd.NOT_READ}: ${liveWhy ?: "not read yet"}"),
            F("Drift", d.word, driftTone(d)),
            if (r.proxied == true) F("Cloudflare proxy", "proxied: the live answer is Cloudflare's edge, not the declared address") else null,
            if (r.note.isNotBlank() && r.origin != "derived") F("Comment", r.note) else null,
        )),
        Sec("Where it is declared", listOf(F("Source file", r.edit?.file ?: z?.sourceFile.orEmpty()), F("Lines", r.edit?.let { "${it.start}-${it.end}" } ?: "none (generated)")) +
            z?.chain.orEmpty().map { c -> F(c.step, "${c.what}  (${c.file})") }),
    ) + if (r.fields.isEmpty()) emptyList() else listOf(Sec("Fields", r.fields.map { (k, v) -> F(k, v) }))

    /** The detail sheet of a resolver setting. */
    fun settingSheet(s: DeclEdit.Setting): List<Sec> = listOf(Sec("", listOf(
        F("Declared value", s.value), F("Note", s.note), F("Source file", s.file), F("Lines", s.edit?.let { "${it.start}" } ?: "generated, not a declaration line"),
    )))

    /** The detail sheet of a Caddy route. */
    fun routeSheet(r: DeclEdit.Route, res: RoutingModel.Result?): List<Sec> {
        val g = r.generated
        return listOf(
            Sec("Declaration", listOfNotNull(
                F("Auth tier", r.auth ?: "default (the edge default gate)"),
                F("Mesh only (wg_only)", r.wgOnly.toString()),
                F("Strips Authorization", r.stripAuthorization.toString()),
                F("In public_open", r.publicOpen.toString()),
                F("Upstream", r.upstream),
                if (r.publicPaths.isNotEmpty()) F("Public paths", r.publicPaths.joinToString("  ")) else null,
                F("Comment", r.comment),
                F("Source", r.source?.let { "${it.file} (${it.container})" } ?: "no editable source line found: this route is declared elsewhere"),
            ) + r.source?.edit.orEmpty().map { (k, b) -> F("line of $k", b?.let { "${it.start}: ${it.text.firstOrNull().orEmpty().trim()}" } ?: "not declared (the default applies)") }),
            if (g == null) Sec("Generated Caddyfile route" + if (r.caddyfileLine > 0) " (line ${r.caddyfileLine})" else "", emptyList(), note = "no generated block for this host in the Caddyfile that was read")
            else Sec("Generated Caddyfile route" + if (r.caddyfileLine > 0) " (line ${r.caddyfileLine})" else "", listOf(
                F("Upstreams", g.upstreams.joinToString(", ")), F("Gates", g.gates.joinToString(", ").ifBlank { "none rendered" }),
                F("forward_auth", g.forwardAuth.joinToString(", ")), F("Header strips", g.headerStrips.joinToString(", ")),
            ), note = if (g.total > g.snippet.size) "(${g.snippet.size} of ${g.total} lines)" else "", code = g.snippet.joinToString("\n")),
            Sec("Live status", listOf(
                F("HTTP", res?.status?.toString() ?: res?.error?.ifBlank { "no answer" } ?: "not probed"),
                F("Observed gate", res?.observed?.word ?: "not probed"),
                F("Latency", res?.ms?.let { "$it ms" } ?: "-"),
                F("TLS days", RoutingModel.tlsText(res?.tlsDays)),
            )),
        )
    }

    // ── the report ──

    /** Everything the four pages hold. [answers] are the DNS page's live answers by record id, [why] their per-record errors. */
    data class In(
        val now: Long, val decl: DeclEdit.Decl, val vpn: VpnFramework.Decl,
        val publicRows: List<RoutingModel.Row>, val publicResults: Map<String, RoutingModel.Result>, val publicAsOf: Long,
        val privateRows: List<RoutingModel.Row>, val privateResults: Map<String, RoutingModel.Result>, val privateAsOf: Long,
        val answers: Map<String, List<String>>, val why: Map<String, String>, val dnsAsOf: Long, val dnsApiWhy: String,
        val caddyRows: List<RoutingModel.Row>, val caddyResults: Map<String, RoutingModel.Result>, val caddyAsOf: Long,
        val stagedDns: List<DeclEdit.Change> = emptyList(), val stagedCaddy: List<DeclEdit.Change> = emptyList(),
    )

    private fun asOf(ms: Long, now: Long) = if (ms <= 0L) "${ReportMd.NOT_READ}: not run yet" else "as of ${ReportMd.stamp(ms)} (${RoutingModel.ago(ms, now)})"

    private fun sec(doc: ReportMd.Doc, sections: List<Sec>, depth: Int) {
        sections.forEach { s ->
            if (s.title.isNotBlank()) doc.bullet("*${ReportMd.one(s.title)}*", depth)
            s.facts.forEach { doc.fact(it.key, it.value, depth + 1) }
            if (s.note.isNotBlank()) doc.bullet(s.note, depth + 1)
            if (s.code.isNotBlank()) doc.fact("Generated lines", s.code.lines().joinToString(" ; "), depth + 1)
        }
    }

    private fun topo(doc: ReportMd.Doc, layers: List<TopoLayer>) {
        doc.h3("Topology")
        layers.forEach { l ->
            doc.bullet("**${l.title}**")
            l.nodes.forEach { n -> doc.bullet(n.label + (if (n.sub.isNotBlank()) " (${n.sub})" else "") + ": " + when (n.tone) { 1 -> "ok"; 2 -> "warn"; 3 -> "bad"; else -> "no verdict" }, 1) }
        }
        doc.gap()
    }

    private fun probed(doc: ReportMd.Doc, i: In, kind: RoutingModel.Kind, rows: List<RoutingModel.Row>, res: Map<String, RoutingModel.Result>, at: Long) {
        val tally = RoutingModel.tally(rows, res)
        doc.h2(if (kind == RoutingModel.Kind.PUBLIC) "Public" else "Private")
        doc.fact("Endpoints", "${rows.size}, ${tally.probed} probed")
        doc.fact("Probe run", asOf(at, i.now))
        doc.fact("Tally", if (kind == RoutingModel.Kind.PUBLIC) "as declared ${tally.match}, declared gated but OPEN ${tally.leak}, declared open but gated ${tally.stricter}, down ${tally.down}"
            else "answered ${res.values.count { it.observed != RoutingModel.Observed.DOWN }}, down ${tally.down} (a mesh name answers only from the mesh)")
        val errors = res.values.filter { it.error.isNotBlank() }.groupBy { it.error.substringBefore(':') }.entries.sortedByDescending { it.value.size }
        doc.fact("Errors", if (errors.isEmpty()) "none" else errors.joinToString("; ") { "${it.key} x${it.value.size}" })
        doc.gap()
        topo(doc, if (kind == RoutingModel.Kind.PUBLIC) publicTopology(i.decl, rows, res) else privateTopology(i.vpn, rows, res))
        doc.h3("Endpoints (${rows.size})")
        rows.forEach { row ->
            val r = res[row.key]
            doc.bullet("**${ReportMd.one(row.name)}**: ${probeLine(kind, row, r, i.now)}")
            sec(doc, probeSheet(row, r, i.now), 1)
        }
        doc.gap()
    }

    private fun changes(doc: ReportMd.Doc, decl: DeclEdit.Decl, staged: List<DeclEdit.Change>) {
        doc.h3("Staged changes (${staged.size}); edits stage the diff of the declaration, nothing touches the live server")
        if (staged.isEmpty()) { doc.para("none"); return }
        staged.forEach { c -> doc.bullet("${c.kind} ${c.target}: " + c.values.entries.joinToString(", ") { "${it.key} = ${it.value}" }) }
        val plan = DeclEdit.plan(decl, staged)
        plan.issues.forEach { doc.bullet((if (it.error) "REFUSED " else "note ") + it.target + ": " + it.message, 1) }
        plan.summary.forEach { doc.bullet("+ $it", 1) }
        if (plan.ok) doc.code(plan.patchText()) else doc.para("no patch while a change is refused or nothing differs")
    }

    private fun dns(doc: ReportMd.Doc, i: In) {
        val dns = i.decl.dns
        val drifts = drifts(dns, i.answers)
        doc.h2("DNS")
        doc.fact("Declarations", "${dns.zones.size} zones, ${dns.records.size} records (${dns.records.count { it.origin == "declared" }} declared, ${dns.records.count { it.origin == "derived" }} derived by the engine)")
        doc.fact("Sources", i.decl.sources.entries.joinToString(", ") { "${it.key} ${it.value.take(8)}" })
        doc.fact("Live answers", asOf(i.dnsAsOf, i.now) + "; drift ${drifts.values.count { it == DeclEdit.Drift.DRIFT }}, not read ${drifts.values.count { it == DeclEdit.Drift.NOT_READ }}")
        doc.fact("Live read error", i.dnsApiWhy.ifBlank { "none" })
        doc.gap()
        changes(doc, i.decl, i.stagedDns)
        topo(doc, RoutingTopo.dnsTopology(dns))
        doc.h3("Resolver settings (${dns.settings.size})")
        dns.settings.forEach { s -> doc.bullet("**${ReportMd.one(s.label)}**: ${s.value} (${s.source}, ${s.note.ifBlank { s.file.substringAfter(':') }})"); sec(doc, settingSheet(s), 1) }
        doc.gap()
        dns.zones.forEach { z ->
            val recs = dns.records.filter { it.zone == z.id }
            doc.h3("${z.name}: ${z.server}, ${z.kind}, ${recs.size} records (${z.declared} declared)" + (z.ttl?.let { ", ttl $it" } ?: ""))
            doc.fact("Source", "${z.sourceFile}" + if (z.generatedFile.isNotBlank()) " -> generated ${z.generatedFile}" else "")
            doc.gap()
            recs.forEach { r ->
                val d = drifts[r.id] ?: DeclEdit.Drift.NOT_READ
                doc.bullet("**${ReportMd.one(r.name)}  ${r.type}**: ${r.value} | ttl ${r.ttl ?: "-"} | ${r.origin} | live " +
                    (i.answers[r.id]?.joinToString(", ")?.ifBlank { "no answer" } ?: i.why[r.id]?.let { "${ReportMd.NOT_READ}: $it" } ?: ReportMd.NOT_READ) + " | ${d.word}")
                sec(doc, recordSheet(r, z, d, i.answers[r.id], i.why[r.id]), 1)
            }
            doc.gap()
        }
    }

    private fun caddy(doc: ReportMd.Doc, i: In) {
        val caddy = i.decl.caddy
        doc.h2("Caddy")
        doc.fact("Declarations", "${caddy.routes.size} routes on ${caddy.routes.map { it.host }.distinct().size} hosts, ${caddy.gates.size} gate entries")
        doc.fact("Sources", i.decl.sources.entries.joinToString(", ") { "${it.key} ${it.value.take(8)}" })
        doc.fact("Live status", asOf(i.caddyAsOf, i.now) + " (from this phone: a mesh-only route answers 403 off the mesh)")
        doc.gap()
        changes(doc, i.decl, i.stagedCaddy)
        topo(doc, RoutingTopo.caddyTopology(caddy))
        doc.h3("Auth gates: edge_auth (${caddy.gates.size})")
        doc.para(caddy.tiers.take(400))
        caddy.gates.forEach { g ->
            doc.bullet("**${ReportMd.one(g.host)}  ${g.scope}**: ${g.list} | ${g.reason}")
            if (g.paths.isNotEmpty()) doc.fact("Paths", g.paths.joinToString(" "), 1)
        }
        doc.gap()
        doc.h3("Routes (${caddy.routes.size}): host, route, upstream, gate, live status")
        caddy.routes.forEach { r ->
            val res = i.caddyResults[r.id]
            doc.bullet("**${ReportMd.one(r.host + r.basePath)}**: ${r.kind} | ${if (r.wgOnly) "mesh only" else "public"} | auth ${r.auth ?: "default"}" + (if (r.publicOpen) " | public_open" else "") +
                (if (r.stripAuthorization) " | strips Authorization" else "") + " | -> ${r.upstream} | live " + (res?.status?.toString() ?: if (res != null) "no answer" else ReportMd.NOT_READ))
            sec(doc, routeSheet(r, res), 1)
        }
        doc.gap()
    }

    fun build(i: In): String {
        val pub = RoutingModel.tally(i.publicRows, i.publicResults)
        val doc = ReportMd.Doc(TITLE)
        doc.meta("As of", "${ReportMd.stamp(i.now)} (generated); Public ${asOf(i.publicAsOf, i.now)}; Private ${asOf(i.privateAsOf, i.now)}; DNS live ${asOf(i.dnsAsOf, i.now)}; Caddy live ${asOf(i.caddyAsOf, i.now)}")
        doc.meta("Verdict", "Public: ${i.publicRows.size} endpoints, ${pub.probed} probed, declared gated but OPEN ${pub.leak}, down ${pub.down}; " +
            "Private: ${i.privateRows.size} endpoints, down ${RoutingModel.tally(i.privateRows, i.privateResults).down}; " +
            "DNS: ${i.decl.dns.records.size} records, drift ${drifts(i.decl.dns, i.answers).values.count { it == DeclEdit.Drift.DRIFT }}; Caddy: ${i.decl.caddy.routes.size} routes")
        doc.meta("Pages", "Public, Private, DNS, Caddy")
        doc.meta("Reading", "\"${ReportMd.NOT_READ}\" means no probe or read answered: never up and never down. Probed from this phone with no credential.")
        probed(doc, i, RoutingModel.Kind.PUBLIC, i.publicRows, i.publicResults, i.publicAsOf)
        probed(doc, i, RoutingModel.Kind.PRIVATE, i.privateRows, i.privateResults, i.privateAsOf)
        dns(doc, i)
        caddy(doc, i)
        return doc.render()
    }
}
