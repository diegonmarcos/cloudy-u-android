package com.diegonmarcos.cloudcontacts

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import com.diegonmarcos.fleet.platform.AndroidAppPlatform
import com.diegonmarcos.fleet.platform.AndroidStores
import com.diegonmarcos.fleet.platform.AppDocs
import com.diegonmarcos.fleet.platform.FleetPlatform
import com.diegonmarcos.fleet.platform.MemoryKvStore
import com.diegonmarcos.superapp.bottomnav.FleetChrome
import com.diegonmarcos.superapp.updater.Updater

/** Hosts [AppRoot], the same root the generated web page calls. */
class MainActivity : AppCompatActivity() {

    // #1515 READ_CONTACTS is granted in Configs > Perms (libs:perms), never asked from here: the screens re-read when the user is back
    private var askedContacts = false
    private lateinit var host: AndroidContactsHost

    override fun onResume() {
        super.onResume()
        if (askedContacts) {
            askedContacts = false
            host.changed()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        FleetChrome.apply(this)
        host = AndroidContactsHost(applicationContext) {
            askedContacts = true
            com.diegonmarcos.superapp.perms.PermsLink.open(this, "contacts", listOf("contacts_read"))
        }
        AndroidContactsHost.current = host
        val docs = object : AppDocs {
            override fun document(name: String): String? = null
        }
        // the app's stores are its own (SocialStore, the contacts_groups prefs): the platform's are never written
        val platform = AndroidAppPlatform(this, docs, AndroidStores({ MemoryKvStore() }, { MemoryKvStore() }))
        FleetPlatform.install(platform)
        setContent { AppRoot(platform, null) }
        Updater.start(this)
    }
}
