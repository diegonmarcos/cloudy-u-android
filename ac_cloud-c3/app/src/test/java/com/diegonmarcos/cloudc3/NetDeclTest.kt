package com.diegonmarcos.cloudc3

import com.diegonmarcos.cloudc3.cloud.NetDecl
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #2218 the SSO, HTTPS/TLS and DNS layers declarations (data/net_decl.json): the parse carries every field of the document (field parity with the JSON),
 * an item no container declares is not-in-fleet and never healthy, and every OIDC client of the source file is a client of both protocols.
 */
class NetDeclTest {
    private val app = FleetFixtures.moduleDir()
    private val text by lazy { File(app, "data/net_decl.json").readText() }
    private val decl by lazy { NetDecl.parse(text) }
    private val root by lazy { Json.parseToJsonElement(text).jsonObject }

    @Test
    fun `every entry of every SSO section survives the parse with its containers, evidence and facts`() {
        val sso = root["sso"]!!.jsonObject
        NetDecl.ssoSections(decl).forEach { (sec, entries) ->
            val raw = sso[sec]!!.jsonArray
            assertEquals(sec, raw.size, entries.size)
            raw.forEachIndexed { i, e ->
                val o = e.jsonObject
                assertEquals(o["containers"]!!.jsonArray.size, entries[i].containers.size)
                assertEquals(o["evidence"]!!.jsonArray.size, entries[i].evidence.size)
                assertEquals((o["facts"]?.jsonArray?.size ?: 0), entries[i].facts.size)
                assertEquals((o["clients"]?.jsonArray?.size ?: 0), entries[i].clients.size)
            }
        }
        assertEquals(listOf("protocols", "factors", "tools", "products", "redis"), NetDecl.ssoSections(decl).map { it.first })
    }

    @Test
    fun `an item no container declares is not in the fleet and every found evidence has its line`() {
        val all = NetDecl.ssoSections(decl).flatMap { it.second }
        assertTrue(all.filter { e -> e.containers.none { it.declared } }.all { it.state == NetDecl.STATE_NOT_IN_FLEET })
        assertTrue(all.filter { it.state == NetDecl.STATE_NOT_IN_FLEET }.map { it.id }.containsAll(listOf("lldap", "rauthy")))
        assertTrue(all.flatMap { it.evidence }.all { it.found && it.line > 0 })
    }

    @Test
    fun `both protocols list every client with its policy and no secret value`() {
        val clients = decl.sso.protocols.map { it.clients }
        assertTrue(clients.all { it.isNotEmpty() && it == clients.first() })
        assertTrue(clients.first().all { it.secretVar.isEmpty() || Regex("[A-Z0-9_]+").matches(it.secretVar) })
        assertTrue(clients.first().any { it.policy == "two_factor" })
    }

    @Test
    fun `tls issuers and the layers of both DNS scopes are declared`() {
        assertEquals(listOf("private", "public"), decl.tls.issuers.map { it.scope }.sorted())
        assertTrue(decl.tls.edge.isNotEmpty() && decl.tls.hsts)
        assertEquals(listOf("registrar", "cloudflare", "edge", "tunnel"), decl.publicLayers.map { it.id })
        assertEquals(listOf("mesh_zone", "hickory", "forwarders", "device"), decl.privateLayers.map { it.id })
        assertTrue((decl.publicLayers + decl.privateLayers).all { it.facts.isNotEmpty() })
    }

    @Test
    fun `an unreadable document is an empty declaration, never an exception`() {
        val e = NetDecl.parse("not json")
        assertTrue(e.sso.protocols.isEmpty() && e.publicLayers.isEmpty() && e.tls.issuers.isEmpty())
    }
}
