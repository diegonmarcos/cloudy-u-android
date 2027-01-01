package com.diegonmarcos.cloudmediacenter

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.diegonmarcos.cloudmediacenter.ui.AppRoot
import com.diegonmarcos.fleet.platform.AndroidAppPlatform
import com.diegonmarcos.fleet.platform.AndroidStores
import com.diegonmarcos.fleet.platform.MapDocs
import com.diegonmarcos.fleet.platform.SharedPreferencesStore
import com.diegonmarcos.superapp.crash.SafeEncryptedPrefs

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // the pages keep files only; the tokens are in one encrypted preference file, opened when one is first asked for
        val secrets by lazy { SharedPreferencesStore(SafeEncryptedPrefs.prefs(this, "cloud_media_secrets")) }
        val platform = AndroidAppPlatform(this, MapDocs(emptyMap()), AndroidStores({ error("no store $it") }, { secrets }))
        val show = { setContent { AppRoot(platform, null) } }
        if (WebStorageImport.needed(this)) WebStorageImport.run(this, show) else show()
    }
}
