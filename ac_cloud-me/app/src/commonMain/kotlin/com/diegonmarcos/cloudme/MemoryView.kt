package com.diegonmarcos.cloudme

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.fleet.platform.FleetClock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** One GET of an am-api read path, however the host reaches it. */
internal typealias MemoryFetch = suspend (path: String) -> MemoryRead

@OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
private val pretty = Json { prettyPrint = true; prettyPrintIndent = "  " }

/**
 * #2098 P6/P8 Configs > Memory: the Agents Memory audit page (design section 13), dense operations-console style, five
 * tabs: Entries (table: scope, type, repo/child, status, author, updated, age, ticket; search, filters, sort; detail with
 * body and front matter), Ledger (who remembered what, filter by op and author), Review (proposed / disputed / stale),
 * Health (index tokens against caps, counts, orphans, duplicates, lint, last commit, writer state) and Declarations (the
 * schema the agents obey). READ-ONLY: the phone never writes memory (owner decision Q8); promote and reject happen in a
 * desktop or cloud session. Status lines show the real fetch result (HTTP code or "no route"), never a proxy.
 */
private object MemC {
    val bg = Color(0xFF0B0F14); val panel = Color(0xFF10161D); val line = Color(0xFF243040)
    val accent = Color(0xFF3DAEE9); val warn = Color(0xFFE5C07B); val danger = Color(0xFFED5565)
    val text = Color(0xFFD7DEE6); val dim = Color(0xFF8A97A6); val ok = Color(0xFF7FC97F)
}

@Composable
internal fun MemoryView(fetch: MemoryFetch, modifier: Modifier = Modifier) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    Column(modifier.fillMaxSize().background(MemC.bg).testTag("memory-screen")) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            MemoryModel.TABS.forEachIndexed { i, t -> Chip(t, i == tab, onClick = { tab = i }) }
        }
        Text("Read-only on the phone: agents propose, a desktop or cloud session promotes (#2098).", color = MemC.dim, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 8.dp))
        Box(Modifier.fillMaxSize()) {
            when (tab) {
                0 -> EntriesTab(fetch)
                1 -> LedgerTab(fetch)
                2 -> ReviewTab(fetch)
                3 -> HealthTab(fetch)
                else -> DeclarationsTab(fetch)
            }
        }
    }
}

@Composable
private fun Chip(label: String, on: Boolean, onClick: () -> Unit) {
    Text(label, color = if (on) MemC.bg else MemC.text, fontSize = 12.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
        modifier = Modifier.background(if (on) MemC.accent else MemC.panel, RoundedCornerShape(4.dp)).border(1.dp, MemC.line, RoundedCornerShape(4.dp))
            .clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 5.dp))
}

@Composable
private fun rememberFetch(fetch: MemoryFetch, path: String, key: Any = path): MemoryRead? {
    var st by remember(key) { mutableStateOf<MemoryRead?>(null) }
    LaunchedEffect(key) { st = fetch(path) }
    return st
}

@Composable
private fun StatusLine(st: MemoryRead?) {
    val (txt, col) = when {
        st == null -> "loading..." to MemC.dim
        st.code in 200..299 -> st.note to MemC.ok
        else -> st.note to MemC.danger
    }
    Text(txt, color = col, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp).testTag("memory-status"))
}

@Composable
private fun Cell(t: String, w: Int, col: Color = MemC.text, bold: Boolean = false) {
    Text(t, color = col, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
        modifier = Modifier.width(w.dp).padding(end = 6.dp))
}

private fun statusColor(s: String) = when (s) { "active" -> MemC.ok; "stale", "proposed" -> MemC.warn; "disputed", "rejected" -> MemC.danger; else -> MemC.dim }

