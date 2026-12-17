package com.diegonmarcos.cloudc3.pages

import kotlinx.serialization.json.JsonObject

/**
 * #2167 The VPN report: ONE Markdown document of every Network > VPN page (Health with Probes inside, Topo, Tiers, Peers, Keys), built through the shared
 * [ReportMd] from exactly what the pages read: the same declaration ([VpnFramework.Decl]), the same readings ([VpnFramework.Readings]), the same evaluators
 * ([VpnFramework.evaluate], [VpnFramework.peers], [VpnFramework.keys], [VpnFramework.tierCards]) and the same mesh peer SoT ([VpnPeers]). The console block
 * of the older export ([VpnFramework.text]) is reused verbatim as the last section. Both meshes, every peer field. Key material is only ever the
 * fingerprints the pages display; [ReportMd.scrub] is the second lock. A source with no reading says "Not read" with its error.
 */
object VpnReport {
    const val KIND = "vpn"
    const val TITLE = "Cloud C3 VPN report"

    /** Everything the VPN pages read. [sel] is the mesh selector (the report uses [VpnFramework.BOTH]: both meshes). */
    data class In(
        val decl: VpnFramework.Decl, val readings: VpnFramework.Readings, val baseline: String, val prevTransfers: Map<String, String>?,
        val mesh: JsonObject, val cfg: VpnModel.Cfg, val peerDecl: VpnPeers.Decl, val recon: VpnPeers.Recon?, val reconWhy: String, val sel: String = VpnFramework.BOTH,
    )

    private fun readState(ok: Boolean, atMs: Long, why: String, now: Long): String =
        if (ok) "Read ${VpnFramework.age(atMs, now)}" + if (atMs > 0) " (${ReportMd.stamp(atMs)})" else "" else "${ReportMd.NOT_READ}: ${why.ifBlank { "no reading" }}"

    fun build(i: In): String {
        val d = i.decl; val r = i.readings
        val cells = VpnFramework.evaluate(d, r, i.sel)
        val doc = ReportMd.Doc(TITLE)
        doc.meta("As of", "${ReportMd.stamp(r.nowMs)} (generated); declaration v${d.version}, declared ${d.declaredAt}")
        doc.meta("Verdict", d.selected(i.sel).joinToString("; ") { m -> "${m.id} (${m.label}): ${VpnFramework.verdict(d, cells, m.id).text}" })
        doc.meta("Pages", "Health (Probes inside), Topo, Tiers, Peers, Keys")
        doc.meta("Meshes", d.selected(i.sel).joinToString(", ") { it.id })
        doc.meta("Reading", "\"${ReportMd.NOT_READ}\" and UNTESTED mean no source gave a reading: never up and never down. Keys are fingerprints only; a key value is never read or shown.")

        sources(doc, i)
        health(doc, i, cells)
        probes(doc, i, cells)
        topo(doc, i)
        tiers(doc, i, cells)
        peers(doc, i)
        keys(doc, i, cells)

        doc.h2("Console report (the export text of the VPN console, public addresses masked)")
        doc.code(VpnFramework.text(d, cells, r, i.sel, i.baseline))
        return doc.render()
    }

    private fun sources(doc: ReportMd.Doc, i: In) {
        val r = i.readings
        doc.h2("Sources")
        val pd = i.peerDecl
        doc.table(listOf("Source", "State"), listOf(
            listOf("hub read (GET /security/wireguard)", readState(r.wg != null, r.wgAtMs, r.wgWhy, r.nowMs)),
            listOf("this phone's links", readState(r.link != null, r.link?.atMs ?: 0L, r.linkWhy, r.nowMs)),
            listOf("tunnel app DNS report", readState(r.tunnel != null, r.tunnel?.atMs ?: 0L, r.tunnelWhy, r.nowMs)),
            listOf("tunnel app mesh report", readState(r.report != null, r.report?.atMs ?: 0L, r.reportWhy, r.nowMs)),
            listOf("on-device probes", if (r.probes.isEmpty()) "${ReportMd.NOT_READ}: not run yet" else "Run ${VpnFramework.age(r.probesAtMs, r.nowMs)} (${r.probes.size} results)"),
            listOf("reconciler (GET /security/wireguard/reconcile)", if (i.recon != null) "Read" else "${ReportMd.NOT_READ}: ${i.reconWhy.ifBlank { "not read yet" }}"),
            listOf("mesh peer SoT (${pd.sotFile.ifBlank { "data/mesh_peers.json" }})", if (pd.declared) "Declared: ${pd.schema}, sha ${pd.sotSha.take(12)}, ${pd.peers.size} peers" else "${ReportMd.NOT_READ}: data/mesh_peers.json is missing or unreadable"),
        ))
    }

