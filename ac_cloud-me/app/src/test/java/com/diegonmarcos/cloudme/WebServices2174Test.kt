package com.diegonmarcos.cloudme

import android.app.Application
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.diegonmarcos.cloudme.WebServices.Cookie
import com.diegonmarcos.cloudme.WebServices.Row
import com.diegonmarcos.cloudme.WebServices.State
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog
import java.io.File

/**
 * #2174 Connect > Web Services: Active / Expired by expiry (a session cookie has none), expired and gone rows kept, an unreadable store as a row with its reason, the table
 * after Providers with every earlier Connect field still there, and THE RULE: no cookie or token value in a row, a log or the ledger (the sentinel test; the mutants that
 * must turn it red are planted by test/test-web-services-2174.sh).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class WebServices2174Test {
    private val now = 1_800_000_000_000L
    private val day = 86_400_000L
    private fun ck(host: String, name: String, exp: Long, persistent: Boolean = true, created: Long = now - 30 * day, last: Long = now - day) = Cookie(host, name, created, last, exp, persistent)
    private fun main(name: String) = File("src/main/java/com/diegonmarcos/cloudme/$name").readText()

    // ── Active / Expired ─────────────────────────────────────────────────

    @Test fun `a future expiry is Active, a past one Expired, no expiry (a session cookie) Active`() {
        assertEquals(State.ACTIVE, WebServices.classify(now + day, now))
        assertEquals(State.EXPIRED, WebServices.classify(now - day, now))
        assertEquals(State.EXPIRED, WebServices.classify(now, now))
        assertEquals(State.ACTIVE, WebServices.classify(null, now))
        val rows = WebServices.fromCookies("Cloud Browser", listOf(
            ck(".github.com", "user_session", now + 10 * day), ck(".old.example", "sessionid", now - 5 * day),
            ck("sso.example", "sid", 0L, persistent = false), ck("shop.example", "auth_token", 0L, persistent = true)), now)
        val by = rows.associateBy { it.domain }
        assertEquals(State.ACTIVE, by.getValue("github.com").state)
        assertEquals(State.EXPIRED, by.getValue("old.example").state)
        assertEquals(State.ACTIVE, by.getValue("sso.example").state); assertEquals(null, by.getValue("sso.example").expiry)
        assertEquals("a persistent cookie with no expiry date is a session one", State.ACTIVE, by.getValue("shop.example").state)
    }

    @Test fun `one row per site and kind, first seen is the oldest and last used the newest, preferences are not sign-ins`() {
        val rows = WebServices.fromCookies("Cloud Browser", listOf(
            ck(".a.example", "session", now + day, created = now - 9 * day, last = now - 3 * day), ck("a.example", "SESSID", now + 2 * day, created = now - 5 * day, last = now - day),
            ck("a.example", "theme", now + day), ck("a.example", "refresh_token", now + day), ck("a.example", "oauth_state", now - day)), now)
        assertEquals(setOf(WebServices.SESSION_COOKIE, WebServices.REFRESH, WebServices.OAUTH), rows.map { it.kind }.toSet())
        val s = rows.first { it.kind == WebServices.SESSION_COOKIE }
        assertEquals(now - 9 * day, s.firstSeen); assertEquals(now - day, s.lastUsed); assertEquals(now + 2 * day, s.expiry)
        assertEquals(State.EXPIRED, rows.first { it.kind == WebServices.OAUTH }.state)
        assertEquals(3, rows.size)
    }

    @Test fun `fleet OAuth grants and accounts are rows with the same classification`() {
        val g = WebServices.fromGrants("Fleet OAuth grants", listOf(WebServices.Grant("Google", false, now - day), WebServices.Grant("Google", true, null), WebServices.Grant("Spotify", false, now + day)), now)
        assertEquals(State.EXPIRED, g.first { it.domain == "Google" && it.kind == WebServices.OAUTH }.state)
        assertEquals(State.ACTIVE, g.first { it.domain == "Google" && it.kind == WebServices.REFRESH }.state)
        assertEquals(State.ACTIVE, g.first { it.domain == "Spotify" }.state)
        assertEquals(State.ACTIVE, WebServices.fromAccounts("Android accounts", listOf("com.google" to "me@example.org")).single().state)
    }

    // ── nothing is dropped ───────────────────────────────────────────────

    @Test fun `a sign-in the browser purged stays as Expired, an unreadable store leaves its earlier rows, nothing is dropped`() {
        val first = WebServices.merge(emptyList(), WebServices.fromCookies("Cloud Browser", listOf(ck(".a.example", "sid", now + day), ck(".b.example", "sid", now - day)), now), setOf("Cloud Browser"), now)
        assertEquals(setOf("a.example", "b.example"), first.map { it.domain }.toSet())
        val later = now + 3 * day
        val gone = WebServices.merge(first, listOf(WebServices.none("Cloud Browser", WebServices.STORE, "empty")), setOf("Cloud Browser"), later)
        assertEquals(2, gone.count { it.state == State.EXPIRED }); assertTrue(gone.any { it.note == "no longer in the store" })
        val blind = WebServices.merge(first, listOf(WebServices.unreadable("Cloud Browser", "—", WebServices.STORE, "door refused")), emptySet(), now)
        assertEquals(State.ACTIVE, blind.first { it.domain == "a.example" }.state)
        assertEquals(State.EXPIRED, blind.first { it.domain == "b.example" }.state)
        assertTrue(blind.any { it.state == State.UNREADABLE && it.note == "door refused" })
        val seenAgain = WebServices.merge(first, WebServices.fromCookies("Cloud Browser", listOf(ck(".a.example", "sid", now + 9 * day, created = now - 2 * day)), later), setOf("Cloud Browser"), later)
        assertEquals("first seen is the earliest ever", first.first { it.domain == "a.example" }.firstSeen, seenAgain.first { it.domain == "a.example" }.firstSeen)
        assertEquals(WebServices.decode(WebServices.encode(first)), first)
    }

    // ── the unreadable-source row ────────────────────────────────────────

    @Test fun `every other browser is a row with its exact reason, installed or not, never a status proxy`() {
        assertEquals(listOf("Chrome", "Samsung Internet", "Firefox", "Brave", "Edge"), WebServices.BROWSERS.map { it.label })
        for (b in WebServices.BROWSERS) {
            val no = WebServices.browserRow(b, null); val yes = WebServices.browserRow(b, WebServices.Install("1.2", false))
            assertEquals(State.UNREADABLE, no.state); assertEquals(State.UNREADABLE, yes.state)
            assertTrue(no.note, no.note.contains("is not installed") && no.note.contains(b.pkg))
            assertTrue(yes.note, yes.note.contains("/data/data/${b.pkg}") && yes.note.contains("uid 2000") && yes.note.contains("run-as only opens debuggable builds"))
            assertTrue(WebServices.browserRow(b, WebServices.Install("1.2", true)).note.contains("no run-as rule"))
            assertEquals(b.label, yes.source); assertTrue(WebServices.line(yes).contains(yes.note))
        }
        assertTrue(WebServices.PASSKEY_REASON.contains("no list call"))
    }

    // ── the table: after Providers, every earlier field kept ─────────────

    @Test fun `Web Services is drawn right after Providers with the same dense blocks and no chip or tab row`() {
        val t = main("ProfileTabs.kt")
        val prov = t.indexOf("\"me:connect:providers\""); val web = t.indexOf("WebServicesTable(tick)")
        assertTrue(prov in 0 until web)
        assertFalse("nothing sits between the two tables", t.substring(prov, web).substringAfter("DenseRow(pr.label").contains("DenseGroup("))
        val table = main("WebServicesTable.kt")
        assertTrue(table.contains("DenseHeader(") && table.contains("DenseRow(") && table.contains("onToggle"))
        assertFalse(Regex("NavBarTopSecondRow|PageTabs|TabRow|FilterChip|FlowRow|AssistChip|KitChip").containsMatchIn(table + t))
    }

    @Test fun `Providers and every earlier Connect field stay`() {
        val t = main("ProfileTabs.kt")
        for (k in listOf("IdentityCard(card, onFix = { tick++ }, fixLabel = \"Scan\")", "KitAction(\"Scan\", \"me:connect:scan\")", "DetailMenus(details, \"connect\", open)", "DenseGroup(\"IDs by provider\", \"me:connect:ids\")",
            "DenseGroup(\"Providers · connect one or more\", \"me:connect:providers\")", "\"me:connect:provider:\" + pr.id", "\"Sign in\", \"Add account\" ->"))
            assertTrue("Connect lost: $k", t.contains(k))
        val decl = JSONObject(File("../data/ui/me-profile/connect.json").readText().let { org.json.JSONArray(it).getJSONObject(0).toString() })
        val ps = decl.getJSONArray("providers")
        assertEquals(listOf("cloud-drive", "external-drive", "cloudflare", "cloud-authelia", "github", "gitea", "google"), (0 until ps.length()).map { ps.getJSONObject(it).getString("id") })
        assertEquals("Providers", decl.getString("title"))
    }

    // ── THE RULE: no value, ever ─────────────────────────────────────────

    @Test fun `no row and no cookie holds a value field and the only statement names no value column`() {
        // the fields are exactly the metadata: a value field of any name added to either class turns this red
        assertEquals(setOf("source", "domain", "kind", "firstSeen", "lastUsed", "expiry", "state", "note"), Row::class.java.declaredFields.filterNot { it.isSynthetic || it.name.startsWith("\$") }.map { it.name }.toSet())
        assertEquals(setOf("host", "name", "created", "lastUsed", "expires", "persistent"), Cookie::class.java.declaredFields.filterNot { it.isSynthetic || it.name.startsWith("\$") }.map { it.name }.toSet())
        assertFalse(WebServices.SQL.lowercase().contains("value")); assertFalse(WebServices.SQL.contains("*"))
        for (f in listOf("WebServices.kt", "WebServicesScan.kt", "WebServicesTable.kt")) {
            val src = main(f).lines().filterNot { it.trim().startsWith("*") || it.trim().startsWith("/**") || it.trim().startsWith("//") }.joinToString("\n")
            assertFalse("$f reads a value or logs", Regex("encrypted_value|getBlob|getAuthToken|peekAuthToken|getPassword|getUserData|android\\.util\\.Log|Log\\.|println|Timber|CookieManager.*getCookie").containsMatchIn(src))
        }
    }

    @Test fun `a cookie file full of secrets yields rows, a log and a ledger without one of them`() {
        val ctx = ApplicationProvider.getApplicationContext<Application>()
        val secret = "SENTINEL-COOKIE-VALUE-7f3a9"; val blob = "SENTINEL-ENCRYPTED-9c1d"
        val file = File(ctx.dataDir, "app_webview/Default/Cookies").apply { parentFile!!.mkdirs(); delete() }
        val us = { ms: Long -> (ms + 11_644_473_600_000L) * 1000L }
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            db.execSQL("CREATE TABLE cookies (host_key TEXT, name TEXT, value TEXT, encrypted_value BLOB, creation_utc INTEGER, last_access_utc INTEGER, expires_utc INTEGER, is_persistent INTEGER)")
            fun put(h: String, n: String, exp: Long, p: Int) = db.execSQL("INSERT INTO cookies VALUES (?,?,?,?,?,?,?,?)", arrayOf<Any>(h, n, secret, blob.toByteArray(), us(now - 9 * day), us(now - day), if (exp == 0L) 0L else us(exp), p))
            put(".live.example", "session_id", now + 20 * day, 1); put(".dead.example", "auth_token", now - 20 * day, 1); put("tmp.example", "sid", 0L, 0)
        }
        ShadowLog.clear()
        val rows = WebServicesScan.scan(ctx, now)
        val own = rows.filter { it.source == WebServicesScan.OWN }
        assertEquals(setOf("live.example", "dead.example", "tmp.example"), own.map { it.domain }.toSet())
        assertEquals(State.EXPIRED, own.first { it.domain == "dead.example" }.state)
        assertEquals(State.ACTIVE, own.first { it.domain == "tmp.example" }.state)
        assertNotNull(own.first { it.domain == "live.example" }.firstSeen)
        val everything = rows.joinToString("\n") { it.toString() + WebServices.line(it) } + WebServices.encode(rows) +
            ctx.getSharedPreferences("web_services_ledger", 0).all.toString() + ShadowLog.getLogs().joinToString("\n") { it.msg.orEmpty() } +
            File(ctx.dataDir, "shared_prefs").walkTopDown().filter { it.isFile && it.name.startsWith("web_services") }.joinToString { it.readText() }
        assertFalse(everything.contains(secret)); assertFalse(everything.contains(blob))
        assertEquals("the browsers and the passkey row are rows too", 5, rows.count { it.state == State.UNREADABLE && it.source in WebServices.BROWSERS.map { b -> b.label } })
        assertTrue(rows.any { it.source == WebServicesScan.PASSKEY_SRC && it.state == State.UNREADABLE })
    }
}
