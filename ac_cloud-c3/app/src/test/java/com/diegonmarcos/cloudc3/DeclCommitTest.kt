package com.diegonmarcos.cloudc3

import com.diegonmarcos.cloudc3.cloud.C3Reply
import com.diegonmarcos.cloudc3.pages.DeclCommit
import com.diegonmarcos.cloudc3.pages.DeclEdit
import com.diegonmarcos.cloudc3.pages.DeclEdit.Change
import com.diegonmarcos.cloudc3.pages.DeclEdit.Kind
import java.io.File
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2468 P10 the Commit path of Routing > DNS and > Caddy: what is sent, what is refused, and the pipeline states. */
class DeclCommitTest {
    private val app = FleetFixtures.moduleDir()
    private val decl = DeclEdit.parse(File(app, "data/routing_decl.json").readText())
    private val mesh = Change(Kind.RECORD_SET, "hickory:mesh.diegonmarcos.com:0", mapOf("value" to "10.0.0.9"))
    private val public = Change(Kind.RECORD_SET, "cloudflare:cname_records:0", mapOf("ttl" to "300"))
    private val route = Change(Kind.ROUTE_SET, "route:workflows.diegonmarcos.com", mapOf("strip_authorization" to "true"))

    @Test
    fun `each target goes to its own workflow with the commit its declarations were read at`() {
        val b = DeclCommit.batches(decl, listOf(mesh, public, route)).associateBy { it.target }
        assertEquals(setOf("dns-mesh", "dns-public", "caddy"), b.keys)
        assertEquals("diegonmarcos/cloudy-u-containers" to "decl-apply.yml", b.getValue("dns-mesh").let { it.repo to it.workflow })
        assertEquals("diegonmarcos/cloudy-u-containers" to "decl-apply.yml", b.getValue("caddy").let { it.repo to it.workflow })
        assertEquals("diegonmarcos/cloudy-t-infra" to "decl-apply-dns.yml", b.getValue("dns-public").let { it.repo to it.workflow })
        assertEquals(decl.sources.getValue("cloudy-t-infra"), b.getValue("dns-public").baseSha)
        assertEquals(decl.sources.getValue("cloudy-u-containers"), b.getValue("caddy").baseSha)
        assertNull(DeclCommit.refusal(decl, listOf(mesh, public, route)))
    }

    @Test
    fun `the body is the structured change list, never a patch and never a confirm input`() {
        DeclCommit.batches(decl, listOf(mesh, public, route)).forEach { b ->
            val body = Json.parseToJsonElement(DeclCommit.body(b, "c3-1")).jsonObject
            assertEquals(setOf("repo", "workflow", "ref", "inputs"), body.keys)
            val inputs = body.getValue("inputs").jsonObject
            assertEquals(setOf("target", "ops", "base_sha", "request_id"), inputs.keys)
            val op = Json.parseToJsonElement(inputs.getValue("ops").jsonPrimitive.content).jsonArray.single().jsonObject
            assertEquals(setOf("op", "key", "fields"), op.keys)
            assertEquals(b.changes.single().target, op.getValue("key").jsonPrimitive.content)
            assertTrue(op.getValue("op").jsonPrimitive.content in setOf("record_set", "route_set"))
        }
    }

    @Test
    fun `a delete, an empty list and a build with no source commit are refused before sending`() {
        assertNotNull(DeclCommit.refusal(decl, listOf(mesh, Change(Kind.RECORD_DELETE, mesh.target))))
        assertNotNull(DeclCommit.refusal(decl, listOf(Change(Kind.GATE_DELETE, "gate:public_open:0"))))
        assertNotNull(DeclCommit.refusal(decl, emptyList()))
        assertNotNull(DeclCommit.refusal(decl.copy(sources = emptyMap()), listOf(mesh)))
    }

    private fun sent(target: String) = DeclCommit.Sent(target, "diegonmarcos/x", "decl-apply.yml", "c3-1")
    private fun runs(status: String) = """{"workflow_runs":[{"id":7,"display_title":"decl-apply c3-1","status":"$status","html_url":"u"}]}"""
    private fun jobs(vararg j: Pair<String, String>) = """{"jobs":[${j.joinToString(",") { """{"name":"${it.first}","conclusion":"${it.second}"}""" }}]}"""

    @Test
    fun `the pipeline reads committed, validated and awaiting apply from the run's own jobs`() {
        val dns = DeclCommit.pipeline(sent("dns-public"), runs("completed"), jobs("commit" to "success"))
        assertEquals(true to true, dns.committed to dns.validated)
        assertTrue(dns.line.contains("awaiting apply") && dns.line.contains("never from this app"))
        val meshRendering = DeclCommit.pipeline(sent("dns-mesh"), runs("in_progress"), jobs("commit" to "success", "render" to ""))
        assertEquals(true to null, meshRendering.committed to meshRendering.validated)
        val caddy = DeclCommit.pipeline(sent("caddy"), runs("completed"), jobs("commit" to "success", "validate / validate" to "success"))
        assertTrue(caddy.line.contains("awaiting Ship"))
        val red = DeclCommit.pipeline(sent("caddy"), runs("completed"), jobs("commit" to "success", "validate / validate" to "failure"))
        assertEquals(false, red.validated)
        assertEquals(false, DeclCommit.pipeline(sent("caddy"), runs("completed"), jobs("commit" to "success", "render" to "failure")).validated)
        assertEquals(false, DeclCommit.pipeline(sent("dns-mesh"), runs("completed"), jobs("commit" to "failure")).committed)
        assertNull(DeclCommit.pipeline(sent("caddy"), """{"workflow_runs":[]}""", "").committed)
    }

    @Test
    fun `a GitHub read that fails is said, never shown as committed`() = runBlocking {
        val p = DeclCommit.read(sent("caddy")) { C3Reply(403, "", emptyMap()) }
        assertNull(p.committed)
        assertTrue(p.line.contains("403"))
    }
}