    private fun cellRows(d: VpnFramework.Decl, cells: List<VpnFramework.Cell>, now: Long): List<List<String>> =
        cells.map { c -> listOf(c.id, c.label + if (c.mesh.isBlank()) "" else " (${c.mesh})", d.word(c.state, c.dep), c.tier.ifBlank { "-" }, c.layer, c.evidence, "${c.source}, ${VpnFramework.age(c.atMs, now)}") }

    private val CELL_HEAD = listOf("Row", "Label", "State", "Tier", "Layer", "Evidence", "Source")

    private fun layerRows(doc: ReportMd.Doc, d: VpnFramework.Decl, cells: List<VpnFramework.Cell>, layers: List<String>, now: Long) {
        d.layers.filter { it.id in layers }.forEach { l ->
            val mine = cells.filter { it.layer == l.id }
            if (mine.isEmpty()) return@forEach
            doc.h4("${l.id} ${l.label} (${mine.size}): ${VpnFramework.tally(d, mine)}")
            doc.table(CELL_HEAD, cellRows(d, mine, now))
        }
    }

    private fun matrix(doc: ReportMd.Doc, d: VpnFramework.Decl, cells: List<VpnFramework.Cell>, sel: String) {
        fun word(x: VpnFramework.MatrixCell) = x.state?.let { d.state(it).short + if (x.total > 1) " ${x.pass}/${x.total}" else "" } ?: "-"
        d.selected(sel).forEach { m ->
            val mx = VpnFramework.matrix(d, cells, m.id)
            doc.h4("Tier x layer: ${m.id} (${m.label}, ${m.cidr}, ${m.cidr6}, hub ${m.hubAlias})")
            doc.table(listOf("Layer") + d.tiers.map { it.id }, mx.rows.map { row -> listOf("${row.layer.id} ${row.layer.label}") + d.tiers.map { t -> word(row.cells[t.id] ?: VpnFramework.MatrixCell(null, 0, 0)) } } +
                mx.strips.map { (s, x) -> listOf(s.label, word(x)) + List(maxOf(0, d.tiers.size - 1)) { "" } })
        }
    }

