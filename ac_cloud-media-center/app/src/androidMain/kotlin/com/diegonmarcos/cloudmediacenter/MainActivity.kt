package com.diegonmarcos.cloudmediacenter

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.diegonmarcos.cloudmediacenter.ui.AppRoot
import com.diegonmarcos.fleet.platform.AndroidAppPlatform
import com.diegonmarcos.fleet.platform.AndroidStores
import com.diegonmarcos.fleet.platform.MapDocs
import com.diegonmarcos.fleet.platform.SharedPreferencesStore

class MainActivity : ComponentActivity() {
    private val prefs by lazy { SharedPreferencesStore(getSharedPreferences("cloud_media", MODE_PRIVATE)) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val platform = AndroidAppPlatform(this, MapDocs(emptyMap()), AndroidStores({ prefs }, { prefs }))
        setContent { AppRoot(platform, null) }
    }
}
