package com.diegonmarcos.superapp.appstore

import android.content.Context
import kotlin.concurrent.thread
import com.diegonmarcos.superapp.uikit.KitTextButton
import com.diegonmarcos.superapp.appstore.dl.DlText
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material3.AlertDialog
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.core.graphics.drawable.toBitmap
import com.diegonmarcos.superapp.appstore.dl.DlJob
import com.diegonmarcos.superapp.appstore.dl.DownloadEngine
import com.diegonmarcos.superapp.appstore.dl.UserAction
import com.diegonmarcos.superapp.uikit.KitStoreCaption
import com.diegonmarcos.superapp.uikit.KitStoreDot
import com.diegonmarcos.superapp.uikit.KitStoreName
import com.diegonmarcos.superapp.uikit.KitStoreQuick
import com.diegonmarcos.superapp.uikit.KitStoreRow
import com.diegonmarcos.superapp.uikit.KitStoreRowLine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext

/**
 * #1524 THE ONE ACTIVITY PANEL of the Store, and the only place a download or install progress is drawn (StoreActivityGuardTest).
 * Collapsed (the default): one "Overall" line ([StoreActivity.Overall.text]) with a tone dot, a failure-count chip, an overall bar and a
 * chevron; idle it says "All up to date" or "N updates available" with an Update all action. Expanded: every download AND install,
 * in parallel, one dense [KitStoreRowLine] each, grouped Active, Queued, Done / Failed. Whether it is expanded is remembered.
 * #2407 On Releases ([onOpenHistory] set) only Active and Queued are listed; Done / Failed are behind the History link.
 *
 * It only OBSERVES: [DownloadEngine.state] for downloads and the [StoreJobs] board for installs; leaving the page, switching tab or
 * recomposing changes nothing about a job. The row buttons are the only place the UI stops engine work, each built from its own tap
 * (EngineGuardTest holds that nothing else may).
 */
