package com.diegonmarcos.cloudc3.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.diegonmarcos.cloudc3.cloud.C3Clock
import com.diegonmarcos.cloudc3.cloud.C3Data
import com.diegonmarcos.cloudc3.cloud.C3Doc
import com.diegonmarcos.superapp.uikit.KitStoreRow
import com.diegonmarcos.superapp.uikit.LocalKitPalette
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

object DeployActionTags {
    const val ROOT = "deploy_actions"
    const val LIST = "deploy_actions_list"
    const val REFRESH = "deploy_actions_refresh"
    const val SEARCH = "deploy_actions_search"
    const val WATCH = "deploy_watch"
    fun run(id: String) = "deploy_run_now_$id"
    fun type(id: String) = "deploy_type_${id.ifEmpty { "all" }}"
    fun result(id: String) = "deploy_result_${id.ifEmpty { "all" }}"
    fun export(id: String) = "deploy_export_$id"
    fun group(id: String) = "deploy_group_$id"
    fun engine(id: String) = "deploy_engine_$id"
    fun run(id: Long) = "deploy_run_$id"
    fun filter(id: String) = "deploy_watch_$id"
}

/** Cycles one watcher filter through "all" and the values present. */
private fun next(current: String, values: List<String>): String = (listOf("") + values).let { it[(it.indexOf(current) + 1) % it.size] }

/**
 * #2464 the ONE run watcher: queue position, age, status, repo / kind / host / status filters, a tap opens the run. Stores > Deploys >
 * Actions draws it with the deploy runs, Pipeline > Actions with the build runs.
 */
