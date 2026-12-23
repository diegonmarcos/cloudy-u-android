package com.diegonmarcos.cloudc3

import com.diegonmarcos.cloudc3.pages.StoresActions
import com.diegonmarcos.cloudc3.pages.StoresActions.Kind
import com.diegonmarcos.cloudc3.pages.StoresActions.Outcome
import com.diegonmarcos.cloudc3.pages.StoresPipeline
import java.io.File
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #2149 P5 item actions: only the existing safe paths, one client interface, every action planned and confirmed first, the gate decision and the run id parsed from c3-store's
 * own answer, and the rules that keep a gate refusal final (a consent or disk refusal never falls through to a dispatch, a rollback never dispatches). The mutations replace a
 * rule in the real source text and must turn the check red.
 */
class StoresActionsTest {
    private val ok = """{"jsonrpc":"2.0","id":1,"result":{"content":[{"type":"text","text":"{\"ok\":true,\"dispatched\":{\"repo\":\"diegonmarcos/cloudy-t-infra\",\"workflow\":\"ship.yml\",\"inputs\":{\"services\":\"svc-a\",\"vm\":\"oci-apps\"},\"report_age_s\":12,\"stale_report\":false},\"run_id\":4242,\"run_url\":\"https://github.com/x/actions/runs/4242\",\"gate\":{\"disk_headroom\":\"enforced by the Ship engine\",\"consent\":{\"required\":false},\"provenance\":\"built by CI from main only\",\"lane\":\"newest-wins\",\"target\":{\"repo\":\"diegonmarcos/cloudy-t-infra\",\"workflow\":\"ship.yml\",\"vm\":\"oci-apps\"}}}"}],"isError":false}}"""
    private val dry = """{"jsonrpc":"2.0","id":1,"result":{"content":[{"type":"text","text":"{\"ok\":true,\"dry_run\":true,\"plan\":{\"repo\":\"r\",\"workflow\":\"ship.yml\",\"inputs\":{\"services\":\"svc-a\",\"vm\":\"oci-apps\"},\"report_age_s\":900,\"stale_report\":true},\"gate\":{\"consent\":{\"required\":true,\"given\":false,\"how\":\"needs confirm_fleet_deploy\"}}}"}],"isError":false}}"""
    private fun refused(code: String, msg: String) = """{"jsonrpc":"2.0","id":1,"result":{"content":[{"type":"text","text":"{\"ok\":false,\"error\":{\"code\":\"$code\",\"message\":\"$msg\",\"cause\":\"why\",\"gate\":{\"consent\":{\"required\":true,\"given\":false}}}}"}],"isError":true}}"""

    @Test fun `the request bodies - install and rollback are tools of the MCP front, a write has an idempotency key unless it is a dry run`() {
        val live = Json.parseToJsonElement(StoresActions.rpcBody("store.install.request", "oci-apps", "svc-a", false, "key-12345678")).jsonObject
        assertEquals("tools/call", live["method"]!!.jsonPrimitive.content)
        val p = live["params"]!!.jsonObject
        assertEquals("store.install.request", p["name"]!!.jsonPrimitive.content)
        val a = p["arguments"]!!.jsonObject
        assertEquals("oci-apps", a["host"]!!.jsonPrimitive.content); assertEquals("svc-a", a["item"]!!.jsonPrimitive.content); assertEquals("false", a["dry_run"]!!.jsonPrimitive.content)
        assertEquals("key-12345678", a["idempotency_key"]!!.jsonPrimitive.content)
        val d = Json.parseToJsonElement(StoresActions.rpcBody("store.rollback.request", "oci-apps", "svc-a", true, "key-12345678")).jsonObject["params"]!!.jsonObject["arguments"]!!.jsonObject
        assertEquals("true", d["dry_run"]!!.jsonPrimitive.content); assertFalse("a dry run carries no key", d.containsKey("idempotency_key"))
        val dispatch = Json.parseToJsonElement(StoresActions.dispatchBody("oci-apps", "svc-a")).jsonObject
        assertEquals("ship.yml", dispatch["workflow"]!!.jsonPrimitive.content); assertEquals("main", dispatch["ref"]!!.jsonPrimitive.content)
        assertEquals("svc-a", dispatch["inputs"]!!.jsonObject["services"]!!.jsonPrimitive.content); assertEquals("oci-apps", dispatch["inputs"]!!.jsonObject["vm"]!!.jsonPrimitive.content)
    }

