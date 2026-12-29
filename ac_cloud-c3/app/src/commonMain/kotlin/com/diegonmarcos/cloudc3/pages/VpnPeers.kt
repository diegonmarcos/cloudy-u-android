package com.diegonmarcos.cloudc3.pages

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

/**
 * #2167 Network > VPN > Peers: the peers grouped Hub | VMs | Devices | Undeclared | Retired, a row and a detail sheet each. Pure Kotlin.
 *
 * Peers are read through ONE provider: the declared half is the mesh peer SoT mirror (data/mesh_peers.json, schema wg-mesh-peers/v2: class, status,
 * aliases, CI identities pending retirement), the live half is the hub read ([VpnFramework.peers]) and the reconciler report of the c3 API
 * (GET /security/wireguard/reconcile). Repointing the source is a change of [parse] and [parseReconcile] only.
 */
object VpnPeers {

    enum class Group(val label: String) { HUB("Hub"), VM("VMs"), DEVICE("Devices"), UNDECLARED("Undeclared"), RETIRED("Retired") }

    data class DeclPeer(
        val id: String, val cls: String, val status: String, val aliases: List<String>, val legacyCi: Boolean, val retireStep: Int?, val note: String,
        val meshes: Map<String, MeshFacts>,
    )
    data class MeshFacts(val role: String, val ip4: String, val fingerprint: String, val endpoint: String)
    /** One declared mesh (wg0, wg-public): its subnets, the hub peer id and the hub's VM id, and the member peer ids. */
    data class MeshDecl(val id: String, val subnet: String, val subnetV6: String, val hub: String, val hubVm: String, val members: List<String>)
    data class Decl(
        val schema: String = "", val sotFile: String = "", val sotSha: String = "", val rule: String = "", val peers: List<DeclPeer> = emptyList(),
        val meshes: List<MeshDecl> = emptyList(),
    ) {
        val declared: Boolean get() = peers.isNotEmpty()
    }

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private fun JsonObject.s(k: String) = (this[k] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull.orEmpty()
    private fun JsonObject.a(k: String) = (this[k] as? JsonArray).orEmpty()
    private fun JsonObject.o(k: String) = this[k] as? JsonObject

    /** The declared peers of data/mesh_peers.json; never throws (an unreadable file is an empty declaration, said by the header). */
    fun parse(text: String): Decl {
        val root = runCatching { json.parseToJsonElement(text) }.getOrNull() as? JsonObject ?: return Decl()
        val peers = root.a("peers").mapNotNull { it as? JsonObject }.map { p ->
            DeclPeer(
                p.s("id"), p.s("class"), p.s("status"), p.a("aliases").mapNotNull { (it as? JsonPrimitive)?.contentOrNull }, (p["legacy_ci_identity"] as? JsonPrimitive)?.booleanOrNull ?: false,
                (p["retire_step"] as? JsonPrimitive)?.intOrNull, p.s("note"),
                p.o("meshes")?.entries.orEmpty().associate { (k, v) -> k to (v as? JsonObject).let { m -> MeshFacts(m?.s("role").orEmpty(), m?.s("ip4").orEmpty(), m?.s("key_fingerprint").orEmpty(), m?.s("endpoint").orEmpty()) } },
            )
        }
        val sot = root.o("sot")
        val meshes = root.o("meshes")?.entries.orEmpty().mapNotNull { (k, v) -> (v as? JsonObject)?.let { m ->
            MeshDecl(k, m.s("subnet"), m.s("subnet_v6"), m.s("hub"), m.s("hub_vm"), m.a("members").mapNotNull { (it as? JsonPrimitive)?.contentOrNull })
        } }
        return Decl(root.s("schema"), sot?.s("file").orEmpty(), sot?.s("sha256").orEmpty(), root.s("rule"), peers, meshes)
    }

    /** The declared peer a live row names: by its id, or by an alias (surface = surface-pro8). */
    fun declPeer(row: VpnFramework.PeerRow, decl: Decl): DeclPeer? {
        val n = row.name.lowercase()
        return decl.peers.firstOrNull { it.id.lowercase() == n } ?: decl.peers.firstOrNull { p -> p.aliases.any { it.lowercase() == n } }
    }

    fun groupOf(row: VpnFramework.PeerRow, decl: Decl): Group {
        if (!row.declared) return Group.UNDECLARED
        val p = declPeer(row, decl)
        return when {
            p == null -> if (row.role == "hub") Group.HUB else if (row.role == "client") Group.DEVICE else Group.VM
            p.status == "retired" -> Group.RETIRED
            p.cls == "hub" -> Group.HUB
            p.cls == "vm" -> Group.VM
            else -> Group.DEVICE
        }
    }

    /** The word a row carries beside its group: a CI identity pending retirement says so; a standby VM too. */
    fun badge(row: VpnFramework.PeerRow, decl: Decl): String {
        val p = declPeer(row, decl) ?: return ""
        return when {
            p.legacyCi -> "CI identity, retiring" + (p.retireStep?.let { " (step $it)" } ?: "")
            p.status == "standby" || row.role == VpnFramework.STANDBY_ROLE -> "standby"
            else -> ""
        }
    }

    /** Declared peers no live row names, of one group (Retired lists the retired ones even though no hub holds them). */
    fun declaredOnly(rows: List<VpnFramework.PeerRow>, decl: Decl, group: Group): List<DeclPeer> =
        decl.peers.filter { it.status != "standby" }.filter { p -> rows.none { declPeer(it, decl)?.id == p.id } }.filter {
            when (group) { Group.RETIRED -> it.status == "retired"; Group.HUB -> it.status != "retired" && it.cls == "hub"; Group.VM -> it.status != "retired" && it.cls == "vm"; Group.DEVICE -> it.status != "retired" && it.cls == "device"; else -> false }
        }

    /** Every field of a peer's detail sheet as label to value: the declared facts, then the live ones. */
    fun sheet(row: VpnFramework.PeerRow, decl: Decl): List<Pair<String, String>> {
        val p = declPeer(row, decl)
        val m = p?.meshes?.get(row.mesh)
        return listOf(
            "Group" to groupOf(row, decl).label,
            "Mesh SoT id" to (p?.id ?: "not in the SoT"), "Class" to (p?.cls ?: "-"), "Status" to (p?.status ?: "-"), "Aliases" to (p?.aliases?.joinToString(", ").orEmpty().ifBlank { "-" }),
            "CI identity" to (if (p?.legacyCi == true) "yes, pending retirement" + (p.retireStep?.let { " (step $it)" } ?: "") else "no"), "Note" to (p?.note.orEmpty().ifBlank { "-" }),
            "Declared address" to (m?.ip4 ?: row.wgIp.ifBlank { "-" }), "Declared key" to (m?.fingerprint ?: row.fingerprint.ifBlank { "-" }), "Declared endpoint" to (m?.endpoint.orEmpty().ifBlank { "-" }),
            "Mesh" to row.mesh, "Declared" to if (row.declared) "yes" else "NO", "Role" to row.role.ifBlank { "-" },
            "Seen by" to "the hub of ${row.mesh}: " + (row.ageS?.let { "handshake ${it}s ago" } ?: "no handshake") + ", endpoint ${row.endpoint.ifBlank { "-" }}, arriving via ${row.via.ifBlank { "-" }}",
            "Counters" to row.transfer.ifBlank { "-" }, "Keepalive" to row.keepalive.ifBlank { "-" }, "Allowed IPs" to row.allowedIps.joinToString(", ").ifBlank { "-" },
            "Verdict" to row.evidence,
            // #2468 no source declares a key's age; the only rotation state declared is a retiring CI identity
            "Key age" to "not declared",
            "Key rotation" to if (p?.legacyCi == true) "retiring" + (p.retireStep?.let { " (step $it)" } ?: "") else "none declared",
        )
    }

    // ── the reconciler (GET /security/wireguard/reconcile) ──

    data class ReconHost(val vm: String, val ok: Boolean, val error: String, val generatedAt: String, val mode: String, val undeclared: List<String>)
    data class Recon(val hosts: List<ReconHost>, val undeclaredTotal: Int?, val allRead: Boolean, val standby: List<String>)

    private fun short(key: String) = if (key.length > 12) key.take(5) + "\u2026" + key.takeLast(5) else key

    fun parseReconcile(text: String): Recon? {
        val root = runCatching { json.parseToJsonElement(text) }.getOrNull() as? JsonObject ?: return null
        val hosts = root.a("hosts").mapNotNull { it as? JsonObject }.map { h ->
            val report = h.o("report")
            val und = report?.o("interfaces")?.entries.orEmpty().flatMap { (_, i) -> (i as? JsonObject)?.a("undeclared").orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.map(::short) }
            ReconHost(h.s("vm"), (h["ok"] as? JsonPrimitive)?.booleanOrNull ?: false, h.s("error"), report?.s("generated_at").orEmpty(), report?.s("mode").orEmpty(), und)
        }
        return Recon(hosts, (root["undeclared_total"] as? JsonPrimitive)?.intOrNull, (root["all_read"] as? JsonPrimitive)?.booleanOrNull ?: false, root.a("standby").mapNotNull { (it as? JsonPrimitive)?.contentOrNull })
    }

    /** One line per host: "undeclared: N as of T", or "Not read: why" for a host with no report (never a 0). */
    fun reconLines(r: Recon): List<String> = r.hosts.map { h ->
        if (!h.ok) "${h.vm}: Not read: ${h.error.ifBlank { "no report yet" }}"
        else "${h.vm}: undeclared: ${h.undeclared.size}" + (if (h.undeclared.isNotEmpty()) " (${h.undeclared.joinToString(", ")})" else "") + " as of ${h.generatedAt.ifBlank { "?" }}" + (if (h.mode.isNotBlank()) ", ${h.mode}" else "")
    }
}
