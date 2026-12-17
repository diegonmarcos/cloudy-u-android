package com.diegonmarcos.cloudaccount

import android.app.Application
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import com.diegonmarcos.cloudaccount.autofill.AutofillStore
import com.diegonmarcos.superapp.autofill.AutofillSot
import com.diegonmarcos.superapp.fleetendpoints.AccountDoors
import com.diegonmarcos.superapp.profile.DoorMigration
import com.diegonmarcos.superapp.profile.VaultMigration
import com.diegonmarcos.superapp.profile.VaultOwnerRouting
import com.diegonmarcos.superapp.settings.AccountVault
import com.diegonmarcos.superapp.settings.ConfigsPrefs
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * #2159 the SuperApp's door takes what Cloud Account's door holds, once and without losing or logging anything: the REAL export, take and
 * verification code of [VaultMigration] between two stores (the old door's and the new door's), plus the autofill rows. A refused caller gets
 * nothing; a second run changes nothing; no secret value reaches a log line or the outcome.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class DoorMigration2159Test {
    private lateinit var ctx: Context
    private var store = "old"
    private val lines = ArrayList<String>()
    private val secrets = linkedMapOf(
        "fleet.bearer" to "tok-fleet-9f8e7d6c5b4a",
        "auth.authelia_token" to "authelia-secret-abcdef123456",
        "appcred.git_github_token" to "ghp_ExampleToken1234567890ab",
    )
    private val rows = """{"profiles":[{"_id":"1","label":"Spain-A","is_default":"1","given_name":"Ana"}],"addresses":[],"contacts":[],"rules":[],"snippets":[],"next_id":2}"""

    @Before fun setUp() {
        ctx = RuntimeEnvironment.getApplication()
        for (n in listOf("old", "new")) ctx.getSharedPreferences("door_$n", Context.MODE_PRIVATE).edit().clear().commit()
        ctx.getSharedPreferences("door_migration", Context.MODE_PRIVATE).edit().clear().commit()
        ctx.getSharedPreferences(AutofillStore.FILE, Context.MODE_PRIVATE).edit().clear().commit()
        ConfigsPrefs.factory = { it.getSharedPreferences("door_$store", Context.MODE_PRIVATE) }
        VaultOwnerRouting.clear(ctx)
        lines.clear(); DoorMigration.log = { lines += it }; VaultMigration.log = { lines += it }
        DoorMigration.autofillExport = { rows }
        val info = PackageInfo().apply { packageName = AccountDoors.OLD_PACKAGE; applicationInfo = ApplicationInfo().apply { packageName = AccountDoors.OLD_PACKAGE; enabled = true } }
        shadowOf(ctx.packageManager).installPackage(info)
    }

    @After fun tearDown() {
        ConfigsPrefs.factory = null
        VaultOwnerRouting.clear(ctx)
        DoorMigration.log = { android.util.Log.i("DoorMigration", it) }
        VaultMigration.log = { android.util.Log.i("VaultMigration", it) }
        DoorMigration.autofillExport = { c -> runCatching { c.contentResolver.call(android.net.Uri.parse("content://${AutofillSot.AUTHORITY}"), AutofillSot.METHOD_EXPORT, null, null)?.getString(AutofillSot.KEY_EXPORT_JSON) }.getOrNull() }
    }

    private fun <T> at(name: String, f: () -> T): T { val before = store; store = name; try { return f() } finally { store = before } }
    private fun vault(name: String): AccountVault = at(name) { AccountVault(ctx).also { it.connections() } }

    private fun seedOld(): AccountVault = vault("old").also { v ->
        secrets.forEach { (p, x) -> v.putConnection(p, x) }
        v.grants.grant("com.diegonmarcos.clouddrive", "cred.git.github_token")
        v.grants.grant("com.diegonmarcos.comms.mail", "cred.mail.password.*")
        v.grants.grant(AccountDoors.NEW_PACKAGE, VaultMigration.GRANT)
    }

    /** The old door's answer: the REAL serveExport, as the SuperApp's package. */
    private fun oldDoor(caller: String = AccountDoors.NEW_PACKAGE) = VaultMigration.Link { m, a ->
        if (m == VaultMigration.METHOD_EXPORT) at("old") { VaultMigration.serveExport(ctx, caller, a) } else null
    }

    @Test fun theVaultTheGrantsAndTheAutofillRowsMoveOver() {
        seedOld()
        val newVault = vault("new")
        val out = DoorMigration.run(ctx, oldDoor(), newVault)
        assertTrue(out, out.startsWith("done"))
        assertTrue(DoorMigration.done(ctx))
        for ((p, x) in secrets) assertEquals("$p moved", x, newVault.connection(p))
        val pairs = VaultMigration.grantPairs(newVault.localGrants())
        assertTrue(pairs.contains("com.diegonmarcos.clouddrive" to "cred.git.github_token"))
        assertTrue(pairs.contains("com.diegonmarcos.comms.mail" to "cred.mail.password.*"))
        assertEquals(1, AutofillStore(ctx).rows(AutofillSot.PATH_PROFILES).size)
        assertEquals("Spain-A", AutofillStore(ctx).rows(AutofillSot.PATH_PROFILES).first()[AutofillSot.LABEL])
    }

    @Test fun noSecretValueIsLoggedOrReturned() {
        seedOld()
        val out = DoorMigration.run(ctx, oldDoor(), vault("new"))
        val leaks = VaultMigration.Audit.leaks(lines + out, secrets.values)
        assertTrue("a secret reached a log line or the outcome: $leaks", leaks.isEmpty())
    }

    @Test fun aSecondRunChangesNothingAndANewerValueOfTheNewDoorIsKept() {
        seedOld()
        val newVault = vault("new")
        DoorMigration.run(ctx, oldDoor(), newVault)
        newVault.putConnection("fleet.bearer", "typed-in-the-new-door-123456")
        DoorMigration.run(ctx, oldDoor(), newVault)
        assertEquals("typed-in-the-new-door-123456", newVault.connection("fleet.bearer"))
        assertEquals(secrets["auth.authelia_token"], newVault.connection("auth.authelia_token"))
        assertEquals(1, AutofillStore(ctx).rows(AutofillSot.PATH_PROFILES).size)
    }

    @Test fun anotherCallerIsRefusedTheExport() {
        seedOld()
        val out = DoorMigration.run(ctx, oldDoor("com.evil.app"), vault("new"))
        assertFalse(out, out.startsWith("done"))
        assertFalse(DoorMigration.done(ctx))
        assertEquals(null, vault("new").connection("fleet.bearer"))
    }

    @Test fun anOldDoorThatDoesNotAnswerLeavesItUndoneForTheNextStart() {
        seedOld()
        val out = DoorMigration.run(ctx, VaultMigration.Link { _, _ -> null }, vault("new"))
        assertTrue(out, out.contains("did not answer"))
        assertFalse(DoorMigration.done(ctx))
    }

    @Test fun onlyTheSuperAppHostsTheNewDoors() {
        assertFalse(DoorMigration.hostsNewDoors(ctx))
        assertEquals("not the door host", DoorMigration.ensure(ctx))
    }
}
