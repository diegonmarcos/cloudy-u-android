package com.diegonmarcos.superapp.network

import org.json.JSONObject

/**
 * #2136 which fleet host a configured WireGuard peer is: the name the Mesh card prints and whether the fleet still uses it.
 * The data is declared (build.json::ui.mesh_page.fleet_peers, read from the baked UI_MESH_PAGE_B64, plus the peers of
 * ui.wireguard_default the service passes in), never a literal here. A peer is matched by its public key first, then by the
 * host of its endpoint, so an imported config whose peers are named "peer-1" still resolves to "oci-analytics".
 */
object FleetPeers {

    const val ACTIVE = "active"
    const val STANDBY = "standby"
    const val RETIRED = "retired"
    const val RELAUNCHING = "relaunching"

    /** [host]: the endpoint's host without port; [mesh]: the WireGuard mesh it belongs to ("wg0", "wg-public"); [status]: active | standby | retired. */
    data class Known(val name: String, val mesh: String, val host: String, val publicKey: String, val status: String = ACTIVE)

    /** The declaration's `peers` array; unreadable text is an empty list. */
    fun parse(json: String): List<Known> = runCatching {
        val a = JSONObject(json).optJSONArray("peers") ?: return emptyList()
        (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            Known(o.optString("name"), o.optString("mesh"),
                hostOf(o.optString("endpoint")).ifEmpty { o.optString("host") }, o.optString("public_key"),
                o.optString("status").ifBlank { ACTIVE })
        }.filter { it.name.isNotBlank() }
    }.getOrDefault(emptyList())

    /** "129.151.228.66:51821" -> "129.151.228.66"; "[2603::1]:51821" -> "2603::1"; a bare host stays. */
    fun hostOf(endpoint: String): String {
        val e = endpoint.trim()
        if (e.startsWith("[")) return e.substringAfter('[').substringBefore(']')
        return if (e.count { it == ':' } == 1) e.substringBefore(':') else e
    }

    /** The declared peer [publicKey] / [endpoint] is, or null. A blank key or host never matches. */
    fun resolve(publicKey: String, endpoint: String, known: List<Known>): Known? {
        if (publicKey.isNotBlank()) known.firstOrNull { it.publicKey == publicKey }?.let { return it }
        val h = hostOf(endpoint)
        return if (h.isEmpty()) null else known.firstOrNull { it.host == h }
    }
}
