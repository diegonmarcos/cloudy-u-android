package com.diegonmarcos.cloudsearch.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import com.diegonmarcos.cloudsearch.core.CgcConfig
import com.diegonmarcos.cloudsearch.core.CgcEdge
import com.diegonmarcos.cloudsearch.core.CgcHit
import com.diegonmarcos.cloudsearch.core.CgcNode
import com.diegonmarcos.cloudsearch.core.CgcRepoStatus
import com.diegonmarcos.cloudsearch.core.Cgc
import com.diegonmarcos.cloudsearch.core.CloudConfig
import com.diegonmarcos.cloudsearch.data.FleetCalls
import com.diegonmarcos.superapp.navbartop2.NavSectionLayout
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import com.diegonmarcos.cloudsearch.fleetAppsDocument

object CgcTags {
    const val STRIP = "cgc_strip"
    const val QUERY = "cgc_query"
    const val SEARCH = "cgc_search"
    const val STATUS = "cgc_status"
    fun repo(id: String) = "cgc_repo_$id"
    fun hit(i: Int) = "cgc_hit_$i"
    fun node(i: Int) = "cgc_node_$i"
    fun web(key: String) = "cgc_web_$key"
    fun drive(key: String) = "cgc_drive_$key"
    fun edge(i: Int) = "cgc_edge_$i"
    const val REPOS_PAGE = "cgc_repos"
    fun group(id: String) = "cgc_group_$id"
    fun row(id: String, repo: String) = "cgc_row_${id}_$repo"
}

/** What one code-index section remembers while the app is up: the repo, the query and the last answer of each mode. */
class CgcModel(val ix: CgcConfig.Index) {
    var repo by mutableStateOf(ix.repos.first())
    var query by mutableStateOf("")
    var busy by mutableStateOf(false)
    var hits by mutableStateOf<FleetCalls.Result<CgcHit>?>(null)
    var nodes by mutableStateOf<FleetCalls.Result<CgcNode>?>(null)
    var open by mutableStateOf<CgcNode?>(null)
    var edges by mutableStateOf<FleetCalls.Result<CgcEdge>?>(null)
}

/**
 * #1197 CGC: Cloud CGC (the public index) and Me CGC (the private one), one row each in the section's second row, the same page over a
 * different declared index (build.json::search.cgc); each row's Semantic and Graph RAG pages are the index's semantic_page and
 * graph_page. Each page is one LazyColumn, the only vertical scroller.
 */
@Composable
fun CgcSection(state: SearchState) {
    val cfg = state.cfg.cgc
    val page = state.cgcPage
    val hit = cfg?.indexOfPage(page)
    val decl = NAV.section("cgc") ?: return
    NavSectionLayout(
        section = decl,
        selectedId = page,
        onSelect = { state.cgcPage = it.id },
        modifier = Modifier.fillMaxSize().testTag(CgcTags.STRIP),
        dark = state.dark,
        surface = NAV.stripSurface("cgc", state.dark),
    ) {
        Box(Modifier.fillMaxSize().testTag(Tags.page("cgc_$page"))) {
            if (cfg != null && page == CgcTags.REPOS_PAGE) CgcRepos(state, cfg)
            else if (cfg == null || hit == null) Text(str("cgc_none"), Modifier.padding(Metrics.gutter), color = LocalGlass.current.text2)
            else CgcPage(state, cfg, hit.first, state.cgc(hit.first.id), hit.second)
        }
    }
}

/**
 * #2502 Repos: each index's repositories with their graph and semantic index, asked from the servers when the page opens (nothing is
 * baked in). The public index and the private one are two groups; the private rows need the Cloud Account sign-in. A row opens the
 * index's Semantic page on that repository.
 */