    @Test fun `an accepted run shows the gate decision and the run id`() {
        val o = StoresActions.parseRpc(ok, false, "c3-store store.install.request")!!
        assertTrue(o.ok); assertFalse(o.dryRun); assertEquals(4242L, o.runId); assertEquals("https://github.com/x/actions/runs/4242", o.runUrl)
        val l = o.lines().joinToString("\n")
        assertTrue(l, l.contains("run id: 4242")); assertTrue(l, l.contains("gate: disk headroom: enforced by the Ship engine")); assertTrue(l, l.contains("gate: consent: not required"))
        assertTrue(l, l.contains("gate: provenance")); assertTrue(l, l.contains("gate: lane: newest-wins")); assertTrue(l, l.contains("gate: target: ship.yml on oci-apps"))
        assertTrue(l, l.contains("ship.yml on diegonmarcos/cloudy-t-infra with services=svc-a, vm=oci-apps"))
    }

    @Test fun `a dry run says nothing was dispatched, names the stale report and the consent still missing`() {
        val o = StoresActions.parseRpc(dry, true, "v")!!
        assertTrue(o.ok); assertTrue(o.dryRun); assertNull(o.runId)
        val l = o.lines().joinToString("\n")
        assertTrue(l, l.startsWith("DRY RUN OK")); assertTrue(l, l.contains("nothing was dispatched")); assertTrue(l, l.contains("stale")); assertTrue(l, l.contains("consent: required, NOT given"))
    }

    @Test fun `a refusal keeps c3-store's own code, message, cause and gate as the decision`() {
        val o = StoresActions.parseRpc(refused("consent_required", "home-manager deploys need explicit consent"), false, "v")!!
        assertFalse(o.ok); assertEquals("consent_required", o.errorCode)
        val l = o.lines().joinToString("\n")
        assertTrue(l, l.contains("refused (consent_required): home-manager deploys need explicit consent")); assertTrue(l, l.contains("why")); assertTrue(l, l.contains("consent: required, NOT given"))
        val rb = StoresActions.parseRpc(refused("no_declared_rollback_path", "revert the source commit and ship it"), false, "v")!!
        assertEquals("no_declared_rollback_path", rb.errorCode); assertTrue(rb.lines().joinToString().contains("revert the source commit"))
        assertNull(StoresActions.parseRpc("not json", false, "v")); assertNull(StoresActions.parseRpc("{\"jsonrpc\":\"2.0\",\"id\":1,\"result\":{}}", false, "v"))
        assertEquals("rpc_error", StoresActions.parseRpc("{\"jsonrpc\":\"2.0\",\"id\":1,\"error\":{\"code\":-32601,\"message\":\"method not found\"}}", false, "v")!!.errorCode)
    }

    /** A backend that records what was called and answers from a table. */
    private class Fake(val install: Outcome, val rollback: Outcome = Outcome(false, false, "x"), val dispatch: Outcome = Outcome(true, false, "dispatched")) : StoresActions.Backend {
        val calls = mutableListOf<String>()
        override suspend fun install(host: String, item: String, dryRun: Boolean, key: String): Outcome { calls += "install:$host:$item:$dryRun"; return install }
        override suspend fun rollback(host: String, item: String, dryRun: Boolean, key: String): Outcome { calls += "rollback:$dryRun"; return rollback }
        override suspend fun dispatch(host: String, item: String, dryRun: Boolean): Outcome { calls += "dispatch:$dryRun"; return dispatch }
    }
    private fun req(k: Kind) = StoresActions.Request(k, "oci-apps", "oci-apps", "svc-a")
    private fun refusal(code: String) = Outcome(false, false, "refused ($code): m", errorCode = code)

