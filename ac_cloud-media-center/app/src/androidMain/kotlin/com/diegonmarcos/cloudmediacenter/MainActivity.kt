package com.diegonmarcos.cloudmediacenter

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.diegonmarcos.cloudmediacenter.ui.AppRoot

/** The one Activity: hosts the shared [AppRoot] over the baked declaration (build.json::media). */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val catalog = Catalog.parse(AppConfig.MEDIA)
        setContent { AppRoot(catalog, web = false) }
    }
}
