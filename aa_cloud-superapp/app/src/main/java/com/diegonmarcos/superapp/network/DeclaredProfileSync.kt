package com.diegonmarcos.superapp.network

import android.content.Context
import com.diegonmarcos.superapp.BuildConfig
import com.wireguard.android.backend.Tunnel
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * #2166 The mesh profile follows its declaration by itself. The profiles every phone should run are declared in the
 * fleet SoT (cloudy-t-infra mesh.json, rendered into superapp-wireguard-profiles.json: one redacted wg-quick text per
 * device and profile id, `<PROVIDED_BY_DEVICE>` where the PrivateKey goes). Until now a changed declaration reached a
 * phone only when its owner re-imported a file by hand, so a phone kept the pre-#2124 two-peer profile (10.0.0.0/24 sent
 * to the lost wg0 hub) and every mesh-only TCP connection died after 20 s.
 *
 * [plan] is pure: it picks THIS device's block by its own wg address, matches each declared profile id to a stored profile
 * (or to the tunnel that is up), and reports what must be rewritten. [sync] fetches the declaration over https (it holds no
 * secret and needs no mesh), stores the declared text (key stripped, this phone's key stays in its one slot), re-activates
 * the active profile when its text or its live peer set differs and brings the tunnel up again on it. Same parser, same
 * [WireGuardPrefs.activateProfile], same bring-up as the Mesh page's Apply; nothing here is a second tunnel path.
 */
object DeclaredProfileSync {

    data class Plan(
        /** The device block's peer id; null when no declared block carries one of this phone's addresses. */
        val device: String?,
        /** The stored set after the sync (unchanged names included). */
        val profiles: Map<String, String>,
        /** Stored names whose text was rewritten or added. */
        val changed: List<String>,
        /** The active profile's name when it must be re-activated (text changed or live peers differ), else null. */
        val reactivate: String?,
    )

    private val addressLine = Regex("(?m)^\\s*Address\\s*=\\s*(.*)$")
    private val keyLine = Regex("(?m)^\\s*PublicKey\\s*=\\s*(\\S+)")

    /** "10.0.0.10/24, fd0c:1d00::10/64" -> {"10.0.0.10", "fd0c:1d00::10"}. */
    internal fun hostAddrs(address: String): Set<String> =
        address.split(',').map { it.trim().substringBefore('/') }.filter { it.isNotEmpty() }.toSet()

    internal fun addressesOf(conf: String): Set<String> = addressLine.find(conf)?.groupValues?.get(1)?.let(::hostAddrs).orEmpty()

    internal fun peerKeysOf(conf: String): Set<String> = keyLine.findAll(conf).map { it.groupValues[1] }.toSet()

    /** The text without comments, blank lines or the key value: what makes two profile texts the same profile. */
    internal fun norm(conf: String): String = conf.lines().map { it.trim() }
        .filter { it.isNotEmpty() && !it.startsWith("#") }
        .joinToString("\n") { if (it.startsWith("PrivateKey")) "PrivateKey = ${WireGuardPrefs.PROVIDED_BY_DEVICE}" else it }

    /** Does stored name [name] ("config-v4-split", "wg-v4-split", "v4-split") hold the declared profile [id]? */
    internal fun isProfile(name: String, id: String): Boolean {
        val n = name.substringAfterLast('/').removeSuffix(".conf")
        return n == id || n.endsWith("-$id")
    }

    /**
     * [declaredJson] is superapp-wireguard-profiles.json; [myAddress] this phone's Address line; [stored] / [active] /
     * [tunnelName] its profile set; [livePeerKeys] the public keys of the tunnel config it holds now.
     */
    fun plan(declaredJson: String, myAddress: String, stored: Map<String, String>, active: String, tunnelName: String, livePeerKeys: Set<String>): Plan {
        val mine = hostAddrs(myAddress)
        val none = Plan(null, stored, emptyList(), null)
        val all = runCatching { JSONObject(declaredJson).getJSONObject("profiles") }.getOrNull() ?: return none
        var device: String? = null
        var block: JSONObject? = null
        for (peer in all.keys()) {
            val b = all.optJSONObject(peer) ?: continue
            val hit = b.keys().asSequence().any { id -> addressesOf(b.optJSONObject(id)?.optString("config_text").orEmpty()).any { it in mine } }
            if (hit) { device = peer; block = b; break }
        }
        if (device == null || block == null) return none
        val current = active.ifBlank { tunnelName }
        val out = stored.toMutableMap()
        val changed = mutableListOf<String>()
        var reactivate: String? = null
        for (id in block.keys()) {
            val declared = block.optJSONObject(id)?.optString("config_text").orEmpty()
            if (declared.isBlank() || addressesOf(declared).none { it in mine }) continue
            val name = out.keys.firstOrNull { isProfile(it, id) } ?: current.takeIf { it.isNotBlank() && isProfile(it, id) } ?: continue
            val text = WireGuardPrefs.stripPrivateKey(declared)
            val differs = out[name]?.let { norm(it) != norm(text) } ?: true
            if (differs) { out[name] = text; changed += name }
            if (name == current && (differs || peerKeysOf(declared) != livePeerKeys)) reactivate = name
        }
        return Plan(device, out, changed, reactivate)
    }

    private const val PREFS = "declared_profile_sync"
    private const val MAX_BYTES = 512 * 1024

    private fun sp(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun lastNote(ctx: Context): String = sp(ctx).getString("note", "").orEmpty()

    internal fun fetch(url: String): String {
        require(url.startsWith("https://")) { "the declaration is fetched over https only" }
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 8_000; c.readTimeout = 8_000; c.instanceFollowRedirects = true
            check(c.responseCode == 200) { "HTTP ${c.responseCode}" }
            val buf = java.io.ByteArrayOutputStream()
            c.inputStream.use { ins ->
                val chunk = ByteArray(8192)
                while (true) {
                    val n = ins.read(chunk); if (n < 0) break
                    buf.write(chunk, 0, n)
                    check(buf.size() <= MAX_BYTES) { "declaration larger than $MAX_BYTES bytes" }
                }
            }
            return buf.toString(Charsets.UTF_8.name())
        } finally { c.disconnect() }
    }

    /**
     * One look at the declaration, at most every ui.wireguard_profile_sync.interval_min. Blocking: never on the main thread.
     * Returns the report line, or null when nothing was due.
     */
    fun sync(ctx: Context, force: Boolean = false): String? {
        val url = BuildConfig.UI_WG_PROFILE_SYNC_URL
        if (url.isBlank()) return null
        val s = sp(ctx)
        val now = System.currentTimeMillis()
        val every = BuildConfig.UI_WG_PROFILE_SYNC_INTERVAL_MIN.toLongOrNull()?.coerceAtLeast(1L) ?: 15L
        if (!force && now - s.getLong("last_ok", 0L) < every * 60_000L) return null
        val prefs = WgState.prefs(ctx)
        val line = runCatching {
            if (prefs.interfacePrivateKey.isBlank()) return@runCatching "no key on this phone yet; nothing to sync"
            val plan = plan(fetch(url), prefs.interfaceAddress, prefs.profiles(), prefs.activeProfile, prefs.tunnelName, prefs.peers().map { it.publicKey }.toSet())
            s.edit().putLong("last_ok", now).apply()
            if (plan.device == null) return@runCatching "no declared profile carries this phone's address; unchanged"
            if (plan.changed.isEmpty() && plan.reactivate == null) return@runCatching "${plan.device}: profiles match the declaration"
            if (plan.changed.isNotEmpty()) prefs.saveProfiles(plan.profiles)
            val name = plan.reactivate ?: return@runCatching "${plan.device}: stored ${plan.changed.joinToString(", ")} (not the active profile)"
            val cfg = prefs.activateProfile(name)
            val backend = WgState.backend(ctx)
            val up = runCatching { backend.isEngineInstalled() && backend.getState(WgState.tunnel) == Tunnel.State.UP }.getOrDefault(false)
            val tail = if (up) runCatching {
                MeshTransport.connect(ctx) { backend.setState(WgState.tunnel, Tunnel.State.UP, prefs.toTunnelConfig()) }
                "tunnel brought up again"
            }.getOrElse { "re-applying failed: ${it.message}" } else "applies at the next connect"
            "${plan.device}: $name follows the declaration (${cfg.peers.size} peers); $tail"
        }.getOrElse { "declaration not read: ${it.message ?: it.javaClass.simpleName}" }
        if (line != lastNote(ctx)) { // an unchanged verdict writes nothing (no journal line every 15 minutes)
            s.edit().putString("note", line).apply()
            com.diegonmarcos.superapp.network.mesh.MeshEventLog.log(ctx, "profile-sync", line)
        }
        return line
    }
}
