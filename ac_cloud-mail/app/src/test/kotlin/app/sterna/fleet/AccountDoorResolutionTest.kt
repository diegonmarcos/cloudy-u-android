package app.sterna.fleet

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import androidx.test.core.app.ApplicationProvider
import com.diegonmarcos.superapp.fleetendpoints.AccountDoors
import com.diegonmarcos.superapp.fleetendpoints.android.AccountDoor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * #2159 the shared client asks the SuperApp's door (new name) first and Cloud Account's (old name) as the fallback: new only, old only,
 * both (new wins), neither, and a refusing new door that falls back to a usable old one. Each fake door answers with its own marker.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class AccountDoorResolutionTest {
    class NewDoor : ContentProvider() {
        override fun onCreate() = true
        override fun call(method: String, arg: String?, extras: Bundle?): Bundle = reply
        override fun query(u: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? = null
        override fun getType(u: Uri): String? = null
        override fun insert(u: Uri, v: ContentValues?): Uri? = null
        override fun delete(u: Uri, s: String?, a: Array<out String>?) = 0
        override fun update(u: Uri, v: ContentValues?, s: String?, a: Array<out String>?) = 0
        companion object { var reply = Bundle() }
    }
    class OldDoor : ContentProvider() {
        override fun onCreate() = true
        override fun call(method: String, arg: String?, extras: Bundle?): Bundle = reply
        override fun query(u: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? = null
        override fun getType(u: Uri): String? = null
        override fun insert(u: Uri, v: ContentValues?): Uri? = null
        override fun delete(u: Uri, s: String?, a: Array<out String>?) = 0
        override fun update(u: Uri, v: ContentValues?, s: String?, a: Array<out String>?) = 0
        companion object { var reply = Bundle() }
    }

    private lateinit var ctx: Context
    private fun ok(who: String) = Bundle().apply { putBoolean("ok", true); putString("who", who) }
    private fun refuse() = Bundle().apply { putBoolean("ok", false); putString("error", "no grant") }
    private fun install(pkg: String) = shadowOf(ctx.packageManager).installPackage(PackageInfo().apply {
        packageName = pkg; applicationInfo = ApplicationInfo().apply { packageName = pkg }
    })

    @Before fun setUp() { ctx = ApplicationProvider.getApplicationContext(); NewDoor.reply = Bundle(); OldDoor.reply = Bundle() }

    private fun newDoor() { Robolectric.buildContentProvider(NewDoor::class.java).create(AccountDoors.NEW_AUTHORITY) }
    private fun oldDoor() { Robolectric.buildContentProvider(OldDoor::class.java).create(AccountDoors.OLD_AUTHORITY) }

    @Test fun `neither door answers`() {
        assertNull(AccountDoor.call(ctx, "secret", "fleet.bearer"))
        assertFalse(AccountDoor.installed(ctx))
    }

    @Test fun `old only answers`() {
        oldDoor(); OldDoor.reply = ok("old")
        assertEquals("old", AccountDoor.call(ctx, "secret", "fleet.bearer")?.getString("who"))
    }

    @Test fun `new only answers`() {
        newDoor(); NewDoor.reply = ok("new")
        assertEquals("new", AccountDoor.call(ctx, "secret", "fleet.bearer")?.getString("who"))
    }

    @Test fun `both answer and the new one wins`() {
        newDoor(); oldDoor(); NewDoor.reply = ok("new"); OldDoor.reply = ok("old")
        assertEquals("new", AccountDoor.call(ctx, "secret", "fleet.bearer")?.getString("who"))
    }

    @Test fun `a refusing new door falls back to a usable old one`() {
        newDoor(); oldDoor(); NewDoor.reply = refuse(); OldDoor.reply = ok("old")
        assertEquals("old", AccountDoor.call(ctx, "secret", "fleet.bearer")?.getString("who"))
    }

    @Test fun `the refusal is kept when the old door is silent`() {
        newDoor(); NewDoor.reply = refuse()
        val r = AccountDoor.call(ctx, "secret", "fleet.bearer")
        assertFalse(r!!.getBoolean("ok")); assertEquals("no grant", r.getString("error"))
    }

    @Test fun `a door host is installed when either package is`() {
        install(AccountDoors.OLD_PACKAGE); assertTrue(AccountDoor.installed(ctx))
    }
}