@Composable
private fun EntriesTab(fetch: MemoryFetch) {
    val st = rememberFetch(fetch, "/entries")
    val all = remember(st) { st?.body?.takeIf { st.code in 200..299 }?.let { runCatching { MemoryModel.entries(it) }.getOrNull() }.orEmpty() }
    var q by rememberSaveable { mutableStateOf("") }
    var scope by rememberSaveable { mutableStateOf<String?>(null) }
    var status by rememberSaveable { mutableStateOf<String?>(null) }
    var type by rememberSaveable { mutableStateOf<String?>(null) }
    var sortBy by rememberSaveable { mutableStateOf("updated") }
    var desc by rememberSaveable { mutableStateOf(true) }
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    val now = remember { FleetClock.nowMs() }
    Column(Modifier.fillMaxSize()) {
        StatusLine(st)
        BasicTextField(q, { q = it }, singleLine = true, textStyle = TextStyle(color = MemC.text, fontSize = 13.sp), cursorBrush = SolidColor(MemC.accent),
            modifier = Modifier.fillMaxWidth().padding(6.dp).background(MemC.panel, RoundedCornerShape(4.dp)).border(1.dp, MemC.line, RoundedCornerShape(4.dp)).padding(8.dp).testTag("memory-search"),
            decorationBox = { inner -> if (q.isEmpty()) Text("search name, description, id, tags, author", color = MemC.dim, fontSize = 13.sp); inner() })
        fun opts(sel: (MemoryModel.Entry) -> String) = all.map(sel).distinct().sorted()
        FilterRow("scope", opts { it.scope }, scope) { scope = it }
        FilterRow("status", opts { it.status }, status) { status = it }
        FilterRow("type", opts { it.type }, type) { type = it }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("sort", color = MemC.dim, fontSize = 11.sp, modifier = Modifier.padding(top = 5.dp))
            MemoryModel.SORTS.forEach { s -> Chip(if (s == sortBy) (if (desc) "$s ↓" else "$s ↑") else s, s == sortBy) { if (s == sortBy) desc = !desc else { sortBy = s; desc = s == "updated" } } }
        }
        val rows = MemoryModel.sort(MemoryModel.filter(all, q, scope, status, type), sortBy, desc)
        Text("${rows.size} of ${all.size} entries", color = MemC.dim, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 8.dp))
        Column(Modifier.fillMaxSize().horizontalScroll(rememberScrollState())) {
            Row(Modifier.background(MemC.panel).padding(4.dp)) {
                listOf("scope" to 44, "type" to 70, "repo / child" to 220, "status" to 74, "author" to 150, "updated" to 92, "age" to 44, "ticket" to 60, "name" to 260)
                    .forEach { (h, w) -> Cell(h, w, MemC.dim, bold = true) }
            }
            LazyColumn(Modifier.fillMaxSize()) {
                items(rows, key = { it.id }) { e ->
                    Column(Modifier.clickable { open = if (open == e.id) null else e.id }.border(0.5.dp, MemC.line).padding(4.dp).testTag("memory-row")) {
                        Row {
                            Cell(e.scope, 44); Cell(e.type, 70); Cell("${e.repo}/${e.child}", 220); Cell(e.status, 74, statusColor(e.status))
                            Cell(e.author.orEmpty(), 150); Cell(e.updated.orEmpty().take(10), 92); Cell(MemoryModel.ageDays(e.updated, now)?.let { "${it}d" } ?: "", 44)
                            Cell(e.ticket.orEmpty(), 60); Cell((if (e.sensitivity == "sealed") "[sealed] " else "") + (if (e.ownerConfirmed) "* " else "") + e.name, 260)
                        }
                        if (open == e.id) EntryDetail(fetch, e)
                    }
                }
            }
        }
    }
}

@Composable
private fun FilterRow(label: String, options: List<String>, sel: String?, onSel: (String?) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp, vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, color = MemC.dim, fontSize = 11.sp, modifier = Modifier.width(44.dp).padding(top = 5.dp))
        Chip("all", sel == null, onClick = { onSel(null) })
        options.forEach { o -> Chip(o, sel == o, onClick = { onSel(if (sel == o) null else o) }) }
    }
}

