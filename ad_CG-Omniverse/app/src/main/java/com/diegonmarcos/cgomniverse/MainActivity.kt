package com.diegonmarcos.cgomniverse

import com.diegonmarcos.fleet.platform.AndroidAppPlatform
import com.diegonmarcos.fleet.platform.AndroidStores
import com.diegonmarcos.fleet.platform.FleetPlatform
import com.diegonmarcos.fleet.platform.MapDocs
import com.diegonmarcos.fleet.platform.MemoryKvStore
import com.diegonmarcos.fleet.platform.SharedPreferencesStore
import android.content.Intent
import android.os.Bundle
import com.diegonmarcos.cgomniverse.ui.OmniXrayPage
import com.diegonmarcos.cgomniverse.ui.WorldCachePage
import com.diegonmarcos.superapp.fleetconfigs.FleetConfigsTab
import com.diegonmarcos.superapp.fleetconfigs.FleetConfigsExtensions
import android.os.StrictMode
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.mutableStateOf
import com.diegonmarcos.superapp.bottomnav.FleetChrome

/** The one Activity: edge-to-edge through the fleet's FleetChrome; the bars clear their own insets. */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        // #1373 launch-freeze proof: `adb shell setprop log.tag.CgcStrict VERBOSE` turns on a log-only StrictMode for the main
        // thread (disk, network, slow calls); the avatar proof counts the violations. Off by default, so users pay nothing.
        if (Log.isLoggable(STRICT_TAG, Log.VERBOSE)) {
            StrictMode.setThreadPolicy(StrictMode.ThreadPolicy.Builder().detectAll().penaltyLog().build())
        }
        super.onCreate(savedInstanceState)
        FleetChrome.apply(this)
        // #1631 Configs > X-Ray App (its place in the fleet-default tail, #1630) draws this app's own 3D render diagnostics, not the generic profiler
        FleetConfigsExtensions.registerXrayPage { dark -> OmniXrayPage(dark) }
        // #2510 Configs > Offline: per-world size and Clear; our own worlds are fetched on Wi-Fi
        FleetConfigsExtensions.register(FleetConfigsTab("world_cache", "Offline", "download") { _ -> WorldCachePage() })
        WorldSync.schedule(this)
        WorldSync.kick(this)
        // the start page and world, read once from the launching intent (Launch); state restores take over after that
        val section = intent?.getStringExtra(Launch.EXTRA_SECTION)
        val world = worldOf(intent)
        // the root both targets share: the stores are the preference files the app always used
        val stores = AndroidStores({ name ->
            when (name) {
                "worlds" -> SharedPreferencesStore(getSharedPreferences("worlds", MODE_PRIVATE))
                "avatar" -> SharedPreferencesStore(getSharedPreferences("avatar", MODE_PRIVATE))
                else -> MemoryKvStore()
            }
        }, { MemoryKvStore() })
        val platform = AndroidAppPlatform(this, MapDocs(emptyMap()), stores)
        FleetPlatform.install(platform)
        setContent { AppRoot(platform, section, world, incoming.value) { incoming.value = null } }
    }

    /** singleTask: a world extra or deep link sent while the app runs arrives here and opens (or focuses) its Galaxy tab. */
    private val incoming = mutableStateOf<String?>(null)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        worldOf(intent)?.let { incoming.value = it }
    }

    override fun onStop() {
        super.onStop()
        WorldSync.kick(this)
    }

    private fun worldOf(i: Intent?): String? {
        val link = i?.data
        return i?.getStringExtra(Launch.EXTRA_WORLD) ?: Launch.worldFromLink(link?.scheme, link?.host, link?.path)
    }

    private companion object { const val STRICT_TAG = "CgcStrict" }
}