@Composable
fun RunWatcher(runs: List<DeployActions.Running>, onOpenUrl: (String) -> Unit, what: DeployActions.Watch) {
    val p = LocalKitPalette.current
    var f by remember(what) { mutableStateOf(DeployActions.Filter()) }
    val shown = DeployActions.filter(runs, f)
    Column(Modifier.fillMaxWidth().testTag(DeployActionTags.WATCH)) {
        Text("GHA watcher \u00B7 ${if (what == DeployActions.Watch.BUILDS) "builds" else "web and VM deploys"} \u00B7 ${shown.size} runs", color = p.accent, fontSize = KitStoreRow.body, fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.tight))
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = KitStoreRow.padH)) {
            DeployChip("Repo: ${f.repo.ifEmpty { "all" }}", f.repo.isNotEmpty(), DeployActionTags.filter("repo")) { f = f.copy(repo = next(f.repo, runs.map { it.repo }.distinct())) }
            DeployChip("Kind: ${f.kind.ifEmpty { "all" }}", f.kind.isNotEmpty(), DeployActionTags.filter("kind")) { f = f.copy(kind = next(f.kind, runs.map { it.kind }.distinct())) }
            DeployChip("Host: ${f.host.ifEmpty { "all" }}", f.host.isNotEmpty(), DeployActionTags.filter("host")) { f = f.copy(host = next(f.host, runs.map { it.host }.distinct())) }
            DeployChip("Status: ${f.status.ifEmpty { "all" }}", f.status.isNotEmpty(), DeployActionTags.filter("status")) { f = f.copy(status = next(f.status, runs.map { it.status }.distinct())) }
        }
        shown.forEach { r ->
            Column(Modifier.fillMaxWidth().clickable { onOpenUrl(r.url) }.padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.tight).testTag(DeployActionTags.run(r.runId))) {
                Row {
                    Text((if (r.queue > 0) "#${r.queue}  " else "\u25B6  ") + r.title, color = p.textPrimary, fontSize = KitStoreRow.body, fontWeight = FontWeight.SemiBold, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Text("${r.status} \u00B7 ${DeployActions.age(r.ageS)}", color = if (r.status == "in progress") p.ok else p.warn, fontSize = KitStoreRow.caption)
                }
                Text("${r.repo} \u00B7 ${r.kind} \u00B7 ${r.host} \u00B7 run ${r.runId} \u00B7 ${r.commit}", color = p.textSecondary, fontSize = KitStoreRow.caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (shown.isEmpty()) Text("No runs in progress or queued.", color = p.textSecondary, fontSize = KitStoreRow.caption, modifier = Modifier.padding(horizontal = KitStoreRow.padH))
    }
}

/** The page: summary, export, search, Type and Result chips, the engines grouped (a group folds), then the deploy watcher. */
@Composable
fun DeployActionsScreen(rows: List<DeployActions.Row>, running: List<DeployActions.Running>, now: Long, note: String, busy: Boolean,
    onRefresh: () -> Unit, onExport: (DeploysExport) -> Unit, onOpenUrl: (String) -> Unit,
    canDispatch: Boolean? = null, onRun: ((DeployActions.Engine) -> Unit)? = null, outcome: String = "") {
    val p = LocalKitPalette.current
    val clipboard = LocalClipboardManager.current
    var type by remember { mutableStateOf("") }
    var result by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    var folded by remember { mutableStateOf(setOf<String>()) }
    var open by remember { mutableStateOf<String?>(null) }
    var copied by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf<String?>(null) }
    var repo by remember { mutableStateOf("") }
    var host by remember { mutableStateOf("") }
    var age by remember { mutableStateOf("") }
    var sort by remember { mutableStateOf("") }
    val shown = DeployActions.sorted(DeployActions.filter(rows, type, result, query).filter {
        (repo.isEmpty() || it.engine.repo == repo) && (host.isEmpty() || it.engine.hosts == host) && DeployConsole.ageOk(age, now / 1000, it.lastRunAt)
    }, sort, now)
    fun export(id: String) {
        val view = id == "view"
        val grid = DeployActions.grid(if (id == "all") rows else shown, running, now)
        if (id == "all" || view) { clipboard.setText(AnnotatedString(DeployActions.export("md", "c3-actions", grid).text)); copied = "Copied ${grid.size - 1} rows" }
        else onExport(DeployActions.export(id, "c3-actions", grid))
    }
    Column(Modifier.fillMaxSize().nestedScroll(rememberPullRefresh(onRefresh)).testTag(DeployActionTags.ROOT)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.tight)) {
            Text("Actions \u00B7 ${rows.size} engines", color = p.textPrimary, fontSize = KitStoreRow.title, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            DeployChip(if (busy) "reading..." else "Check now", !busy, DeployActionTags.REFRESH, onRefresh)
        }
        if (note.isNotBlank()) Text(note, color = p.warn, fontSize = KitStoreRow.caption, modifier = Modifier.padding(horizontal = KitStoreRow.padH))
        if (outcome.isNotBlank()) Text(outcome, color = p.accent, fontSize = KitStoreRow.caption, modifier = Modifier.padding(horizontal = KitStoreRow.padH))
        SummaryStrip(DeployActions.summary(rows, running, now))
        Text("In progress ${running.count { it.status == "in progress" }} \u00B7 Queued ${running.count { it.status == "queued" }} \u00B7 Waiting consent ${running.count { it.status == "waiting consent" }} \u00B7 Failed last run ${rows.count { it.result == DeployActions.FAILED }}",
            color = p.textSecondary, fontSize = KitStoreRow.caption, modifier = Modifier.padding(horizontal = KitStoreRow.padH))
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = KitStoreRow.padH)) {
            listOf("md" to "Markdown", "csv" to "CSV", "json" to "JSON", "all" to "Copy all", "view" to "Copy view").forEach { (id, word) -> DeployChip(word, false, DeployActionTags.export(id)) { export(id) } }
            if (copied.isNotBlank()) Text(copied, color = p.ok, fontSize = KitStoreRow.caption)
        }
        BasicTextField(value = query, onValueChange = { query = it }, singleLine = true, textStyle = TextStyle(color = p.textPrimary, fontSize = KitStoreRow.body), cursorBrush = SolidColor(p.accent),
            modifier = Modifier.fillMaxWidth().padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.tight).background(p.surface).padding(KitStoreRow.tight).testTag(DeployActionTags.SEARCH),
            decorationBox = { inner -> if (query.isEmpty()) Text("Search engine, trigger, host, run id...", color = p.textSecondary, fontSize = KitStoreRow.body); inner() })
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = KitStoreRow.padH)) {
            (listOf("") + rows.map { it.engine.type }.distinct()).forEach { t -> DeployChip("Type ${t.ifEmpty { "all" }} ${rows.count { t.isEmpty() || it.engine.type == t }}", type == t, DeployActionTags.type(t)) { type = t } }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = KitStoreRow.padH)) {
            (listOf("") + rows.map { it.result }.distinct()).forEach { r -> DeployChip("Result ${r.ifEmpty { "all" }} ${rows.count { r.isEmpty() || it.result == r }}", result == r, DeployActionTags.result(r)) { result = r } }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = KitStoreRow.padH)) {
            DeployChip("Repo: ${repo.ifEmpty { "all" }}", repo.isNotEmpty(), DeployActionTags.filter("engine_repo")) { repo = DeployConsole.next(repo, rows.map { it.engine.repo }) }
            DeployChip("Host: ${host.ifEmpty { "all" }}", host.isNotEmpty(), DeployActionTags.filter("engine_host")) { host = DeployConsole.next(host, rows.map { it.engine.hosts }) }
            DeployChip("Age: ${DeployConsole.AGES.first { it.first == age }.second}", age.isNotEmpty(), DeployActionTags.filter("engine_age")) { age = DeployConsole.next(age, DeployConsole.AGES.map { it.first }) }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.tight)) {
            DeployActions.SORTS.forEach { (id, label) -> SortHead(sort, id, label, DeploysTags.sort(id), Modifier.weight(1f)) { sort = it } }
        }
        LazyColumn(Modifier.fillMaxWidth().weight(1f).testTag(DeployActionTags.LIST)) {
            // a sort ranks every engine in one list; without one they stay in their groups
            (if (sort.isEmpty()) shown.groupBy { it.engine.group } else mapOf("all engines, sorted" to shown)).forEach { (group, of) ->
                item(key = "g:$group") {
                    Row(Modifier.fillMaxWidth().background(p.surface).clickable { folded = if (group in folded) folded - group else folded + group }.padding(horizontal = KitStoreRow.padH, vertical = 4.dp).testTag(DeployActionTags.group(group))) {
                        Text((if (group in folded) "\u25B8 " else "\u25BE ") + group, color = p.accent, fontSize = KitStoreRow.caption, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        Text("${of.size} \u00B7 ${of.count { it.result == DeployActions.FAILED }} failed", color = p.textSecondary, fontSize = KitStoreRow.caption)
                    }
                }
                if (group !in folded) items(of, key = { "e:${it.engine.repo}:${it.engine.file}" }) { r ->
                    val key = "${r.engine.repo}:${r.engine.file}"
                    val cells = DeployActions.cells(r, now)
                    Column(Modifier.fillMaxWidth().clickable { open = if (open == key) null else key }.padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.tight).testTag(DeployActionTags.engine(key))) {
                        Row {
                            Text(r.engine.name, color = p.textPrimary, fontSize = KitStoreRow.body, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            Text(r.engine.type.uppercase(), color = p.accent, fontSize = KitStoreRow.caption, modifier = Modifier.width(72.dp))
                            Sparkline(r.history)
                            StateChip(DeployActions.tone(r.result), r.result)
                        }
                        Text("${cells[2]} \u00B7 ${cells[3]} \u00B7 last ${cells[5]}", color = p.textSecondary, fontSize = KitStoreRow.caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (open == key) {
                            DeployActions.COLUMNS.forEachIndexed { i, c -> Text("$c: ${cells[i]}", color = p.textPrimary, fontSize = KitStoreRow.caption) }
                            if (DeployActions.runnable(r.engine)) {
                                val tag = DeployActionTags.run(key)
                                when {
                                    canDispatch == false -> Text("Run now is off: the c3 API holds no GitHub token to dispatch with", color = p.warn, fontSize = KitStoreRow.caption, modifier = Modifier.testTag(tag))
                                    onRun == null -> Text("Run now: from the phone app", color = p.textSecondary, fontSize = KitStoreRow.caption, modifier = Modifier.testTag(tag))
                                    confirm != key -> DeployChip("Run now", false, tag) { confirm = key }
                                    else -> Row {
                                        DeployChip("Confirm: run ${r.engine.file} on main" + r.engine.inputs.entries.joinToString("") { " ${it.key}=${it.value}" }, true, "${tag}_confirm") { confirm = null; onRun(r.engine) }
                                        DeployChip("Cancel", false, "${tag}_cancel") { confirm = null }
                                    }
                                }
                            }
                            Row {
                                if (r.url.isNotBlank()) DeployChip("Open log", false, "${DeployActionTags.engine(key)}_log") { onOpenUrl(r.url) }
                                DeployChip("Open source", false, "${DeployActionTags.engine(key)}_source") { onOpenUrl("https://github.com/${StoresBoard.OWNER}/" + r.engine.source.substringBefore('/') + "/blob/main/" + r.engine.source.substringAfter('/')) }
                            }
                        }
                    }
                }
            }
            item(key = "watch") { RunWatcher(running, onOpenUrl, DeployActions.Watch.DEPLOYS) }
        }
    }
}

