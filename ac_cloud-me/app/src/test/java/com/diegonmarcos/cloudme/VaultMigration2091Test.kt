package com.diegonmarcos.cloudme

import android.app.Application
import android.content.Context
import com.diegonmarcos.superapp.fleetendpoints.AppCredentialsContract
import com.diegonmarcos.superapp.profile.AppCredentialsStore
import com.diegonmarcos.superapp.profile.VaultMigration
import com.diegonmarcos.superapp.profile.VaultOwnerRouting
import com.diegonmarcos.superapp.settings.AccountVault
import com.diegonmarcos.superapp.settings.ConfigsPrefs
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * #2091 P3 step 2: Cloud Me becomes the owner of the credential stores. The migration is run end to end between two stores (Cloud Account's and Cloud
 * Me's, two prefs files), through the REAL export, take, confirmation and read-through code: no credential is lost, no value is logged, every grant
 * is preserved, and the PLANTED DEFECTS (a dropped entry, a logged value, a lost grant, a store that changed meanwhile) each turn the guard red.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class VaultMigration2091Test {
    private lateinit var ctx: Context
    private var store = "acct"
    private val lines = ArrayList<String>()
    private val drive = "com.diegonmarcos.clouddrive"
    private val mail = "com.diegonmarcos.comms.mail"

    private val secrets = linkedMapOf(
        "fleet.bearer" to "tok-fleet-9f8e7d6c5b4a",
        "auth.authelia_token" to "authelia-secret-abcdef123456",
        "appcred.git_github_token" to "ghp_ExampleToken1234567890ab",
        "appcred.git_deploy_key" to "deploy-key-body-0123456789abcdef",
        "appcred.mail_password_work" to "mailpass-xyz123456",
        "appcred.wifi_psk_home" to "wifi-psk-1234567890",
        "mesh.relay_key" to "relay-key-abcdefghij",
    )

    @Before fun setUp() {
        ctx = RuntimeEnvironment.getApplication()
        for (n in listOf("acct", "me")) ctx.getSharedPreferences("vt_$n", Context.MODE_PRIVATE).edit().clear().commit()
        ConfigsPrefs.factory = { it.getSharedPreferences("vt_$store", Context.MODE_PRIVATE) }
        VaultOwnerRouting.clear(ctx)
        lines.clear(); VaultMigration.log = { lines += it }
    }

    @After fun tearDown() {
        ConfigsPrefs.factory = null
        VaultOwnerRouting.clear(ctx)
        VaultOwnerRouting.readerPackage = com.diegonmarcos.superapp.profile.AccountData.PKG
        VaultOwnerRouting.remoteFactory = { VaultOwnerRouting.RemoteVault(it) }
        VaultMigration.log = { android.util.Log.i("VaultMigration", it) }
    }

    private fun <T> at(name: String, f: () -> T): T { val before = store; store = name; try { return f() } finally { store = before } }
    /** A vault bound to [name]'s prefs file (the file is chosen the first time the vault touches it, so touch it now). */
    private fun vault(name: String): AccountVault = at(name) { AccountVault(ctx).also { it.connections() } }

    private fun seedAccount(): AccountVault = vault("acct").also { v ->
        secrets.forEach { (p, x) -> v.putConnection(p, x) }
        v.putConnection("wg.if_listen_port", 51820)
        v.grants.grant(drive, "cred.git.github_token"); v.grants.grant(drive, "cred.git.repo.*"); v.grants.grant(mail, "cred.mail.password.*")
        v.grants.grant("com.diegonmarcos.superapp", "fleet.bearer"); v.grants.grant(VaultMigration.ME_PACKAGE, VaultMigration.GRANT)
        v.adoptSeeded(26)
    }

    private fun payload(acct: AccountVault, salt: String = VaultMigration.newSalt()) =
        VaultMigration.export(acct.localConnections(), acct.localGrants(), acct.seededVersion(), salt)

    private fun pairs(v: AccountVault) = VaultMigration.grantPairs(v.localGrants())

    @Test fun noCredentialIsLostAndTypesSurvive() {
        val acct = seedAccount(); val me = vault("me")
        val rep = VaultMigration.take(me, payload(acct))
        assertTrue(rep.line, rep.ok)
        for ((p, v) in secrets) assertEquals("$p carried", v, me.connection(p))
        assertEquals("an int stays an int", 51820, me.connection("wg.if_listen_port"))
        assertEquals(VaultMigration.leaves(acct.localConnections()), VaultMigration.leaves(me.localConnections()))
        assertEquals(secrets.size + 1, rep.counts!!.credentials)
        assertTrue(rep.missing.isEmpty() && rep.mismatched.isEmpty())
    }

    @Test fun everyGrantIsPreservedAndTheGranteesAreUnchanged() {
        val acct = seedAccount(); val me = vault("me")
        me.grants.grant("com.example.mine", "own.key")   // a grant Cloud Me already held stays too
        val rep = VaultMigration.take(me, payload(acct))
        assertTrue(rep.line, rep.ok)
        for ((pkg, key) in pairs(acct)) assertTrue("$pkg $key", me.grants.allow(pkg, key))
        assertTrue(me.grants.allow("com.example.mine", "own.key"))
        assertEquals(acct.grants.all().keys + "com.example.mine", me.grants.all().keys)
        assertEquals("the seed version is adopted: a revoked default is never seeded back", 26, me.seededVersion())
        // the grantee still reads its credential with ITS package, through the same store logic
        val b = AppCredentialsStore.read(ctx, drive, "git.github_token", me)
        assertTrue(b.getBoolean(AppCredentialsContract.KEY_OK)); assertEquals(secrets["appcred.git_github_token"], b.getString(AppCredentialsContract.KEY_VALUE))
        assertFalse(AppCredentialsStore.read(ctx, "com.example.stranger", "git.github_token", me).getBoolean(AppCredentialsContract.KEY_OK))
    }

    @Test fun aDifferentValueCloudMeAlreadyHoldsIsKeptNotOverwritten() {
        val acct = seedAccount(); val me = vault("me")
        me.putConnection("fleet.bearer", "local-newer-value-111111")
        val rep = VaultMigration.take(me, payload(acct))
        assertTrue(rep.line, rep.ok)
        assertEquals("local-newer-value-111111", me.connection("fleet.bearer"))
        assertEquals(listOf("fleet.bearer"), rep.kept)
        assertEquals(secrets["auth.authelia_token"], me.connection("auth.authelia_token"))
    }

    @Test fun takingTwiceChangesNothing() {
        val acct = seedAccount(); val me = vault("me")
        val p = payload(acct)
        assertTrue(VaultMigration.take(me, p).ok)
        val once = me.localConnections().toString() to me.localGrants().toString()
        val again = VaultMigration.take(me, p)
        assertTrue(again.line, again.ok)
        assertEquals(once, me.localConnections().toString() to me.localGrants().toString())
    }

    @Test fun noValueIsLoggedOrReported() {
        val acct = seedAccount(); val me = vault("me")
        val rep = VaultMigration.take(me, payload(acct))
        val link = VaultMigration.Link { m, a -> at("acct") { when (m) {
            VaultMigration.METHOD_EXPORT -> VaultMigration.serveExport(ctx, VaultMigration.ME_PACKAGE, a)
            else -> VaultMigration.serveHandover(ctx, VaultMigration.ME_PACKAGE, a) } } }
        val out = VaultMigration.run(ctx, link, me)
        val everything = lines + listOf(rep.toString(), rep.line, out, VaultMigration.state(ctx).toString())
        assertEquals("a value in a log line or report", emptyList<String>(), VaultMigration.Audit.leaks(everything, VaultMigration.Audit.valuesOf(acct.localConnections())))
        assertTrue("the audit saw lines at all", lines.isNotEmpty())
    }

    // ── planted defects: each must turn the guard red ────────────────────

    @Test fun plantedDroppedEntryInTheMergeIsCaught() {
        val acct = seedAccount(); val me = vault("me")
        val dropping = VaultMigration.Merge { d, s, k, p -> VaultMigration.DEEP.merge(d, JSONObject(s.toString()).also { it.remove("fleet") }, k, p) }
        val rep = VaultMigration.take(me, payload(acct), dropping)
        assertFalse("a merge that dropped fleet.bearer must not verify", rep.ok)
        assertTrue(rep.missing.toString(), "fleet.bearer" in rep.missing)
    }

    @Test fun plantedDroppedEntryInTheExportIsRefusedBeforeAnythingIsWritten() {
        val acct = seedAccount(); val me = vault("me")
        val p = payload(acct); p.getJSONObject("connections").getJSONObject("appcred").remove("git_github_token")
        val rep = VaultMigration.take(me, p)
        assertFalse(rep.ok)
        assertTrue(rep.why, rep.why.contains("manifest"))
        assertEquals("nothing was written", 0, VaultMigration.leaves(me.localConnections()).size)
    }

    @Test fun plantedLostGrantIsCaught() {
        val acct = seedAccount(); val me = vault("me")
        val rep = VaultMigration.take(me, payload(acct), grantsMerge = { dest, _ -> dest })
        assertFalse("a take that lost the grants must not verify", rep.ok)
        assertTrue(rep.missing.toString(), rep.missing.any { it.startsWith("grant $drive") })
    }

    @Test fun plantedLoggedValueIsCaughtByTheAudit() {
        val acct = seedAccount(); val me = vault("me")
        val leaky = VaultMigration.Merge { d, s, k, p ->
            VaultMigration.leaves(s).forEach { (path, c) -> VaultMigration.log("copy $path = ${c.drop(2)}") }
            VaultMigration.DEEP.merge(d, s, k, p)
        }
        VaultMigration.take(me, payload(acct), leaky)
        val leaks = VaultMigration.Audit.leaks(lines, VaultMigration.Audit.valuesOf(acct.localConnections()))
        assertTrue("the audit must see the planted leak", leaks.isNotEmpty())
    }

    @Test fun plantedStoreChangedMeanwhileIsNotConfirmed() {
        val acct = seedAccount()
        val salt = VaultMigration.newSalt()
        val d = VaultMigration.digest(VaultMigration.manifest(acct.localConnections(), acct.localGrants(), salt))
        assertTrue(VaultMigration.confirms(acct.localConnections(), acct.localGrants(), salt, d))
        acct.putConnection("fleet.bearer", "typed-after-the-export-777")
        assertFalse(VaultMigration.confirms(acct.localConnections(), acct.localGrants(), salt, d))
        acct.grants.revoke(drive, "cred.git.repo.*")
        assertFalse(VaultMigration.confirms(acct.localConnections(), acct.localGrants(), salt.replace(salt.first(), 'x'), d))
    }

    // ── end to end: the pass, the hand-over and the read-through ─────────

    private fun link() = VaultMigration.Link { m, a -> at("acct") { when (m) {
        VaultMigration.METHOD_EXPORT -> VaultMigration.serveExport(ctx, VaultMigration.ME_PACKAGE, a)
        else -> VaultMigration.serveHandover(ctx, VaultMigration.ME_PACKAGE, a) } } }

    private fun fakeRemote(reachable: () -> Boolean = { true }) = { _: Context ->
        object : VaultOwnerRouting.Remote {
            override fun read(what: String): String? = if (!reachable()) null else at("me") { ConfigsPrefs(ctx).let { if (what == VaultOwnerRouting.WHAT_JSON) it.localJson else it.localText(ConfigsPrefs.K_GRANTS) } }
            override fun write(what: String, value: String): Boolean = if (!reachable()) false else at("me") {
                ConfigsPrefs(ctx).let { if (what == VaultOwnerRouting.WHAT_JSON) it.putLocalJson(value) else it.putLocalText(ConfigsPrefs.K_GRANTS, value) }; true }
        }
    }

    @Test fun theWholePassHandsTheStoresOverAndAccountReadsThrough() {
        VaultOwnerRouting.readerPackage = ctx.packageName
        VaultOwnerRouting.remoteFactory = fakeRemote()
        val acct = seedAccount(); val me = vault("me")
        assertFalse(VaultOwnerRouting.handedOver(ctx))
        val out = VaultMigration.run(ctx, link(), me)
        assertTrue(out, out.startsWith("done:"))
        assertTrue(VaultMigration.state(ctx).done)
        assertTrue("Cloud Account now reads through", VaultOwnerRouting.handedOver(ctx))
        // Cloud Me holds everything
        for ((p, v) in secrets) assertEquals(v, me.connection(p))
        // a rotation in Cloud Me is what Cloud Account answers now
        me.putConnection("fleet.bearer", "rotated-in-me-0123456789")
        assertEquals("rotated-in-me-0123456789", at("acct") { AccountVault(ctx).connection("fleet.bearer") })
        // the grantee keeps its package and its grant: it still asks Cloud Account, which answers from Cloud Me's store
        val b = at("acct") { AppCredentialsStore.read(ctx, drive, "git.github_token") }
        assertTrue(b.getBoolean(AppCredentialsContract.KEY_OK)); assertEquals(secrets["appcred.git_github_token"], b.getString(AppCredentialsContract.KEY_VALUE))
        // a revoke in Cloud Me takes effect for Cloud Account's answers at once
        me.grants.revoke(drive)
        assertFalse(at("acct") { AppCredentialsStore.read(ctx, drive, "git.github_token").getBoolean(AppCredentialsContract.KEY_OK) })
        // a write made through Cloud Account lands in Cloud Me
        at("acct") { AccountVault(ctx).putConnection("cred.tasks.caldav_password", "caldav-pass-written-via-account") }
        assertEquals("caldav-pass-written-via-account", me.connection("cred.tasks.caldav_password"))
        // and Cloud Account's own copy was kept, not erased
        assertEquals(secrets["auth.authelia_token"], acct.localConnections().getJSONObject("auth").getString("authelia_token"))
    }

    @Test fun anUnreachableCloudMeFallsBackToTheKeptCopy() {
        VaultOwnerRouting.readerPackage = ctx.packageName
        var up = true
        VaultOwnerRouting.remoteFactory = fakeRemote { up }
        seedAccount(); val me = vault("me")
        assertTrue(VaultMigration.run(ctx, link(), me).startsWith("done:"))
        up = false
        assertEquals(secrets["fleet.bearer"], at("acct") { AccountVault(ctx).connection("fleet.bearer") })
        assertTrue(at("acct") { AccountVault(ctx).grants.allow(drive, "cred.git.github_token") })
    }

    @Test fun anAccountThatRefusesTheExportLeavesEverythingAlone() {
        seedAccount().grants.revoke(VaultMigration.ME_PACKAGE, VaultMigration.GRANT)
        val me = vault("me")
        val out = VaultMigration.run(ctx, link(), me)
        assertTrue(out, out.contains("refused"))
        assertFalse(VaultMigration.state(ctx).done)
        assertEquals(0, VaultMigration.leaves(me.localConnections()).size)
        assertFalse(VaultOwnerRouting.handedOver(ctx))
    }
}
