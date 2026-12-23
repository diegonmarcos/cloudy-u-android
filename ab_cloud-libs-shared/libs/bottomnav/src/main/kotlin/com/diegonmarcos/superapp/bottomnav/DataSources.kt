package com.diegonmarcos.superapp.bottomnav

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import org.json.JSONObject

/** #2264 The repositories that are an app's database, declared once for the fleet in assets/data-sources.json. Names and roles only, never content. */
public object DataSources {
    public const val ASSET: String = "data-sources.json"
    public const val ROOT_TAG: String = "appprofile:data-sources"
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

    public fun load(ctx: Context): List<Source>? =
        runCatching { forPackage(ctx.assets.open(ASSET).bufferedReader().use { it.readText() }, ctx.packageName) }.getOrNull()
}

/** The Profile sheet's "Data sources" section: one tappable row per repository, opening it on GitHub. */
@Composable
public fun DataSourcesSection(modifier: Modifier = Modifier, sources: List<DataSources.Source>? = null) {
    val ctx = LocalContext.current
    val uri = LocalUriHandler.current
    val list = sources ?: remember { DataSources.load(ctx) }
    Card(modifier.fillMaxWidth().testTag(DataSources.ROOT_TAG)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Data sources" + list?.let { " (${it.size})" }.orEmpty(), style = MaterialTheme.typography.titleSmall)
            when {
                list == null -> Text("No data-source declaration for this app.", style = MaterialTheme.typography.bodySmall)
                list.isEmpty() -> Text("This app reads no repository.", style = MaterialTheme.typography.bodySmall)
            }
            list.orEmpty().forEach { s ->
                Column(Modifier.fillMaxWidth().testTag(DataSources.tag(s.repo)).clickable { runCatching { uri.openUri(s.url) } }) {
                    Text(s.repo, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyMedium)
                    Text(s.data, style = MaterialTheme.typography.bodySmall)
                    Text(s.line, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}