@Composable
private fun CgcRepos(state: SearchState, cfg: CgcConfig) {
    val g = LocalGlass.current
    val fleet = state.services.fleet
    val shown = remember { mutableStateMapOf<String, FleetCalls.Result<CgcRepoStatus>>() }
    LaunchedEffect(Unit) {
        cfg.indexes.forEach { ix -> launch { shown[ix.id] = state.services.io { fleet.repos(cfg, ix) } } }
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = Metrics.gutter, end = Metrics.gutter, top = Metrics.small, bottom = Metrics.contentBottom),
        verticalArrangement = Arrangement.spacedBy(Metrics.small),
    ) {
        cfg.indexes.forEach { ix ->
            val r = shown[ix.id]
            item(key = "group_" + ix.id) {
                val title = str(if (ix.needsAccount) "cgc_repos_private" else "cgc_repos_public")
                val note = when {
                    r == null -> str("cgc_busy")
                    r.kind == FleetCalls.Kind.OK -> str("cgc_repos_count", r.items.size, r.via)
                    else -> str("cgc_unavailable", r.detail)
                }
                Text("$title · $note", Modifier.testTag(CgcTags.group(ix.id)), color = g.text, style = Type.style(Type.small, FontWeight.SemiBold))
            }
            items(r?.items.orEmpty(), key = { ix.id + "/" + it.repo }) { s ->
                GlassCard(
                    Modifier.testTag(CgcTags.row(ix.id, s.repo)).clickable {
                        state.cgc(ix.id).repo = s.repo
                        state.cgcPage = ix.semanticPage
                    },
                ) {
                    Text(s.repo, color = g.text, style = Type.style(Type.body, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (!s.indexed) Text(str("cgc_repos_not_indexed"), color = g.text2, style = Type.style(Type.tiny))
                    else {
                        Text(str("cgc_repos_graph", count(s.nodes), count(s.edges), s.graphAt.ifEmpty { "-" }), color = g.text2, style = Type.style(Type.tiny))
                        Text(str("cgc_repos_semantic", count(s.chunks), s.model.ifEmpty { "-" }, s.semanticAt.ifEmpty { "-" }), color = g.text2, style = Type.style(Type.tiny))
                    }
                }
            }
        }
    }
}

private fun count(n: Long?): String = n?.toString() ?: "-"

@Composable
private fun CgcPage(state: SearchState, cfg: CgcConfig, ix: CgcConfig.Index, m: CgcModel, graph: Boolean) {
    val g = LocalGlass.current
    val scope = rememberCoroutineScope()
    val drivePkg = remember { CloudConfig.fleetApps(fleetAppsDocument()).firstOrNull { it.id == ix.driveFleet }?.pkg }
    val fleet = state.services.fleet
    fun run() {
        val q = m.query.trim()
        if (q.isEmpty() || m.busy) return
        m.busy = true; m.open = null; m.edges = null
        scope.launch {
            if (graph) m.nodes = state.services.io { fleet.graph(cfg, ix, m.repo, q) }
            else m.hits = state.services.io { fleet.semantic(cfg, ix, m.repo, q) }
            m.busy = false
        }
    }
    fun openNode(n: CgcNode) { relations(state, scope, m, fleet, cfg, ix, n) }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = Metrics.gutter, end = Metrics.gutter, top = Metrics.small, bottom = Metrics.contentBottom),
        verticalArrangement = Arrangement.spacedBy(Metrics.small),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(Metrics.small)) {
                Row(horizontalArrangement = Arrangement.spacedBy(Metrics.gap), verticalAlignment = Alignment.CenterVertically) {
                    GlassField(
                        m.query, { m.query = it },
                        str(if (graph) "cgc_graph_hint" else "cgc_semantic_hint"), CgcTags.QUERY,
                        Modifier.weight(1f), onSearch = { run() },
                    )
                    Chip(str("cgc_search"), CgcTags.SEARCH, accent = true) { run() }
                }
                ChipRow { (ix.repos + m.repo).distinct().forEach { r -> Chip(r, CgcTags.repo(r), selected = r == m.repo) { m.repo = r } } }
                // Read here, in the item, from the state itself: an item that only captured the answer would not follow it.
                val shown: FleetCalls.Result<*>? = if (graph) m.nodes else m.hits
                Text(statusLine(ix, shown, m.busy, graph), Modifier.testTag(CgcTags.STATUS), color = g.text2, style = Type.style(Type.tiny))
                if (ix.needsAccount && shown == null) Text(str("cgc_account_hint"), color = g.text2, style = Type.style(Type.tiny))
            }
        }
        if (graph) {
            m.open?.let { n ->
                item {
                    val (callers, callees) = Cgc.split(n.id, m.edges?.items.orEmpty())
                    GlassCard {
                        Text(n.id, color = g.text, style = Type.style(Type.body, FontWeight.Bold))
                        if (n.description.isNotBlank()) Text(n.description, color = g.text2, style = Type.style(Type.small), maxLines = 3, overflow = TextOverflow.Ellipsis)
                        Text(str("cgc_relations"), color = g.text2, style = Type.style(Type.label, FontWeight.Bold))
                        val rel = m.edges
                        if (rel != null && rel.kind != FleetCalls.Kind.OK) Text(relationsNote(rel), color = g.text2, style = Type.style(Type.small))
                        Text(str("cgc_callers", callers.size), color = g.text, style = Type.style(Type.small, FontWeight.SemiBold))
                        callers.forEachIndexed { i, e -> EdgeRow(i, e.source, e.type) { openNode(CgcNode(e.source, m.repo, e.source, "", "")) } }
                        Text(str("cgc_callees", callees.size), color = g.text, style = Type.style(Type.small, FontWeight.SemiBold))
                        callees.forEachIndexed { i, e -> EdgeRow(100 + i, e.target, e.type) { openNode(CgcNode(e.target, m.repo, e.target, "", "")) } }
                    }
                }
            }
            val nodes = m.nodes?.items.orEmpty()
            items(nodes.withIndex().toList(), key = { it.index }) { (i, n) ->
                GlassCard(Modifier.testTag(CgcTags.node(i)), onClick = { openNode(n) }) {
                    Text(n.path, color = g.text, style = Type.style(Type.body, FontWeight.SemiBold), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (n.kind.isNotBlank() || n.description.isNotBlank()) Text(listOf(n.kind, n.description).filter { it.isNotBlank() }.joinToString(" · "), color = g.text2, style = Type.style(Type.tiny), maxLines = 3, overflow = TextOverflow.Ellipsis)
                    OpenChips(state, "n$i", ix, m.repo, n.path, null, drivePkg)
                }
            }
        } else {
            val hits = m.hits?.items.orEmpty()
            items(hits.withIndex().toList(), key = { it.value.repo + "/" + it.value.path + ":" + (it.value.line ?: 0) + "#" + it.index }) { (i, h) ->
                GlassCard(Modifier.testTag(CgcTags.hit(i))) {
                    Text(h.repo + "/" + h.path + (h.line?.let { ":$it" } ?: ""), color = g.text, style = Type.style(Type.body, FontWeight.SemiBold), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (h.symbols.isNotEmpty()) Text(h.symbols.take(6).joinToString(", "), color = g.accent, style = Type.style(Type.tiny), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (h.snippet.isNotBlank()) Text(h.snippet, color = g.text2, style = Type.style(Type.small), maxLines = 6, overflow = TextOverflow.Ellipsis)
                    OpenChips(state, "h$i", ix, h.repo, h.path, h.line, drivePkg)
                }
            }
        }
    }
}

private fun relations(state: SearchState, scope: CoroutineScope, m: CgcModel, fleet: FleetCalls, cfg: CgcConfig, ix: CgcConfig.Index, n: CgcNode) {
    m.open = n; m.edges = null
    scope.launch { m.edges = state.services.io { fleet.related(cfg, ix, m.repo, n.id) } }
}

@Composable
private fun EdgeRow(i: Int, other: String, type: String, onClick: () -> Unit) {
    val g = LocalGlass.current
    Text(
        other + if (type.isBlank()) "" else " · $type", color = g.accent, style = Type.style(Type.small), maxLines = 2, overflow = TextOverflow.Ellipsis,
        modifier = Modifier.fillMaxWidth().testTag(CgcTags.edge(i)).clickable(onClick = onClick),
    )
}

/** Open a result in the web (Cloud Browser, else the system browser) or hand over to Cloud Drive. */
@Composable
private fun OpenChips(state: SearchState, key: String, ix: CgcConfig.Index, repo: String, path: String, line: Int?, drivePkg: String?) {
    Row(horizontalArrangement = Arrangement.spacedBy(Metrics.gap)) {
        Chip(str("cgc_open_web"), CgcTags.web(key), icon = "ph_arrow_square_out") { state.services.open(ix.web(repo, path, line)) }
        if (drivePkg != null && state.services.installed(drivePkg) != null) Chip(str("cgc_open_drive"), CgcTags.drive(key)) { state.services.launch(drivePkg) }
    }
}

@Composable
private fun relationsNote(r: FleetCalls.Result<CgcEdge>): String = when (r.kind) {
    FleetCalls.Kind.EMPTY -> str("cgc_related_none")
    FleetCalls.Kind.UNAVAILABLE -> str("cgc_unavailable", r.detail)
    FleetCalls.Kind.REFUSED -> str("cgc_refused", r.detail)
    else -> str("cgc_note", r.detail)
}

/** The one line under the field: what the last query came to, in the service's own words where it gave any. */
@Composable
private fun statusLine(ix: CgcConfig.Index, r: FleetCalls.Result<*>?, busy: Boolean, graph: Boolean): String = when {
    busy -> str("cgc_busy")
    r == null -> str("cgc_idle")
    else -> when (r.kind) {
        FleetCalls.Kind.OK -> str(if (graph) "cgc_nodes" else "cgc_hits", r.items.size, r.via)
        FleetCalls.Kind.EMPTY -> if (ix.needsAccount) str("cgc_private_empty", r.detail.ifBlank { str("cgc_no_health") }) else str("cgc_empty", ix.label)
        FleetCalls.Kind.UNAVAILABLE -> str("cgc_unavailable", r.detail)
        FleetCalls.Kind.REFUSED -> if (ix.needsAccount) str("cgc_private_not_built", r.detail) else str("cgc_refused", r.detail)
        FleetCalls.Kind.NOTE -> if (ix.needsAccount) str("cgc_private_not_built", r.detail) else str("cgc_note", r.detail)
    }
}
