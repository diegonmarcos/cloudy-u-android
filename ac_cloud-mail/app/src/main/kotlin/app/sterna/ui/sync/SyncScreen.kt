package app.sterna.ui.sync

import com.diegonmarcos.superapp.bottomnav.ChromeBarVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.sterna.core.data.mail.SyncMonitorHub
import app.sterna.ui.components.Icon
import app.sterna.ui.components.IconButton
import app.sterna.ui.theme.MailMetrics

/**
 * #2077 the Sync monitor: the local database (file sizes, per account and folder the messages, unread and bodies), the last
 * fetch and the last check for new mail, the queue with each item's state and progress, the current download and its speed,
 * the errors, and the controls (Start fetch, Check now, Pause, Resume). Every number is read from the phone's own stores.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SyncScreen(onBack: () -> Unit, viewModel: SyncViewModel = viewModel()) {
    val st by viewModel.monitor.collectAsStateWithLifecycle()
    val queue by viewModel.queue.collectAsStateWithLifecycle()
    val db by viewModel.db.collectAsStateWithLifecycle()
    val now = System.currentTimeMillis()
    Scaffold(
        topBar = {
            ChromeBarVisibility { TopAppBar(
                title = { Text("Sync") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
            ) }
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding).padding(horizontal = MailMetrics.s16), verticalArrangement = Arrangement.spacedBy(MailMetrics.s4)) {
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(MailMetrics.s8)) {
                    Button(onClick = viewModel::startFetch) { Text("Start fetch") }
                    OutlinedButton(onClick = viewModel::checkNow) { Text("Check now") }
                    if (st.paused) OutlinedButton(onClick = viewModel::resume) { Text("Resume") }
                    else OutlinedButton(onClick = viewModel::pause) { Text("Pause") }
                }
            }
            item { Section("Status") }
            item { Line("State", SyncFormat.strip(st, now)) }
            item { Line("Last fetch", SyncFormat.ago(st.lastFetchMs, now)) }
            item { Line("Last check for new mail", SyncFormat.ago(st.lastCheckMs, now) + (st.lastCheckNote?.let { " ($it)" } ?: "") + "  ·  ${st.checks} checks") }
            item { Line("Network", if (st.online) "online" else "offline") }
            item { Line("Downloads", if (st.paused) "paused" else "running") }
            item { Line("Queue depth", "${st.queueDepth}") }
            item {
                val c = st.current
                Line("Current download", if (c == null) "none" else "${c.label}  ${SyncFormat.bytes(c.doneBytes)} / ${SyncFormat.bytes(c.totalBytes)}")
            }
            item { Line("Speed", "${SyncFormat.bytes(st.speedBytesPerSec)}/s  ·  ${st.itemsDone} items done") }

            item { Section("Local database") }
            val d = db
            if (d == null) item { Line("Reading", "...") }
            else {
                items(d.files) { f -> Line(f.name, SyncFormat.bytes(f.bytes)) }
                d.accounts.forEach { a ->
                    item { Line(a.label, "${a.messages} messages · ${a.bodies} bodies · ${a.folderCount} folders") }
                    items(a.folders) { f ->
                        Line(
                            "   " + f.name,
                            "${f.messages} messages (${f.unread} unread) · ${f.bodies} bodies · server ${f.serverTotal}" + if (f.complete) " · complete" else "",
                        )
                    }
                }
            }

            item { Section("Queue (${queue.size})") }
            if (queue.isEmpty()) item { Line("Queue", "empty") }
            items(queue) { q ->
                Column(Modifier.fillMaxWidth()) {
                    Line(q.name ?: q.emailId, "${q.kind.lowercase()} · ${q.state.lowercase()}" + if (q.attempts > 0) " · ${q.attempts} tries" else "")
                    if (q.state == "DOWNLOADING") LinearProgressIndicator(progress = { q.progress }, modifier = Modifier.fillMaxWidth())
                    q.lastError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                }
            }

            item { Section("Errors (${st.errors.size})") }
            if (st.errors.isEmpty()) item { Line("Errors", "none") }
            items(st.errors) { e -> Line("${SyncFormat.ago(e.atMs, now)} · ${e.where}", e.message) }

            // #2078 appended after "Errors": where the time of each message open went, and what the 1 s projection costs.
            item { Section("Open timing (last ${SyncMonitorHub.MAX_OPEN_TRACES})") }
            if (st.openTraces.isEmpty()) item { Line("Opens", "none yet") }
            items(st.openTraces) { t -> Line(SyncFormat.openTraceLabel(t), SyncFormat.openTraceSteps(t)) }

            item { Section("Projection (last tick)") }
            item { Line("Tick", "${st.projection.tickMs} ms · ${st.projection.mailboxesProjected} mailboxes projected") }
            item { Line("Gate", "${st.projection.ticksSkipped} ticks skipped · ${st.projection.reconciles} reconciles") }
            item { Line("Core read wait", "${st.projection.coreWaitMs} ms") }
        }
    }
}

@Composable
private fun Section(title: String) {
    Column(Modifier.padding(top = MailMetrics.s12)) {
        Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        HorizontalDivider()
    }
}

@Composable
private fun Line(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = MailMetrics.s2), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1.4f))
    }
}
