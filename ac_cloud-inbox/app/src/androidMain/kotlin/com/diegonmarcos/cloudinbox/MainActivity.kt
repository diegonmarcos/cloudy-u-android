package com.diegonmarcos.cloudinbox

import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import com.diegonmarcos.fleet.platform.AndroidAppPlatform
import com.diegonmarcos.fleet.platform.FleetPlatform
import com.diegonmarcos.fleet.platform.AndroidStores
import com.diegonmarcos.fleet.platform.MapDocs
import com.diegonmarcos.fleet.platform.SharedPreferencesStore
import com.diegonmarcos.superapp.bottomnav.FleetChrome
import com.diegonmarcos.superapp.crash.SafeEncryptedPrefs

class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        FleetChrome.apply(this)
        // Literal file names: the fleet configuration manifest declares each one. The session tokens are encrypted at rest.
        val drafts = SharedPreferencesStore(getSharedPreferences("cloud_inbox_drafts", MODE_PRIVATE))
        val accounts = SharedPreferencesStore(SafeEncryptedPrefs.prefs(this, "cloud_inbox_accounts"))
        val platform = AndroidAppPlatform(this, MapDocs(emptyMap()), AndroidStores({ drafts }, { accounts }))
        FleetPlatform.install(platform)
        val push = FleetPush(applicationContext)
        val signIn = BrowserSignIn(applicationContext)
        setContent { AppRoot(platform, null, push, signIn) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        BrowserSignIn.deliver(intent)
    }
}
