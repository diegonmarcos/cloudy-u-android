package com.diegonmarcos.superapp.network.mesh

import com.diegonmarcos.superapp.network.mesh.ProbeV2.State
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

/**
 * #2014 The posture of the tunnel as the tunnel holder can read it, PURE: Always-on, lockdown, the VPN slot, the battery
 * exemption and Android's Private DNS mode. One [Reading] is taken at the Android edge ([MeshReportRoute.read]); every [Fact]
 * drawn from it carries its source and one of the six [State]s. A value the platform or the engine did not give is
 * PROBE-ERROR with a null value: it is never read as "off" and never as PASS.
 *
 * The engine (Cloud-Lib-Net-Wg) owns the VPN service, so only it can answer for the VPN slot, and its Always-on / lockdown
 * answer is the service's: with no service running the engine says false for both, so a false from it counts only while
 * the tunnel is up.
 */
object MeshPosture {
    const val LOCKDOWN = "posture.lockdown"
    const val VPN_SLOT = "posture.vpn_slot"
    const val BATTERY = "posture.battery_exempt"
    const val PRIVATE_DNS = "l4.dns.private_dns_mode"
    /** No settings reading: Android refused the key to this app and no privileged shell is armed. */
    const val SOURCE_NONE = "none"

    /**
     * What was read. A null is "not given": [tunnelUp] null = the engine did not answer; [settingsSource] [SOURCE_NONE] =
     * neither a direct read nor a shell read of the secure settings worked; [fullTunnel] null = the profile has no peer.
     */
    data class Reading(
        val appPkg: String,
        val enginePkg: String,
        val engineInstalled: Boolean,
        val engineAnswered: Boolean,
        val tunnelUp: Boolean?,
        val settingsSource: String,
        val settingsAlwaysOnPkg: String?,
        val settingsLockdown: Boolean?,
        val engineAlwaysOn: Boolean?,
        val engineLockdown: Boolean?,
        val engineNeedsConsent: Boolean?,
        val vpnNetwork: Boolean?,
        val batteryApp: Boolean?,
        val batteryEngine: Boolean?,
        val privateDnsMode: String?,
        val privateDnsHost: String?,
        val privateDnsActive: Boolean?,
        val fullTunnel: Boolean?,
    )

    /** One reported value: [value] null with [State.PROBE_ERROR] = not given. [more] are the extra keys of its JSON object. */
    data class Fact(
        val id: String, val label: String, val state: State, val value: Any?, val source: String, val detail: String,
        val more: Map<String, Any?> = emptyMap(),
        /** The failed prerequisite of a BLOCKED fact. */
        val dep: String = "",
    ) {
        /** False when the platform or the engine would not give the value. */
        val known: Boolean get() = state != State.PROBE_ERROR

        fun json(): JSONObject {
            val o = JSONObject().put("state", ProbeV2.word(state, dep)).put("known", known).put("value", wrap(value))
                .put("source", source).put("detail", detail)
            for ((k, v) in more) o.put(k, wrap(v))
            return o
        }

        /** The same fact as a row of the probes report. */
        fun item(tier: String, layer: String): ProbeV2.Item = ProbeV2.Item(id, tier, layer, label, state, dep, "$detail · source: $source")
    }

    /** A JSON value: null is JSON null, a list an array, a map an object. */
    fun wrap(v: Any?): Any = when (v) {
        null -> JSONObject.NULL
        is Map<*, *> -> JSONObject().also { o -> for ((k, x) in v) o.put(k.toString(), wrap(x)) }
        is Collection<*> -> JSONArray().also { a -> for (x in v) a.put(wrap(x)) }
        else -> v
    }

    private fun settingsWord(r: Reading) = if (r.settingsSource == "settings") "read by this app" else "read through the ${r.settingsSource} shell channel"

    private fun engineSaysAlwaysOn(r: Reading): Boolean? =
        if (r.engineAnswered && (r.engineAlwaysOn == true || (r.engineAlwaysOn == false && r.tunnelUp == true))) r.engineAlwaysOn else null

    private fun engineSaysLockdown(r: Reading): Boolean? =
        if (r.engineAnswered && (r.engineLockdown == true || (r.engineLockdown == false && r.tunnelUp == true))) r.engineLockdown else null

    /** Always-on VPN for the engine: on, off, or not given. */
    fun alwaysOnValue(r: Reading): Boolean? {
        val settings = r.settingsSource != SOURCE_NONE
        val engine = engineSaysAlwaysOn(r)
        return when {
            settings && r.settingsAlwaysOnPkg == r.enginePkg -> true
            engine == true -> true
            settings -> false
            engine == false -> false
            else -> null
        }
    }

