// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import helium314.keyboard.latin.keylogger.KeylogEntry
import helium314.keyboard.latin.keylogger.KeylogPolicy
import helium314.keyboard.latin.keylogger.Keylogger
import helium314.keyboard.latin.utils.prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

/**
 * #1991 Textboards > Keylogger, beside Clipboard: a visible, labelled page. What it records, where it lives, the 7-day purge, the
 * "Clear now" action, the on/off switch, and the entries themselves (newest first). Everything is local: nothing here exports or sends.
 */
@Composable
fun KeyloggerPage() {
    val ctx = LocalContext.current
    val prefs = remember { ctx.prefs() }
    val scope = rememberCoroutineScope()
    var on by remember { mutableStateOf(Keylogger.isEnabled(ctx)) }
    var entries by remember { mutableStateOf<List<KeylogEntry>>(emptyList()) }
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(tick) { entries = withContext(Dispatchers.IO) { Keylogger.entries(ctx) } }
    val fmt = remember { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.MEDIUM) }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Keylogger", style = MaterialTheme.typography.headlineSmall)
        Text(
            "Records every text this keyboard types, passwords included, with the time and the app it went into. " +
                "It is stored encrypted on this phone with an Android Keystore key, never uploaded, synced or logged, " +
                "and every entry is deleted automatically after ${KeylogPolicy.RETENTION_DAYS} days.",
            style = MaterialTheme.typography.bodyMedium,
        )
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Record typing", Modifier.weight(1f))
            Switch(checked = on, onCheckedChange = { on = it; prefs.edit().putBoolean(Keylogger.PREF_ENABLED, it).apply() })
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("${entries.size} entries kept (last ${KeylogPolicy.RETENTION_DAYS} days)", Modifier.weight(1f))
            Button(onClick = { scope.launch { withContext(Dispatchers.IO) { Keylogger.clearNow(ctx) }; tick++ } }) { Text("Clear now") }
        }
        if (entries.isEmpty()) Text("Nothing recorded yet.", style = MaterialTheme.typography.bodySmall)
        entries.take(200).forEach { e ->
            Column(Modifier.fillMaxWidth()) {
                Text("${fmt.format(Date(e.ts))}  ·  ${e.pkg.ifBlank { "unknown app" }}", style = MaterialTheme.typography.labelSmall)
                Text(e.text, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
