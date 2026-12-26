package com.diegonmarcos.superapp.appstore

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * #2359 Cloud > Releases > WebApps: the Apps list's layout over each app's web build AS HELD in the SuperApp's embedded browser. Every
 * figure comes from the SuperApp's measurement over IPC; the actions are its actions.
 */
internal object StoreWebAppsPage {
    private val UP = 0xFF48BB78.toInt()
    private val UPD = 0xFFED8936.toInt()
    private val MISS = 0xFF63B3ED.toInt()
    private val RED = 0xFFF56565.toInt()

    private fun call(ctx: Context, method: String, app: String? = null): Result<StoreWebApps.Status> = runCatching {
        val reply = ctx.contentResolver.call(Uri.parse("content://${StoreWebApps.AUTHORITY}"), method, app, null)
            ?: error("the SuperApp did not answer")
        StoreWebApps.parse(reply.getString("json").orEmpty())
    }

    private fun open(ctx: Context, id: String) {
        runCatching {
            ctx.startActivity(Intent(Intent.ACTION_MAIN)
                .setComponent(ComponentName(StoreWebApps.SUPERAPP, "${StoreWebApps.SUPERAPP}.MainActivity"))
                .putExtra("shortcut_action", StoreWebApps.OPEN_BASE + "$id/").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    /** [shelf] = an app's category (order to title), [group] = the page's collapsible group header. */
    @Composable
    fun Content(
        ctx: Context,
        shelf: (String) -> Pair<String, String>?,
        group: @Composable (String, String, Int, @Composable () -> Unit) -> Unit,
    ) {
        var status by remember { mutableStateOf<StoreWebApps.Status?>(null) }
        var failure by remember { mutableStateOf<String?>(null) }
        var request by remember { mutableStateOf("report" to (null as String?)) }
        var tick by remember { mutableIntStateOf(0) }
        var filter by remember { mutableIntStateOf(0) }
        var open by remember { mutableStateOf<String?>(null) }
        fun ask(method: String, app: String?) { request = method to app; tick++ }
        // #2454 every return to the page measures again (the web apps are opened elsewhere), and the SuperApp's own measurements
        // (one after each web app page load) are read as they arrive.
        LifecycleResumeEffect(Unit) { ask("measure", null); onPauseOrDispose {} }
        var changes by remember { mutableIntStateOf(0) }
        DisposableEffect(Unit) {
            val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) { changes++ }
            }
            runCatching { ctx.contentResolver.registerContentObserver(Uri.parse("content://${StoreWebApps.AUTHORITY}"), false, observer) }
            onDispose { ctx.contentResolver.unregisterContentObserver(observer) }
        }
        LaunchedEffect(changes) {
            if (changes > 0) withContext(Dispatchers.IO) { call(ctx, "report") }.onSuccess { status = it; failure = null }
        }
        LaunchedEffect(tick) {
            var method = request.first
            var app = request.second
            while (true) {
                val r = withContext(Dispatchers.IO) { call(ctx, method, app) }
                r.onSuccess { status = it; failure = null }.onFailure { failure = it.message ?: it.javaClass.simpleName }
                if (r.getOrNull()?.busy.isNullOrEmpty()) break
                method = "report"; app = null
                delay(2_000)
            }
        }
        failure?.let { StoreCaption("The SuperApp's web apps cannot be read ($it). It needs Cloud SuperApp with #2359 installed.", color = RED, tag = "store-webapps:failure") }
        val s = status ?: run { if (failure == null) StoreCaption("Measuring in the SuperApp…"); return }
        StoreCaption(StoreWebApps.measured(s.at, System.currentTimeMillis(), { StoreStale.clockText(it) }, { now, at -> GhActions.ago(now, at) }), tag = "store-webapps:measured")
        StoreRow.Summary(StoreWebApps.totals(s.rows, ::human), tag = "store-webapps:totals")
        if (s.busy.isNotEmpty()) StoreCaption("Working: ${s.busy}", tag = "store-webapps:busy")
        if (s.error.isNotEmpty()) StoreCaption(s.error, color = RED, tag = "store-webapps:error")
        StoreRow.Actions(listOf(
            StoreVerb("Update all", UPD, { ask("update", "*") }, "store-webapps:update-all", live = s.busy.isEmpty() && s.rows.any { it.outdated }),
            StoreVerb("Measure again", Ink.GREY_FILL, { ask("measure", null) }, "store-webapps:measure", live = s.busy.isEmpty()),
        ))
        StoreRow.Filters(listOf("All", "⬆ Updates", "◯ Missing", "✓ Installed"), filter, { filter = it })
        val rows = s.rows.filter { StoreWebApps.inFilter(it, filter) }
            .sortedWith(compareBy({ shelf(it.id)?.first ?: "999" }, { it.id }))
        if (rows.isEmpty()) StoreCaption("Nothing here.")
        rows.groupBy { shelf(it.id)?.second ?: "Other" }.forEach { (title, members) ->
            group("webapps:$title", title, members.size) { Header(); members.forEach { r -> AppRow(ctx, r, open == r.id, { open = if (open == r.id) null else r.id }, s.busy.isEmpty(), ::ask) } }
        }
    }

    private fun human(n: Long) = com.diegonmarcos.superapp.updater.FleetIdentity.human(n)

    private fun time(at: Long) = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US).format(java.util.Date(at))

