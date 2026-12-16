package com.diegonmarcos.cloudaccount

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.diegonmarcos.superapp.fleetendpoints.AppCredentialsContract
import com.diegonmarcos.superapp.fleetendpoints.AppProfileContract
import com.diegonmarcos.superapp.profile.AccountData
import com.diegonmarcos.superapp.profile.AccountStore
import com.diegonmarcos.superapp.profile.AppCredentialsStore
import com.diegonmarcos.superapp.profile.AppProfileBuilder
import com.diegonmarcos.superapp.settings.AccountVault
import com.diegonmarcos.superapp.settings.ConfigsPrefs
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import java.io.File

/** #2140 the metadata the apps' Profile, Connect, Sync and Cloud Me read: per caller, fingerprints only, hand-overs recorded on a real read, drift and sync honest. */
@RunWith(RobolectricTestRunner::class)
class AppProfileProviderTest {
    private lateinit var ctx: Context
    private val store = AppCredentialsContract.PKG_STORE
    private val secret = "github_pat_SECRETVALUE_0123456789"
    private val id = AppProfileContract.GITHUB_STORE_ID
    private var who = store

    @Before fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        ctx.getSharedPreferences("vault_test", Context.MODE_PRIVATE).edit().clear().commit()
        ConfigsPrefs.factory = { it.getSharedPreferences("vault_test", Context.MODE_PRIVATE) }
        val dir = File(ctx.filesDir, "account_test_ap").also { it.deleteRecursively() }
        AccountVault.storeSource = { AccountStore(dir, AccountStore.PlainIo) }
        AccountData.callerResolver = { who }
    }

    @After fun tearDown() {
        ConfigsPrefs.factory = null
        AccountData.callerResolver = { c -> c.packageManager.getPackagesForUid(android.os.Binder.getCallingUid())?.firstOrNull() ?: c.packageName }
    }

    private fun call(method: String, arg: String? = null) = Robolectric.buildContentProvider(AccountData.Provider::class.java)
        .create(AccountData.AUTHORITY).get().call(method, arg, null)

    @Test fun storeSeesOnlyItsOwnDeclaredEntryAndItIsMissingUntilTheOwnerMintsOne() {
        val p = AppProfileContract.parse(call(AppProfileContract.METHOD).getString(AppProfileContract.KEY_JSON))!!
        assertEquals(listOf(id), p.creds.map { it.id })
        assertEquals(AppProfileContract.State.MISSING, p.creds.single().state)
        assertEquals(AppProfileContract.MISSING_SCOPED, p.creds.single().note)
        assertFalse("the classic token is not Store's", p.creds.any { it.id == "git.github_token" })
    }

    @Test fun fingerprintOnlyAndTheHandOverIsRecordedOnARealRead() {
        val v = AccountVault(ctx)
        assertTrue(AppCredentialsStore.put(v, id, secret))
        v.grants.grant(store, AppCredentialsContract.grant(id))
        val before = call(AppProfileContract.METHOD).getString(AppProfileContract.KEY_JSON)!!
        assertTrue(AppProfileContract.carriesNone(before, listOf(secret)))
        assertEquals(AppProfileContract.fingerprint(secret), AppProfileContract.parse(before)!!.creds.single().fingerprint)
        assertEquals(AppProfileContract.State.VALID, AppProfileContract.parse(before)!!.creds.single().state)
        assertEquals("not read yet: drift says so", AppProfileContract.Drift.MISSING, AppProfileBuilder.drift(v, only = store).single().kind)
        assertEquals(secret, call(AppCredentialsContract.METHOD, id).getString(AppCredentialsContract.KEY_VALUE))
        assertTrue("after the read nothing drifts", AppProfileBuilder.drift(v, only = store).isEmpty())
        who = ctx.packageName
        val all = call(AppProfileContract.METHOD_ALL).getString(AppProfileContract.KEY_JSON)!!
        assertTrue(AppProfileContract.carriesNone(all, listOf(secret)))
        assertEquals(listOf(store), AppProfileContract.parse(all)!!.creds.first { it.id == id }.receivers)
        assertTrue(AppProfileContract.parse(all)!!.creds.first { it.id == id }.lastUsedMs > 0)
    }

    @Test fun aRefiledValueIsStaleUntilTheAppReadsItAgain() {
        val v = AccountVault(ctx)
        AppCredentialsStore.put(v, id, secret); v.grants.grant(store, AppCredentialsContract.grant(id))
        call(AppCredentialsContract.METHOD, id)
        AppCredentialsStore.put(v, id, secret + "_rotated")
        assertEquals(AppProfileContract.Drift.STALE, AppProfileBuilder.drift(v, only = store).single().kind)
        call(AppCredentialsContract.METHOD, id)
        assertTrue(AppProfileBuilder.drift(v, only = store).isEmpty())
    }

    @Test fun syncGrantsAMissingGrantAndNeverFakesAHandOver() {
        val v = AccountVault(ctx)
        AppCredentialsStore.put(v, id, secret)
        v.grants.revoke(store, AppCredentialsContract.grant(id))
        assertFalse(v.grants.allow(store, AppCredentialsContract.grant(id)))
        assertEquals(1, AppProfileBuilder.sync(v, store))
        assertTrue(v.grants.allow(store, AppCredentialsContract.grant(id)))
        assertEquals("the app has still not read it", AppProfileContract.Drift.MISSING, AppProfileBuilder.drift(v, only = store).single().kind)
    }

    @Test fun anOrdinaryAppCannotAskForTheWholeInventory() {
        who = "com.example.other"
        assertFalse(call(AppProfileContract.METHOD_ALL).getBoolean(AppCredentialsContract.KEY_OK))
        assertNotNull(call(AppProfileContract.METHOD))
    }
}