    fun alwaysOn(r: Reading): Fact {
        val settings = r.settingsSource != SOURCE_NONE
        val engine = engineSaysAlwaysOn(r)
        fun f(st: State, v: Boolean?, source: String, detail: String) = Fact(ProbeV2.ALWAYS_ON, "Always-on VPN", st, v, source, detail)
        return when {
            settings && r.settingsAlwaysOnPkg == r.enginePkg ->
                f(State.PASS, true, "Android secure setting always_on_vpn_app, ${settingsWord(r)}", "on for the engine ${r.enginePkg}")
            engine == true -> f(State.PASS, true, "the engine's own isAlwaysOn answer (${r.enginePkg})", "on")
            settings && r.settingsAlwaysOnPkg != null ->
                f(State.WARN, false, "Android secure setting always_on_vpn_app, ${settingsWord(r)}", "off for the engine: Always-on belongs to ${r.settingsAlwaysOnPkg}")
            settings -> f(State.WARN, false, "Android secure setting always_on_vpn_app, ${settingsWord(r)}", "off: the mesh works, but Android will not bring it back by itself")
            engine == false -> f(State.WARN, false, "the engine's own isAlwaysOn answer (${r.enginePkg}), tunnel up", "off: the mesh works, but Android will not bring it back by itself")
            else -> f(State.PROBE_ERROR, null, "none", notGiven(r, "always_on_vpn_app"))
        }
    }

    private fun notGiven(r: Reading, key: String): String = when {
        !r.engineInstalled -> "the engine ${r.enginePkg} is not installed, and Android does not let this app read $key"
        !r.engineAnswered -> "the engine ${r.enginePkg} did not answer, and Android does not let this app read $key"
        else -> "Android does not let this app read $key and no privileged shell is armed; the engine's VPN service is not running, so its answer is not a reading"
    }

    /** Lockdown (block connections without VPN): on with a split profile is the broken case. */
    fun lockdown(r: Reading): Fact {
        val settings = r.settingsSource != SOURCE_NONE && r.settingsLockdown != null
        val engine = engineSaysLockdown(r)
        val v: Boolean? = if (settings) r.settingsLockdown else engine
        val source = when {
            settings -> "Android secure setting always_on_vpn_lockdown, ${settingsWord(r)}"
            engine != null -> "the engine's own isLockdownEnabled answer (${r.enginePkg})"
            else -> "none"
        }
        val shape = when (r.fullTunnel) { true -> "full tunnel"; false -> "split tunnel"; null -> "profile shape unknown" }
        fun f(st: State, detail: String) = Fact(LOCKDOWN, "Lockdown (block connections without VPN)", st, v, source, detail, mapOf("profile_shape" to shape))
        return when {
            v == null -> f(State.PROBE_ERROR, notGiven(r, "always_on_vpn_lockdown"))
            v == true && r.fullTunnel == false -> f(State.FAIL, "on with a split profile: everything outside the mesh subnets is blocked")
            v == true && r.fullTunnel == null -> f(State.WARN, "on; the profile has no peer, so split or full cannot be told")
            v == true -> f(State.PASS, "on with a full-tunnel profile")
            r.fullTunnel == true -> f(State.WARN, "off with a full-tunnel profile: traffic leaves outside the VPN whenever it drops")
            else -> f(State.PASS, "off, as a split profile needs")
        }
    }

    /** Who is Android's prepared VPN app. This app never is: the engine package owns the VPN service. */
    fun vpnSlot(r: Reading): Fact {
        fun f(st: State, v: String?, source: String, detail: String) = Fact(VPN_SLOT, "VPN slot owner", st, v, source, detail,
            mapOf("this_app" to false, "engine_package" to r.enginePkg, "holder_package" to if (v == "engine") r.enginePkg else null, "vpn_network" to r.vpnNetwork))
        return when {
            !r.engineInstalled -> f(State.FAIL, "none", "PackageManager", "the engine ${r.enginePkg} is not installed: nothing of this fleet can hold the slot")
            r.tunnelUp == true -> f(State.PASS, "engine", "the engine's tunnel state (UP)", "the engine ${r.enginePkg} holds the slot: its tunnel is up")
            r.engineNeedsConsent == false -> f(State.PASS, "engine", "the engine's own VPN-consent answer", "the engine ${r.enginePkg} is Android's prepared VPN app; no tunnel is up")
            r.engineNeedsConsent == true && r.vpnNetwork == true ->
                f(State.FAIL, "other", "the engine's own VPN-consent answer and ConnectivityManager", "a VPN network is up and the engine is not the prepared VPN app: another app holds the slot")
            r.engineNeedsConsent == true -> f(State.WARN, "none", "the engine's own VPN-consent answer", "the engine does not hold VPN consent: a connect asks for it")
            else -> f(State.PROBE_ERROR, null, "none", "the engine ${r.enginePkg} did not answer: only the package owning the VPN service can ask Android")
        }
    }

