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
import androidx.compose.runtime.produceState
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
    /** #2306 reading this makes the provider fetch from the network before it answers (`?refresh=1`, its signature permission gates it). */
    public const val REFRESH_URI: String = "content://${FleetDataRouting.STORE}/shared/$DATASET?refresh=1"
    public const val STATUS_URI: String = "content://${FleetDataRouting.STORE}/status"
    public const val STATE_TAG: String = "appprofile:data-sources:state"
    public const val ERROR_TAG: String = "appprofile:data-sources:error"
    public const val SYNCING: String = "Syncing…"
    public const val NOT_INSTALLED: String = "Cloud Store is not installed"
    public const val NO_ANSWER: String = "Cloud Store does not answer"
    public const val NO_STATUS: String = "This Cloud Store reports no sync status: update it"

    /** What Cloud Store says about its copy: [version] of the manifest it holds, when the network last confirmed it, and why it failed. */
    public data class Status(val version: String, val syncedAt: Long, val error: String) {
        public fun line(now: Long): String =
            if (version.isBlank() || syncedAt <= 0L) "Never synced" else "Manifest $version · synced ${AppProfileFormat.ago(syncedAt, now)}"
    }

    public fun status(json: String): Status = JSONObject(json).let { Status(it.optString("manifestVersion"), it.optLong("syncedAt"), it.optString("error")) }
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

/** The Profile sheet's "Data sources" section: the sync state of Cloud Store's copy, then one tappable row per repository, opening it on GitHub. */
@Composable
public fun DataSourcesSection(
    modifier: Modifier = Modifier,
    source: (Context) -> Flow<String?> = { c -> FleetData.observe(c, DataSources.DATASET) { it } },
    sync: (Context) -> String = ::requestSync,
    status: (Context) -> DataSources.Status = ::readStatus,
) {
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    var note by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    // a new collection re-reads the provider, which asks for a sync when it holds no copy yet
    val json by remember(tick) { source(ctx) }.collectAsState(null)
    val state by produceState<DataSources.Status?>(null, tick) { value = withContext(Dispatchers.IO) { status(ctx) } }
    val parsed = json?.let { runCatching { DataSources.forPackage(it, ctx.packageName) } }
    val list = parsed?.getOrNull()
    val error = if (note == DataSources.SYNCING) "" else note.ifBlank { state?.error.orEmpty() }
    Card(modifier.fillMaxWidth().testTag(DataSources.ROOT_TAG)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Data sources" + list?.let { " (${it.size})" }.orEmpty(), style = MaterialTheme.typography.titleSmall)
            state?.let { Text(it.line(System.currentTimeMillis()), Modifier.testTag(DataSources.STATE_TAG), style = MaterialTheme.typography.bodySmall) }
            if (note == DataSources.SYNCING) Text(note, style = MaterialTheme.typography.bodySmall)
            if (error.isNotBlank()) Text("Sync failed: $error", Modifier.testTag(DataSources.ERROR_TAG), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // the dense 32dp button every Configs page holds: this section is also drawn inside the SuperApp's pages
                val pad = PaddingValues(horizontal = 12.dp, vertical = 0.dp)
                OutlinedButton({
                    note = DataSources.SYNCING
                    scope.launch { note = withContext(Dispatchers.IO) { sync(ctx) }; tick++ }
                }, Modifier.height(32.dp).testTag(DataSources.SYNC_TAG), enabled = note != DataSources.SYNCING, contentPadding = pad) { Text("Sync") }
                OutlinedButton({ note = openProvider(ctx) }, Modifier.height(32.dp).testTag(DataSources.OPEN_TAG), contentPadding = pad) { Text("Open Cloud Store") }
            }
            when {
                parsed == null -> Text("No copy of the list is held yet: it is served by Cloud Store.", style = MaterialTheme.typography.bodySmall)
                parsed.isFailure -> Text("The synced list cannot be read: update this app.", style = MaterialTheme.typography.bodySmall)
                list == null -> Text("No data-source declaration for this app.", style = MaterialTheme.typography.bodySmall)
                list.isEmpty() -> Text("This app reads no repository.", style = MaterialTheme.typography.bodySmall)
            }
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

private fun installed(ctx: Context): Boolean = ctx.packageManager.getLaunchIntentForPackage(DataSources.PROVIDER_PACKAGE) != null

/** Blocks while Cloud Store fetches; "" when it took the request (its status says how it went), else why it did not. */
private fun requestSync(ctx: Context): String = runCatching { ctx.contentResolver.openFileDescriptor(Uri.parse(DataSources.REFRESH_URI), "r")?.close() }
    .fold({ "" }, {
        when {
            !installed(ctx) -> DataSources.NOT_INSTALLED
            it is java.io.FileNotFoundException -> ""   // fetched or not, no copy of this dataset: the status carries the reason
            else -> DataSources.NO_ANSWER
        }
    })

private fun readStatus(ctx: Context): DataSources.Status = runCatching {
    ctx.contentResolver.openInputStream(Uri.parse(DataSources.STATUS_URI))!!.use { DataSources.status(it.readBytes().decodeToString()) }
}.getOrElse {
    val why = when {
        !installed(ctx) -> DataSources.NOT_INSTALLED
        it is java.io.FileNotFoundException -> DataSources.NO_STATUS
        else -> DataSources.NO_ANSWER
    }
    DataSources.Status("", 0L, why)
}

/** "" when Cloud Store opened, else why it did not. */
private fun openProvider(ctx: Context): String {
    val launch = ctx.packageManager.getLaunchIntentForPackage(DataSources.PROVIDER_PACKAGE) ?: return "Cloud Store is not installed"
    return runCatching { ctx.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.fold({ "" }, { "Cloud Store cannot be opened" })
}
