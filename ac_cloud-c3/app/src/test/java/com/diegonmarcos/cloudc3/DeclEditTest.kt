package com.diegonmarcos.cloudc3

import com.diegonmarcos.cloudc3.pages.DeclEdit
import com.diegonmarcos.cloudc3.pages.DeclEdit.Change
import com.diegonmarcos.cloudc3.pages.DeclEdit.Kind
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #2167 Routing > DNS and > Caddy: the viewers show every declared entry of the fleet's real source files (test/fixtures/routing), edits are validated
 * (a bad record, a mesh name under a public TLD, an ungated public route and a mesh-only service exposed without its gate are refused), and a valid edit
 * produces the exact unified diff of the source file: the test APPLIES the patch to the real file and checks the result.
 */
class DeclEditTest {
    private val app = FleetFixtures.moduleDir()
    private val decl = DeclEdit.parse(File(app, "data/routing_decl.json").readText())
    private fun fixture(p: String) = File(app, "test/fixtures/routing/$p").readText()
    private fun json(p: String) = Json.parseToJsonElement(fixture(p)).jsonObject

    // ── the viewers show every declared entry ──

    @Test
    fun `every hickory record, setting and zone of the real build json is in the DNS viewer`() {
        val dns = json("containers/infra-net_hickory-dns/build.json.src")["dns"]!!.jsonObject
        val records = dns["records"]!!.jsonObject
        records.forEach { (zone, arr) ->
            val got = decl.dns.records.filter { it.zone == "hickory:$zone" && it.origin == "declared" }.map { Triple(it.name, it.type, it.value) }
            val want = arr.jsonArray.map { r -> r.jsonObject.let { Triple(it["name"]!!.jsonPrimitive.content, it["type"]!!.jsonPrimitive.content, it["value"]!!.jsonPrimitive.content) } }
            assertEquals("zone $zone", want, got)
        }
        assertEquals(dns["zones"]!!.jsonArray.map { it.jsonPrimitive.content }, decl.dns.zones.filter { it.server == "hickory" }.map { it.name })
        assertEquals(dns["forwarders"]!!.jsonArray.map { it.jsonPrimitive.content }, decl.dns.settings.filter { it.id.startsWith("hickory.forwarders.") }.map { it.value })
        assertEquals(dns["listen_ipv4"]!!.jsonPrimitive.content, decl.dns.settings.first { it.id == "hickory.listen_ipv4" }.value)
        assertTrue("the Cloudflare zone is shown", decl.dns.zones.any { it.server == "cloudflare" })
    }

    @Test
    fun `every Cloudflare entry of the real terraform json is in the DNS viewer`() {
        val dr = json("infra/c_vps/ba-clo_cloudflare/src/terraform.json")["dns_records"]!!.jsonObject
        val want = dr.entries.filter { !it.key.startsWith("_") }.sumOf { (_, v) -> if (v is JsonArray) v.size else 1 }
        assertEquals(want, decl.dns.records.count { it.zone.startsWith("cloudflare:") })
        assertTrue("a DKIM entry carries the name of its variable, never a value", decl.dns.records.filter { it.list == "dkim_records" }.all { it.value.startsWith("(variable ") })
    }

    @Test
    fun `every generated-only zone record is listed as derived and cannot be edited`() {
        val derived = decl.dns.records.filter { it.origin == "derived" }
        assertTrue(derived.isNotEmpty())
        assertTrue(derived.all { it.edit == null })
        val zone = fixture("containers/infra-net_hickory-dns/dist/configs/zones/mesh.diegonmarcos.com.zone").lines().count { it.contains(" IN ") && !it.startsWith(";") }
        assertTrue("the generated zone holds $zone records", decl.dns.records.count { it.zone == "hickory:mesh.diegonmarcos.com" } >= zone - 2)
    }

    @Test
    fun `every Caddy route and gate of the real sources is in the Caddy viewer`() {
        val bc = json("infra/1_cloud-configs/dist/build-caddy.json")
        val want = bc["routes"]!!.jsonArray.size + bc["path_routes"]!!.jsonArray.sumOf { it.jsonObject["paths"]!!.jsonArray.size } + bc["redirects"]!!.jsonArray.size +
            bc["well_known_routes"]!!.jsonArray.size + bc["l4_routes"]!!.jsonArray.size
        assertEquals(want, decl.caddy.routes.size)
        val ea = json("containers/infra-sec_caddy/build.json.src")["caddy_config"]!!.jsonObject["edge_auth"]!!.jsonObject
        listOf("public_open", "bearer_passthrough", "held", "technical").forEach { l -> assertEquals(l, ea[l]?.jsonArray?.size ?: 0, decl.caddy.gates.count { it.list == l }) }
        assertTrue("a route carries its generated Caddyfile block", decl.caddy.routes.any { it.generated != null && it.generated!!.upstreams.isNotEmpty() })
    }

