package com.diegonmarcos.hardtechcad

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.diegonmarcos.fleet.platform.AndroidAppPlatform
import com.diegonmarcos.fleet.platform.AndroidStores
import com.diegonmarcos.fleet.platform.FleetPlatform
import com.diegonmarcos.fleet.platform.MapDocs
import com.diegonmarcos.fleet.platform.MemoryKvStore
import com.diegonmarcos.fleet.platform.SharedPreferencesStore
import com.diegonmarcos.hardtechcad.ui.CadXrayPage
import com.diegonmarcos.superapp.fleetconfigs.FleetConfigsExtensions
import com.diegonmarcos.superapp.bottomnav.FleetChrome

/** The one Activity: edge-to-edge through the fleet's FleetChrome; the bars clear their own insets. */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        FleetChrome.apply(this)
        // #1631 the Configs > X-Ray App tab of the fleet tail draws this app's render-pipeline diagnostics (GPU, WebGL, assets, first failing stage), not the generic profiler.
        FleetConfigsExtensions.registerXrayPage { dark -> CadXrayPage(dark) }
        OpenedFile.accept(intent)   // #1695 a STEP / STP opened from Drive or Files
        // #2490 the root both targets share: the stores are the preference files the app always used.
        val stores = AndroidStores({ name ->
            when (name) {
                "holdings" -> SharedPreferencesStore(getSharedPreferences("holdings", MODE_PRIVATE))
                "cad_viewer" -> SharedPreferencesStore(getSharedPreferences("cad_viewer", MODE_PRIVATE))
                else -> MemoryKvStore()
            }
        }, { MemoryKvStore() })
        val platform = AndroidAppPlatform(this, MapDocs(emptyMap()), stores)
        FleetPlatform.install(platform)
        setContent { AppRoot(platform, null) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        OpenedFile.accept(intent)
    }
}
