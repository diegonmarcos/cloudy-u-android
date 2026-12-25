package com.diegonmarcos.watchtower

import android.content.Context
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import com.diegonmarcos.fleet.platform.AndroidAppPlatform
import com.diegonmarcos.fleet.platform.AndroidStores
import com.diegonmarcos.fleet.platform.FleetPlatform
import com.diegonmarcos.fleet.platform.MapDocs
import com.diegonmarcos.fleet.platform.MemoryKvStore
import com.diegonmarcos.fleet.platform.SharedPreferencesStore

/**
 * The one Activity. #2294 the screen is [AppRoot] (src/commonMain), the same root the web build calls; this hands it the Android platform: the
 * cache is the app's own SharedPreferences file, and requests carry the app's user agent.
 */
class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val cache = SharedPreferencesStore(getSharedPreferences(PREFS, Context.MODE_PRIVATE))
        val platform = AndroidAppPlatform(this, MapDocs(emptyMap()), AndroidStores({ cache }, { MemoryKvStore() }), userAgent = UA)
        FleetPlatform.install(platform)
        setContent { AppRoot(platform, null) }
    }

    private companion object {
        const val UA = "Diego-WatchTower/1.0 (+https://diegonmarcos.com)"
    }
}
