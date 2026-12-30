// #2490 the one drawing of SETTINGS_PAGES: Android (SettingsActivity) and the web build render this.
package com.diegonmarcos.fleet.terminalpages

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

/** The values behind a page: Android wraps a PreferenceDataStore, the web keeps them in the browser. */
interface PrefStore {
    fun getBoolean(key: String): Boolean
    fun putBoolean(key: String, value: Boolean)
    fun getString(key: String): String?
    fun putString(key: String, value: String)
}

interface SettingsHost {
    /** The text of a string resource name. */
    fun text(name: String): String
    fun store(id: String): PrefStore
    /** Asked for hidden items only: does this one show on this device? */
    fun shown(key: String): Boolean
    /** (value, label) of a choice. */
    fun choices(key: String): List<Pair<String, String>>
    fun run(key: String)
}

@Composable
fun SettingsScreen(host: SettingsHost, pageId: String, onOpen: (String) -> Unit, modifier: Modifier = Modifier) {
    val page = SETTINGS_PAGES.firstOrNull { it.id == pageId } ?: SETTINGS_PAGES.first()
    key(page.id) {
        Column(modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            var category: String? = null
            page.items.filter { !it.hidden || host.shown(it.key) }.forEach { item ->
                if (item.category != null && item.category != category) {
                    category = item.category
                    Text(
                        host.text(item.category), Modifier.padding(start = 16.dp, top = 20.dp, bottom = 4.dp),
                        color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleSmall,
                    )
                }
                when (item.kind) {
                    Kind.LINK -> Entry(host.text(item.title), item.summary?.let(host::text), Modifier.clickable { onOpen(item.target!!) })
                    Kind.ACTION -> Entry(host.text(item.title), item.summary?.let(host::text), Modifier.clickable { host.run(item.key) })
                    Kind.TOGGLE -> ToggleEntry(host, host.store(page.store!!), item)
                    Kind.CHOICE -> ChoiceEntry(host, host.store(page.store!!), item)
                }
            }
        }
    }
}

@Composable
private fun Entry(title: String, summary: String?, modifier: Modifier, trailing: @Composable () -> Unit = {}) {
    Row(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (summary != null) Text(summary, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        }
        trailing()
    }
}

@Composable
private fun ToggleEntry(host: SettingsHost, store: PrefStore, item: SettingsItem) {
    var on by remember { mutableStateOf(store.getBoolean(item.key)) }
    // read back after the write: the switch shows what is stored, not what was asked
    val change = { value: Boolean -> store.putBoolean(item.key, value); on = store.getBoolean(item.key) }
    Entry(host.text(item.title), host.text(if (on) item.on!! else item.off!!), Modifier.toggleable(on, role = Role.Switch, onValueChange = change)) {
        Switch(on, null)
    }
}

@Composable
private fun ChoiceEntry(host: SettingsHost, store: PrefStore, item: SettingsItem) {
    val choices = remember { host.choices(item.key) }
    var value by remember { mutableStateOf(store.getString(item.key) ?: item.default) }
    var open by remember { mutableStateOf(false) }
    Entry(host.text(item.title), choices.firstOrNull { it.first == value }?.second, Modifier.clickable { open = true })
    if (open) AlertDialog(
        onDismissRequest = { open = false },
        title = { Text(host.text(item.title)) },
        confirmButton = {},
        text = {
            Column {
                choices.forEach { (choice, label) ->
                    Row(
                        Modifier.fillMaxWidth().selectable(choice == value, role = Role.RadioButton) {
                            store.putString(item.key, choice)
                            value = store.getString(item.key) ?: item.default
                            open = false
                        }.padding(vertical = 10.dp),
                        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
                    ) {
                        RadioButton(choice == value, null)
                        Text(label)
                    }
                }
            }
        },
    )
}