    private fun health(doc: ReportMd.Doc, i: In, cells: List<VpnFramework.Cell>) {
        val d = i.decl; val r = i.readings
        doc.h2("Health")
        doc.fact("Tally", VpnFramework.tally(d, cells))
        val causes = VpnFramework.causes(d, cells)
        doc.fact("Root causes", VpnFramework.causesLine(causes))
        doc.fact("Declaration", "v${d.version}, declared ${d.declaredAt} · hub read ${VpnFramework.age(r.wgAtMs, r.nowMs)} · tunnel app report ${VpnFramework.age(r.tunnel?.atMs ?: 0, r.nowMs)} · links ${VpnFramework.age(r.link?.atMs ?: 0, r.nowMs)} · probes ${VpnFramework.age(r.probesAtMs, r.nowMs)}")
        doc.fact("Mesh report", VpnFramework.reportLine(d, r))
        doc.gap()
        d.selected(i.sel).forEach { m ->
            val v = VpnFramework.verdict(d, cells, m.id)
            doc.h3("Layered verdict: ${m.id} (first failing layer wins): ${v.text}")
            doc.table(listOf("Input", "Rows", "Holds"), v.inputs.map { (inp, value) ->
                listOf(inp.label, inp.rows.joinToString(", ") { it.replace("{mesh}", m.id) }, when (value) { true -> "holds"; false -> "FAILED"; null -> d.word(VpnFramework.St.UNTESTED) })
            })
            if (v.unverified.isNotEmpty()) doc.fact("Unverified", v.unverified.joinToString(", "))
            doc.gap()
        }
        doc.h3("Root causes (${causes.size}), de-duplicated")
        if (causes.isEmpty()) doc.para("No failing row. Rows with no reading are UNTESTED, not healthy.")
        causes.forEach { k ->
            doc.bullet("**${k.id}: ${k.label}** (${k.rows.size} row${if (k.rows.size == 1) "" else "s"})")
            doc.fact("Rows", k.rows.joinToString(", "), 1)
            if (k.fix.isNotBlank()) doc.fact("Fix", k.fix, 1)
            d.actions.firstOrNull { it.id == k.action }?.let { doc.fact("Action", "${it.label}: ${it.what}", 1) }
        }
        doc.gap()
        val facts = VpnFramework.facts(d, cells, r, i.sel)
        val base = VpnFramework.decodeBaseline(i.baseline)
        doc.h3("This run against the last run with no red row" + (base?.let { " (${VpnFramework.age(it.first, r.nowMs)})" } ?: " (none recorded yet)"))
        doc.table(listOf("Fact", "Now", "Was"), facts.map { (k, v) -> listOf(k, v, base?.second?.get(k)?.takeIf { it != v } ?: "") })
        doc.h3("Rows")
        layerRows(doc, d, cells, d.page("health")?.layers.orEmpty(), r.nowMs)
        doc.h3("Health lines of the older view (#2011), kept whole")
        val lines = VpnModel.health(i.mesh, r.wg, r.wgWhy, r.probes, i.cfg)
        doc.table(listOf("Line", "State", "Detail"), lines.map { listOf(it.label, it.state.name.lowercase(), it.detail) })
        actions(doc, d, "vpn_health")
    }

    private fun actions(doc: ReportMd.Doc, d: VpnFramework.Decl, page: String) {
        val list = d.actions.filter { page in it.pages }
        if (list.isEmpty()) return
        doc.h3("Management (${list.size}); effect boundary: " + d.effects.entries.joinToString(", ") { "${it.key} ${it.value}" })
        doc.table(listOf("Action", "Effect", "Available", "What", "Read back"), list.map { a ->
            listOf(a.label, a.effect + if (a.confirm) ", confirm" else "", if (a.backing.isBlank()) "no: " + (d.source(a.source).missing.ifBlank { "declaration only" }) else "yes", a.what, a.readback)
        })
    }

    private fun probes(doc: ReportMd.Doc, i: In, cells: List<VpnFramework.Cell>) {
        val d = i.decl; val r = i.readings
        doc.h2("Health > Probes")
        val pr = d.page("probes")
        matrix(doc, d, cells, i.sel)
        layerRows(doc, d, cells, pr?.layers.orEmpty().filter { it !in d.page("health")?.layers.orEmpty() }, r.nowMs)
        doc.h3("Probe suite (${i.cfg.probes.size})")
        doc.table(listOf("Probe", "Result", "Time", "Detail"), i.cfg.probes.map { id ->
            val p = r.probes.firstOrNull { it.id == id }
            listOf(id, when (p?.ok) { true -> "ok"; false -> "failed"; null -> "not run" }, p?.let { "${it.ms} ms" } ?: "-", p?.detail ?: "not run")
        })
        doc.fact("Probes run", VpnFramework.age(r.probesAtMs, r.nowMs))
        actions(doc, d, "vpn_probes")
    }