    // ── validation ──

    private fun hickoryMesh() = decl.dns.zones.first { it.name == "mesh.diegonmarcos.com" }
    private fun add(zone: String, vararg kv: Pair<String, String>) = Change(Kind.RECORD_ADD, zone, kv.toMap())
    private fun errors(changes: List<Change>) = DeclEdit.plan(decl, changes).issues.filter { it.error }.map { it.message }

    @Test
    fun `a bad record is refused`() {
        val z = hickoryMesh().id
        assertTrue(errors(listOf(add(z, "name" to "ok", "type" to "A", "value" to "999.1.1.1"))).any { it.contains("IPv4") })
        assertTrue(errors(listOf(add(z, "name" to "bad name!", "type" to "A", "value" to "10.0.0.9"))).any { it.contains("valid DNS name") })
        assertTrue(errors(listOf(add(z, "name" to "ok", "type" to "MX", "value" to "10.0.0.9"))).any { it.contains("not declarable") })
        assertTrue(errors(listOf(add(z, "name" to "ok", "type" to "AAAA", "value" to "10.0.0.9"))).any { it.contains("IPv6") })
        assertTrue(errors(listOf(add(z, "name" to "", "type" to "A", "value" to ""))).isNotEmpty())
    }

    @Test
    fun `a duplicate record and a CNAME beside another record are refused`() {
        val z = hickoryMesh().id
        val r = decl.dns.records.first { it.zone == z && it.origin == "declared" && it.type == "A" }
        assertTrue(errors(listOf(add(z, "name" to r.name, "type" to "A", "value" to r.value))).any { it.contains("duplicate") })
        assertTrue(errors(listOf(add(z, "name" to r.name, "type" to "CNAME", "value" to "other.mesh"))).any { it.contains("CNAME") })
    }

    @Test
    fun `a mesh name under a public TLD, and a mesh address in the public zone, are refused`() {
        val z = hickoryMesh().id
        assertTrue(errors(listOf(add(z, "name" to "evil.example.com", "type" to "A", "value" to "10.0.0.9"))).any { it.contains("public TLD") })
        assertTrue(errors(listOf(add(z, "name" to "evil.diegonmarcos.com", "type" to "A", "value" to "10.0.0.9"))).any { it.contains("public") })
        assertTrue(errors(listOf(add(z, "name" to "svc", "type" to "A", "value" to "8.8.8.8"))).any { it.contains("public address") })
        val pub = decl.dns.zones.first { it.name == "diegonmarcos.com" && it.server == "hickory" }.id
        assertTrue(errors(listOf(add(pub, "name" to "x.mesh", "type" to "A", "value" to "10.0.0.9"))).any { it.contains("mesh name") })
        val cf = decl.dns.zones.first { it.server == "cloudflare" }.id
        assertTrue(errors(listOf(add(cf, "list" to "a_records", "name" to "foo.mesh", "proxied" to "false", "ttl" to "300"))).any { it.contains("mesh name") })
        assertTrue(errors(listOf(add(cf, "list" to "txt_records", "key" to "k", "name" to "mesh", "content" to "x", "ttl" to "300"))).any { it.contains("mesh name") })
        // the private-namespace sentinel TXT that already exists is allowed to name it
        assertFalse(errors(listOf(add(cf, "list" to "txt_records", "key" to "k2", "name" to "mesh", "content" to "private-namespace: served only by fleet DNS", "ttl" to "300"))).any { it.contains("mesh name") })
    }

    private fun route(host: String) = decl.caddy.routes.first { it.host == host && it.source != null }

    @Test
    fun `an ungated public route and a mesh-only service exposed without its gate are refused`() {
        val r = route("languagetool.diegonmarcos.com")
        assertTrue(r.wgOnly)
        // leaving the mesh with no gate tier: refused (mesh-only exposed, and public with no public_open)
        val e1 = errors(listOf(Change(Kind.ROUTE_SET, r.id, mapOf("wg_only" to "false"))))
        assertTrue(e1.any { it.contains("mesh-only") })
        // leaving the mesh with an open tier: refused as an ungated public route as well
        val e2 = errors(listOf(Change(Kind.ROUTE_SET, r.id, mapOf("wg_only" to "false", "auth" to "none"))))
        assertTrue(e2.any { it.contains("ungated public route") })
        assertTrue(e2.any { it.contains("mesh-only") })
        // an unknown tier is refused
        assertTrue(errors(listOf(Change(Kind.ROUTE_SET, r.id, mapOf("auth" to "magic")))).any { it.contains("not a declared tier") })
        // with a gate tier it is accepted
        val ok = DeclEdit.plan(decl, listOf(Change(Kind.ROUTE_SET, r.id, mapOf("wg_only" to "false", "auth" to "two_factor"))))
        assertEquals(emptyList<String>(), ok.issues.filter { it.error }.map { it.message })
        assertTrue(ok.ok)
    }