@Composable
private fun EntryDetail(fetch: MemoryFetch, e: MemoryModel.Entry) {
    val st = rememberFetch(fetch, "/entry?id=" + MemoryModel.encodeQuery(e.id), e.id)
    val d = st?.body?.takeIf { st.code in 200..299 }?.let { runCatching { MemoryModel.detail(it) }.getOrNull() }
    Column(Modifier.fillMaxWidth().background(MemC.panel).padding(6.dp).testTag("memory-detail")) {
        Text(e.description, color = MemC.text, fontSize = 12.sp)
        Text("id ${e.id}\npointer ${e.pointer}\nscope ${e.scope}  type ${e.type}  status ${e.status}  sensitivity ${e.sensitivity}  owner_confirmed ${e.ownerConfirmed}\n" +
            "created ${e.created.orEmpty()}  updated ${e.updated.orEmpty()}  review_after ${e.reviewAfter.orEmpty()}  expires ${e.expires.orEmpty()}\n" +
            "author ${e.author.orEmpty()}  session ${e.session.orEmpty()}  source ${e.source.orEmpty()}  ticket ${e.ticket.orEmpty()}\n" +
            "tags ${e.tags.joinToString(", ")}  key ${e.key.orEmpty()}  claim ${e.claim.orEmpty()}\n" +
            "supersedes ${e.supersedes.joinToString(", ")}  superseded_by ${e.supersededBy.orEmpty()}  tokens ${e.tokens}  body_sha256 ${e.bodySha256.take(12)}",
            color = MemC.dim, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
        StatusLine(st)
        if (d != null) {
            if (d.frontmatter.isNotEmpty()) Text(d.frontmatter.entries.joinToString("\n") { "${it.key}: ${it.value}" }, color = MemC.dim, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
            Text(if (d.sealed) "Sealed entry: the body is encrypted (age) and never leaves am-api in plaintext; read it on a machine holding the key." else d.body.orEmpty(),
                color = if (d.sealed) MemC.warn else MemC.text, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
        }
    }
}

@Composable
private fun LedgerTab(fetch: MemoryFetch) {
    val st = rememberFetch(fetch, "/ledger?limit=1000")
    val all = remember(st) { st?.body?.takeIf { st.code in 200..299 }?.let { runCatching { MemoryModel.ledger(it) }.getOrNull() }.orEmpty() }
    var op by rememberSaveable { mutableStateOf<String?>(null) }
    var author by rememberSaveable { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize()) {
        StatusLine(st)
        FilterRow("op", all.map { it.op }.distinct().sorted(), op) { op = it }
        FilterRow("author", all.mapNotNull { it.author }.distinct().sorted(), author) { author = it }
        val rows = all.filter { (op == null || it.op == op) && (author == null || it.author == author) }
        Text("${rows.size} of ${all.size} ledger lines (newest first)", color = MemC.dim, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 8.dp))
        Column(Modifier.fillMaxSize().horizontalScroll(rememberScrollState())) {
            Row(Modifier.background(MemC.panel).padding(4.dp)) {
                listOf("ts" to 150, "op" to 90, "id" to 300, "status" to 80, "from" to 80, "author" to 150, "session" to 60, "ticket" to 60, "reason" to 200, "hash" to 90)
                    .forEach { (h, w) -> Cell(h, w, MemC.dim, bold = true) }
            }
            LazyColumn(Modifier.fillMaxSize()) {
                items(rows) { l ->
                    Row(Modifier.border(0.5.dp, MemC.line).padding(4.dp).testTag("memory-ledger-row")) {
                        Cell(l.ts, 150); Cell(l.op, 90, MemC.accent); Cell(l.id, 300); Cell(l.status.orEmpty(), 80, statusColor(l.status.orEmpty()))
                        Cell(l.from.orEmpty(), 80); Cell(l.author.orEmpty(), 150); Cell(l.session.orEmpty(), 60); Cell(l.ticket.orEmpty(), 60)
                        Cell(listOfNotNull(l.reason, l.flags.takeIf { it.isNotEmpty() }?.joinToString("; ")).joinToString(" | "), 200); Cell(l.hashAfter.orEmpty().take(10), 90)
                    }
                }
            }
        }
    }
}

@Composable
private fun ReviewTab(fetch: MemoryFetch) {
    val st = rememberFetch(fetch, "/review")
    val all = remember(st) { st?.body?.takeIf { st.code in 200..299 }?.let { runCatching { MemoryModel.entries(it) }.getOrNull() }.orEmpty() }
    val groups = MemoryModel.reviewGroups(all)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(6.dp)) {
        StatusLine(st)
        Text("Review happens in a desktop or cloud session (am promote / reject, or POST /promote on am-api); the phone shows the queue.", color = MemC.dim, fontSize = 11.sp)
        groups.forEach { (g, list) ->
            Text("$g (${list.size})", color = statusColor(g), fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp))
            list.forEach { e ->
                Column(Modifier.fillMaxWidth().border(0.5.dp, MemC.line).padding(4.dp).testTag("memory-review-row")) {
                    Text("${e.scope} ${e.type} ${e.repo}/${e.child}  ${e.name}", color = MemC.text, fontSize = 12.sp)
                    Text("${e.description}\nauthor ${e.author.orEmpty()}  session ${e.session.orEmpty()}  ticket ${e.ticket.orEmpty()}  updated ${e.updated.orEmpty()}  review_after ${e.reviewAfter.orEmpty()}" +
                        (if (e.key != null) "\nkey ${e.key}  claim ${e.claim.orEmpty()}" else ""), color = MemC.dim, fontSize = 10.sp)
                }
            }
        }
    }
}