    private fun topo(doc: ReportMd.Doc, i: In) {
        val d = i.decl; val r = i.readings; val pd = i.peerDecl
        doc.h2("Topo")
        doc.para("Hub, VMs and devices over the meshes, from the mesh SoT and the live hub read.")
        val rows = VpnFramework.peers(d, i.mesh, r, i.sel, i.prevTransfers)
        d.selected(i.sel).forEach { m ->
            doc.h3("${m.id} (${m.label}): ${m.cidr}, ${m.cidr6}, hub ${m.hubAlias} ${m.hub} / ${m.hub6}, port ${m.port}")
            doc.fact("Hub VM", m.hubVm); doc.fact("Resolver", m.resolver); doc.fact("Endpoints", m.endpoints.joinToString(", ").ifBlank { "none declared" })
            doc.gap()
            val live = rows.filter { it.mesh == m.id }
            doc.table(listOf("Peer", "Group", "Role", "Address", "State", "Handshake", "Endpoint"), live.map { x ->
                listOf(x.name, VpnPeers.groupOf(x, pd).label, x.role, x.wgIp, d.word(x.state), x.ageS?.let { "${it}s ago" } ?: "none", x.endpoint)
            })
            val md = pd.meshes.firstOrNull { it.id == m.id }
            if (md != null) doc.fact("SoT members", md.members.joinToString(", ")).gap()
        }
        pd.peers.filter { it.status == "standby" }.forEach { doc.bullet("Standby, not a peer: ${it.id} (declared in the mesh SoT, no tunnel is expected)") }
    }

    private fun tiers(doc: ReportMd.Doc, i: In, cells: List<VpnFramework.Cell>) {
        val d = i.decl; val r = i.readings
        doc.h2("Tiers")
        val tiers = VpnModel.tiers(i.mesh, r.wg, r.wgWhy, r.probes, i.cfg)
        doc.fact("Active path", VpnModel.activePath(tiers))
        doc.fact("Fallback order", d.fallbackOrder.joinToString(" > "))
        doc.gap()
        val cards = VpnFramework.tierCards(d, cells, r, i.sel)
        doc.h3("Tiers, declared and live (${cards.size})")
        cards.forEach { k ->
            doc.bullet("**${k.tier.id} ${k.tier.label}**: ${k.state}")
            doc.fact("What", k.tier.what, 1)
            doc.fact("Declared", "${if (k.tier.enabled) "enabled" else "disabled"} · priority ${k.tier.priority} · ${if (k.tier.provisioned) "provisioned" else "not provisioned"} · MTU ${k.mtuDeclared}", 1)
            doc.fact("Endpoints", k.endpoints.joinToString(", ").ifBlank { "none declared" }, 1)
            doc.fact("Prerequisites", k.tier.prereq.joinToString(", ").ifBlank { "none" }, 1)
            doc.fact("Live", "${k.state} · link MTU ${k.mtuLive}", 1)
            k.evidence.forEach { doc.fact("Evidence", it, 1) }
            k.drift.forEach { doc.fact("Drift", it, 1) }
        }
        doc.gap()
        matrix(doc, d, cells, i.sel)
        doc.h3("Tiers of the older view (#2011), kept whole")
        doc.table(listOf("Tier", "State", "Active", "Detail"), tiers.map { listOf(it.label, it.state.name.lowercase(), if (it.active) "active" else "", it.detail) })
        actions(doc, d, "vpn_tiers")
    }

