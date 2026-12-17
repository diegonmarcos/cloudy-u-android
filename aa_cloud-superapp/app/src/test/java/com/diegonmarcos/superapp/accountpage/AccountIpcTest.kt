package com.diegonmarcos.superapp.accountpage

import com.diegonmarcos.superapp.accountpage.AccountIpc.Failure
import com.diegonmarcos.superapp.accountpage.AccountIpc.Result
import com.diegonmarcos.superapp.accountpage.AccountIpc.Run
import com.diegonmarcos.superapp.accountpage.AccountIpc.Why
import com.diegonmarcos.superapp.devtools.FleetIpcWire.Reply
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #2159 the IPC client of the Cloud Account page against the contract Cloud Me serves (profile.connect.state / .run, profile.sync.state / .run,
 * errors as {error, reason}), driven by a FAKE Cloud Me: a scripted transport and an in-memory cache. No device, no Cloud Me.
 */
class AccountIpcTest {

    private class FakeMe(var installed: Boolean = true) : AccountIpc.Transport {
        val calls = mutableListOf<Triple<String, Map<String, String>, String?>>()
        /** op -> reply; a route spelt with `/` is the one the fleet route table uses, with `.` the contract's own. */
        val routes = mutableMapOf<String, Reply>()
        override fun installed() = installed
        override fun ask(op: String, query: Map<String, String>, body: String?): Reply {
            calls += Triple(op, query, body)
            return routes[op] ?: Reply(404, "no such route\n")
        }
        fun ok(route: String, json: String) { routes[route] = Reply(200, json, "application/json") }
    }

    private class MemCache : AccountIpc.Cache {
        val m = mutableMapOf<String, Pair<String, Long>>()
        override fun get(key: String) = m[key]
        override fun put(key: String, body: String, atMs: Long) { m[key] = body to atMs }
    }

    private val connectJson = """{"asOf":"2026-12-17 10:00","identities":[
        {"provider":"github","id":"octo","label":"Octo Cat","provedBy":"ssh-key","evidence":"fingerprint SHA256:abc"},
        {"provider":"google","id":"a@example.org","label":"A","provedBy":"oauth","evidence":"token ok"},
        {"provider":"google","id":"b@example.org","label":"B","provedBy":"oauth","evidence":"token ok"}],
        "providers":[{"provider":"github","kind":"repo","label":"GitHub","status":"connected","reason":"","ids":["octo"],"actions":["Re-scan","Sign in"]},
        {"provider":"google","kind":"oauth","label":"Google","status":"not_connected","reason":"consent expired","ids":["a@example.org","b@example.org"],"actions":["Sign in","Add account"]}]}"""

    private val syncJson = """{"asOf":"2026-12-17 10:05","apps":[
        {"app":"cloud-mail","label":"Cloud Mail","secrets":{"count":4,"state":"in_sync","lastSync":"2026-12-16 21:00"},"configs":{"count":9,"state":"drift","lastSync":"2026-12-10 08:00"}},
        {"app":"cloud-drive","label":"Cloud Drive","secrets":{"count":0,"state":"","lastSync":""},"configs":{"count":2,"state":"in_sync","lastSync":"2026-12-16 21:00"}}],
        "lastReport":{"id":"r1","mode":"sync","scope":"all","ok":true,"lines":["pushed 3","pulled 1"],"apps":[]}}"""

    private fun client(me: FakeMe, cache: MemCache = MemCache(), now: () -> Long = { 1_000L }) = AccountIpc.Client(me, cache, now)

    @Test fun `connect state parses the contract fields`() {
        val me = FakeMe().also { it.ok(AccountIpc.CONNECT_STATE, connectJson) }
        val r = client(me).connectState(refresh = true) as Result.Ok
        assertEquals("2026-12-17 10:00", r.value.asOf)
        assertEquals(3, r.value.identities.size)
        assertEquals(AccountIpc.Identity("github", "octo", "Octo Cat", "ssh-key", "fingerprint SHA256:abc"), r.value.identities[0])
        // a provider may give more than one id (google proves two addresses)
        assertEquals(listOf("a@example.org", "b@example.org"), r.value.providers[1].ids)
        assertEquals(listOf("Re-scan", "Sign in"), r.value.providers[0].actions)
        assertEquals("Google", r.value.providers[1].label)
        assertEquals("consent expired", r.value.providers[1].reason)
        assertFalse(r.fromCache)
    }

    @Test fun `sync state parses per-app secrets and configs and the last report`() {
        val me = FakeMe().also { it.ok(AccountIpc.SYNC_STATE, syncJson) }
        val r = client(me).syncState(refresh = true) as Result.Ok
        assertEquals(listOf("cloud-mail", "cloud-drive"), r.value.apps.map { it.app })
        assertEquals(AccountIpc.SyncSide(4, "in_sync", "2026-12-16 21:00"), r.value.apps[0].secrets)
        assertEquals("drift", r.value.apps[0].configs.state)
        assertTrue(r.value.lastReport.contains("pushed 3"))
        assertEquals("Cloud Mail", r.value.apps[0].label)
    }