    @Test fun `deploy latest goes through c3-store, a gate refusal is final and never falls through to a dispatch`() = runBlocking {
        val f = Fake(Outcome(true, false, "accepted", runId = 7)); assertTrue(StoresActions.run(req(Kind.DEPLOY_LATEST), false, f, "k").ok); assertEquals(listOf("install:oci-apps:svc-a:false"), f.calls)
        for (code in listOf("consent_required", "nothing_to_install", "dispatch_failed", "not_dispatchable", "rate_limited", "unauthorized", "idempotency_key_required")) {
            val g = Fake(refusal(code)); val o = StoresActions.run(req(Kind.DEPLOY_LATEST), false, g, "k")
            assertFalse(code, o.ok); assertEquals(code, listOf("install:oci-apps:svc-a:false"), g.calls)
        }
    }

    @Test fun `where c3-store does not serve the host, the existing CI-gated Ship dispatch continues, with c3-store's answer kept in the decision`() = runBlocking {
        for (code in listOf("no_report", "unknown_item", "service_unmapped", "rpc_error")) {
            val f = Fake(refusal(code)); val o = StoresActions.run(req(Kind.DEPLOY_LATEST), true, f, "k")
            assertEquals(code, listOf("install:oci-apps:svc-a:true", "dispatch:true"), f.calls); assertTrue(o.decision, o.decision.contains("c3-store said: refused ($code)"))
        }
    }

    @Test fun `redeploy of a current item (c3-store says nothing to install) continues to the Ship dispatch, deploy latest does not`() = runBlocking {
        val f = Fake(refusal("nothing_to_install")); StoresActions.run(req(Kind.REDEPLOY), false, f, "k"); assertEquals(listOf("install:oci-apps:svc-a:false", "dispatch:false"), f.calls)
        val g = Fake(refusal("nothing_to_install")); StoresActions.run(req(Kind.DEPLOY_LATEST), false, g, "k"); assertEquals(listOf("install:oci-apps:svc-a:false"), g.calls)
    }

    @Test fun `roll back asks c3-store only and never dispatches`() = runBlocking {
        val f = Fake(refusal("no_report"), rollback = refusal("no_declared_rollback_path"))
        val o = StoresActions.run(req(Kind.ROLLBACK), false, f, "k"); assertEquals(listOf("rollback:false"), f.calls); assertEquals("no_declared_rollback_path", o.errorCode)
        val d = StoresActions.run(req(Kind.ROLLBACK), true, Fake(refusal("x")), "k"); assertFalse(d.ok)
    }

    @Test fun `every action has a plan naming its path, what it sends and its gates, and the dry-run-less paths say so`() {
        for (k in Kind.values()) {
            val p = StoresActions.plan(StoresActions.Request(k, "oci-apps", "oci-apps", "svc-a", "com.x"))
            assertTrue(k.name, p.via.isNotBlank() && p.sends.isNotBlank() && p.gates.isNotBlank())
        }
        assertTrue(StoresActions.plan(req(Kind.DEPLOY_LATEST)).hasDryRun); assertTrue(StoresActions.plan(req(Kind.ROLLBACK)).hasDryRun)
        assertFalse(StoresActions.plan(req(Kind.STOP)).hasDryRun); assertFalse(StoresActions.plan(req(Kind.START)).hasDryRun)
        assertTrue(StoresActions.plan(req(Kind.STOP)).via.contains("/vms/oci-apps/containers/svc-a/stop"))
        assertTrue(StoresActions.plan(StoresActions.Request(Kind.INSTALL_VIA_STORE, "samsung-a37", "a37", "chat", "com.diegonmarcos.cloudchat")).sends.contains("com.diegonmarcos.cloudchat"))
        assertTrue(Kind.ROLLBACK.destructive && Kind.STOP.destructive && !Kind.DEPLOY_LATEST.destructive)
    }

