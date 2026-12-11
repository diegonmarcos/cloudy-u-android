package com.diegonmarcos.cloudme

import android.app.Application
import android.content.Context
import com.diegonmarcos.superapp.fleetendpoints.SignInContract
import com.diegonmarcos.superapp.profile.SessionLease
import com.diegonmarcos.superapp.profile.SignInMigration
import com.diegonmarcos.superapp.profile.SignInOwner
import com.diegonmarcos.superapp.profile.VaultMigration
import com.diegonmarcos.superapp.settings.AccountVault
import com.diegonmarcos.superapp.settings.ConfigsPrefs
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * #2091 phase 4: Cloud Me becomes the sign-in owner and NO SESSION IS LOST. The sessions (the identity each provider signed in as, the live Authelia
 * lease) move from Cloud Account to Cloud Me through the REAL export, take and verification code (the credentials themselves travel with
 * [VaultMigration], proven by VaultMigration2091Test). Planted defects (a dropped identity, a lease that was not really held, a logged value, a gate that
 * lets anybody take the export) each turn the guard red.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class SignInMigration2091Test {
    private lateinit var ctx: Context
    private val lines = ArrayList<String>()
    private var now = 1_000_000L
    private val cookie = "authelia_session=COOKIEVALUE0123456789abcdef"
    private val ids = mapOf("github" to "owner-gh-login", "google" to "owner@example.org", "cloudflare" to "owner@team.example", "authelia" to "owner")

    @Before fun setUp() {
        ctx = RuntimeEnvironment.getApplication()
        for (n in listOf("si_acct", "si_me")) ctx.getSharedPreferences(n, Context.MODE_PRIVATE).edit().clear().commit()
        SessionLease.clock = { now }; SessionLease.forget()
        lines.clear(); SignInMigration.log = { lines += it }; VaultMigration.log = { lines += it }
    }

    @After fun tearDown() {
        SessionLease.forget(); SessionLease.clock = { System.currentTimeMillis() }
        SignInMigration.log = { android.util.Log.i("SignInMigration", it) }; VaultMigration.log = { android.util.Log.i("VaultMigration", it) }
        ConfigsPrefs.factory = null
    }

    private fun payload(identities: Map<String, String> = ids, lease: SignInMigration.Lease? = SignInMigration.Lease(cookie, now + 40 * 60_000), salt: String = VaultMigration.newSalt()) =
        SignInMigration.export(identities, lease, salt)

    /** A destination store: plain map behind the two lambdas (what Cloud Me's prefs are behind them). */
    private class Store(val m: MutableMap<String, String> = HashMap()) {
        val read: (String) -> String = { m[it].orEmpty() }
        val write: (String, String) -> Unit = { k, v -> m[k] = v }
    }

    @Test fun noSessionIsLost() {
        val me = Store()
        val rep = SignInMigration.take(me.read, me.write, payload())
        assertTrue(rep.line, rep.ok)
        for ((f, v) in ids) assertEquals("$f carried", v, me.m[SignInMigration.key(f)])
        assertEquals(ids.size, rep.identities)
        assertEquals("carried", rep.lease)
        val held = SessionLease.snapshot()
        assertNotNull("the live Authelia lease is held after the take", held)
        assertEquals(cookie, held!!.first)
    }

    @Test fun theLeaseKeepsItsOwnExpiryAndADeadOneIsNotResurrected() {
        val expires = now + 40 * 60_000
        val me = Store()
        assertTrue(SignInMigration.take(me.read, me.write, payload(lease = SignInMigration.Lease(cookie, expires))).ok)
        assertEquals("never a fresh TTL: the portal's own expiry stands", expires, SessionLease.snapshot()!!.second)
        now = expires + 1
        assertNull("past its expiry the lease is gone, as it would have been in Cloud Account", SessionLease.snapshot())
        // a lease that expired while it was in flight is not adopted and is not a loss
        SessionLease.forget()
        val dead = payload(lease = SignInMigration.Lease(cookie, now - 1))
        val rep = SignInMigration.take(me.read, me.write, dead)
        assertTrue(rep.line, rep.ok); assertTrue(rep.lease, rep.lease.contains("expired"))
        assertNull(SessionLease.snapshot())
    }

    @Test fun aLongerLeaseCloudMeAlreadyHoldsIsKept() {
        SessionLease.remember("authelia_session=ALREADYHELD0123456789", ttlMs = 55 * 60_000)
        val me = Store()
        val rep = SignInMigration.take(me.read, me.write, payload(lease = SignInMigration.Lease(cookie, now + 10 * 60_000)))
        assertTrue(rep.line, rep.ok)
        assertEquals("authelia_session=ALREADYHELD0123456789", SessionLease.snapshot()!!.first)
    }

    @Test fun aDifferentIdentityCloudMeAlreadyHoldsIsKeptNotOverwritten() {
        val me = Store(hashMapOf(SignInMigration.key("github") to "newer-login-on-this-phone"))
        val rep = SignInMigration.take(me.read, me.write, payload())
        assertTrue(rep.line, rep.ok)
        assertEquals("newer-login-on-this-phone", me.m[SignInMigration.key("github")])
        assertEquals(listOf("github"), rep.kept)
        assertEquals(ids["google"], me.m[SignInMigration.key("google")])
    }

    @Test fun takingTwiceChangesNothing() {
        val me = Store(); val p = payload()
        assertTrue(SignInMigration.take(me.read, me.write, p).ok)
        val once = me.m.toMap() to SessionLease.snapshot()
        val again = SignInMigration.take(me.read, me.write, p)
        assertTrue(again.line, again.ok); assertEquals(ids.size, again.identical)
        assertEquals(once, me.m.toMap() to SessionLease.snapshot())
    }

    @Test fun noIdentityOrCookieIsLoggedOrReported() {
        val me = Store(); val p = payload()
        val rep = SignInMigration.take(me.read, me.write, p)
        val everything = lines + listOf(rep.toString(), rep.line)
        val values = ids.values.toList() + cookie
        assertEquals("a value in a log line or report", emptyList<String>(), VaultMigration.Audit.leaks(everything, values))
        assertTrue("the audit saw lines at all", lines.isNotEmpty())
    }

    // ── planted defects: each must turn the guard red ────────────────────

    @Test fun plantedDroppedIdentityInTheExportIsRefusedBeforeAnythingIsWritten() {
        val me = Store(); val p = payload(); p.getJSONObject("identities").remove("google")
        val rep = SignInMigration.take(me.read, me.write, p)
        assertFalse(rep.ok); assertTrue(rep.why, rep.why.contains("manifest"))
        assertTrue("nothing was written", me.m.isEmpty()); assertNull(SessionLease.snapshot())
    }

    @Test fun plantedDroppedIdentityInTheTakeIsCaught() {
        val me = Store()
        val rep = SignInMigration.take(me.read, { k, v -> if (k != SignInMigration.key("cloudflare")) me.write(k, v) }, payload())
        assertFalse("a take that dropped an identity must not verify", rep.ok)
        assertTrue(rep.missing.toString(), "cloudflare" in rep.missing)
    }

    @Test fun plantedLostLeaseIsCaught() {
        val me = Store()
        val rep = SignInMigration.take(me.read, me.write, payload(), SignInMigration.Adopt { _, _ -> true })   // says yes, holds nothing
        assertFalse("a lease that was not really held must not verify", rep.ok)
        assertTrue(rep.missing.toString(), "lease" in rep.missing)
        assertEquals("lost", rep.lease)
    }

    @Test fun plantedLeaseWithAFreshTtlIsCaughtByTheExpiryRule() {
        val soon = now + 60_000
        val extending = SignInMigration.Adopt { c, _ -> SessionLease.remember(c); true }   // grants a full TTL instead of the portal's expiry
        val a = Store(); val b = Store()
        SignInMigration.take(a.read, a.write, payload(lease = SignInMigration.Lease(cookie, soon)), extending)
        assertTrue("the planted adopt outlives the portal's expiry", SessionLease.snapshot()!!.second > soon)
        SessionLease.forget()
        SignInMigration.take(b.read, b.write, payload(lease = SignInMigration.Lease(cookie, soon)))
        assertEquals("the real adopt keeps the portal's expiry", soon, SessionLease.snapshot()!!.second)
    }

    @Test fun plantedLoggedValueIsCaughtByTheAudit() {
        SignInMigration.log("copy ${ids["github"]} and $cookie")
        assertTrue(VaultMigration.Audit.leaks(lines, ids.values.toList() + cookie).isNotEmpty())
    }

    // ── the gates of the export (Cloud Account's side) ───────────────────

    @Test fun onlyCloudMeWithTheGrantAndASaltTakesTheExport() {
        ConfigsPrefs.factory = { it.getSharedPreferences("si_acct", Context.MODE_PRIVATE) }
        val vault = AccountVault(ctx).also { it.connections() }
        val salt = VaultMigration.newSalt()
        assertFalse("a stranger", SignInMigration.serveExport(ctx, "com.example.stranger", salt).getBoolean("ok"))
        assertFalse("Cloud Me without the grant", SignInMigration.serveExport(ctx, VaultMigration.ME_PACKAGE, salt).getBoolean("ok"))
        vault.grants.grant(VaultMigration.ME_PACKAGE, VaultMigration.GRANT)
        assertFalse("no salt", SignInMigration.serveExport(ctx, VaultMigration.ME_PACKAGE, null).getBoolean("ok"))
        assertFalse("a short salt", SignInMigration.serveExport(ctx, VaultMigration.ME_PACKAGE, "abc").getBoolean("ok"))
        val ok = SignInMigration.serveExport(ctx, VaultMigration.ME_PACKAGE, salt)
        assertTrue(ok.getString("error"), ok.getBoolean("ok"))
        val payload = JSONObject(ok.getString(VaultMigration.KEY_PAYLOAD))
        assertEquals(salt, payload.getString("salt"))
    }

    // ── who is the owner ─────────────────────────────────────────────────

    @Test fun cloudMeIsTheOwnerAndCloudAccountTheDoor() {
        assertEquals("com.diegonmarcos.cloudme", ctx.packageName)
        assertTrue(SignInOwner.isOwner(ctx)); assertFalse(SignInOwner.isDoor(ctx)); assertTrue(SignInOwner.runsFlows(ctx))
        val i = SignInOwner.ownerIntent(SignInContract.OWNER_PAGE_SIGN_IN)
        assertEquals(SignInContract.OWNER_PACKAGE, i.component!!.packageName)
        assertEquals(SignInContract.OWNER_PAGE_SIGN_IN, i.getStringExtra(SignInContract.OPEN_EXTRA))
        // the owner answers its own state locally, whatever Cloud Account is
        ConfigsPrefs.factory = { it.getSharedPreferences("si_me", Context.MODE_PRIVATE) }
        assertFalse(SignInOwner.status(ctx, "github").signedIn)
        AccountVault(ctx).putConnection("forge.github.token", "ghp_ExampleToken1234567890ab")
        val s = SignInOwner.status(ctx, "github")
        assertTrue(s.line, s.signedIn); assertTrue(s.line, s.line.contains("Cloud Me"))
        assertFalse("no secret in the state", s.json().toString().contains("ghp_ExampleToken"))
    }
}
