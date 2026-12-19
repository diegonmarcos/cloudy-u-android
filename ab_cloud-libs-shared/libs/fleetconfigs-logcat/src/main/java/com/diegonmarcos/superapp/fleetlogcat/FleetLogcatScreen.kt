package com.diegonmarcos.superapp.fleetlogcat

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.superapp.themebg.ThemeBackground
import com.diegonmarcos.superapp.themebg.ThemeColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Test tags of the fleet logcat (UiAutomator resource ids). */
public object FleetLogcatScreenTags {
    public const val READER: String = "logfleet:reader"
    public const val GRANT: String = "logfleet:grant"
    public const val APPS: String = "logfleet:apps"
    public const val PICK: String = "logfleet:pick"
    public const val FLEET: String = "logfleet:fleet"
    public const val THIS: String = "logfleet:this"
    public const val NONE: String = "logfleet:none"
    public const val LOAD: String = "logfleet:act:load"
    public const val COPY: String = "logfleet:act:copy"
    public const val EXPORT: String = "logfleet:act:export"
    public const val SHARE: String = "logfleet:act:share"
    public const val POST: String = "logfleet:act:post"
    public const val STATUS: String = "logfleet:status"
    public const val PANE: String = "logfleet:pane"
    public const val PICKER_SEARCH: String = "logfleet:picker:search"
    public const val PICKER_LIST: String = "logfleet:picker:list"
    public const val PICKER_DONE: String = "logfleet:picker:done"
    public fun chip(pkg: String): String = "logfleet:chip:$pkg"
    public fun view(pkg: String): String = "logfleet:view:$pkg"
}

private const val VIEW_ALL = ""

/**
 * #2209 the fleet-wide logcat: WHICH apps (a multi-select picker, the fleet's com.diegonmarcos.* first, with Fleet apps / This app / Clear shortcuts and the selection as
 * chips), ONE app (the strip under View switches the pane between Combined and a single selected app), and Copy / Export / Share (and Post when the host gives [onPost])
 * of the SELECTED apps' logs, one titled block per app. The lines come from [reader]; nothing execs logcat on open (the user taps Load: an Android 13+ consent dialog).
 * Extracted from the Cloud SuperApp's FleetLogcatFragment; the header, palette ([dark]), the grant door ([onGrant], null = none offered), Post ([onPost]) and Save-as ([onExport], the host owns the file picker) are the host's.
 */
@Composable
public fun FleetLogcatScreen(
    reader: FleetLogcatReader,
    dark: Boolean,
    modifier: Modifier = Modifier,
    onGrant: (() -> Unit)? = null,
    onPost: (suspend (String) -> String)? = null,
    onExport: ((text: String, fileName: String) -> Unit)? = null,
) {
    val ctx = LocalContext.current
    val c = ThemeBackground.colors(dark)
    val scope = rememberCoroutineScope()
    var apps by remember { mutableStateOf<List<FleetLogcat.App>>(emptyList()) }
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var picking by remember { mutableStateOf(false) }
    var errorsOnly by remember { mutableStateOf(false) }
    var view by remember { mutableStateOf(VIEW_ALL) }
    var logs by remember { mutableStateOf<Map<String, List<LogcatModel.Rec>>>(emptyMap()) }
    var status by remember { mutableStateOf("Pick the apps, then tap Load.") }
    var held by remember { mutableStateOf(reader.holdsReadLogs(ctx)) }

    fun ensureApps(then: () -> Unit = {}) {
        if (apps.isNotEmpty()) { then(); return }
        scope.launch { apps = withContext(Dispatchers.IO) { FleetLogcat.apps(ctx) }; then() }
    }

    fun load() {
        val chosen = apps.filter { it.pkg in selected }
        if (chosen.isEmpty()) { status = "No app selected - pick apps first."; return }
        status = "Loading ${chosen.size} app(s)..."
        scope.launch {
            val raw = withContext(Dispatchers.IO) { FleetLogcat.read(ctx, reader, chosen.map { it.uid }.toSet(), errorsOnly) }
            logs = chosen.associate { it.pkg to LogcatModel.parse(raw[it.uid].orEmpty()) }
            if (view != VIEW_ALL && view !in logs) view = VIEW_ALL
            held = reader.holdsReadLogs(ctx)
            status = "Loaded ${logs.values.sumOf { it.size }} lines from ${chosen.size} app(s)" + (if (errorsOnly) " (errors only)" else "")
        }
    }

    val chosenApps = apps.filter { it.pkg in selected }
    val shownRecs: List<LogcatModel.Rec> = if (view == VIEW_ALL) logs.values.flatten() else logs[view].orEmpty()
    fun exportText(): String = LogcatModel.combine(chosenApps.filter { it.pkg in logs }.map { "${it.label} (${it.pkg})" to logs.getValue(it.pkg) })
    fun exportName() = "logcat-fleet-${chosenApps.size}apps-${SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())}.log"

    Column(modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(reader.mechanism(ctx), color = if (held) c.accentOnIsland else c.inkDim, fontSize = 11.sp, modifier = Modifier.testTag(FleetLogcatScreenTags.READER))
        if (!held && onGrant != null) LogChip("Grant all-app logs", c, FleetLogcatScreenTags.GRANT, true, onClick = { onGrant(); held = reader.holdsReadLogs(ctx) })

        Column(Modifier.fillMaxWidth().testTag(FleetLogcatScreenTags.APPS), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Apps - ${selected.size} selected", color = c.ink, fontSize = 12.sp)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                LogChip("Pick apps", c, FleetLogcatScreenTags.PICK, false, onClick = { ensureApps { picking = true } })
                LogChip("Fleet apps", c, FleetLogcatScreenTags.FLEET, false, onClick = { ensureApps { selected = apps.filter { it.fleet }.map { it.pkg }.toSet() } })
                LogChip("This app", c, FleetLogcatScreenTags.THIS, false, onClick = { selected = setOf(ctx.packageName); ensureApps() })
                LogChip("Clear selection", c, FleetLogcatScreenTags.NONE, false, onClick = { selected = emptySet(); logs = emptyMap(); view = VIEW_ALL })
            }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (pkg in selected.sorted()) {
                    val label = apps.firstOrNull { it.pkg == pkg }?.label ?: pkg
                    LogChip("$label  x", c, FleetLogcatScreenTags.chip(pkg), false, onClick = { selected = selected - pkg; logs = logs - pkg; if (view == pkg) view = VIEW_ALL })
                }
            }
        }

        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("View", color = c.ink, fontSize = 12.sp)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                LogChip("All logs", c, "logfleet:level:all", !errorsOnly, onClick = { errorsOnly = false })
                LogChip("Errors", c, "logfleet:level:err", errorsOnly, onClick = { errorsOnly = true })
            }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                LogChip("Combined", c, FleetLogcatScreenTags.view(""), view == VIEW_ALL, onClick = { view = VIEW_ALL })
                for (a in chosenApps) LogChip(a.label, c, FleetLogcatScreenTags.view(a.pkg), view == a.pkg, onClick = { view = a.pkg })
            }
        }

        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            LogChip("Load", c, FleetLogcatScreenTags.LOAD, true, onClick = { ensureApps { load() } })
            LogChip("Copy", c, FleetLogcatScreenTags.COPY, false, onClick = { copy(ctx, exportText()) })
            if (onExport != null) LogChip("Export", c, FleetLogcatScreenTags.EXPORT, false, onClick = { onExport(exportText(), exportName()) })
            LogChip("Share", c, FleetLogcatScreenTags.SHARE, false, onClick = { share(ctx, exportText()) })
            if (onPost != null) LogChip("Post c3-api", c, FleetLogcatScreenTags.POST, false, onClick = {
                val body = exportText()
                status = "Sending..."
                scope.launch { status = withContext(Dispatchers.IO) { onPost(body) } }
            })
        }

        Text(status, color = c.inkDim, fontSize = 11.sp, modifier = Modifier.testTag(FleetLogcatScreenTags.STATUS))
        LogPane(shownRecs, c, Modifier.weight(1f))
    }

    if (picking) AppPicker(apps, selected, c, { selected = it }) { picking = false }
}

