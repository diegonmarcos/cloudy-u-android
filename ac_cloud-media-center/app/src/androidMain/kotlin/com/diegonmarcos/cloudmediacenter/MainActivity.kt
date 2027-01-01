package com.diegonmarcos.cloudmediacenter

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.diegonmarcos.cloudmediacenter.ui.AppRoot
import com.diegonmarcos.fleet.platform.AndroidAppPlatform
import com.diegonmarcos.fleet.platform.AndroidStores
import com.diegonmarcos.fleet.platform.MapDocs

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // no key/value or secret store yet: the pages keep files only
        val platform = AndroidAppPlatform(this, MapDocs(emptyMap()), AndroidStores({ error("no store $it") }, { error("no store $it") }))
        val show = { setContent { AppRoot(platform, null) } }
        if (WebStorageImport.needed(this)) WebStorageImport.run(this, show) else show()
    }
}
