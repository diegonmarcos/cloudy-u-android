package com.diegonmarcos.cloudkgstore.ui

import com.diegonmarcos.cloudkgstore.str
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.diegonmarcos.cloudkgstore.KgApps
import com.diegonmarcos.cloudkgstore.KgCalls
import com.diegonmarcos.cloudkgstore.KgConfig
import com.diegonmarcos.cloudkgstore.KgPage
import com.diegonmarcos.cloudkgstore.KgHost
import com.diegonmarcos.cloudsearch.core.CgcConfig
import com.diegonmarcos.cloudsearch.core.CgcEdge
import com.diegonmarcos.cloudsearch.core.CgcHit
import com.diegonmarcos.cloudsearch.core.CgcNode
import com.diegonmarcos.cloudsearch.core.Cgc
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** The Cloud section's pages: [page.kind] picks the reader, the kg dataset says what it is told. */
@Composable
fun CloudPage(page: KgPage, host: KgHost) {
    when (page.kind) {
        KgConfig.KIND_BINARY -> BinaryPage(page, host)
        KgConfig.KIND_DEBUG -> DebugPage(page, host)
        KgConfig.KIND_MCP -> McpPage(page, host)
        KgConfig.KIND_CONSOLE -> ConsolePage(page, host)
        KgConfig.KIND_CODE -> CodePage(host)
        KgConfig.KIND_CGC -> CgcPage(host)
        KgConfig.KIND_SEMANTIC -> CgcQueryPage(page, host, graph = false)
        KgConfig.KIND_GRAPH -> CgcQueryPage(page, host, graph = true)
    }
}

/** Runs [block] off the main thread and hands the result back. */
private fun <T> CoroutineScope.io(host: KgHost, block: () -> T, done: (T) -> Unit) {
    launch { done(host.io(block)) }
}

// ── Application ▸ Binary ──────────────────────────────────────────────────────────────────────────

@Composable
private fun BinaryPage(page: KgPage, host: KgHost) {
    var q by rememberSaveable { mutableStateOf("") }
    var probe by remember { mutableStateOf<KgCalls.Result<KgCalls.Reply>?>(null) }
    var busy by remember { mutableStateOf(true) }
    LaunchedEffect(page.id) {
        probe = host.io { host.calls.request(page.service, KgCalls.METHOD_GET, page.probePath, "") }
        busy = false
    }
    val rows = KgApps.filter(host.apps, q)
    Column(Modifier.fillMaxSize()) {
        KgQueryBar(q, { q = it }, str("binary_hint"), false, {}, null)
        KgNote(str("binary_probe", page.service, page.probePath) + " " + statusText(probe, busy), isError(probe))
        if (rows.isEmpty()) KgNote(str("binary_none"))
        LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
            items(rows, key = { it.id }) { a ->
                KgRow(
                    a.name.ifBlank { a.label }, a.pkg + if (a.version.isBlank()) "" else " · " + a.version,
                    listOf(a.asset, a.image).filter { it.isNotBlank() }.joinToString(" · "),
                    onClick = if (a.releaseUrl.isBlank()) null else ({ host.open(a.releaseUrl) }),
                )
            }
        }
    }
}

// ── Application ▸ Web/Debug ───────────────────────────────────────────────────────────────────────

@Composable
private fun DebugPage(page: KgPage, host: KgHost) {
    var q by rememberSaveable { mutableStateOf("") }
    val rows = KgApps.debugRows(host.apps, host.ports, q)
    Column(Modifier.fillMaxSize()) {
        KgQueryBar(q, { q = it }, str("binary_hint"), false, {}, null)
        KgNote(str("debug_summary", rows.count { it.port != null }, rows.size))
        LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
            items(rows, key = { it.app.id }) { r ->
                KgRow(
                    r.app.name.ifBlank { r.app.label }, r.app.pkg,
                    if (r.port != null) str("debug_port", r.port, KgApps.gatewayRoute(page.gatewayRoute, r.app)) else page.missing,
                    onClick = if (r.app.repoUrl.isBlank()) null else ({ host.open(r.app.repoUrl) }),
                )
            }
        }
    }
}