    /** #2454 the column titles over a group's rows. */
    @Composable
    private fun Header() {
        Line(Modifier) { col ->
            Text(col.head.uppercase(), color = Ink.DIM.ink(), fontSize = StoreDensity.T_MICRO.sp, maxLines = 1,
                overflow = TextOverflow.Ellipsis, textAlign = if (col.numeric) TextAlign.End else TextAlign.Start,
                modifier = Modifier.fillMaxWidth())
        }
    }

    /** One line over [StoreWebApps.Col]'s widths, so the titles and every row align. */
    @Composable
    private fun Line(modifier: Modifier, cell: @Composable (StoreWebApps.Col) -> Unit) {
        Row(modifier.fillMaxWidth().padding(horizontal = sdp(StoreDensity.S4)), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(sdp(StoreDensity.S2))) {
            StoreWebApps.Col.entries.forEach { col -> Box(Modifier.weight(StoreDensity.WEB_COLUMNS[col.ordinal])) { cell(col) } }
        }
    }

    @Composable
    private fun AppRow(ctx: Context, r: StoreWebApps.Row, isOpen: Boolean, toggle: () -> Unit, idle: Boolean, ask: (String, String?) -> Unit) {
        val colour = when {
            r.cacheError.isNotEmpty() -> RED
            r.state == "current" -> UP
            r.state == "outdated" -> UPD
            r.state == "not_cached" -> MISS
            else -> Ink.DIM
        }
        val cells = StoreWebApps.cells(r, isOpen, ::human)
        StoreRow.Card(tag = "store-webapps:${r.id}") {
            Line(Modifier.tap(toggle).padding(vertical = sdp(StoreDensity.S8))) { col ->
                // an outdated app keeps its one-tap Update: the state word is the button
                val update = col == StoreWebApps.Col.STATE && r.outdated && idle
                Text(if (update) "⬆ " + cells.getValue(col) else cells.getValue(col),
                    color = when (col) {
                        StoreWebApps.Col.DOT, StoreWebApps.Col.STATE -> colour.ink()
                        StoreWebApps.Col.APP, StoreWebApps.Col.WASM, StoreWebApps.Col.DATA, StoreWebApps.Col.TOTAL -> Ink.WHITE.ink()
                        else -> Ink.DIM.ink()
                    },
                    fontSize = (if (col == StoreWebApps.Col.APP) StoreDensity.T_CAPTION else StoreDensity.T_MICRO).sp,
                    fontWeight = if (col == StoreWebApps.Col.APP) FontWeight.Bold else null,
                    fontFamily = if (col.numeric) FontFamily.Monospace else null,
                    textAlign = if (col.numeric) TextAlign.End else TextAlign.Start,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth().then(
                        if (update) Modifier.testTag("store-webapps-quick:${r.id}").tap { ask("update", r.id) } else Modifier))
            }
            if (isOpen) Column(Modifier.padding(start = sdp(StoreDensity.S12), end = sdp(StoreDensity.S12), bottom = sdp(StoreDensity.S8))) {
                StoreWebApps.details(r, ::human, ::time).forEach {
                    Text(it, color = Ink.DIM.ink(), fontSize = StoreDensity.T_CAPTION.sp, fontFamily = FontFamily.Monospace)
                }
                StoreRow.Actions(listOf(
                    StoreVerb("Update", UPD, { ask("update", r.id) }, "store-webapps-update:${r.id}", live = idle && r.commit.isNotEmpty()),
                    StoreVerb("Clear cache", Ink.GREY_FILL, { ask("clear_cache", r.id) }, "store-webapps-clear-cache:${r.id}", live = idle),
                    StoreVerb("Clear data", RED, { ask("clear_data", r.id) }, "store-webapps-clear-data:${r.id}", live = idle),
                    StoreVerb("Open in WebApps", MISS, { open(ctx, r.id) }, "store-webapps-open:${r.id}"),
                ))
            }
        }
    }
}
