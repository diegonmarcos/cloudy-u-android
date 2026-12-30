package com.diegonmarcos.hardtechbiomed

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.diegonmarcos.fleet.platform.AndroidAppPlatform
import com.diegonmarcos.fleet.platform.AndroidStores
import com.diegonmarcos.fleet.platform.FleetPlatform
import com.diegonmarcos.fleet.platform.MapDocs
import com.diegonmarcos.fleet.platform.MemoryKvStore
import com.diegonmarcos.fleet.platform.SharedPreferencesStore
import com.diegonmarcos.superapp.bottomnav.FleetChrome

/** The one Activity: edge-to-edge through the fleet's FleetChrome; the bars clear their own insets. */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        FleetChrome.apply(this)
        // #2352 the root both targets share: the stores are the preference files the app always used.
        val stores = AndroidStores({ name ->
            when (name) {
                "holdings" -> SharedPreferencesStore(getSharedPreferences("holdings", MODE_PRIVATE))
                "biomed_viewer" -> SharedPreferencesStore(getSharedPreferences("biomed_viewer", MODE_PRIVATE))
                else -> MemoryKvStore()
            }
        }, { MemoryKvStore() })
        val platform = AndroidAppPlatform(this, MapDocs(emptyMap()), stores)
        FleetPlatform.install(platform)
        setContent { AppRoot(platform, null) }
    }
}