// ── MCP (both groups) ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun McpPage(page: KgPage, host: KgHost) {
    if (page.services.isEmpty()) {
        Column(Modifier.fillMaxSize().padding(8.dp)) { KgNote(page.missing) }
        return
    }
    var results by remember { mutableStateOf<Map<String, KgCalls.Result<KgCalls.Tool>>>(emptyMap()) }
    var busy by remember { mutableStateOf(true) }
    LaunchedEffect(page.id) {
        val got = host.io { page.services.associateWith { host.calls.tools(it) } }
        results = got
        busy = false
    }
    LazyColumn(Modifier.fillMaxSize()) {
        page.services.forEach { s ->
            val r = results[s]
            item(key = "h-$s") { KgHeading(s) }
            item(key = "n-$s") { KgNote(statusText(r, busy, "mcp_empty"), isError(r)) }
            items(r?.items.orEmpty(), key = { "t-" + it.service + "-" + it.name }) { t ->
                KgRow(t.name, t.description, if (t.inputs.isEmpty()) "" else str("mcp_inputs", t.inputs.joinToString(", ")))
            }
        }
    }
}

// ── API consoles (Data, Debug) ────────────────────────────────────────────────────────────────────

@Composable
private fun ConsolePage(page: KgPage, host: KgHost) {
    val scope = rememberCoroutineScope()
    var service by rememberSaveable(page.id) { mutableStateOf(page.services.firstOrNull().orEmpty()) }
    var method by rememberSaveable(page.id) { mutableStateOf(page.methods.firstOrNull() ?: KgCalls.METHOD_GET) }
    val paths = host.calls.services[service]?.consolePaths().orEmpty()
    var path by rememberSaveable(page.id, service) { mutableStateOf(paths.firstOrNull().orEmpty()) }
    var body by rememberSaveable(page.id) { mutableStateOf("") }
    var result by remember { mutableStateOf<KgCalls.Result<KgCalls.Reply>?>(null) }
    var busy by remember { mutableStateOf(false) }
    fun send() {
        busy = true
        scope.io(host, { host.calls.request(service, method, path, if (method == KgCalls.METHOD_POST) body else "") }) { result = it; busy = false }
    }
    Column(Modifier.fillMaxSize()) {
        KgChips(page.services.map { it to it }, service) { service = it; result = null }
        KgChips(page.methods.map { it to it }, method) { method = it }
        KgChips(paths.map { it to it }, path) { path = it }
        KgQueryBar(path, { path = it }, str("console_path"), busy, ::send, "send")
        if (method == KgCalls.METHOD_POST) {
            KgQueryBar(body, { body = it }, str("console_body"), busy, ::send, "send")
        }
        if (page.services.none { host.calls.services.containsKey(it) }) KgNote(str("console_missing"), true)
        KgNote(statusText(result, busy), isError(result))
        val reply = result?.items?.firstOrNull()
        if (reply != null) {
            KgNote(str("console_http", reply.code))
            LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
                item { KgNote(reply.body.take(host.kg.responseChars), mono = true) }
            }
        }
    }
}

// ── Repo ▸ Code ───────────────────────────────────────────────────────────────────────────────────

@Composable
private fun CodePage(host: KgHost) {
    var q by rememberSaveable { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    val cloud = host.search.cloud
    val none = str("code_nothing")
    val opened = str("code_opened")
    Column(Modifier.fillMaxSize()) {
        KgQueryBar(q, { q = it }, str("code_hint"), false, {
            val url = cloud?.codeUrl(q)
            if (url == null) note = none else { host.open(url); note = opened + " " + url }
        })
        if (cloud == null) KgNote(str("code_undeclared"), true)
        KgNote(str("code_body", cloud?.codeOwner.orEmpty()))
        KgNote(note)
    }
}

// ── Repo ▸ CGC ────────────────────────────────────────────────────────────────────────────────────

@Composable
private fun CgcPage(host: KgHost) {
    val indexes = host.search.cgc?.indexes.orEmpty()
    var health by remember { mutableStateOf<Map<String, KgCalls.Result<String>>>(emptyMap()) }
    var busy by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        health = host.io { indexes.associate { it.id to host.calls.health(it) } }
        busy = false
    }
    if (indexes.isEmpty()) {
        Column(Modifier.fillMaxSize()) { KgNote(str("cgc_undeclared"), true) }
        return
    }
    LazyColumn(Modifier.fillMaxSize()) {
        indexes.forEach { ix ->
            val h = health[ix.id]
            item(key = "h-" + ix.id) { KgHeading(ix.label + " · " + ix.service) }
            item(key = "n-" + ix.id) {
                val line = if (h != null && h.kind == KgCalls.Kind.OK) str("cgc_health", h.items.firstOrNull().orEmpty(), h.via) else statusText(h, busy)
                KgNote(line, isError(h))
            }
            items(ix.repos, key = { "r-" + ix.id + "-" + it }) { repo -> KgRow(repo, ix.web(repo, "", null).substringBefore("/blob/"), onClick = { host.open(ix.web(repo, "", null).substringBefore("/blob/")) }) }
        }
    }
}