    @Test
    fun `a public_open entry needs a declared host and a reason, and cannot repeat`() {
        val h = decl.caddy.routes.first { it.kind == "route" && !it.publicOpen }.host
        assertTrue(errors(listOf(Change(Kind.GATE_ADD, "public_open", mapOf("host" to h, "reason" to "short")))).any { it.contains("reason") })
        assertTrue(errors(listOf(Change(Kind.GATE_ADD, "public_open", mapOf("host" to "nope.example.org", "reason" to "a long enough reason here")))).any { it.contains("not a declared route host") })
        val have = decl.caddy.gates.first { it.list == "public_open" }.host
        assertTrue(errors(listOf(Change(Kind.GATE_ADD, "public_open", mapOf("host" to have, "reason" to "a long enough reason here")))).any { it.contains("already in public_open") })
    }

    // ── the exact diff ──

    /** Applies the unified diff [patch] (one file) to [text]; fails when an old line does not match. */
    private fun apply(text: String, patch: String): String {
        val lines = text.split("\n").toMutableList()
        val out = ArrayList<String>()
        var at = 0
        val hunk = Regex("^@@ -(\\d+),(\\d+) \\+(\\d+),(\\d+) @@$")
        val p = patch.split("\n")
        var i = 0
        while (i < p.size) {
            val m = hunk.matchEntire(p[i])
            if (m == null) { i++; continue }
            val start = m.groupValues[1].toInt() - 1
            while (at < start) out += lines[at++]
            i++
            while (i < p.size && !p[i].startsWith("@@") && !p[i].startsWith("diff ") && !p[i].startsWith("#")) {
                val l = p[i]
                when {
                    l.startsWith("+") -> out += l.substring(1)
                    l.startsWith("-") -> { assertEquals("old line", lines[at], l.substring(1)); at++ }
                    l.startsWith(" ") -> { assertEquals("context line", lines[at], l.substring(1)); out += lines[at]; at++ }
                    l.isEmpty() -> {}
                }
                i++
            }
        }
        while (at < lines.size) out += lines[at++]
        return out.joinToString("\n")
    }

    private fun applied(plan: DeclEdit.Plan, fixtureFile: String, repo: String): String {
        assertTrue(plan.issues.filter { it.error }.joinToString { it.message }, plan.ok)
        val patch = plan.patches[repo] ?: error("no patch for $repo: ${plan.patches.keys}")
        return apply(fixture(fixtureFile), patch)
    }

    private val hickoryFile = "containers/infra-net_hickory-dns/build.json.src"
    private fun recordsOf(text: String, zone: String) = Json.parseToJsonElement(text).jsonObject["dns"]!!.jsonObject["records"]!!.jsonObject[zone]!!.jsonArray.map { it.jsonObject }.map { Triple(it["name"]!!.jsonPrimitive.content, it["type"]!!.jsonPrimitive.content, it["value"]!!.jsonPrimitive.content) }

    @Test
    fun `changing a record produces a diff that applies and changes only that record`() {
        val zone = "mesh.diegonmarcos.com"
        val rs = decl.dns.records.filter { it.zone == "hickory:$zone" && it.origin == "declared" }
        val at = rs.indexOfFirst { it.type == "A" && it.value != "10.0.0.77" }
        val r = rs[at]
        val plan = DeclEdit.plan(decl, listOf(Change(Kind.RECORD_SET, r.id, mapOf("value" to "10.0.0.77"))))
        val now = recordsOf(applied(plan, hickoryFile, "cloudy-u-containers"), zone)
        val was = recordsOf(fixture(hickoryFile), zone)
        assertEquals(was.size, now.size)
        was.forEachIndexed { n, t -> if (n == at) assertEquals(Triple(r.name, r.type, "10.0.0.77"), now[n]) else assertEquals(t, now[n]) }
        assertTrue(plan.patchText().contains("-          \"value\": \"${r.value}\""))
        assertTrue(plan.patchText().contains("+          \"value\": \"10.0.0.77\""))
    }