@Composable
fun StoreActivityPanel(updates: Int, onUpdateAll: () -> Unit, modifier: Modifier = Modifier, notChecked: String? = null,
                       onOpenQueue: ((failed: Boolean) -> Unit)? = null, onOpenHistory: (() -> Unit)? = null) {
    val ctx = LocalContext.current
    val app = ctx.applicationContext
    var engine by remember { mutableStateOf(StoreEngine.engineOrNull()) }
    // Building the engine reads the persisted queue (disk): off the main thread. It also resumes what a restart interrupted.
    LaunchedEffect(Unit) { if (engine == null) engine = withContext(Dispatchers.IO) { StoreEngine.get(app) } }
    val e = engine
    val jobs by (e?.state ?: NONE).collectAsState()
    var boardTick by remember { mutableIntStateOf(0) }
    DisposableEffect(Unit) {
        val o: () -> Unit = { boardTick++ }
        StoreJobs.addObserver(o)
        onDispose { StoreJobs.removeObserver(o) }
    }
    // #1551 the persisted install queue repaints the panel on every transition it saves, and only then.
    val queueTick by StoreAuto.saves.collectAsState()
    val controlTick by StoreQueueControl.changes.collectAsState()
    val staged by StoreQueueControl.staged.collectAsState()
    val control = remember(controlTick) { StoreQueueControl.load(app) }
    // #2432 a compact view of the Queue page's own model: same entries, same counts
    val model = remember(jobs, boardTick, queueTick, control, staged) {
        StoreQueue.build(jobs, StoreJobs.board.rows(), StoreAuto.queueEntries(app), control, staged)
    }
    LaunchedEffect(Unit) { StoreQueueControl.watch(app); StoreQueueControl.noteHistory(app) }
    val items = StoreQueue.view(model)
    val entries = (StoreQueue.pending(model) + StoreQueue.finished(model)).associateBy { it.key }
    val all = StoreQueue.overall(model, updates, notChecked)
    // the compact list is short where the full page is one tap away
    val short = if (onOpenQueue != null) SHORT else Int.MAX_VALUE
    val more = { onOpenQueue?.invoke(false); Unit }

    val prefs = remember { StoreActivity.Prefs(PrefsFlags(app)) }
    var expanded by remember { mutableStateOf(prefs.expanded) }
    var finishedOpen by remember { mutableStateOf(prefs.finishedOpen) }
    val tone = toneInk(all)

    Column(modifier.fillMaxWidth().testTag(TAG)) {
        KitStoreRowLine(Modifier.testTag("$TAG:head"), onClick = { expanded = !expanded; prefs.expanded = expanded }) {
            KitStoreDot("●", tone, Modifier.testTag("$TAG:tone"))
            Text(all.text(), color = if (all.busy || all.paused > 0) Color.White else tone, fontSize = KitStoreRow.meta, maxLines = 1,
                modifier = Modifier.weight(1f).testTag("$TAG:text"))
            if (all.failed > 0) {
                Spacer(Modifier.width(KitStoreRow.gap))
                // #2337 the failures count opens the Failed group of the right queue
                KitStoreCaption("⚠ ${all.failed}", color = KitStoreRow.BAD, modifier = Modifier.testTag("$TAG:errors")
                    .then(if (onOpenQueue != null) Modifier.clickable { onOpenQueue(true) } else Modifier))
            }
            if (onOpenQueue != null) {
                Spacer(Modifier.width(KitStoreRow.gap))
                KitStoreQuick("Queue", KitStoreRow.RULE, Modifier.testTag("$TAG:open-queue")) { onOpenQueue(false) }
            }
            if (onOpenHistory != null) {
                Spacer(Modifier.width(KitStoreRow.gap))
                KitStoreQuick("History", KitStoreRow.RULE, Modifier.testTag("$TAG:open-history"), onOpenHistory)
            }
            if (!all.busy && all.paused == 0 && updates > 0) {
                Spacer(Modifier.width(KitStoreRow.gap))
                KitStoreQuick("Update all", KitStoreRow.AMBER_FILL, Modifier.testTag("$TAG:update-all"), onUpdateAll)
            }
            Spacer(Modifier.width(KitStoreRow.gap))
            KitStoreCaption(if (expanded) "▴" else "▾", color = Color.White, modifier = Modifier.testTag("$TAG:chevron"))
        }
        if (all.busy || all.paused > 0)
            LinearProgressIndicator(progress = { all.percent / 100f }, color = tone,
                modifier = Modifier.fillMaxWidth().padding(horizontal = KitStoreRow.padH).testTag("$TAG:bar"))
        if (expanded) {
            Section("Active", items, StoreActivity.Group.ACTIVE, entries, control, short, more)
            Section("Queued", items, StoreActivity.Group.QUEUED, entries, control, short, more)
            val fin = if (onOpenHistory != null) emptyList() else StoreActivity.section(items, StoreActivity.Group.FINISHED)
            if (fin.isNotEmpty()) {
                KitStoreRowLine(Modifier.testTag("$TAG:finished"), onClick = { finishedOpen = !finishedOpen; prefs.finishedOpen = finishedOpen }) {
                    KitStoreCaption((if (finishedOpen) "▴ " else "▾ ") + "Done ${all.done} · Failed ${all.failed}", color = Color.White,
                        modifier = Modifier.weight(1f))
                    if (finishedOpen) KitStoreQuick("Clear", KitStoreRow.RULE, Modifier.testTag("$TAG:clear")) {
                        e?.clearFinished(); StoreJobs.board.clearFinished(); boardTick++
                        thread(name = "store-activity-clear") { StoreQueue.Q.values().forEach { StoreQueueControl.clear(app, it) } }
                    }
                }
                if (finishedOpen) fin.forEach { Item(it, entries[it.key], control) }
            }
            if (fin.isEmpty() && items.none { it.group != StoreActivity.Group.FINISHED }) KitStoreRowLine { KitStoreCaption("Nothing running.", color = DIM) }
        }
    }
}

@Composable
private fun Section(title: String, items: List<StoreActivity.Item>, g: StoreActivity.Group, entries: Map<String, StoreQueue.Entry>,
                    control: StoreQueue.Control, short: Int, more: () -> Unit) {
    val rows = StoreActivity.section(items, g)
    if (rows.isEmpty()) return
    KitStoreRowLine(Modifier.testTag("$TAG:group:${g.name}")) { KitStoreCaption("$title · ${rows.size}", color = DIM) }
    rows.take(short).forEach { Item(it, entries[it.key], control) }
    if (rows.size > short) KitStoreRowLine(Modifier.testTag("$TAG:more:${g.name}"), onClick = more) {
        KitStoreCaption("+${rows.size - short} more in the Queue page", color = KitStoreRow.UPDATE)
    }
}

