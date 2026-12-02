package com.diegonmarcos.superapp.network.mesh

import com.diegonmarcos.superapp.fleetxray.mesh.C3MeshProbe
import com.diegonmarcos.superapp.network.mesh.ProbeV2.State
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * #2014 The read-only mesh report route (`net/mesh/report`), pure: the payload shape, a source and one of the six states on
 * every field, "not given" never read as a pass, and THE NO-SECRET RULE: a relay key, a private key, a pre-shared key or a
 * token value cannot be in the payload. Addresses are TEST-NETs, keys and secrets are invented canaries.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class MeshReportRouteTest {
    private val ENGINE = "engine.pkg"
    private val RELAY_SECRET = "canary-relay-key-7f3a9Zq"
    private val PRIVATE_CANARY = "cPrivCanaryAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="
    private val PSK_CANARY = "cPskCanaryBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB="
    private val TOKEN_CANARY = "tok_canary_0123456789abcdef"
    private val PUBLIC = "PubKeyCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCC="
    private val words = State.values().map { ProbeV2.word(it) }

    private val meshes = listOf(
        C3MeshProbe.Target("wg0", "Mesh-1", "192.0.2.0/25", "2001:db8:1::/64", "192.0.2.1", "2001:db8:1::1", "192.0.2.1", "a.mesh.test", ""),
        C3MeshProbe.Target("wg-public", "Mesh-2", "192.0.2.128/25", "2001:db8:2::/64", "192.0.2.129", "2001:db8:2::1", "192.0.2.129", "b.mesh.test", ""),
    )

    private fun reading(
        up: Boolean? = true, answered: Boolean = true, installed: Boolean = true,
        settings: String = MeshPosture.SOURCE_NONE, aoPkg: String? = null, ld: Boolean? = null,
        engAo: Boolean? = true, engLd: Boolean? = false, consent: Boolean? = false, vpn: Boolean? = true,
        batApp: Boolean? = true, batEngine: Boolean? = true, pdns: String? = "opportunistic", full: Boolean? = false,
    ) = MeshPosture.Reading("app.pkg", ENGINE, installed, answered, up, settings, aoPkg, ld, engAo, engLd, consent, vpn, batApp, batEngine, pdns, null, false, full)

    private val NOW = 1_000_000L
    private fun inputs(
        posture: MeshPosture.Reading = reading(),
        profile: ActiveProfile.Result? = ActiveProfile.Result.Match("mesh", "wg-mesh"),
        peers: List<MeshReportRoute.PeerIn> = listOf(
            MeshReportRoute.PeerIn("hub-a", "AAAAA…AAA=", "192.0.2.0/25, 2001:db8:1::/64", NOW - 20_000),
            MeshReportRoute.PeerIn("hub-b", "BBBBB…BBB=", "192.0.2.128/25", NOW - 200_000),
        ),
        path: String = "direct", pathDetail: String = "198.51.100.7:51820", legs: Int? = null, one: Boolean = false,
        relay: String = RELAY_SECRET, origin: String = "fleet", note: String = "the fleet (Cloud Account, filed from the vault)",
        publicKey: String = PUBLIC, declared: String = "1380", iface: Int? = 1380,
        mtuPath: List<MeshReportRoute.MtuIn>? = listOf(MeshReportRoute.MtuIn("wg0", true, "192.0.2.5", mapOf(1200 to true, 1280 to true, 1380 to true, 1420 to false))),
        mtuNote: String = "",
    ) = MeshReportRoute.Inputs(NOW, posture, profile, meshes, peers, "auto", path, pathDetail, legs, one, MeshPosture.Secret(relay), origin, note,
        publicKey, declared, iface, mtuPath, mtuNote, 150, 300)

    private fun fields(i: MeshReportRoute.Inputs) = JSONObject(MeshReportRoute.payload(i)).getJSONObject("fields")
    private fun field(i: MeshReportRoute.Inputs, k: String) = fields(i).getJSONObject(k)

    // ── shape ──

    @Test fun `the payload names the route, is read-only, and every field carries a state of the six, a source and a detail`() {
        val o = JSONObject(MeshReportRoute.payload(inputs()))
        assertEquals("net/mesh/report", MeshReportRoute.ROUTE); assertEquals("mesh/report", MeshReportRoute.OP)
        assertEquals(MeshReportRoute.ROUTE, o.getString("route")); assertEquals("mesh.report.v1", o.getString("schema"))
        assertTrue(o.getBoolean("read_only")); assertEquals(NOW, o.getLong("at_ms")); assertTrue(o.getBoolean("tunnel_up"))
        assertEquals(words, (0 until o.getJSONArray("states").length()).map { o.getJSONArray("states").getString(it) })
        assertEquals(6, words.size)
        assertEquals("app.pkg", o.getJSONObject("tunnel_app").getString("package"))
        assertEquals(setOf("package", "installed", "answered"), o.getJSONObject("engine").keys().asSequence().toSet())
        val f = o.getJSONObject("fields")
        assertEquals(MeshReportRoute.FIELDS.toSet(), f.keys().asSequence().toSet())
        assertEquals(listOf("always_on", "lockdown", "vpn_slot", "battery_exempt", "active_profile", "meshes", "carrying_tier", "relay_key", "device_public_key", "handshake", "mtu"), MeshReportRoute.FIELDS)
        for (k in MeshReportRoute.FIELDS) {
            val x = f.getJSONObject(k)
            for (key in listOf("state", "known", "value", "source", "detail", "row", "label")) assertTrue("$k.$key", x.has(key))
            val word = x.getString("state").substringBefore('(')
            assertTrue("$k state ${x.getString("state")}", word in words)
            assertTrue("$k source", x.getString("source").isNotBlank()); assertTrue("$k detail", x.getString("detail").isNotBlank())
            assertEquals("$k known is exactly 'not PROBE-ERROR'", word != "PROBE-ERROR", x.getBoolean("known"))
        }
        assertEquals(listOf("posture.always_on", "posture.lockdown", "posture.vpn_slot", "posture.battery_exempt", "posture.active_profile", "posture.meshes_carried",
            "posture.carrying_tier", "t2.l1.relay_key", "keys.wg_device", "l2.handshake", "l1.mtu"), MeshReportRoute.FIELDS.map { f.getJSONObject(it).getString("row") })
    }

    @Test fun `a healthy phone reads PASS with real values`() {
        val f = fields(inputs())
        assertEquals("PASS", f.getJSONObject("always_on").getString("state")); assertTrue(f.getJSONObject("always_on").getBoolean("value"))
        assertEquals("PASS", f.getJSONObject("lockdown").getString("state")); assertFalse(f.getJSONObject("lockdown").getBoolean("value"))
        assertEquals("engine", f.getJSONObject("vpn_slot").getString("value")); assertFalse(f.getJSONObject("vpn_slot").getBoolean("this_app"))
        assertEquals(ENGINE, f.getJSONObject("vpn_slot").getString("holder_package"))
        assertEquals("wg-mesh", f.getJSONObject("active_profile").getString("value"))
        assertEquals("[\"wg0\",\"wg-public\"]", f.getJSONObject("meshes").getJSONArray("value").toString())
        assertEquals("T1", f.getJSONObject("carrying_tier").getString("value"))
        assertEquals("present", f.getJSONObject("relay_key").getString("value")); assertEquals("fleet", f.getJSONObject("relay_key").getString("origin"))
        assertEquals("PubKe…CCC=", f.getJSONObject("device_public_key").getString("fingerprint"))
        assertEquals(1380, f.getJSONObject("mtu").getInt("interface")); assertEquals(1380, f.getJSONObject("mtu").getInt("declared"))
    }

    // ── not given is never a pass ──

    @Test fun `what the platform and the engine did not give is known false with a null value, never PASS`() {
        val blind = reading(up = null, answered = false, engAo = null, engLd = null, consent = null, vpn = null, batApp = null, batEngine = null, pdns = null)
        val f = fields(inputs(posture = blind, profile = null, relay = "", origin = "none", note = "Cloud Account did not answer: update it or open it once", iface = null, mtuPath = null, mtuNote = "no tunnel is up"))
        for (k in listOf("always_on", "lockdown", "vpn_slot", "battery_exempt", "active_profile", "meshes", "carrying_tier", "relay_key", "handshake", "mtu")) {
            val x = f.getJSONObject(k)
            assertEquals("$k: ${x}", "PROBE-ERROR", x.getString("state")); assertFalse(k, x.getBoolean("known")); assertTrue("$k value", x.isNull("value"))
        }
        assertTrue(JSONObject(MeshReportRoute.payload(inputs(posture = blind))).isNull("tunnel_up"))
        assertTrue(MeshPosture.privateDns(blind).state == State.PROBE_ERROR && MeshPosture.privateDns(blind).value == null)
    }

    @Test fun `the engine's false is a reading only while its VPN service runs`() {
        // tunnel down: the engine answers false for Always-on whatever Android holds, so that false is not a reading
        val down = reading(up = false, engAo = false, engLd = false)
        assertEquals(State.PROBE_ERROR, MeshPosture.alwaysOn(down).state); assertEquals(null, MeshPosture.alwaysOnValue(down))
        assertEquals(State.PROBE_ERROR, MeshPosture.lockdown(down).state)
        // mutation: the same answer with the tunnel up is a real "off" (a weak posture, not red)
        val up = reading(up = true, engAo = false, engLd = false)
        assertEquals(State.WARN, MeshPosture.alwaysOn(up).state); assertEquals(false, MeshPosture.alwaysOn(up).value)
        // a true from the engine is always real
        assertEquals(State.PASS, MeshPosture.alwaysOn(reading(up = false, engAo = true)).state)
        // Android's own setting wins when it can be read
        assertEquals(State.PASS, MeshPosture.alwaysOn(reading(up = false, engAo = false, settings = "settings", aoPkg = ENGINE)).state)
        val other = MeshPosture.alwaysOn(reading(up = false, engAo = false, settings = "local-server", aoPkg = "other.vpn"))
        assertEquals(State.WARN, other.state); assertTrue(other.detail, other.detail.contains("other.vpn")); assertTrue(other.source, other.source.contains("local-server"))
    }

    @Test fun `lockdown with a split profile is the FAIL, off with a split profile is the pass`() {
        assertEquals(State.FAIL, MeshPosture.lockdown(reading(engLd = true, full = false)).state)
        assertEquals(State.PASS, MeshPosture.lockdown(reading(engLd = true, full = true)).state)
        assertEquals(State.PASS, MeshPosture.lockdown(reading(engLd = false, full = false)).state)
        assertEquals(State.WARN, MeshPosture.lockdown(reading(engLd = false, full = true)).state)
        assertEquals(State.WARN, MeshPosture.lockdown(reading(engLd = true, full = null)).state)
        assertEquals(true, MeshPosture.fullTunnel(listOf("0.0.0.0/0", "::/0"))); assertEquals(true, MeshPosture.fullTunnel(listOf("0.0.0.0/1", "128.0.0.0/1")))
        assertEquals(false, MeshPosture.fullTunnel(listOf("192.0.2.0/24"))); assertEquals(null, MeshPosture.fullTunnel(emptyList()))
    }

    @Test fun `the VPN slot is the engine's, another app's, nobody's or unknown`() {
        assertEquals("engine", MeshPosture.vpnSlot(reading(up = true, consent = null)).value)
        assertEquals(State.PASS, MeshPosture.vpnSlot(reading(up = false, consent = false, vpn = false)).state)
        val other = MeshPosture.vpnSlot(reading(up = false, consent = true, vpn = true))
        assertEquals(State.FAIL, other.state); assertEquals("other", other.value)
        val none = MeshPosture.vpnSlot(reading(up = false, consent = true, vpn = false))
        assertEquals(State.WARN, none.state); assertEquals("none", none.value)
        assertEquals(State.PROBE_ERROR, MeshPosture.vpnSlot(reading(up = null, answered = false, consent = null)).state)
        assertEquals(State.FAIL, MeshPosture.vpnSlot(reading(up = null, answered = false, installed = false, consent = null)).state)
        for (r in listOf(reading(), reading(up = false, consent = true))) assertEquals("this app never holds the slot", false, MeshPosture.vpnSlot(r).more["this_app"])
    }

    @Test fun `battery exemption needs both packages, and an unread one is not a pass`() {
        assertEquals(State.PASS, MeshPosture.batteryExempt(reading()).state)
        assertEquals(State.WARN, MeshPosture.batteryExempt(reading(batEngine = false)).state)
        assertEquals(State.WARN, MeshPosture.batteryExempt(reading(batApp = false, batEngine = null)).state)
        assertEquals(State.PROBE_ERROR, MeshPosture.batteryExempt(reading(batEngine = null)).state)
    }

    @Test fun `Private DNS off or automatic passes, strict is the weak posture`() {
        assertEquals(State.PASS, MeshPosture.privateDns(reading(pdns = "off")).state)
        assertEquals(State.PASS, MeshPosture.privateDns(reading(pdns = "opportunistic")).state)
        assertEquals(State.WARN, MeshPosture.privateDns(reading(pdns = "hostname")).state)
        assertEquals(MeshPosture.PRIVATE_DNS, MeshPosture.privateDns(reading()).id)
    }

    // ── profile, meshes, tier ──

    @Test fun `the active profile and the meshes it carries come from the running tunnel, not from the last one applied`() {
        val down = inputs(posture = reading(up = false), profile = ActiveProfile.Result.Down("config-mesh"))
        assertEquals("N/A", field(down, "active_profile").getString("state")); assertTrue(field(down, "active_profile").isNull("value"))
        assertEquals("config-mesh", field(down, "active_profile").getString("last_applied"))
        assertEquals("N/A", field(down, "meshes").getString("state")); assertEquals(0, field(down, "meshes").getJSONArray("value").length())
        assertEquals("the stored config is still told apart from what is carried", 2, field(down, "meshes").getJSONArray("configured").length())
        val unlisted = inputs(profile = ActiveProfile.Result.Unlisted("wg-x"))
        assertEquals("WARN", field(unlisted, "active_profile").getString("state")); assertFalse(field(unlisted, "active_profile").getBoolean("listed"))
        val exit = inputs(peers = listOf(MeshReportRoute.PeerIn("exit", "EEEEE…EEE=", "198.51.100.0/24", NOW)))
        assertEquals("WARN", field(exit, "meshes").getString("state"))
        val one = inputs(peers = listOf(MeshReportRoute.PeerIn("hub-a", "AAAAA…AAA=", "192.0.2.0/25", NOW)))
        assertEquals("[\"wg0\"]", field(one, "meshes").getJSONArray("value").toString())
    }

    @Test fun `the carrying tier is the path the engine was given, and an unknown path is an explicit unknown`() {
        assertEquals("T1", field(inputs(path = "pinned"), "carrying_tier").getString("value"))
        val relay = field(inputs(path = "relay", legs = 2), "carrying_tier")
        assertEquals("T2", relay.getString("value")); assertEquals("PASS", relay.getString("state")); assertEquals(2, relay.getInt("relay_legs_up"))
        assertEquals("WARN", field(inputs(path = "relay", legs = 0), "carrying_tier").getString("state"))
        assertEquals("T3", field(inputs(path = "direct", one = true), "carrying_tier").getString("value"))
        for (p in listOf("", "none")) {
            val u = field(inputs(path = p), "carrying_tier")
            assertEquals("PROBE-ERROR", u.getString("state")); assertFalse(u.getBoolean("known")); assertTrue(u.isNull("value")); assertTrue(u.getString("detail"), u.getString("detail").startsWith("unknown"))
        }
        val down = field(inputs(posture = reading(up = false)), "carrying_tier")
        assertEquals("N/A", down.getString("state")); assertTrue(down.isNull("value"))
    }

    // ── handshake, MTU ──

    @Test fun `the last handshake is per mesh, fresh, aging, stale, none or not applicable`() {
        val h = field(inputs(), "handshake")
        val items = h.getJSONArray("items")
        assertEquals(2, items.length())
        assertEquals("PASS", items.getJSONObject(0).getString("state")); assertEquals(20, items.getJSONObject(0).getInt("age_s")); assertEquals("hub-a", items.getJSONObject(0).getString("peer"))
        assertEquals("WARN", items.getJSONObject(1).getString("state")); assertEquals(200, items.getJSONObject(1).getInt("age_s"))
        assertEquals("the worst mesh is the field's state", "WARN", h.getString("state")); assertEquals(20, h.getInt("value"))
        fun one(ms: Long?) = field(inputs(peers = listOf(MeshReportRoute.PeerIn("hub-a", "A", "192.0.2.0/25", ms))), "handshake").getJSONArray("items")
        assertEquals("FAIL", one(NOW - 301_000).getJSONObject(0).getString("state"))
        assertEquals("FAIL", one(null).getJSONObject(0).getString("state")); assertEquals("FAIL", one(0).getJSONObject(0).getString("state"))
        assertEquals("a mesh no peer routes is not applicable", "N/A", one(NOW).getJSONObject(1).getString("state"))
        assertEquals("N/A", field(inputs(posture = reading(up = false)), "handshake").getString("state"))
    }

    @Test fun `the MTU field holds declared, interface and the sized path`() {
        val m = field(inputs(), "mtu")
        assertEquals("PASS", m.getString("state")); assertEquals(1380, m.getInt("value"))
        val p = m.getJSONArray("path").getJSONObject(0)
        assertEquals(1380, p.getInt("largest_answered")); assertEquals("PASS", p.getString("state")); assertFalse(p.getJSONObject("sizes").getBoolean("1420"))
        // a size within the interface MTU that got no answer is the weak path
        val weak = MeshReportRoute.MtuIn("wg0", true, "a", mapOf(1200 to true, 1280 to false, 1380 to false))
        assertEquals(State.WARN, MeshReportRoute.mtuVerdict(weak, 1380).first)
        assertEquals("above the interface MTU it is not this row's failure", State.PASS, MeshReportRoute.mtuVerdict(weak, 1200).first)
        assertEquals(State.FAIL, MeshReportRoute.mtuVerdict(MeshReportRoute.MtuIn("wg0", true, "a", mapOf(1200 to false)), 1380).first)
        val blocked = MeshReportRoute.mtuVerdict(MeshReportRoute.MtuIn("wg0", false, "SocketTimeoutException", emptyMap()), 1380)
        assertEquals(State.BLOCKED, blocked.first); assertEquals("l4.dns.resolver.wg0", blocked.second)
        assertEquals("BLOCKED(l4.dns.resolver.wg0)", field(inputs(mtuPath = listOf(MeshReportRoute.MtuIn("wg0", false, "x", emptyMap()))), "mtu").getString("state"))
        assertEquals("WARN", field(inputs(declared = "1420"), "mtu").getString("state"))
        assertEquals("PROBE-ERROR", field(inputs(iface = null), "mtu").getString("state"))
        val skipped = field(inputs(mtuPath = null, mtuNote = "skipped by the caller (path_mtu=0)"), "mtu")
        assertTrue(skipped.isNull("path")); assertTrue(skipped.getString("detail"), skipped.getString("detail").contains("path not sized"))
        assertEquals("N/A", field(inputs(posture = reading(up = false)), "mtu").getString("state"))
    }

    @Test fun `sizing a path asks the hub resolver unpadded first, then every size`() {
        val asked = mutableListOf<Int>()
        val io = object : C3MeshProbe.Io {
            override fun query(server: String, name: String, timeoutMs: Int, padTo: Int): String {
                asked += padTo; assertEquals("192.0.2.1", server); assertEquals("a.mesh.test", name)
                if (padTo + C3MeshProbe.IP_UDP_OVERHEAD > 1300) throw java.net.SocketTimeoutException("timed out")
                return "192.0.2.5"
            }
            override fun systemResolve(name: String): List<String> = emptyList()
            override fun tcp(host: String, port: Int, timeoutMs: Int) {}
            override fun https(url: String, timeoutMs: Int): Int = 200
        }
        val r = MeshReportRoute.sizePath(io, "wg0", "192.0.2.1", "a.mesh.test", listOf(1380, 1200), 100)
        assertTrue(r.baseline); assertEquals(mapOf(1200 to true, 1380 to false), r.answered); assertEquals(0, asked.first())
        val dead = object : C3MeshProbe.Io by io { override fun query(server: String, name: String, timeoutMs: Int, padTo: Int): String = throw java.net.SocketTimeoutException("timed out") }
        val d = MeshReportRoute.sizePath(dead, "wg0", "192.0.2.1", "a.mesh.test", listOf(1200), 100)
        assertFalse(d.baseline); assertTrue(d.answered.isEmpty()); assertTrue(d.baselineDetail, d.baselineDetail.contains("SocketTimeoutException"))
    }

    // ── THE NO-SECRET RULE ──

    private val DENY_KEY = Regex("(?i)private|preshared|pre_shared|psk|token|password|passwd|secret|bearer|cookie")
    private val WG_KEY = Regex("[A-Za-z0-9+/]{43}=")

    private fun walk(v: Any?, path: String, out: MutableList<Pair<String, String>>) {
        when (v) {
            is JSONObject -> for (k in v.keys()) { out += "$path.$k" to k; walk(v.get(k), "$path.$k", out) }
            is JSONArray -> for (n in 0 until v.length()) walk(v.get(n), "$path[$n]", out)
            is String -> out += path to v
        }
    }

    @Test fun `the relay key leaves as present, absent or a fingerprint, never as its value`() {
        val k = field(inputs(), "relay_key")
        val fp = k.getString("fingerprint")
        assertTrue(fp, Regex("[0-9a-f]{8}").matches(fp)); assertEquals(MeshPosture.Secret(RELAY_SECRET).fingerprint(), fp)
        assertNotEquals("two keys, two fingerprints", fp, MeshPosture.Secret(RELAY_SECRET + "x").fingerprint())
        assertFalse(k.toString().contains(RELAY_SECRET))
        val absent = field(inputs(relay = "", origin = "none", note = "not in Cloud Account (TLS-443 relay key is not set: enter it in Cloud Account > App credentials); file it from the vault"), "relay_key")
        assertEquals("FAIL", absent.getString("state")); assertEquals("absent", absent.getString("value")); assertTrue(absent.isNull("fingerprint"))
        assertEquals("manual_override", field(inputs(origin = "manual_override"), "relay_key").getString("origin"))
        val s = MeshPosture.Secret(RELAY_SECRET)
        assertEquals("Secret(<redacted>)", s.toString()); assertEquals("Secret(none)", MeshPosture.Secret("  ").toString())
        assertTrue(s.leakedIn("x $RELAY_SECRET y")); assertEquals("x [redacted] y", s.scrub("x $RELAY_SECRET y"))
        // the class offers no way to read the value back: its public surface is exactly this
        val surface = MeshPosture.Secret::class.java.declaredMethods.filter { java.lang.reflect.Modifier.isPublic(it.modifiers) }.map { it.name }.toSet()
        assertEquals(setOf("getPresent", "fingerprint", "leakedIn", "scrub", "toString"), surface)
        // (a field whose name starts with $ is the compiler's own, e.g. Compose's $stable marker: it holds no value of the class)
        val held = MeshPosture.Secret::class.java.declaredFields.filter { !it.name.startsWith("$") }
        assertEquals("the value is held in one field", listOf("v"), held.map { it.name })
        assertTrue("and that field is private", held.all { java.lang.reflect.Modifier.isPrivate(it.modifiers) })
    }

    @Test fun `no private key, relay key, pre-shared key or token value can be in the payload`() {
        // every free text that comes from outside the app carries a canary, in the forms a log line or a config dump would
        val dirty = inputs(
            pathDetail = "relay via 198.51.100.7 key $RELAY_SECRET · PrivateKey = $PRIVATE_CANARY · PresharedKey=$PSK_CANARY",
            note = "the fleet (Cloud Account) $RELAY_SECRET · private key: $PRIVATE_CANARY",
        )
        val text = MeshReportRoute.payload(dirty)
        for (c in listOf(RELAY_SECRET, PRIVATE_CANARY, PSK_CANARY, TOKEN_CANARY, PUBLIC)) assertFalse("the payload carries $c", text.contains(c))
        val seen = mutableListOf<Pair<String, String>>()
        walk(JSONObject(text), "", seen)
        assertTrue(seen.size > 100)
        for ((path, s) in seen) {
            assertFalse("a full WireGuard key at $path: $s", WG_KEY.containsMatchIn(s))
            assertFalse("a secret-named key at $path", DENY_KEY.containsMatchIn(path.substringAfterLast('.').substringBefore('[')))
        }
        // the clean payload holds to the same rule
        val clean = mutableListOf<Pair<String, String>>(); walk(JSONObject(MeshReportRoute.payload(inputs())), "", clean)
        for ((path, s) in clean) { assertFalse(path, WG_KEY.containsMatchIn(s)); assertFalse(path, s.contains(RELAY_SECRET)) }
    }

    @Test fun `a payload that still carries the secret is withheld, not sent`() {
        // a field this builder does not scrub (a peer's name) is made to carry the key: the whole payload is refused
        val leaking = inputs(peers = listOf(MeshReportRoute.PeerIn("hub $RELAY_SECRET", "AAAAA…AAA=", "192.0.2.0/25", NOW)))
        assertTrue("the builder alone would have carried it (the guard is what stops it)", MeshReportRoute.build(leaking).toString().contains(RELAY_SECRET))
        val text = MeshReportRoute.payload(leaking)
        assertFalse(text.contains(RELAY_SECRET))
        val o = JSONObject(text)
        assertTrue(o.getString("error"), o.getString("error").startsWith("withheld")); assertFalse(o.has("fields")); assertEquals(MeshReportRoute.refusal(), text)
        // mutation: with no secret stored there is nothing to withhold
        assertTrue(JSONObject(MeshReportRoute.payload(leaking.copy(relayKey = MeshPosture.Secret("")))).has("fields"))
    }

    @Test fun `the report's inputs have no place for a private key, a pre-shared key or a token`() {
        val deny = Regex("(?i)private_?key|preshared|psk|token|password|secret|bearer")
        for (c in listOf(MeshReportRoute.Inputs::class.java, MeshReportRoute.PeerIn::class.java, MeshReportRoute.MtuIn::class.java, MeshPosture.Reading::class.java)) {
            for (f in c.declaredFields) assertFalse("${c.simpleName}.${f.name}", deny.containsMatchIn(f.name))
        }
        val keyFields = MeshReportRoute.Inputs::class.java.declaredFields.filter { it.name.contains("key", ignoreCase = true) && !it.name.startsWith("$") }.associate { it.name to it.type.simpleName }
        assertEquals("the only key-named inputs: the relay key as a Secret, its origin and note, and the PUBLIC key",
            mapOf("relayKey" to "Secret", "relayKeyOrigin" to "String", "relayKeyNote" to "String", "publicKey" to "String"), keyFields)
        assertEquals(setOf("name", "keyFp", "allowedIps", "handshakeEpochMs"), MeshReportRoute.PeerIn::class.java.declaredFields.map { it.name }.filter { !it.startsWith("$") }.toSet())
    }

    @Test fun `public keys leave in the fleet's short form only`() {
        assertEquals("PubKe…CCC=", MeshPosture.publicKeyFp(PUBLIC)); assertEquals(10, MeshPosture.publicKeyFp(PUBLIC).length)
        val k = field(inputs(), "device_public_key")
        assertEquals("PASS", k.getString("state")); assertEquals(16, k.getString("sha256_16").length); assertFalse(k.toString().contains(PUBLIC))
        val none = field(inputs(publicKey = ""), "device_public_key")
        assertEquals("FAIL", none.getString("state")); assertTrue(none.isNull("value"))
    }
}
