package com.diegonmarcos.cloudme

import android.app.Application
import com.diegonmarcos.superapp.profile.SyncEngine
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** #2153 the profile.* IPC contract (PROFILE-IPC.md): route names, the JSON shape of each answer, the error shape, the scope a sync.run query means. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ProfileIpcContractTest {
    private val ran = ArrayList<String>()
    private val report = SyncReports.build("dryRun", "every app", listOf("dry run"), emptyList(), emptyList(), SyncEngine.Plan(emptyList(), emptyList(), emptyList()), true, "2026-12-17T10:00:00Z")
    private val fake = object : ProfileIpc.Backend {
        override fun connect(refresh: Boolean) = Triple("2026-12-17T10:00:00Z",
            JSONArray().put(JSONObject().put("provider", "github").put("id", "me").put("label", "me via GitHub").put("provedBy", "GitHub").put("evidence", "GitHub listed 3 repos for me")),
            JSONArray().put(JSONObject().put("provider", "github").put("kind", "forge").put("status", "connected").put("reason", "3 repos listed").put("ids", JSONArray().put("me")).put("actions", JSONArray().put("Re-check").put("Add account"))))
        override fun rescan(provider: String): Pair<String, JSONObject>? = if (provider == "github") "2026-12-17T10:01:00Z" to JSONObject().put("provider", "github").put("status", "connected") else null
        override fun actionsOf(provider: String): List<String>? = if (provider == "github") listOf("Re-check", "Add account") else null
        override fun signInPage(provider: String) = "page:me-profile/connect-signin-way"
        override fun syncState(): JSONObject = SyncReports.stateJson(emptyList(), null, "2026-12-17T10:00:00Z")
        override fun syncRun(scope: SyncRun.Scope, mode: String): SyncReports.Report { ran += mode + "|" + scope; return report }
    }
    private fun call(op: String, vararg q: Pair<String, String>) = ProfileIpc.handle(op, q.toMap(), fake)

    @Test fun `the four routes are the ones the contract names`() {
        assertEquals("profile", ProfileIpc.GROUP)
        assertEquals(listOf("connect.state", "connect.run", "sync.state", "sync.run"), ProfileIpc.OPS.map { it.first })
        val doc = java.io.File("src/main/java/com/diegonmarcos/cloudme/PROFILE-IPC.md").takeIf { it.exists() }?.readText().orEmpty()
        if (doc.isNotEmpty()) for (r in listOf("profile.connect.state", "profile.connect.run", "profile.sync.state", "profile.sync.run")) assertTrue(r, doc.contains(r))
    }

    @Test fun `connect state has asOf identities and providers in the contract shape`() {
        val o = call("connect.state")
        assertEquals(setOf("asOf", "identities", "providers"), o.keys().asSequence().toSet())
        assertEquals(setOf("provider", "id", "label", "provedBy", "evidence"), o.getJSONArray("identities").getJSONObject(0).keys().asSequence().toSet())
        assertEquals(setOf("provider", "kind", "status", "reason", "ids", "actions"), o.getJSONArray("providers").getJSONObject(0).keys().asSequence().toSet())
    }

    @Test fun `connect run rescans, asks for the screen on a sign-in and refuses what is not offered`() {
        assertEquals("connected", call("connect.run", "provider" to "github", "action" to "Re-check").getJSONObject("provider").getString("status"))
        val ui = call("connect.run", "provider" to "github", "action" to "Add account")
        assertTrue(ui.getBoolean("needsUi")); assertEquals("shortcut_action", ui.getJSONObject("intent").getString("extra")); assertTrue(ui.getJSONObject("intent").getString("value").startsWith("page:me-profile/"))
        assertEquals("not_offered", call("connect.run", "provider" to "github", "action" to "Sign in").getString("error"))
        assertEquals("unknown_provider", call("connect.run", "provider" to "nope", "action" to "Scan").getString("error"))
        assertEquals("bad_request", call("connect.run", "provider" to "github", "action" to "Explode").getString("error"))
    }

    @Test fun `sync state has asOf apps and lastReport, run answers a report id and the report`() {
        assertEquals(setOf("asOf", "apps", "lastReport"), call("sync.state").keys().asSequence().toSet())
        val r = call("sync.run", "scope" to "app", "app" to "cloud-mail", "kind" to "secrets", "mode" to "dryRun")
        assertEquals(report.id, r.getString("reportId"))
        assertEquals(setOf("id", "mode", "scope", "at", "ok", "lines", "apps"), r.getJSONObject("report").keys().asSequence().toSet())
        assertEquals(1, ran.size)
    }

    @Test fun `sync run queries mean what the contract says and bad ones are errors`() {
        val (all, _) = ProfileIpc.parseRun(mapOf())!!
        assertTrue(all.push && all.pull && all.lanes == null && all.app == null)
        val (back, _) = ProfileIpc.parseRun(mapOf("mode" to "push"))!!       // Push changes back: device to repo only
        assertFalse(back.push); assertTrue(back.pull)
        val (pullOnly, _) = ProfileIpc.parseRun(mapOf("mode" to "pull", "kind" to "configs"))!!   // Pull only: repo to the apps
        assertTrue(pullOnly.push); assertFalse(pullOnly.pull); assertEquals(setOf(SyncEngine.Lane.CONFIGS), pullOnly.lanes)
        assertEquals("cloud-mail", ProfileIpc.parseRun(mapOf("scope" to "app", "app" to "cloud-mail"))!!.first.app)
        assertTrue(ProfileIpc.parseRun(mapOf("scope" to "app")) == null)
        assertEquals("bad_request", call("sync.run", "mode" to "explode").getString("error"))
        assertEquals("bad_request", call("sync.run", "scope" to "galaxy").getString("error"))
    }

    @Test fun `an unknown op and a failing backend answer error and reason, never an exception`() {
        val u = call("nope"); assertEquals("unknown_op", u.getString("error")); assertTrue(u.getString("reason").contains("connect.state"))
        val broken = object : ProfileIpc.Backend by fake { override fun syncState(): JSONObject = throw IllegalStateException("boom") }
        val e = ProfileIpc.handle("sync.state", emptyMap(), broken)
        assertEquals("failed", e.getString("error")); assertEquals("boom", e.getString("reason"))
    }
}
