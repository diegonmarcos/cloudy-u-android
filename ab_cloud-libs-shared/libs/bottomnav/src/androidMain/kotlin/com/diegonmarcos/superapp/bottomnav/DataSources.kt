package com.diegonmarcos.superapp.bottomnav

import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Alignment
import androidx.compose.material3.Icon
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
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
        /** A copy of the manifest is held and the network confirmed it. */
        public val synced: Boolean get() = version.isNotBlank() && syncedAt > 0L

        public fun line(now: Long): String =
            if (version.isBlank() || syncedAt <= 0L) "Never synced" else "Manifest $version · synced ${AppProfileFormat.ago(syncedAt, now)}"
    }

    public fun status(json: String): Status = JSONObject(json).let { Status(it.optString("manifestVersion"), it.optLong("syncedAt"), it.optString("error")) }
    public fun tag(repo: String): String = "appprofile:source:$repo"

    public data class Source(val repo: String, val role: String, val data: String, val transport: String, val visibility: String, val url: String) {
        /** The second line of a row: role, visibility and how the app reaches the repository. */
        public val line: String get() = "$role · $visibility · ${how(transport)}"
        /** The account the repository belongs to, from its address. */
        public val owner: String get() = url.removeSuffix("/$repo").substringAfterLast('/')
    }

    public fun how(transport: String): String = when (transport) {
        "web" -> "web page built from the repo"
        "git" -> "git / gh"
        "mesh" -> "mesh API"
        "app" -> "handed over on this phone"
        else -> transport
    }

    private fun entry(root: JSONObject, pkg: String): JSONObject? {
        val apps = root.getJSONObject("apps")
        return generateSequence(pkg) { it.substringBeforeLast('.', "").ifEmpty { null } }.firstOrNull { apps.has(it) }?.let { apps.getJSONObject(it) }
    }

    /** #2326 why [pkg] reads no repository (an empty list carries it); "" when it declares none. */
    public fun noneReason(json: String, pkg: String): String = entry(JSONObject(json), pkg)?.optString("none_reason").orEmpty()

    /** [pkg]'s entry (a build suffix such as `.debug` falls back to the base package); null when the app has no declaration. */
    public fun forPackage(json: String, pkg: String): List<Source>? {
        val root = JSONObject(json)
        val list = entry(root, pkg)?.getJSONArray("data_sources") ?: return null
        return (0 until list.length()).map { list.getJSONObject(it) }.map {
            val repo = it.getString("repo")
            Source(repo, it.getString("role"), it.getString("data"), it.getString("transport"), it.getString("visibility"), "https://github.com/${root.getString("owner")}/$repo")
        }
    }
}

/** The Profile page's Sources tab: the state of Cloud Store's copy, then one tappable card per repository, opening it on GitHub. */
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
    Column(modifier.fillMaxWidth().testTag(DataSources.ROOT_TAG), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val synced = state?.synced == true
        val tone = if (error.isNotBlank()) ProfileInk.bad else if (synced) ProfileInk.ok else ProfileInk.warn
        ProfileCard(Modifier.fillMaxWidth(), border = tone.copy(alpha = 0.4f)) {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    when { error.isNotBlank() -> "Cloud Store copy has an error"; synced -> "Cloud Store copy synced"; else -> "Cloud Store copy not synced yet" },
                    color = tone, style = ProfileInk.strong,
                )
                state?.let { Text(it.line(System.currentTimeMillis()), Modifier.testTag(DataSources.STATE_TAG), color = ProfileInk.mut, style = ProfileInk.small) }
                Text("this list is served by Cloud Store", color = ProfileInk.dim, style = ProfileInk.small)
                if (note == DataSources.SYNCING) Text(note, color = ProfileInk.mut, style = ProfileInk.small)
                if (error.isNotBlank()) Text("Sync failed: $error", Modifier.testTag(DataSources.ERROR_TAG), color = ProfileInk.bad, style = ProfileInk.small)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            WideButton("Sync", DataSources.SYNC_TAG, primary = true, enabled = note != DataSources.SYNCING) {
                note = DataSources.SYNCING
                scope.launch { note = withContext(Dispatchers.IO) { sync(ctx) }; tick++ }
            }
            WideButton("Open Cloud Store", DataSources.OPEN_TAG) { note = openProvider(ctx) }
        }
        SectionLine("Repositories this app uses" + list?.let { " · ${it.size}" }.orEmpty(), "Data sources")
        val empty = when {
            parsed == null -> "No copy of the list is held yet: it is served by Cloud Store."
            parsed.isFailure -> "The synced list cannot be read: update this app."
            list == null -> "No data-source declaration for this app."
            list.isEmpty() -> "This app reads no repository."
            else -> ""
        }
        if (empty.isNotEmpty()) Text(empty, color = ProfileInk.mut, style = ProfileInk.body)
        if (list?.isEmpty() == true) {
            val why = runCatching { DataSources.noneReason(json.orEmpty(), ctx.packageName) }.getOrDefault("")
            if (why.isNotBlank()) Text(why, color = ProfileInk.dim, style = ProfileInk.small)
        }
        list.orEmpty().forEach { SourceCard(it) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SourceCard(s: DataSources.Source) {
    val uri = LocalUriHandler.current
    ProfileCard(Modifier.fillMaxWidth().testTag(DataSources.tag(s.repo)).clickable { runCatching { uri.openUri(s.url) } }) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Filled.Description, contentDescription = null, tint = ProfileInk.mut, modifier = Modifier.size(16.dp))
                Text(buildAnnotatedString {
                    withStyle(SpanStyle(color = ProfileInk.mut)) { append("${s.owner} / ") }
                    withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(s.repo) }
                }, Modifier.weight(1f), style = ProfileInk.body)
                Row(
                    Modifier.border(1.dp, ProfileInk.line, RoundedCornerShape(10.dp)).padding(horizontal = 7.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Icon(if (s.visibility == "public") Icons.Filled.Public else Icons.Filled.Lock, contentDescription = null, tint = ProfileInk.mut, modifier = Modifier.size(10.dp))
                    Text(s.visibility, color = ProfileInk.mut, style = ProfileInk.small)
                }
            }
            Text(s.data, color = ProfileInk.mut, style = ProfileInk.body)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Tag(s.role, Color(0xFF7C6CFF), Color(0xFFB7ADFF))
                Tag("via " + s.transport, Color(0xFF2FB6FF), Color(0xFF8DD6FF))
            }
        }
    }
}

@Composable
private fun Tag(text: String, fill: Color, ink: Color) {
    Text(text, Modifier.background(fill.copy(alpha = 0.12f), RoundedCornerShape(10.dp)).padding(horizontal = 8.dp, vertical = 2.dp), color = ink, style = ProfileInk.small)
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

internal fun readStatus(ctx: Context): DataSources.Status = runCatching {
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
internal fun openProvider(ctx: Context): String {
    val launch = ctx.packageManager.getLaunchIntentForPackage(DataSources.PROVIDER_PACKAGE) ?: return "Cloud Store is not installed"
    return runCatching { ctx.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.fold({ "" }, { "Cloud Store cannot be opened" })
}
