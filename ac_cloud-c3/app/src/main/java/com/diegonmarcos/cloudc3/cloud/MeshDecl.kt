package com.diegonmarcos.cloudc3.cloud

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * #2207 stage B: the wg-mesh/v1 snapshot (data/mesh.json) and its parse, moved out of Stacks.kt (BuildConfig, org.json) so the mesh pages and the fleet estate are shared
 * with the wasm page; same fields, same defaults as the SuperApp's Sections.mesh(). The document comes by name ([C3Doc.MESH_JSON]).
 */
object MeshDecl {
    data class MeshNode(
        val name: String,
        val role: String,
        val alias: String,
        val publicIp: String,
        val wgIp: String,
        val region: String,
        val provider: String,
        val os: String,
        val publicKeyFp: String,
        val portsPublic: List<String>,
        val wstunnelServer: Boolean,
        val wstunnelClient: Boolean,
    )
    data class MeshPeer(
        val from: String,
        val to: String,
        val allowedIps: List<String>,
        val keepalive: Int,
    )
    data class MeshTransport(
        val name: String,
        val label: String,
        val protocol: String,
        val port: Int,
        val endpoint: String,
        val primary: Boolean,
        val fallback: Boolean,
        val activePeers: Int,
        val useCase: String,
    )
    /** #1955 A one declared mesh route (mesh.json `routes`): which node reaches which subnet through which transport. */
    data class MeshRoute(val srcNode: String, val dstSubnet: String, val viaTransport: String)
    data class Mesh(
        val nodes: List<MeshNode>,
        val peers: List<MeshPeer>,
        val transports: List<MeshTransport>,
        /** #1955 A mesh.json `routes` and `health` (status, last snapshot), shown in the cards so the Table carries what the Graph draws */
        val routes: List<MeshRoute> = emptyList(),
        val healthStatus: String = "",
        val lastSnapshotAt: String = "",
    )

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private var cachedMesh: Mesh? = null

    private fun JsonObject.str(k: String, d: String = ""): String = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content ?: d
    private fun JsonObject.int(k: String, d: Int = 0): Int = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content?.toDoubleOrNull()?.toInt() ?: d
    private fun JsonObject.bool(k: String): Boolean = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content == "true"
    private fun JsonObject.arr(k: String): List<JsonObject> = (this[k] as? JsonArray).orEmpty().map { it as JsonObject }
    private fun JsonObject.strs(k: String): List<String> = (this[k] as? JsonArray).orEmpty().map { (it as? JsonPrimitive)?.content ?: it.toString() }  // getString coerced an object to its JSON text (ports_public may hold objects)

    /** The wg-mesh/v1 snapshot. A name missing from a node or a transport throws, as getString did. */
    fun mesh(): Mesh {
        cachedMesh?.let { return it }
        val root = json.parseToJsonElement(C3Data.document(C3Doc.MESH_JSON)) as JsonObject
        val nodes = root.arr("nodes").map { n ->
            MeshNode(
                name = n.str("name").also { require(n.containsKey("name")) }, role = n.str("role", "spoke"), alias = n.str("alias"), publicIp = n.str("public_ip"), wgIp = n.str("wg_ip"),
                region = n.str("region"), provider = n.str("provider"), os = n.str("os"), publicKeyFp = n.str("public_key_fp"), portsPublic = n.strs("ports_public"),
                wstunnelServer = n.bool("wstunnel_server"), wstunnelClient = n.bool("wstunnel_client"),
            )
        }
        val peers = root.arr("peers").map { p -> MeshPeer(p.str("from"), p.str("to"), p.strs("allowed_ips"), p.int("persistent_keepalive")) }
        val transports = root.arr("transports").map { t ->
            val name = t.str("name").also { require(t.containsKey("name")) }
            MeshTransport(name, t.str("label", name), t.str("protocol", "udp"), t.int("port", 51820), t.str("endpoint"), t.bool("primary"), t.bool("fallback"), t.int("active_peers"), t.str("use_case"))
        }
        val routes = root.arr("routes").map { r -> MeshRoute(r.str("src_node"), r.str("dst_subnet"), r.str("via_transport")) }
        val health = root["health"] as? JsonObject
        return Mesh(nodes, peers, transports, routes, health?.str("status").orEmpty(), health?.str("last_snapshot_at").orEmpty()).also { cachedMesh = it }
    }
}