    @Test fun `state routes are asked read-only with no body, as a profile route, and refresh is sent only when asked`() {
        val me = FakeMe().also { it.ok(AccountIpc.CONNECT_STATE, connectJson) }
        client(me).connectState(refresh = true)
        assertEquals(listOf("profile/connect.state"), me.calls.map { it.first })
        assertNull(me.calls[0].third)
        assertEquals(mapOf("refresh" to "1"), me.calls[0].second)
    }

    @Test fun `cache first - a cached answer is returned without any IPC and keeps its stamp`() {
        val cache = MemCache().also { it.put("connect", connectJson, 5_000L) }
        val me = FakeMe()
        val r = client(me, cache).connectState() as Result.Ok
        assertTrue(r.fromCache); assertEquals(5_000L, r.cachedAtMs); assertEquals(0, me.calls.size)
        assertNotNull(client(me, cache).cachedConnect())
    }

    @Test fun `a fresh answer is cached with the time it was taken`() {
        val cache = MemCache(); val me = FakeMe().also { it.ok(AccountIpc.SYNC_STATE, syncJson) }
        client(me, cache, now = { 42_000L }).syncState(refresh = true)
        assertEquals(42_000L, cache.get("sync")!!.second)
    }

    @Test fun `a failed refresh shows the cache with the real reason`() {
        val cache = MemCache().also { it.put("connect", connectJson, 5_000L) }
        val me = FakeMe().also { it.routes["profile/connect.state"] = Reply(200, """{"error":"vault_locked","reason":"the vault is locked: unlock it in Cloud Me"}""") }
        val r = client(me, cache).connectState(refresh = true) as Result.Ok
        assertTrue(r.fromCache)
        assertEquals("the vault is locked: unlock it in Cloud Me", r.staleReason!!.reason)
        assertEquals("vault_locked", r.staleReason!!.error)
        assertTrue(AccountPageModel.banner(r.value.asOf, true, r.cachedAtMs, r.staleReason).first.contains("the vault is locked"))
    }

    @Test fun `an error answer with no cache is an error with Cloud Me's own reason`() {
        val me = FakeMe().also { it.routes["profile/sync.state"] = Reply(200, """{"error":"busy","reason":"a sync is running"}""") }
        val r = client(me).syncState(refresh = true) as Result.Err
        assertEquals(Why.CLOUD_ME_ERROR, r.failure.why); assertEquals("a sync is running", r.failure.reason)
    }

    @Test fun `an error body on a non-200 status keeps Cloud Me's reason`() {
        val me = FakeMe().also { it.routes["profile/sync.state"] = Reply(500, """{"error":"boom","reason":"repo clone failed: no network"}""") }
        val r = client(me).syncState(refresh = true) as Result.Err
        assertEquals("repo clone failed: no network", r.failure.reason)
    }

    @Test fun `Cloud Me not installed is its own failure with no IPC attempted`() {
        val me = FakeMe(installed = false)
        val r = client(me).connectState(refresh = true) as Result.Err
        assertEquals(Why.NOT_INSTALLED, r.failure.why); assertEquals(0, me.calls.size)
        assertTrue(r.failure.reason.contains("not installed"))
    }

    @Test fun `refused, outdated and silent Cloud Me read as three different reasons`() {
        fun why(status: Int): Why { val me = FakeMe().also { it.routes["profile/connect.state"] = Reply(status, "x"); it.routes["profile.connect.state"] = Reply(status, "x") }
            return (client(me).connectState(refresh = true) as Result.Err).failure.why }
        assertEquals(Why.REFUSED, why(403)); assertEquals(Why.OUTDATED, why(404)); assertEquals(Why.NO_ANSWER, why(504))
    }

    @Test fun `an unreadable answer is reported, not thrown`() {
        val me = FakeMe().also { it.ok(AccountIpc.CONNECT_STATE, "<html>") }
        assertEquals(Why.UNREADABLE, (client(me).connectState(refresh = true) as Result.Err).failure.why)
    }

    @Test fun `connect run sends provider and action and refreshes the state on success`() {
        val me = FakeMe().also { it.ok(AccountIpc.CONNECT_RUN, """{"provider":"github","kind":"repo","status":"connected","reason":"","ids":["octo"],"actions":["verify"]}"""); it.ok(AccountIpc.CONNECT_STATE, connectJson) }
        val r = client(me).connectRun("github", "verify")
        assertTrue(r is Run.Done)
        val run = me.calls.first { it.first == "profile/connect.run" }
        assertNull(run.third)
        assertEquals(mapOf("provider" to "github", "action" to "verify"), run.second)
        assertTrue("state re-read after the run", me.calls.any { it.first == "profile/connect.state" })
    }