    /** Battery optimisation: both the tunnel app and the engine that runs the VpnService. */
    fun batteryExempt(r: Reading): Fact {
        val more = mapOf("app" to r.batteryApp, "engine" to r.batteryEngine, "app_package" to r.appPkg, "engine_package" to r.enginePkg)
        fun f(st: State, v: Boolean?, detail: String) = Fact(BATTERY, "Exempt from battery optimisation", st, v, "PowerManager.isIgnoringBatteryOptimizations", detail, more)
        fun word(b: Boolean?) = when (b) { true -> "exempt"; false -> "NOT exempt"; null -> "not given" }
        val detail = "tunnel app ${word(r.batteryApp)} · engine ${word(r.batteryEngine)}"
        return when {
            r.batteryApp == false || r.batteryEngine == false -> f(State.WARN, false, "$detail: Android may stop the one that is not exempt in the background")
            r.batteryApp == null || r.batteryEngine == null -> f(State.PROBE_ERROR, null, detail)
            else -> f(State.PASS, true, detail)
        }
    }

    /** Android's Private DNS mode. Strict (a hostname) makes Android ask that host by DoT for every name, the VPN's resolvers included. */
    fun privateDns(r: Reading): Fact {
        val more = mapOf("host" to r.privateDnsHost, "active" to r.privateDnsActive)
        fun f(st: State, detail: String) = Fact(PRIVATE_DNS, "Device DNS: Android Private DNS mode", st, r.privateDnsMode,
            "Android global setting private_dns_mode and the active network's link properties", detail, more)
        return when (r.privateDnsMode) {
            null -> f(State.PROBE_ERROR, "Android did not give private_dns_mode to this app and no privileged shell is armed")
            "off" -> f(State.PASS, "off: the network's resolvers are asked in plain DNS")
            "opportunistic" -> f(State.PASS, "automatic: DoT to the network's own resolvers when they offer it, else plain DNS")
            "hostname" -> f(State.WARN, "strict: every name is asked at ${r.privateDnsHost ?: "the configured host"} by DoT, so the VPN's resolvers are not asked for mesh names")
            else -> f(State.WARN, "mode ${r.privateDnsMode} is not one this app knows")
        }
    }

    /** True when the AllowedIPs of a profile route everything of one family (a /0, or both /1 halves). Null with no route at all. */
    fun fullTunnel(allowedIps: List<String>): Boolean? {
        val c = allowedIps.map { it.trim() }.filter { it.isNotEmpty() }
        if (c.isEmpty()) return null
        return c.any { it.endsWith("/0") } || (c.contains("0.0.0.0/1") && c.contains("128.0.0.0/1"))
    }

    // ── secrets: present / absent / fingerprint, never the value ──

    fun sha256Hex(s: String): String = MessageDigest.getInstance("SHA-256").digest(s.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

    /**
     * A secret as a report may hold it. The value cannot be read back out of this class: it answers [present], a short
     * [fingerprint] (the first 8 hex digits of a salted SHA-256, enough to tell two keys apart and useless to rebuild one),
     * and whether a text carries it ([leakedIn]), so a builder can refuse to emit a payload that does.
     */
    class Secret(value: String) {
        private val v = value.trim()
        val present: Boolean get() = v.isNotEmpty()
        fun fingerprint(): String = if (v.isEmpty()) "" else sha256Hex("$FP_SALT:$v").take(8)
        fun leakedIn(text: String): Boolean = v.isNotEmpty() && text.contains(v)
        fun scrub(text: String): String = if (v.isEmpty()) text else text.replace(v, "[redacted]")
        override fun toString(): String = if (v.isEmpty()) "Secret(none)" else "Secret(<redacted>)"
    }

    const val FP_SALT = "mesh.report.v1"

    /** A WireGuard public key in the fleet's short form (data/mesh.json `public_key_fp`): the first 5 and the last 4 characters. */
    fun publicKeyFp(publicKey: String): String = if (publicKey.length <= 12) publicKey else publicKey.take(5) + "…" + publicKey.takeLast(4)
}