// ── Repo ▸ API Semantic / API GraphRAG ────────────────────────────────────────────────────────────

@Composable
private fun CgcQueryPage(page: KgPage, host: KgHost, graph: Boolean) {
    val cfg = host.search.cgc
    val indexes = cfg?.indexes.orEmpty()
    if (cfg == null || indexes.isEmpty()) {
        Column(Modifier.fillMaxSize()) { KgNote(str("cgc_undeclared"), true) }
        return
    }
    val scope = rememberCoroutineScope()
    var ixId by rememberSaveable(page.id) { mutableStateOf(indexes.first().id) }
    val ix = indexes.firstOrNull { it.id == ixId } ?: indexes.first()
    var repo by rememberSaveable(page.id, ix.id) { mutableStateOf(ix.repos.first()) }
    var q by rememberSaveable(page.id) { mutableStateOf("") }
    var hits by remember { mutableStateOf<KgCalls.Result<CgcHit>?>(null) }
    var scores by remember { mutableStateOf<KgCalls.Result<Double>?>(null) }
    var nodes by remember { mutableStateOf<KgCalls.Result<CgcNode>?>(null) }
    var openNode by remember { mutableStateOf<CgcNode?>(null) }
    var edges by remember { mutableStateOf<KgCalls.Result<CgcEdge>?>(null) }
    var busy by remember { mutableStateOf(false) }
    fun go() {
        if (q.isBlank()) return
        busy = true; openNode = null; edges = null
        if (graph) scope.io(host, { host.calls.graph(ix, repo, q) }) { nodes = it; busy = false }
        else scope.io(host, {
            val h = host.calls.semantic(ix, repo, q)
            val sc = page.rerank?.let { r -> if (h.kind == KgCalls.Kind.OK) host.calls.rerank(r, q, h.items.map { it.snippet.ifBlank { it.path } }) else null }
            h to sc
        }) { (h, sc) -> hits = h; scores = sc; busy = false }
    }
    // The hits in the reranker's order when it answered, else in the code index's.
    val ordered = hits?.items.orEmpty().let { list ->
        val s = scores
        if (s != null && s.kind == KgCalls.Kind.OK && s.items.size == list.size) list.zip(s.items).sortedByDescending { it.second }.map { it.first } else list
    }
    Column(Modifier.fillMaxSize()) {
        KgChips(indexes.map { it.id to it.label }, ix.id) { ixId = it; hits = null; nodes = null; scores = null }
        KgChips(ix.repos.map { it to (ix.repoNames[it] ?: it) }, repo) { repo = it }
        KgQueryBar(q, { q = it }, str(if (graph) "graph_hint" else "semantic_hint"), busy, ::go)
        val main: KgCalls.Result<*>? = if (graph) nodes else hits
        KgNote(statusText(main, busy, if (ix.needsAccount) "cgc_private_empty" else "status_empty"), isError(main))
        if (!graph) {
            val s = scores
            if (s != null) KgNote(
                if (s.kind == KgCalls.Kind.OK) str("semantic_reranked", s.via) else str("semantic_not_reranked", s.detail.ifBlank { str("status_empty") }),
                false,
            )
        }
        LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
            if (graph) {
                items(nodes?.items.orEmpty()) { n ->
                    KgRow(n.path, n.kind, n.description, onClick = {
                        openNode = n; edges = null
                        scope.io(host, { host.calls.related(ix, repo, n.id) }) { edges = it }
                    })
                    if (openNode?.id == n.id) {
                        val e = edges
                        KgNote(statusText(e, e == null, "cgc_related_none"), isError(e))
                        val (callers, callees) = Cgc.split(n.id, e?.items.orEmpty())
                        callers.forEach { KgRow(str("graph_from", it.source), it.type, it.description) }
                        callees.forEach { KgRow(str("graph_to", it.target), it.type, it.description) }
                    }
                }
            } else {
                items(ordered) { h ->
                    KgRow(h.path + (h.line?.let { ":$it" } ?: ""), h.snippet, h.symbols.joinToString(", "), onClick = { host.open(ix.web(h.repo, h.path, h.line)) })
                }
            }
        }
    }
}
