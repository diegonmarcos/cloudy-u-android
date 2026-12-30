package com.diegonmarcos.cloudcontacts

import androidx.compose.runtime.Composable
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.superapp.contacts.RawContact

/** What the About facts of this build are: version and stack, as the APK bakes them (the page: as its build writes them). */
data class BuildFacts(val version: String, val sha: String, val buildTime: String, val stackLanguages: String)

/** One read of every contact source. [problem] says why a source could not be read, never an empty list passed off as "no contacts". */
data class Fetched(val contacts: List<RawContact>, val problem: String? = null)

/** What differs between the phone and the browser. The phone reads ContactsContract; the page reads the fleet's CardDAV server. */
interface ContactsHost {
    /** True on the phone: contacts are its address book, behind READ_CONTACTS. */
    val device: Boolean
    val facts: BuildFacts

    /** Bumped (Compose state) when something outside the screens changed the sources, e.g. the permission was granted. */
    val generation: Int
    fun permissionGranted(): Boolean
    fun requestPermission()

    /** The address book (or server) plus the imported sources, unmerged. */
    suspend fun fetch(): Fetched
    fun replaceImport(source: String, contacts: List<RawContact>)
    fun removeImport(source: String)

    /** The persisted group assignment, [com.diegonmarcos.cloudcontacts.facets.ContactFacets.encode]'s text. */
    var groups: String?
    fun installed(pkg: String?): Boolean
    fun open(uri: String, pkg: String)

    @Composable
    fun aiAction(): (() -> Unit)?

    @Composable
    fun Back(enabled: Boolean, onBack: () -> Unit)
}

expect fun contactsHost(platform: AppPlatform): ContactsHost
