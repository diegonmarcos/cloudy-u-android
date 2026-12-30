// #2490 the Android side of the shared settings pages: a ComposeView in SettingsActivity's container, Back walking up the pages.
package com.diegonmarcos.fleet.terminalpages

import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.preference.PreferenceDataStore

fun PreferenceDataStore.asPrefStore(): PrefStore {
    val store = this
    return object : PrefStore {
        override fun getBoolean(key: String) = store.getBoolean(key, false)
        override fun putBoolean(key: String, value: Boolean) = store.putBoolean(key, value)
        override fun getString(key: String) = store.getString(key, null)
        override fun putString(key: String, value: String) = store.putString(key, value)
    }
}

fun showTerminalSettings(container: ViewGroup, host: SettingsHost, dark: Boolean) {
    container.addView(ComposeView(container.context).apply {
        setContent {
            var pages by rememberSaveable { mutableStateOf(listOf(ROOT_PAGE)) }
            BackHandler(pages.size > 1) { pages = pages.dropLast(1) }
            MaterialTheme(if (dark) darkColorScheme() else lightColorScheme()) {
                Surface { SettingsScreen(host, pages.last(), { pages = pages + it }) }
            }
        }
    })
}