    @Test
    fun `adding and removing records give diffs that apply, including the last entry of a list`() {
        val zone = "mesh.diegonmarcos.com"
        val rs = decl.dns.records.filter { it.zone == "hickory:$zone" && it.origin == "declared" }
        val z = hickoryMesh().id
        val addP = DeclEdit.plan(decl, listOf(add(z, "name" to "newsvc", "type" to "A", "value" to "10.0.0.8")))
        val after = recordsOf(applied(addP, hickoryFile, "cloudy-u-containers"), zone)
        assertEquals(Triple("newsvc", "A", "10.0.0.8"), after.first())
        assertEquals(rs.size + 1, after.size)
        // remove the LAST entry: its predecessor must lose its comma, the file stays valid JSON
        val last = rs.last()
        val delP = DeclEdit.plan(decl, listOf(Change(Kind.RECORD_DELETE, last.id)))
        val del = recordsOf(applied(delP, hickoryFile, "cloudy-u-containers"), zone)
        assertEquals(rs.size - 1, del.size)
        assertFalse(del.contains(Triple(last.name, last.type, last.value)) && rs.count { it.name == last.name && it.type == last.type && it.value == last.value } == 1)
        // remove the first entry and change another in one patch
        val both = DeclEdit.plan(decl, listOf(Change(Kind.RECORD_DELETE, rs.first().id), Change(Kind.RECORD_SET, rs[2].id, mapOf("value" to "10.0.0.78"))))
        val res = recordsOf(applied(both, hickoryFile, "cloudy-u-containers"), zone)
        assertEquals(rs.size - 1, res.size)
        assertEquals("10.0.0.78", res[1].third)
    }

    @Test
    fun `a Caddy edit diffs the key line of the service declaration, and a gate is added before the first public_open entry`() {
        val r = route("languagetool.diegonmarcos.com")
        val p = DeclEdit.plan(decl, listOf(Change(Kind.ROUTE_SET, r.id, mapOf("auth" to "two_factor", "wg_only" to "true"))))
        val txt = applied(p, "containers/infra-ai_languagetool/build.json.src", "cloudy-u-containers")
        val primary = Json.parseToJsonElement(txt).jsonObject["proxy"]!!.jsonObject["primary"]!!.jsonObject
        assertEquals("two_factor", primary["auth"]!!.jsonPrimitive.content)
        assertEquals("true", primary["wg_only"]!!.jsonPrimitive.content)
        // a public_open addition: the host must be a declared route, the file stays valid JSON with the new entry first
        val host = decl.caddy.routes.first { it.kind == "route" && !it.publicOpen && !it.wgOnly }.host
        val g = DeclEdit.plan(decl, listOf(Change(Kind.GATE_ADD, "public_open", mapOf("host" to host, "reason" to "owner decision: a public page by design"))))
        val ea = Json.parseToJsonElement(applied(g, "containers/infra-sec_caddy/build.json.src", "cloudy-u-containers")).jsonObject["caddy_config"]!!.jsonObject["edge_auth"]!!.jsonObject["public_open"]!!.jsonArray
        assertEquals(host, ea.first().jsonObject["host"]!!.jsonPrimitive.content)
        // removing a gate entry
        val gate = decl.caddy.gates.first { it.list == "public_open" }
        val d = DeclEdit.plan(decl, listOf(Change(Kind.GATE_DELETE, gate.id)))
        if (d.ok) assertEquals(decl.caddy.gates.count { it.list == "public_open" } - 1, Json.parseToJsonElement(applied(d, "containers/infra-sec_caddy/build.json.src", "cloudy-u-containers")).jsonObject["caddy_config"]!!.jsonObject["edge_auth"]!!.jsonObject["public_open"]!!.jsonArray.size)
    }

    @Test
    fun `nothing staged and an unchanged value produce no patch`() {
        assertTrue(DeclEdit.plan(decl, emptyList()).patches.isEmpty())
        val r = decl.dns.records.first { it.zone == "hickory:mesh.diegonmarcos.com" && it.origin == "declared" }
        val p = DeclEdit.plan(decl, listOf(Change(Kind.RECORD_SET, r.id, mapOf("value" to r.value))))
        assertFalse(p.ok)
        assertTrue(p.patches.isEmpty())
        // a derived record cannot be edited
        val dr = decl.dns.records.first { it.origin == "derived" }
        assertFalse(DeclEdit.plan(decl, listOf(Change(Kind.RECORD_DELETE, dr.id))).ok)
    }

    @Test
    fun `drift compares the declared value with the live answers, and an unread answer is never a match`() {
        assertEquals(DeclEdit.Drift.NOT_READ, DeclEdit.drift("A", "10.0.0.1", null))
        assertEquals(DeclEdit.Drift.DRIFT, DeclEdit.drift("A", "10.0.0.1", emptyList()))
        assertEquals(DeclEdit.Drift.DRIFT, DeclEdit.drift("A", "10.0.0.1", listOf("10.0.0.2")))
        assertEquals(DeclEdit.Drift.MATCH, DeclEdit.drift("A", "10.0.0.1", listOf("10.0.0.2", "10.0.0.1")))
        assertEquals(DeclEdit.Drift.MATCH, DeclEdit.drift("AAAA", "fd0c:1d00::6", listOf("fd0c:1d00:0:0:0:0:0:6")))
    }
}