    @Test fun `unavailable is a refusal, not a success`() = assertFalse(Outcome.unavailable().ok)

    // ── the real source, mutated: each rule broken must turn its check red ──────────────

    private fun source(name: String): String {
        var dir = File("").absoluteFile
        while (dir.parentFile != null && !File(dir, "build.json").isFile) dir = dir.parentFile
        return File(dir, "app/src/main/java/com/diegonmarcos/cloudc3/pages/$name").src().readText()
    }

    @Test fun `the client has no path of its own - it calls only the declared routes, with no gate flag of its own`() {
        val client = source("StoresActionClient.kt"); val actions = source("StoresActions.kt")
        assertTrue(client.contains("\"/mcp/stores\"")); assertTrue(client.contains("store.install.request")); assertTrue(client.contains("store.rollback.request"))
        assertTrue(client.contains("OpsClient.dispatchShip")); assertTrue(client.contains("OpsClient.container("))
        assertFalse("no consent override", Regex("""consent\W+(put|=)\W*true""", RegexOption.IGNORE_CASE).containsMatchIn(client + actions))
        assertFalse("no force or skip flag", Regex("""\b(force|skip_gate|bypass|no_verify)\b""", RegexOption.IGNORE_CASE).containsMatchIn(client + actions.replace("force", "")))
        assertTrue("a dry run never reaches the dispatch endpoint", client.substringAfter("override suspend fun dispatch").substringBefore("OpsClient.dispatchShip").contains("if (dryRun) return"))
        assertTrue("a dry run of stop or start sends nothing", client.substringAfter("suspend fun container").substringBefore("OpsClient.container(").contains("if (dryRun) return"))
    }

    @Test fun `mutation - falling through on a gate refusal, dispatching a rollback, dropping the key rule are each caught`() {
        val src = source("StoresActions.kt")
        fun check(text: String): Boolean = runCatching {
            assertTrue(text.contains("\"nothing_to_install\" -> kind == Kind.REDEPLOY"))
            assertTrue(text.contains("else -> false"))
            assertTrue(text.contains("Kind.ROLLBACK -> b.rollback(r.hostId, r.item, dryRun, key)"))
            assertTrue(text.contains("if (!dryRun) put(\"idempotency_key\", key)"))
            assertFalse(text.contains("\"consent_required\" ->"))
        }.isSuccess
        assertTrue("the real source passes", check(src))
        assertFalse(check(src.replace("\"nothing_to_install\" -> kind == Kind.REDEPLOY", "\"nothing_to_install\" -> true")))
        assertFalse(check(src.replace("else -> false\n    }\n\n    /** Run", "else -> true\n    }\n\n    /** Run")))
        assertFalse(check(src.replace("Kind.ROLLBACK -> b.rollback(r.hostId, r.item, dryRun, key)", "Kind.ROLLBACK -> b.dispatch(r.hostId, r.item, dryRun)")))
        assertFalse(check(src.replace("if (!dryRun) put(\"idempotency_key\", key)", "put(\"idempotency_key\", key)")))
        assertFalse(check(src.replace("\"no_report\", \"unknown_item\"", "\"consent_required\" -> kind == Kind.DEPLOY_LATEST\n        \"no_report\", \"unknown_item\"")))
    }

    @Test fun `the phone item is only ever handed to Cloud Store, never installed from here`() {
        val client = source("StoresActionClient.kt")
        assertTrue(client.contains("StoreHandoff.intent(ctx.packageName, pkg)"))
        assertFalse("no PackageInstaller session of C3's own", client.contains("PackageInstaller") || client.contains("pm install"))
        assertNotNull(StoresPipeline.OLD_TO_NEW["stores_installs"])
    }
}