/** One entry of the queues, compact: icon, app, phase, and the queue actions its state allows. */
@Composable
private fun Item(i: StoreActivity.Item, q: StoreQueue.Entry?, control: StoreQueue.Control) {
    val ctx = LocalContext.current
    val icon = remember(i.pkg) { appIcon(ctx, i.pkg) }
    val ink = when (i.phase) {
        StoreActivity.Phase.FAILED -> KitStoreRow.BAD
        StoreActivity.Phase.DONE -> KitStoreRow.UP
        StoreActivity.Phase.PAUSED, StoreActivity.Phase.QUEUED -> DIM
        StoreActivity.Phase.WAITING_CONFIRM, StoreActivity.Phase.RETRY -> KitStoreRow.AMBER_FILL
        else -> KitStoreRow.UPDATE
    }
    KitStoreRowLine(Modifier.testTag("$TAG:${i.key}")) {
        if (icon != null) Image(icon, null, Modifier.size(sdp(StoreDensity.GLYPH)).testTag("$TAG:${i.key}:icon"))
        else Spacer(Modifier.size(sdp(StoreDensity.GLYPH)))
        Spacer(Modifier.width(KitStoreRow.gap))
        KitStoreName(i.label, Modifier.weight(0.8f).testTag("$TAG:${i.key}:name"), Color.White)
        Spacer(Modifier.width(KitStoreRow.gap))
        KitStoreCaption(i.phaseText(), color = ink, modifier = Modifier.weight(1.2f).testTag("$TAG:${i.key}:text"))
        if (q != null) {
            val app = ctx.applicationContext
            fun off(f: () -> Unit) { thread(name = "store-activity-act") { f() } }
            if (q.pending && StoreQueue.canPause(q)) Verb("⏸", KitStoreRow.AMBER_FILL, "$TAG:${i.key}:pause") {
                val by = UserAction.tap("activity:pause"); off { StoreQueueControl.pause(app, q, by) }
            }
            if (StoreQueue.canResume(q, control)) Verb("▶", KitStoreRow.UP, "$TAG:${i.key}:resume") { off { StoreQueueControl.resume(app, q) } }
            if (q.group == StoreQueue.Group.FAILED) Verb("↻", KitStoreRow.UP, "$TAG:${i.key}:retry") { off { StoreQueueControl.restart(app, q) } }
            if (StoreQueue.canStop(q) || q.group == StoreQueue.Group.FAILED) Verb("✕", KitStoreRow.RULE, "$TAG:${i.key}:cancel") {
                val by = UserAction.tap("activity:cancel"); off { StoreQueueControl.stop(app, q, by) }
            }
        }
    }
}

@Composable
private fun Verb(glyph: String, fill: Color, tag: String, onClick: () -> Unit) {
    Spacer(Modifier.width(KitStoreRow.tight))
    KitStoreQuick(glyph, fill, Modifier.testTag(tag), onClick)
}

// ── #2337 the Queue page: Download queue | Install queue | History (#2407) ─────────

/** What the page can ask for. The page's taps are the only callers. */
interface StoreQueueActions {
    fun pause(e: StoreQueue.Entry)
    fun resume(e: StoreQueue.Entry)
    fun stop(e: StoreQueue.Entry)
    fun restart(e: StoreQueue.Entry)
    fun top(e: StoreQueue.Entry)
    fun details(e: StoreQueue.Entry)
    fun pauseAll(q: StoreQueue.Q)
    fun resumeAll(q: StoreQueue.Q)
    fun stopAll(q: StoreQueue.Q)
    fun restartAll(q: StoreQueue.Q)
    fun retry(r: StoreHistory.Record)
    fun detailsOf(r: StoreHistory.Record)
    fun clearHistory()
}

/** A tap on one of the background card's per-queue buttons. False = not a queue action. */
fun storeQueueCardTap(ctx: Context, id: String): Boolean {
    val q = when (id) {
        StoreQueueControl.PAUSE_DOWNLOADS, StoreQueueControl.RESUME_DOWNLOADS -> StoreQueue.Q.DOWNLOAD
        StoreQueueControl.PAUSE_INSTALLS, StoreQueueControl.RESUME_INSTALLS -> StoreQueue.Q.INSTALL
        else -> return false
    }
    if (id == StoreQueueControl.PAUSE_DOWNLOADS || id == StoreQueueControl.PAUSE_INSTALLS) StoreQueueControl.pauseAll(ctx, q, UserAction.tap("card:$id"))
    else StoreQueueControl.resumeAll(ctx, q)
    return true
}

