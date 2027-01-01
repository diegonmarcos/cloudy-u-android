package com.diegonmarcos.cloudsocials

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.diegonmarcos.fleet.platform.AndroidAppPlatform
import com.diegonmarcos.fleet.platform.AndroidStores
import com.diegonmarcos.fleet.platform.AppDocs
import com.diegonmarcos.fleet.platform.FleetPlatform
import com.diegonmarcos.fleet.platform.MemoryKvStore
import com.diegonmarcos.fleet.platform.SharedPreferencesStore
import com.diegonmarcos.superapp.bottomnav.FleetChrome

/** The one Activity: hosts [AppRoot] over the Android platform; the documents are the app's assets, the store is the app's preferences. */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        FleetChrome.apply(this)
        val docs = object : AppDocs {
            override fun document(name: String): String? = if (name != Socials.DOC) null else
                assets.open(Socials.ASSET).bufferedReader().use { it.readText() }
        }
        val platform = AndroidAppPlatform(this, docs, AndroidStores({ SharedPreferencesStore(getSharedPreferences("cloud_socials", MODE_PRIVATE)) }, { MemoryKvStore() }))
        FleetPlatform.install(platform)
        setContent { AppRoot(platform, null) }
    }
}