@Composable
private fun HealthTab(fetch: MemoryFetch) {
    val st = rememberFetch(fetch, "/health-report")
    val h = st?.body?.takeIf { st.code in 200..299 }?.let { runCatching { MemoryModel.health(it) }.getOrNull() }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(6.dp)) {
        StatusLine(st)
        if (h == null) return@Column
        Text("${h.entries} entries: " + h.counts.entries.sortedBy { it.key }.joinToString("  ") { "${it.key} ${it.value}" }, color = MemC.text, fontSize = 12.sp)
        Text("last commit ${h.lastCommit.orEmpty()}", color = MemC.dim, fontSize = 11.sp)
        Text("Index sizes (tokens estimated as chars/4) against their caps", color = MemC.accent, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
        h.sizes.forEach { s ->
            val frac = if (s.cap > 0) (s.tokens.toFloat() / s.cap).coerceIn(0f, 1f) else 0f
            Column(Modifier.fillMaxWidth().padding(vertical = 3.dp).testTag("memory-gauge")) {
                Text("${s.view}: ${s.tokens} / ${s.cap}" + if (s.over) "  OVER CAP" else "", color = if (s.over) MemC.danger else MemC.text, fontSize = 11.sp)
                Box(Modifier.fillMaxWidth().height(6.dp).background(MemC.panel)) {
                    Box(Modifier.fillMaxWidth(frac).height(6.dp).background(if (s.over) MemC.danger else if (frac > 0.85f) MemC.warn else MemC.ok))
                }
            }
        }
        Section("Orphan index pointers", h.orphans)
        Section("Entries missing from _index/entries.json", h.missingFromLookup)
        Section("Entries with an empty description", h.emptyDescriptions)
        Section("Duplicate candidates", h.duplicates.map { "${it.first}  ~  ${it.second}" })
        Section("Lint findings", h.lintFindings.map { "${it.first}: ${it.second}" })
        Section("am-api writer state", h.service.entries.sortedBy { it.key }.map { "${it.key}: ${it.value}" })
    }
}

@Composable
private fun Section(title: String, lines: List<String>) {
    Text("$title (${lines.size})", color = if (lines.isEmpty()) MemC.ok else MemC.warn, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
    lines.forEach { Text(it, color = MemC.dim, fontSize = 10.sp, fontFamily = FontFamily.Monospace) }
}

@Composable
private fun DeclarationsTab(fetch: MemoryFetch) {
    val st = rememberFetch(fetch, "/schema")
    val o = st?.body?.takeIf { st.code in 200..299 }?.let { runCatching { parseJson(it) as JsonObject }.getOrNull() }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(6.dp)) {
        StatusLine(st)
        if (o == null) return@Column
        Text("memory.schema.json v${o.str("version").toIntOrNull() ?: 0} (0_claude-sot/agents-memory): the rules every agent obeys", color = MemC.accent, fontSize = 13.sp)
        for (k in listOf("scopes", "types", "statuses", "writers", "expiry", "budgets", "sensitivity", "lifecycle", "semantic", "store", "frontmatter", "lint", "api", "hooks")) {
            val v = o[k] ?: continue
            Text(k, color = MemC.text, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp))
            Text(if (v is JsonObject) pretty.encodeToString(JsonObject.serializer(), v) else (v as? JsonPrimitive)?.content ?: v.toString(), color = MemC.dim, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
        }
    }
}