/** One-shot: a ⚠ tap asks the page to open History on Failed, the History link to open History. */
object StoreQueueNav { @Volatile var openFailed = false; @Volatile var openHistory = false }

/**
 * The Queue page: the Activity line stays on top (every number it had), then the two queues as tabs, each with its live totals, its
 * control bar and its list grouped Running · Queued · Paused, then the History tab. It draws what [StoreQueue] and [StoreHistory] say.
 */
@Composable
fun StoreQueuePage(onDetails: (String) -> Unit, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val app = ctx.applicationContext
    var engine by remember { mutableStateOf(StoreEngine.engineOrNull()) }
    LaunchedEffect(Unit) { if (engine == null) engine = withContext(Dispatchers.IO) { StoreEngine.get(app) } }
    val jobs by (engine?.state ?: NONE).collectAsState()
    var boardTick by remember { mutableIntStateOf(0) }
    DisposableEffect(Unit) {
        val o: () -> Unit = { boardTick++ }
        StoreJobs.addObserver(o)
        onDispose { StoreJobs.removeObserver(o) }
    }
    val saved by StoreAuto.saves.collectAsState()
    val changed by StoreQueueControl.changes.collectAsState()
    val control = remember(changed) { StoreQueueControl.load(app) }
    val staged by StoreQueueControl.staged.collectAsState()
    val model = remember(jobs, boardTick, saved, control, staged) {
        StoreQueue.build(jobs, StoreJobs.board.rows(), StoreAuto.queueEntries(app), control, staged)
    }
    val openFailed = remember { StoreQueueNav.openFailed.also { StoreQueueNav.openFailed = false } }
    val openHistory = remember { StoreQueueNav.openHistory.also { StoreQueueNav.openHistory = false } }
    val history = remember(changed) { StoreQueueControl.history(app).records }
    LaunchedEffect(model) { StoreQueueControl.watch(app); StoreQueueControl.noteHistory(app) }
    val actions = remember {
        object : StoreQueueActions {
            // off the main thread: the controls read the persisted queues and take the engine's lock
            private fun off(f: () -> Unit) { thread(name = "store-queue-act") { f() } }
            override fun pause(e: StoreQueue.Entry) { val by = UserAction.tap("queue:pause"); off { StoreQueueControl.pause(app, e, by) } }
            override fun resume(e: StoreQueue.Entry) = off { StoreQueueControl.resume(app, e) }
            override fun stop(e: StoreQueue.Entry) { val by = UserAction.tap("queue:stop"); off { StoreQueueControl.stop(app, e, by) } }
            override fun restart(e: StoreQueue.Entry) = off { StoreQueueControl.restart(app, e) }
            override fun top(e: StoreQueue.Entry) = off { StoreQueueControl.moveToTop(app, e) }
            override fun details(e: StoreQueue.Entry) = onDetails(e.key)
            override fun pauseAll(q: StoreQueue.Q) { val by = UserAction.tap("queue:pause-all"); off { StoreQueueControl.pauseAll(app, q, by) } }
            override fun resumeAll(q: StoreQueue.Q) = off { StoreQueueControl.resumeAll(app, q) }
            override fun stopAll(q: StoreQueue.Q) { val by = UserAction.tap("queue:stop-all"); off { StoreQueueControl.stopAll(app, q, by) } }
            override fun restartAll(q: StoreQueue.Q) = off { StoreQueueControl.restartAll(app, q) }
            override fun retry(r: StoreHistory.Record) = off { StoreQueueControl.retry(app, r) }
            override fun detailsOf(r: StoreHistory.Record) = onDetails(r.key)
            override fun clearHistory() = off { StoreQueueControl.clearHistory(app) }
        }
    }
    StoreQueueContent(StoreQueue.overall(model), model, control, actions, modifier, openFailed,
        installFields = { StoreQueueControl.installFields(app, it) }, history = history, openHistory = openHistory)
}

/** #2432 The queues' offer for [pkg] (Get / Install / Resume / Retry …), following every queue change. */
@Composable
internal fun queueOffer(pkg: String): StoreQueue.Offer {
    val app = LocalContext.current.applicationContext
    LaunchedEffect(Unit) { StoreQueueControl.watch(app); StoreQueueControl.noteHistory(app) }
    val m by StoreQueueControl.live.collectAsState()
    return StoreQueue.offer(m, pkg)
}

