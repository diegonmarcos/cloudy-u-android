package com.diegonmarcos.cloudshopping

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.diegonmarcos.fleet.platform.AndroidAppPlatform
import com.diegonmarcos.fleet.platform.AndroidStores
import com.diegonmarcos.fleet.platform.AppDocs
import com.diegonmarcos.fleet.platform.FleetPlatform
import com.diegonmarcos.fleet.platform.MemoryKvStore
import com.diegonmarcos.superapp.bottomnav.FleetChrome

/**
 * The one Activity: edge-to-edge through the fleet's FleetChrome; the bars clear their own insets. #2216 it hosts [AppRoot], the same root the
 * generated web host calls: the Android platform's documents are the app's assets (the mock shop data of the debug source set); the app keeps no
 * key/value store of its own, so the platform's stores are in memory.
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        FleetChrome.apply(this)
        val docs = object : AppDocs {
            override fun document(name: String): String? = if (name != ShopStore.DOC) null else
                runCatching { assets.open(ShopStore.ASSET).bufferedReader().use { it.readText() } }.getOrNull()
        }
        val platform = AndroidAppPlatform(this, docs, AndroidStores({ MemoryKvStore() }, { MemoryKvStore() }))
        FleetPlatform.install(platform)
        setContent { AppRoot(platform, null) }
    }
}
