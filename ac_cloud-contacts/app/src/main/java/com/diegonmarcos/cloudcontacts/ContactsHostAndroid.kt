package com.diegonmarcos.cloudcontacts

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.util.Base64
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.superapp.contacts.DeviceContacts
import com.diegonmarcos.superapp.contacts.RawContact
import com.diegonmarcos.superapp.contacts.SocialStore
import com.diegonmarcos.superapp.navbartop1.rememberSuperAppAiLauncher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

actual fun contactsHost(platform: AppPlatform): ContactsHost = AndroidContactsHost.current

/**
 * The phone: ContactsContract (only while READ_CONTACTS is granted) plus the imports in [SocialStore]. The activity owns what needs an
 * Activity: the Perms page the grant is asked from, and launching a channel.
 */
class AndroidContactsHost(private val ctx: Context, private val askPermission: () -> Unit) : ContactsHost {
    private val store = SocialStore(ctx)

    // #1671 the Groups assignment lives in the app's own prefs: the address book is only read here
    private val prefs = ctx.getSharedPreferences("contacts_groups", Context.MODE_PRIVATE)

    private var changes by mutableIntStateOf(0)
    override val generation: Int get() = changes
    fun changed() {
        changes++
    }

    override val device = true
    override val facts = BuildFacts(
        BuildConfig.VERSION_NAME, BuildConfig.GIT_SHORT_SHA, BuildConfig.BUILD_TIMESTAMP,
        String(Base64.decode(BuildConfig.UI_STACK_LANGUAGES_JSON_B64, Base64.DEFAULT), Charsets.UTF_8),
    )

    override fun permissionGranted(): Boolean = ctx.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED
    override fun requestPermission() = askPermission()

    // a revoked permission degrades to the imports rather than throwing a SecurityException
    override suspend fun fetch(): Fetched = withContext(Dispatchers.IO) {
        val raw = mutableListOf<RawContact>()
        if (permissionGranted()) raw += DeviceContacts.read(ctx)
        raw += store.all()
        Fetched(raw)
    }

    override fun replaceImport(source: String, contacts: List<RawContact>) = store.replaceSource(source, contacts)
    override fun removeImport(source: String) = store.removeSource(source)

    override var groups: String?
        get() = prefs.getString("assign", null)
        set(value) {
            prefs.edit().putString("assign", value).apply()
        }

    override fun installed(pkg: String?): Boolean =
        pkg.isNullOrEmpty() || try {
            ctx.packageManager.getPackageInfo(pkg, 0)
            true
        } catch (e: PackageManager.NameNotFoundException) {
            false
        }

    /** ACTION_VIEW preferring the channel's app when installed; the system chooser when that hint is stale. */
    override fun open(uri: String, pkg: String) {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(uri)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (pkg.isNotEmpty() && installed(pkg)) intent.setPackage(pkg)
        try {
            ctx.startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            runCatching { ctx.startActivity(intent.setPackage(null)) }
        }
    }

    @Composable
    override fun aiAction(): (() -> Unit)? = rememberSuperAppAiLauncher()

    @Composable
    override fun Back(enabled: Boolean, onBack: () -> Unit) = BackHandler(enabled, onBack)

    companion object {
        lateinit var current: AndroidContactsHost
    }
}