/** The page without its sources, so a test renders exactly what a model holds. */
@Composable
fun StoreQueueContent(
    overall: StoreActivity.Overall, model: StoreQueue.Model, control: StoreQueue.Control, actions: StoreQueueActions,
    modifier: Modifier = Modifier, openFailed: Boolean = false, installFields: (String) -> List<Pair<String, String>> = { emptyList() },
    history: List<StoreHistory.Record> = emptyList(), openHistory: Boolean = false,
) {
    var tab by rememberSaveable { mutableStateOf(if (openFailed || openHistory) HISTORY_TAB else StoreQueue.Q.DOWNLOAD.name) }
    val onHistory = tab == HISTORY_TAB
    val q = if (onHistory) StoreQueue.Q.DOWNLOAD else StoreQueue.Q.valueOf(tab)
    // History's filters, "" = all
    var result by rememberSaveable { mutableStateOf(if (openFailed) StoreHistory.Result.FAILED.name else "") }
    var from by rememberSaveable { mutableStateOf("") }
    var shut by rememberSaveable { mutableStateOf("") }
    var open by rememberSaveable { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    val list = model.of(q)
    val bar = StoreQueue.bar(q, list, control)
    Column(modifier.fillMaxWidth().testTag(QTAG)) {
        KitStoreRowLine(Modifier.testTag("$QTAG:summary")) {
            KitStoreDot("●", toneInk(overall))
            Text(overall.text(), color = Color.White, fontSize = KitStoreRow.meta, maxLines = 2, modifier = Modifier.weight(1f))
            if (overall.failed > 0) KitStoreCaption("⚠ ${overall.failed}", color = KitStoreRow.BAD, modifier = Modifier.testTag("$QTAG:errors")
                .clickable { tab = HISTORY_TAB; result = StoreHistory.Result.FAILED.name; from = ""; open = "" })
        }
        if (overall.busy || overall.paused > 0)
            LinearProgressIndicator(progress = { overall.percent / 100f }, color = toneInk(overall),
                modifier = Modifier.fillMaxWidth().padding(horizontal = KitStoreRow.padH))
        Row(Modifier.fillMaxWidth()) {
            StoreQueue.Q.values().forEach { t ->
                QueueButton("${t.title} (${StoreQueue.count(model.of(t))})", true, if (t.name == tab) KitStoreRow.UPDATE else KitStoreRow.RULE,
                    Modifier.weight(1f).semantics { selected = t.name == tab }.testTag("$QTAG:tab:${t.name}")) { tab = t.name; open = "" }
            }
            val failures = StoreHistory.failed(history)
            QueueButton("History ($failures)", true, if (onHistory) KitStoreRow.UPDATE else KitStoreRow.RULE,
                Modifier.weight(1f).semantics { selected = onHistory }.testTag("$QTAG:tab:$HISTORY_TAB"),
                ink = if (failures > 0) KitStoreRow.BAD else Color.White) { tab = HISTORY_TAB; open = "" }
        }
        if (onHistory) {
            Row(Modifier.fillMaxWidth()) {
                (listOf<StoreHistory.Result?>(null, StoreHistory.Result.DONE, StoreHistory.Result.FAILED)).forEach { r ->
                    val name = r?.name.orEmpty()
                    QueueButton(r?.title ?: "All", true, if (result == name) KitStoreRow.UPDATE else KitStoreRow.RULE,
                        Modifier.weight(1f).semantics { selected = result == name }.testTag("$QTAG:result:${r?.name ?: "ALL"}")) { result = name; open = "" }
                }
                StoreQueue.Q.values().forEach { t ->
                    QueueButton(if (t == StoreQueue.Q.DOWNLOAD) "Download" else "Install", true, if (from == t.name) KitStoreRow.UPDATE else KitStoreRow.RULE,
                        Modifier.weight(1f).semantics { selected = from == t.name }.testTag("$QTAG:from:${t.name}")) { from = if (from == t.name) "" else t.name; open = "" }
                }
            }
            Row(Modifier.fillMaxWidth()) {
                QueueButton("✕ Clear history", history.isNotEmpty(), KitStoreRow.RULE, Modifier.weight(1f).testTag("$QTAG:clear-history")) { confirm = CLEAR_ALL }
            }
            val rows = StoreHistory.view(history, result.takeIf { it.isNotEmpty() }?.let { StoreHistory.Result.valueOf(it) },
                from.takeIf { it.isNotEmpty() }?.let { StoreQueue.Q.valueOf(it) })
            LazyColumn(Modifier.weight(1f, fill = false).fillMaxWidth().testTag("$QTAG:history")) {
                items(rows, key = { it.id }) { r -> HistoryRow(r, open == r.id, actions) { open = if (open == r.id) "" else r.id } }
                if (rows.isEmpty()) item { KitStoreRowLine { KitStoreCaption("No history.", color = DIM) } }
            }
        } else {
        Column(Modifier.fillMaxWidth().padding(KitStoreRow.padH).testTag("$QTAG:header")) {
            StoreQueue.header(q, list).forEach { KitStoreCaption(it, color = DIM) }
            if (control.paused(q)) KitStoreCaption("${q.title} paused by you", color = KitStoreRow.AMBER_FILL)
        }
        Row(Modifier.fillMaxWidth()) {
            QueueButton((if (bar.resume) "▶ " else "⏸ ") + bar.toggle, bar.canToggle, KitStoreRow.AMBER_FILL, Modifier.weight(1f).testTag("$QTAG:toggle")) {
                if (bar.resume) actions.resumeAll(q) else actions.pauseAll(q)
            }
            QueueButton("■ Stop all", bar.canStop, KitStoreRow.RULE, Modifier.weight(1f).testTag("$QTAG:stop-all")) { confirm = STOP_ALL }
            QueueButton("↻ Restart all", bar.canRestart, KitStoreRow.UP, Modifier.weight(1f).testTag("$QTAG:restart-all")) { actions.restartAll(q) }
        }
        Column(Modifier.weight(1f, fill = false).fillMaxWidth().verticalScroll(rememberScrollState())) {
            StoreQueue.Group.values().forEach { g ->
                val rows = StoreQueue.active(list).filter { it.group == g }
                if (rows.isNotEmpty()) {
                    val isShut = g.name in shut.split(",")
                    KitStoreRowLine(Modifier.testTag("$QTAG:group:${g.name}"), onClick = {
                        shut = shut.split(",").filter { it.isNotEmpty() }.let { if (isShut) it - g.name else it + g.name }.joinToString(",")
                    }) { KitStoreCaption((if (isShut) "▸ " else "▾ ") + "${g.title} · ${rows.size}", color = Color.White) }
                    if (!isShut) rows.forEach { e ->
                        QueueRow(e, open == e.key, control, actions, installFields) { open = if (open == e.key) "" else e.key }
                    }
                }
            }
            if (StoreQueue.active(list).isEmpty()) KitStoreRowLine { KitStoreCaption("Nothing in this queue.", color = DIM) }
        }
        }
    }
    if (confirm.isNotEmpty()) {
        val stopping = confirm == STOP_ALL
        val n = if (stopping) StoreQueue.stoppable(list).size else history.size
        AlertDialog(
            onDismissRequest = { confirm = "" },
            modifier = Modifier.testTag("$QTAG:confirm"),
            title = { Text(if (stopping) "Stop all — ${q.title}" else "Clear history") },
            text = {
                Text(if (stopping) "Remove $n pending ${if (n == 1) "entry" else "entries"} from the ${q.title.lowercase()}? Partial downloads are deleted."
                     else "Drop $n history ${if (n == 1) "entry" else "entries"} (done, failed, stopped)? Queued and running work is not touched.")
            },
            dismissButton = { KitTextButton(onClick = { confirm = "" }) { Text("Cancel") } },
            confirmButton = {
                KitTextButton(onClick = { confirm = ""; if (stopping) actions.stopAll(q) else actions.clearHistory() }) {
                    Text(if (stopping) "Stop $n" else "Clear $n", Modifier.testTag("$QTAG:confirm-ok"))
                }
            },
        )
    }
}

@Composable
private fun QueueButton(label: String, enabled: Boolean, fill: Color, modifier: Modifier, ink: Color = Color.White, onClick: () -> Unit) {
    Box(modifier.padding(KitStoreRow.tight).background(fill.copy(alpha = if (enabled) 1f else 0.25f))
        .clickable(enabled = enabled, onClick = onClick), contentAlignment = Alignment.Center) {
        Text(label, color = ink.copy(alpha = if (enabled) 1f else 0.4f), fontSize = KitStoreRow.meta, maxLines = 2,
            modifier = Modifier.padding(vertical = KitStoreRow.gap))
    }
}

/** #2407 One finished entry. Collapsed: app, version, queue, result, when, duration, size, the error. Expanded: the icons on top,
 *  every field the queue row had below. */
@Composable
private fun HistoryRow(r: StoreHistory.Record, open: Boolean, actions: StoreQueueActions, onToggle: () -> Unit) {
    val ctx = LocalContext.current
    val tag = "$QTAG:hist:${r.queue.mark}:${r.key}"
    val icon = remember(r.key) { appIcon(ctx, r.key) }
    val ink = when (r.result) {
        StoreHistory.Result.FAILED -> KitStoreRow.BAD
        StoreHistory.Result.DONE -> KitStoreRow.UP
        StoreHistory.Result.STOPPED -> DIM
    }
    val finished = remember(r.finishedAt) { java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.getDefault()).format(java.util.Date(r.finishedAt)) }
    Column(Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.tight).testTag(tag)) {
        if (open) Row(Modifier.fillMaxWidth().testTag("$tag:icons")) {
            if (r.canRetry) QueueButton("↻ Retry", true, KitStoreRow.UP, Modifier.weight(1f).testTag("$tag:retry")) { actions.retry(r) }
            QueueButton("ⓘ Details", true, KitStoreRow.UPDATE, Modifier.weight(1f).testTag("$tag:details")) { actions.detailsOf(r) }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) Image(icon, null, Modifier.size(sdp(StoreDensity.GLYPH))) else Spacer(Modifier.size(sdp(StoreDensity.GLYPH)))
            Spacer(Modifier.width(KitStoreRow.gap))
            KitStoreName(r.label, Modifier.weight(1f), Color.White)
            if (r.version.isNotEmpty()) KitStoreCaption(r.version, color = DIM)
            Spacer(Modifier.width(KitStoreRow.gap))
            KitStoreCaption("${r.queueWord} · ${r.chip}", color = ink, modifier = Modifier.testTag("$tag:chip"))
        }
        KitStoreCaption("$finished · ${r.durationText()} · ${r.sizeText()}", color = DIM)
        if (r.result == StoreHistory.Result.FAILED && r.error.isNotEmpty())
            Text(r.error, color = KitStoreRow.BAD, fontSize = KitStoreRow.meta, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("$tag:error"))
        if (open) Column(Modifier.fillMaxWidth().testTag("$tag:fields")) {
            (listOf("Queue" to r.queueWord, "Result" to r.result.title, "Finished" to finished, "Duration" to r.durationText(), "Size" to r.sizeText()) + r.fields)
                .forEach { (k, v) -> KitStoreCaption("$k: $v", color = Color.White) }
        }
    }
}

