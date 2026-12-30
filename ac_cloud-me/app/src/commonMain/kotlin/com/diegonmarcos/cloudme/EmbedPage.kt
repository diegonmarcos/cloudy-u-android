package com.diegonmarcos.cloudme

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.FleetRequest
import com.diegonmarcos.fleet.platform.HostedWebView
import com.diegonmarcos.fleet.platform.WebHost
import com.diegonmarcos.fleet.platform.WebPane
import kotlinx.serialization.json.JsonObject

/** What a `fragment web` block means to a page in a browser. */
internal data class Embed(val url: String, val link: String, val repo: RepoViews.Ref?, val views: List<String>) {
    companion object {
        /** A bundled page (a path in data/web) is served beside the app under web/; a site's URL takes the declared embed parameter. */
        fun of(block: JsonObject, rules: List<EmbedUrl.Rule>): Embed {
            val raw = block.str("url")
            val url = if (raw.startsWith("https://")) EmbedUrl.apply(raw, rules) else "web/$raw"
            val repo = RepoViews.parse(block.str("repo").ifEmpty { raw })
            val views = RepoViews.declared(block.list("views").map { it.text })
            return Embed(url, block.str("link"), repo, if (repo != null && RepoViews.GH in views) views else emptyList())
        }

        /** True: the site of [url] forbids being shown inside another page (build.json::web.frame_refused), so it opens in its own tab. */
        fun refused(url: String, hosts: List<String>) = url.startsWith("https://") && url.removePrefix("https://").substringBefore('/').substringBefore('?') in hosts
    }
}

private fun viewName(view: String) = when (view) {
    RepoViews.HTML -> "README.html"
    RepoViews.GH -> "GH Repo Page"
    RepoViews.CANVAS -> "README.canvas"
    RepoViews.MD -> "README.md"
    else -> "Site"
}

/** An embedded page in the browser: the same URL in a frame, its address and Open above it; a repo entry has the phone's view selector. */
@Composable
internal fun EmbedPage(platform: AppPlatform, embed: Embed, refused: List<String>, modifier: Modifier = Modifier) {
    var view by remember(embed) { mutableStateOf(embed.views.firstOrNull()) }
    Column(modifier.fillMaxSize()) {
        if (embed.views.isNotEmpty()) Row(
            Modifier.fillMaxWidth().horizontalScroll(remember { ScrollState(0) }).padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            embed.views.forEach { v -> FilterChip(selected = view == v, onClick = { view = v }, label = { Text(viewName(v), maxLines = 1) }) }
        }
        val repo = embed.repo
        val file = view?.let(RepoViews::fileOf)
        val shown = when {
            file != null && repo != null -> repo.githubBlobUrl(file)
            view == RepoViews.GH && repo != null -> embed.link.takeIf { it.startsWith("https://github.com/") } ?: repo.githubUrl()
            else -> embed.url
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(shown.removePrefix("https://"), Modifier.weight(1f), color = MeColors.textDim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            TextButton(onClick = { platform.actions.openUrl(if (shown == embed.url && embed.link.isNotBlank()) embed.link else shown) }) {
                Text("Open in new tab", color = MeColors.primary, fontSize = 12.sp)
            }
        }
        val body = Modifier.weight(1f).fillMaxWidth()
        when {
            file != null && repo != null -> RepoFile(platform, repo, view.orEmpty(), file, body)
            Embed.refused(shown, refused) -> Column(body.padding(16.dp)) {
                Text("${shown.removePrefix("https://").substringBefore('/')} does not allow its pages inside another page.", color = MeColors.textDim, fontSize = 13.sp)
                TextButton(onClick = { platform.actions.openUrl(shown) }) { Text("Open ${shown.removePrefix("https://")}", color = MeColors.primary) }
            }
            else -> WebPane(shown, body)
        }
    }
}

/** One README file of a repo, read from raw.githubusercontent.com with no credential: the HTML one drawn, the others as their text. */
@Composable
private fun RepoFile(platform: AppPlatform, repo: RepoViews.Ref, view: String, file: String, modifier: Modifier) {
    var text by remember(repo, view) { mutableStateOf<String?>(null) }
    var why by remember(repo, view) { mutableStateOf("") }
    LaunchedEffect(repo, view) {
        val r = platform.http.send(FleetRequest(repo.rawUrl(file), anonymous = true))
        if (r.ok) text = r.body else why = "$file of ${repo.slug}: " + if (r.code < 0) r.body else "HTTP ${r.code} (absent, or the repo is private)"
    }
    val t = text
    when {
        t == null -> Text(why.ifEmpty { "Loading $file…" }, modifier.padding(16.dp), color = MeColors.textDim, fontSize = 13.sp)
        view == RepoViews.HTML -> HostedWebView(remember(t) { ReadmeHost("<base href=\"${repo.baseUrl()}\" target=\"_blank\">$t") }, modifier)
        else -> SelectionContainer(modifier.verticalScroll(remember(t) { ScrollState(0) })) {
            Text(t, Modifier.padding(12.dp), color = MeColors.text, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
        }
    }
}

private class ReadmeHost(override val html: String) : WebHost {
    override fun create(context: Any): Any = error("the README frame is the browser's; the phone draws it in RepoViewerScreen")
}