    private fun peers(doc: ReportMd.Doc, i: In) {
        val d = i.decl; val r = i.readings; val pd = i.peerDecl
        doc.h2("Peers")
        doc.fact("Declared by", if (pd.declared) "${pd.sotFile} (${pd.schema}, sha ${pd.sotSha.take(12)}): ${pd.peers.size} peers, hub ${pd.peers.count { it.cls == "hub" }}, VMs ${pd.peers.count { it.cls == "vm" }}, devices ${pd.peers.count { it.cls == "device" && it.status != "retired" }}, retired ${pd.peers.count { it.status == "retired" }}"
            else "${ReportMd.NOT_READ}: data/mesh_peers.json is missing or unreadable; peers are grouped by their declared role")
        if (pd.rule.isNotBlank()) doc.fact("Rule", pd.rule)
        val recon = i.recon
        if (recon == null) doc.fact("Reconciler", "${ReportMd.NOT_READ}: ${i.reconWhy.ifBlank { "not read yet" }}") else VpnPeers.reconLines(recon).forEach { doc.fact("Reconciler", it) }
        doc.gap()
        val rows = VpnFramework.peers(d, i.mesh, r, i.sel, i.prevTransfers)
        d.selected(i.sel).forEach { m ->
            val mine = rows.filter { it.mesh == m.id }
            doc.h3("Peers of ${m.id} (${mine.size}): ${m.cidr}, ${m.cidr6}, hub ${m.hubAlias} ${m.hub} / ${m.hub6}, port ${m.port}; verdict = handshake and counters only")
            VpnPeers.Group.values().forEach { g ->
                val inG = mine.filter { VpnPeers.groupOf(it, pd) == g }
                val only = VpnPeers.declaredOnly(mine, pd, g).filter { it.meshes.containsKey(m.id) }
                if (inG.isEmpty() && only.isEmpty()) return@forEach
                doc.h4("${g.label} (${inG.size + only.size})")
                inG.forEach { x ->
                    val badge = VpnPeers.badge(x, pd)
                    doc.bullet("**${x.name}**${if (x.thisPhone) " (this phone)" else ""}${if (badge.isNotBlank()) " [$badge]" else ""}: ${d.word(x.state)}")
                    // every field of the row and of its detail sheet
                    doc.fact("IPv4", x.wgIp.ifBlank { "-" }, 1)
                    doc.fact("ULA", x.allowedIps.firstOrNull { ':' in it } ?: "not in the hub's allowed IPs", 1)
                    doc.fact("Present on the hub", when (x.present) { true -> "yes"; false -> "NO"; null -> ReportMd.NOT_READ }, 1)
                    doc.fact("Moving", when (x.moving) { true -> "yes"; false -> "no"; null -> "one sample" }, 1)
                    doc.fact("This phone", if (x.thisPhone) "yes" else "no", 1)
                    VpnPeers.sheet(x, pd).forEach { (k, v) -> doc.fact(k, v, 1) }
                }
                only.forEach { o ->
                    val f = o.meshes[m.id]
                    doc.bullet("**${o.id}**${if (o.legacyCi) " [CI identity, retiring" + (o.retireStep?.let { " (step $it)" } ?: "") + "]" else ""}: declared in the mesh SoT, not in this console's peer list")
                    doc.fact("Class", o.cls, 1); doc.fact("Status", o.status, 1); doc.fact("Aliases", o.aliases.joinToString(", "), 1)
                    doc.fact("Declared address", f?.ip4.orEmpty(), 1); doc.fact("Declared key", f?.fingerprint.orEmpty(), 1); doc.fact("Declared endpoint", f?.endpoint.orEmpty(), 1)
                    doc.fact("Note", o.note, 1)
                }
            }
            doc.gap()
        }
        doc.h3("Peers of the older view (#2011), kept whole")
        val legacy = VpnModel.peers(i.mesh, r.wg, i.cfg)
        if (r.wg == null) doc.para("${ReportMd.NOT_READ}: ${r.wgWhy}")
        doc.table(listOf("Peer", "VM", "Fresh", "Handshake", "Endpoint", "Allowed IPs", "Last seen", "Transfer", "Via"), legacy.map {
            listOf(it.name, it.vm, if (it.fresh) "fresh" else "stale", it.ageS?.let { a -> "${a}s" } ?: "never", it.endpoint, it.allowedIps.joinToString(","), it.lastSeen, it.transfer, it.tier)
        })
        actions(doc, d, "vpn_peers")
    }

    private fun keys(doc: ReportMd.Doc, i: In, cells: List<VpnFramework.Cell>) {
        val d = i.decl; val r = i.readings
        doc.h2("Keys")
        doc.para("Fingerprint and status only, never a value.")
        val rows = VpnFramework.keys(d, i.mesh, cells, r)
        doc.h3("Keys and credentials (${rows.size})")
        rows.forEach { k ->
            doc.bullet("**${k.label}**: ${d.word(k.state)}")
            doc.fact("Fingerprint", k.fingerprint, 1)
            doc.fact("Evidence", k.evidence, 1)
            k.fields.forEach { (n, v) -> doc.fact(n, v, 1) }
            doc.fact("Source", k.source, 1)
            if (k.actions.isNotEmpty()) doc.fact("Actions", k.actions.joinToString(", "), 1)
        }
        doc.gap()
        doc.h3("Keys of the older view (#2011), kept whole")
        doc.table(listOf("Name", "Fingerprint", "Status"), VpnModel.keys(i.mesh, r.probes).map { listOf(it.name, it.fingerprint, it.status) })
        actions(doc, d, "vpn_keys")
    }
}