/** Collapsed: icon, name, version, state chip, bar, bytes, speed or ETA, the last error. Expanded: the icons on top, every field below. */
@Composable
private fun QueueRow(
    e: StoreQueue.Entry, open: Boolean, c: StoreQueue.Control, actions: StoreQueueActions,
    installFields: (String) -> List<Pair<String, String>>, onToggle: () -> Unit,
) {
    val ctx = LocalContext.current
    val i = e.item
    val tag = "$QTAG:row:${e.key}"
    val icon = remember(e.key) { appIcon(ctx, e.key) }
    val ink = when (e.group) {
        StoreQueue.Group.FAILED -> KitStoreRow.BAD
        StoreQueue.Group.DONE -> KitStoreRow.UP
        StoreQueue.Group.PAUSED -> KitStoreRow.AMBER_FILL
        StoreQueue.Group.QUEUED -> DIM
        StoreQueue.Group.RUNNING -> KitStoreRow.UPDATE
    }
    Column(Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.tight).testTag(tag)) {
        if (open) Row(Modifier.fillMaxWidth().testTag("$tag:icons")) {
            val paused = e.group == StoreQueue.Group.PAUSED
            QueueButton(if (paused) "▶ Resume" else "⏸ Pause", if (paused) StoreQueue.canResume(e, c) else StoreQueue.canPause(e),
                KitStoreRow.AMBER_FILL, Modifier.weight(1f).testTag("$tag:pause")) { if (paused) actions.resume(e) else actions.pause(e) }
            QueueButton("■ Stop", StoreQueue.canStop(e), KitStoreRow.RULE, Modifier.weight(1f).testTag("$tag:stop")) { actions.stop(e) }
            QueueButton("↻ Restart", StoreQueue.canRestart(e), KitStoreRow.UP, Modifier.weight(1f).testTag("$tag:restart")) { actions.restart(e) }
            QueueButton("⤒ Top", StoreQueue.canTop(e), KitStoreRow.RULE, Modifier.weight(1f).testTag("$tag:top")) { actions.top(e) }
            QueueButton("ⓘ Details", true, KitStoreRow.UPDATE, Modifier.weight(1f).testTag("$tag:details")) { actions.details(e) }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) Image(icon, null, Modifier.size(sdp(StoreDensity.GLYPH))) else Spacer(Modifier.size(sdp(StoreDensity.GLYPH)))
            Spacer(Modifier.width(KitStoreRow.gap))
            KitStoreName(e.label, Modifier.weight(1f), Color.White)
            if (e.version.isNotEmpty()) KitStoreCaption(e.version, color = DIM)
            Spacer(Modifier.width(KitStoreRow.gap))
            KitStoreCaption(e.chipText(), color = ink, modifier = Modifier.testTag("$tag:chip"))
        }
        LinearProgressIndicator(progress = { if (e.group == StoreQueue.Group.DONE && !e.removed) 1f else i.percent.coerceAtLeast(0) / 100f },
            color = ink, modifier = Modifier.fillMaxWidth())
        KitStoreCaption(listOf(
            if (i.bytes > 0 || i.total > 0) DlText.size(i.bytes) + (if (i.total > 0) " / " + DlText.size(i.total) else "") else "",
            if (i.bytesPerSec > 0) DlText.size(i.bytesPerSec) + "/s" else "",
            DlText.eta(i.etaSec),
        ).filter { it.isNotEmpty() }.joinToString(" · "), color = DIM)
        if (e.group == StoreQueue.Group.FAILED && i.reason.isNotEmpty())
            Text(i.reason, color = KitStoreRow.BAD, fontSize = KitStoreRow.meta, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("$tag:error"))
        if (open) {
            val extra = remember(e.key, e.chip) { if (e.queue == StoreQueue.Q.INSTALL) installFields(e.key) else emptyList() }
            Column(Modifier.fillMaxWidth().testTag("$tag:fields")) {
                (StoreQueue.fields(e) + extra).forEach { (k, v) -> KitStoreCaption("$k: $v", color = Color.White) }
            }
        }
    }
}

