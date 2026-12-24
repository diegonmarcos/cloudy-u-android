package com.diegonmarcos.superapp.bottomnav

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.superapp.fleetdata.FleetData
import com.diegonmarcos.superapp.fleetdata.FleetDataRouting
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * #2264 The repositories that are an app's database, declared once for the fleet in data/fleet/data-sources.json: a runtime dataset Cloud Store
 * serves (never an APK asset), its last good copy answering offline. Names and roles only, never content.
 */
public object DataSources {
    public const val DATASET: String = "data-sources"
    public const val PROVIDER_PACKAGE: String = "com.diegonmarcos.cloudstore"
    public const val ROOT_TAG: String = "appprofile:data-sources"
    public const val SYNC_TAG: String = "appprofile:data-sources:sync"
    public const val OPEN_TAG: String = "appprofile:data-sources:open"
    /** #2264 asks the provider to sync now, then answers with the dataset when it holds one (`?refresh=1`, the provider's signature permission gates it). */
    public const val REFRESH_URI: String = "content://${FleetDataRouting.STORE}/shared/$DATASET?refresh=1"
    public const val ASKED: String = "Asked Cloud Store to sync; the list appears when it has."

    public const val NOT_SYNCED: String = "Not synced yet: this list is served by Cloud Store."
    public fun tag(repo: String): String = "appprofile:source:$repo"

    public data class Source(val repo: String, val role: String, val data: String, val transport: String, val visibility: String, val url: String) {
        /** The second line of a row: role, visibility and how the app reaches the repository. */
        public val line: String get() = "$role · $visibility · ${how(transport)}"
    }

    public fun how(transport: String): String = when (transport) {
        "web" -> "web page built from the repo"
        "git" -> "git / gh"
        "mesh" -> "mesh API"
        "app" -> "handed over on this phone"
        else -> transport
    }

    /** [pkg]'s entry (a build suffix such as `.debug` falls back to the base package); null when the app has no declaration. */
    public fun forPackage(json: String, pkg: String): List<Source>? {
        val root = JSONObject(json)
        val apps = root.getJSONObject("apps")
        val key = generateSequence(pkg) { it.substringBeforeLast('.', "").ifEmpty { null } }.firstOrNull { apps.has(it) } ?: return null
        val list = apps.getJSONObject(key).getJSONArray("data_sources")
        return (0 until list.length()).map { list.getJSONObject(it) }.map {
            val repo = it.getString("repo")
            Source(repo, it.getString("role"), it.getString("data"), it.getString("transport"), it.getString("visibility"), "https://github.com/${root.getString("owner")}/$repo")
        }
    }
}

/** The Profile sheet's "Data sources" section: one tappable row per repository, opening it on GitHub. Never blank: before the first sync it says so. */
@Composable
public fun DataSourcesSection(
    modifier: Modifier = Modifier,
    source: (Context) -> Flow<String?> = { c -> FleetData.observe(c, DataSources.DATASET) { it } },
    sync: (Context) -> String = ::requestSync,
) {
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    var note by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    // a new collection re-reads the provider, which asks for a sync when it holds no copy yet
    val json by remember(tick) { source(ctx) }.collectAsState(null)
    val parsed = json?.let { runCatching { DataSources.forPackage(it, ctx.packageName) } }
    val list = parsed?.getOrNull()
    Card(modifier.fillMaxWidth().testTag(DataSources.ROOT_TAG)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Data sources" + list?.let { " (${it.size})" }.orEmpty(), style = MaterialTheme.typography.titleSmall)
            when {
                parsed == null -> {
                    Text(DataSources.NOT_SYNCED, style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        // the dense 32dp button every Configs page holds: this section is also drawn inside the SuperApp's pages
                        val pad = PaddingValues(horizontal = 12.dp, vertical = 0.dp)
                        OutlinedButton({ scope.launch { note = withContext(Dispatchers.IO) { sync(ctx) }; tick++ } }, Modifier.height(32.dp).testTag(DataSources.SYNC_TAG), contentPadding = pad) { Text("Sync") }
                        OutlinedButton({ note = openProvider(ctx) }, Modifier.height(32.dp).testTag(DataSources.OPEN_TAG), contentPadding = pad) { Text("Open Cloud Store") }
                    }
                }
                parsed.isFailure -> Text("The synced list cannot be read: update this app.", style = MaterialTheme.typography.bodySmall)
                list == null -> Text("No data-source declaration for this app.", style = MaterialTheme.typography.bodySmall)
                list.isEmpty() -> Text("This app reads no repository.", style = MaterialTheme.typography.bodySmall)
            }
            if (note.isNotBlank()) Text(note, color = if (note == DataSources.ASKED) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            list.orEmpty().forEach { SourceRow(it) }
        }
    }
}

@Composable
private fun SourceRow(s: DataSources.Source) {
    val uri = LocalUriHandler.current
    Column(Modifier.fillMaxWidth().testTag(DataSources.tag(s.repo)).clickable { runCatching { uri.openUri(s.url) } }) {
        // three 14sp lines: a source row stays within the fleet's 44dp row
        val small = MaterialTheme.typography.labelSmall.copy(lineHeight = 14.sp)
        Text(s.repo, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall.copy(lineHeight = 14.sp))
        Text(s.data, style = small)
        Text(s.line, color = MaterialTheme.colorScheme.onSurfaceVariant, style = small)
    }
}

/** Asks Cloud Store for a sync; the line to show. A copy not there yet answers with an error AFTER the request was taken, which is the normal first run. */
private fun requestSync(ctx: Context): String = runCatching { ctx.contentResolver.openFileDescriptor(Uri.parse(DataSources.REFRESH_URI), "r")?.close(); DataSources.ASKED }
    .getOrElse { if (it is java.io.FileNotFoundException || it is SecurityException) DataSources.ASKED else "Cloud Store does not answer" }
    .let { if (it == DataSources.ASKED && ctx.packageManager.getLaunchIntentForPackage(DataSources.PROVIDER_PACKAGE) == null) "Cloud Store is not installed" else it }

/** "" when Cloud Store opened, else why it did not. */
private fun openProvider(ctx: Context): String {
    val launch = ctx.packageManager.getLaunchIntentForPackage(DataSources.PROVIDER_PACKAGE) ?: return "Cloud Store is not installed"
    return runCatching { ctx.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.fold({ "" }, { "Cloud Store cannot be opened" })
}