/** #2464 the Actions page over the kept reads: asks for its run lists when shown and again every [DeploysPage.EVERY_MS]. */
@Composable
fun DeployActionsHost(reads: Map<String, StoresBoard.Read>, busy: Boolean, visible: Boolean, platform: DeploysPlatform, refresh: suspend (keys: List<String>, force: Boolean) -> Unit) {
    val scope = rememberCoroutineScope()
    var tick by remember { mutableStateOf(0) }
    val engines = remember { DeployActions.parse(C3Data.document(C3Doc.DEPLOY_ENGINES)) }
    var outcome by remember { mutableStateOf("") }
    val keys = DeployActions.sources(engines) + DeployActions.DISPATCH_STATE
    LaunchedEffect(visible) {
        if (!visible) return@LaunchedEffect
        refresh(keys, false)
        while (true) { delay(DeploysPage.EVERY_MS); refresh(keys, true); tick++ }
    }
    val now = remember(reads, tick) { C3Clock.nowMs() }
    val rows = remember(reads, now) { DeployActions.rows(engines, reads, now) }
    val running = remember(reads, now) { DeployActions.watch(engines, reads, now, DeployActions.Watch.DEPLOYS) }
    DeployActionsScreen(rows, running, now, keys.mapNotNull { reads[it]?.error }.distinct().joinToString("; "), busy,
        onRefresh = { scope.launch { refresh(keys, true); tick++ } }, onExport = platform.export, onOpenUrl = platform.openUrl,
        canDispatch = DeployActions.dispatchConfigured(reads[DeployActions.DISPATCH_STATE]?.body),
        onRun = platform.runWorkflow?.let { run -> { e: DeployActions.Engine -> outcome = "${e.name}: sending..."; scope.launch { outcome = run(DeployActions.runBody(e), "run ${e.name}"); refresh(keys, true); tick++ }; Unit } },
        outcome = outcome)
}

/** #2464 Pipeline > Actions: the same watcher over the build runs. */
@Composable
fun BuildWatcher(reads: Map<String, StoresBoard.Read>, onOpenUrl: (String) -> Unit) {
    val engines = remember { DeployActions.parse(C3Data.document(C3Doc.DEPLOY_ENGINES)) }
    val now = remember(reads) { C3Clock.nowMs() }
    RunWatcher(DeployActions.watch(engines, reads, now, DeployActions.Watch.BUILDS), onOpenUrl, DeployActions.Watch.BUILDS)
}