private fun toneInk(o: StoreActivity.Overall): Color = when (o.tone) {
    StoreActivity.Tone.ACTIVE -> KitStoreRow.UP
    StoreActivity.Tone.PAUSED -> KitStoreRow.UPDATE
    StoreActivity.Tone.ERROR -> KitStoreRow.BAD
    StoreActivity.Tone.IDLE -> if (o.updates > 0 || o.notChecked != null) KitStoreRow.UPDATE else DIM
}

/** The app's launcher icon when it is on the device (the PackageManager already has it), else nothing. */
private fun appIcon(ctx: Context, pkg: String) =
    pkg.takeIf { it.isNotEmpty() }?.let { p ->
        runCatching { ctx.packageManager.getApplicationIcon(p).toBitmap(ICON_PX, ICON_PX).asImageBitmap() }.getOrNull()
    }

private class PrefsFlags(ctx: Context) : StoreActivity.Flags {
    private val sp = ctx.getSharedPreferences("store_activity", Context.MODE_PRIVATE)
    override fun get(key: String, default: Boolean) = sp.getBoolean(key, default)
    override fun put(key: String, value: Boolean) { sp.edit().putBoolean(key, value).apply() }
}

private val NONE = MutableStateFlow<List<DlJob>>(emptyList())
private val DIM = Color.White.copy(alpha = 0.6f)
private const val TAG = "store-activity"
/** #2432 rows per section of the compact list; the rest are on the Queue page. */
private const val SHORT = 5
private const val ICON_PX = 48
private const val QTAG = "store-queue"
private const val STOP_ALL = "stop-all"
private const val CLEAR_ALL = "clear"
private const val HISTORY_TAB = "HISTORY"