    @Test fun `connect run that needs Cloud Me's screen returns the intent to launch`() {
        val me = FakeMe().also { it.ok(AccountIpc.CONNECT_RUN, """{"needsUi":true,"provider":"google","intent":{"package":"com.diegonmarcos.cloudme","activity":".MainActivity","extra":"shortcut_action","value":"page:me-profile/connect"}}""") }
        val open = client(me).connectRun("google", "Sign in") as Run.Open
        assertEquals("page:me-profile/connect", open.ui.shortcut)
        val me2 = FakeMe().also { it.ok(AccountIpc.CONNECT_RUN, """{"needsUi":true,"intent":{"action":"com.diegonmarcos.cloudme.SIGN_IN","extras":{"provider":"google"}}}""") }
        val open2 = client(me2).connectRun("google", "sign-in") as Run.Open
        assertEquals("com.diegonmarcos.cloudme.SIGN_IN", open2.ui.action); assertEquals("google", open2.ui.extras["provider"])
    }

    @Test fun `connect run error carries the real reason`() {
        val me = FakeMe().also { it.ok(AccountIpc.CONNECT_RUN, """{"error":"unknown_action","reason":"github has no action sign-up"}""") }
        val r = client(me).connectRun("github", "sign-up") as Run.Err
        assertEquals("github has no action sign-up", r.failure.reason)
    }

    @Test fun `sync run request follows the contract vocabulary`() {
        val me = FakeMe().also { it.ok(AccountIpc.SYNC_RUN, """{"reportId":"r2","report":{"id":"r2","mode":"sync","scope":"all","ok":true,"lines":["pushed 1"],"apps":[]}}"""); it.ok(AccountIpc.SYNC_STATE, syncJson) }
        val c = client(me)
        assertTrue(c.syncRun("all", null, "both", "dryRun") is Run.Done)
        val all = me.calls.first { it.first == "profile/sync.run" }.second
        assertEquals(mapOf("scope" to "all", "kind" to "both", "mode" to "dryRun"), all)
        me.calls.clear()
        assertTrue(c.syncRun("app", "cloud-mail", "secrets", "push") is Run.Done)
        val one = me.calls.first { it.first == "profile/sync.run" }.second
        assertEquals(mapOf("scope" to "app", "app" to "cloud-mail", "kind" to "secrets", "mode" to "push"), one)
    }

    @Test fun `a dry run does not refresh the state, a real run does`() {
        val me = FakeMe().also { it.ok(AccountIpc.SYNC_RUN, """{"ok":true}"""); it.ok(AccountIpc.SYNC_STATE, syncJson) }
        client(me).syncRun("all", null, "both", "dryRun")
        assertFalse(me.calls.any { it.first == "profile/sync.state" })
        client(me).syncRun("all", null, "both", "sync")
        assertTrue(me.calls.any { it.first == "profile/sync.state" })
    }

    @Test fun `a sync request outside the contract is refused before any IPC`() {
        val me = FakeMe(); val c = client(me)
        assertTrue(c.syncRun("everything", null, "both", "sync") is Run.Err)
        assertTrue(c.syncRun("all", null, "both", "wipe") is Run.Err)
        assertTrue(c.syncRun("app", null, "both", "sync") is Run.Err)
        assertTrue(c.syncRun("all", null, "tokens", "sync") is Run.Err)
        assertEquals(0, me.calls.size)
    }

    @Test fun `sync run error and absent Cloud Me`() {
        val me = FakeMe().also { it.ok(AccountIpc.SYNC_RUN, """{"error":"locked","reason":"unlock the vault first"}""") }
        assertEquals("unlock the vault first", (client(me).syncRun("all", null, "both", "sync") as Run.Err).failure.reason)
        val none = FakeMe(installed = false)
        assertEquals(Why.NOT_INSTALLED, ((client(none).syncRun("all", null, "both", "sync")) as Run.Err).failure.why)
    }

    @Test fun `a transport that throws is a failure, never a crash`() {
        val boom = object : AccountIpc.Transport {
            override fun installed() = true
            override fun ask(op: String, query: Map<String, String>, body: String?): Reply = throw IllegalStateException("binder died")
        }
        assertTrue(AccountIpc.Client(boom, MemCache()).connectState(refresh = true) is Result.Err)
    }

    @Test fun `a numeric asOf is shown as a date`() {
        assertTrue(AccountIpc.stamp(1_765_965_600L).startsWith("2025-12-1"))
        assertEquals("2026-12-17", AccountIpc.stamp("2026-12-17"))
        assertEquals("", AccountIpc.stamp(null))
    }

    @Test fun `a sync report is shown as its lines`() {
        val lines = AccountIpc.reportLines(JSONObject("""{"reportId":"r","report":{"mode":"push","scope":"all","ok":true,"lines":["a","b"]}}"""))
        assertEquals(listOf("mode: push, scope: all, ok: true", "a", "b"), lines)
    }

    @Test fun `failure data class carries reason and code`() {
        val f = AccountIpc.errorOf(JSONObject("""{"error":"x","reason":"because"}"""))!!
        assertEquals(Failure(Why.CLOUD_ME_ERROR, "because", "x"), f)
        assertNull(AccountIpc.errorOf(JSONObject("""{"asOf":"now"}""")))
    }
}