@Composable
private fun LogPane(recs: List<LogcatModel.Rec>, c: ThemeColors, modifier: Modifier) {
    LazyColumn(modifier.fillMaxWidth().heightIn(min = 160.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xFF0D0D12)).padding(8.dp).testTag(FleetLogcatScreenTags.PANE)) {
        items(recs) { r ->
            Text(r.raw, color = lineColor(r.level, c), fontFamily = FontFamily.Monospace, fontSize = 10.sp, softWrap = false, modifier = Modifier.horizontalScroll(rememberScrollState()))
        }
    }
}

private fun lineColor(level: Char, c: ThemeColors): Color = when (level) {
    'E', 'F', 'A' -> Color(0xFFFF6B6B)
    'W' -> Color(0xFFFFC857)
    'I' -> Color(0xFF8BE28B)
    else -> Color(0xFFC9C9D4)
}

@Composable
private fun LogChip(label: String, c: ThemeColors, tag: String, on: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Text(
        label,
        Modifier.clip(shape).background(if (on) c.tabSelected else c.island, shape).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 6.dp).testTag(tag),
        color = if (on) c.onTabSelected else c.onIsland, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
    )
}

/** The multi-select: a search box over a checkbox list; the selection applies as it is ticked. */
@Composable
private fun AppPicker(apps: List<FleetLogcat.App>, selected: Set<String>, c: ThemeColors, onSelected: (Set<String>) -> Unit, onDone: () -> Unit) {
    var q by remember { mutableStateOf("") }
    val shown = apps.filter { q.isBlank() || it.label.contains(q, true) || it.pkg.contains(q, true) }
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text("Logs for which apps (${selected.size})") },
        text = {
            Column {
                OutlinedTextField(q, { q = it }, singleLine = true, label = { Text("Search") }, modifier = Modifier.fillMaxWidth().testTag(FleetLogcatScreenTags.PICKER_SEARCH))
                LazyColumn(Modifier.height(320.dp).testTag(FleetLogcatScreenTags.PICKER_LIST)) {
                    items(shown) { a ->
                        val on = a.pkg in selected
                        Row(Modifier.fillMaxWidth().clickable { onSelected(if (on) selected - a.pkg else selected + a.pkg) }.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(on, { onSelected(if (on) selected - a.pkg else selected + a.pkg) })
                            Column {
                                Text(a.label, fontSize = 13.sp)
                                Text(a.pkg + if (a.fleet) " - fleet" else "", fontSize = 10.sp)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { Text("Done", Modifier.clickable(onClick = onDone).padding(12.dp).testTag(FleetLogcatScreenTags.PICKER_DONE), color = c.accentOnIsland) },
    )
}

private fun copy(ctx: Context, text: String) {
    (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("fleet logcat", LogcatModel.shareable(text)))
    Toast.makeText(ctx, "Copied ${text.length} chars", Toast.LENGTH_SHORT).show()
}

private fun share(ctx: Context, text: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, "Fleet logcat").putExtra(Intent.EXTRA_TEXT, LogcatModel.shareable(text))
    ctx.startActivity(Intent.createChooser(send, "Fleet logcat").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}
