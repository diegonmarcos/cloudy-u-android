package com.diegonmarcos.superapp.appstore

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.sp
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
        var request by remember { mutableStateOf("measure" to (null as String?)) }
        var tick by remember { mutableIntStateOf(0) }
        var filter by remember { mutableIntStateOf(0) }
        var open by remember { mutableStateOf<String?>(null) }
        fun ask(method: String, app: String?) { request = method to app; tick++ }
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
        StoreRow.Summary(StoreWebApps.totals(s.rows, com.diegonmarcos.superapp.updater.FleetIdentity::human), tag = "store-webapps:totals")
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
            group("webapps:$title", title, members.size) { members.forEach { r -> Row(ctx, r, open == r.id, { open = if (open == r.id) null else r.id }, s.busy.isEmpty(), ::ask) } }
        }
    }

    @Composable
    private fun Row(ctx: Context, r: StoreWebApps.Row, isOpen: Boolean, toggle: () -> Unit, idle: Boolean, ask: (String, String?) -> Unit) {
        val colour = when (r.state) { "current" -> UP; "outdated" -> UPD; "not_cached" -> MISS; else -> Ink.DIM }
        val published = if (r.commit.isEmpty()) "not published" else "published ${r.version} ${r.publishedAt.take(10)}"
        val cached = if (!r.cached) "not cached" else "cached ${r.cachedCommit.take(8)} " +
            java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US).format(java.util.Date(r.updatedAt))
        StoreRow.Item(r.id, isOpen, toggle, tag = "store-webapps:${r.id}", dot = if (r.cached) "●" else "◯", dotColor = colour,
            meta = "${r.stateLabel} · $published · $cached", metaColor = colour,
            quick = StoreQuick("Update", UPD) { ask("update", r.id) }.takeIf { r.outdated && idle },
            below = {
                Text("wasm+assets ${com.diegonmarcos.superapp.updater.FleetIdentity.human(r.codeBytes)} · data ${com.diegonmarcos.superapp.updater.FleetIdentity.human(r.dataBytes)} · total ${com.diegonmarcos.superapp.updater.FleetIdentity.human(r.totalBytes)}",
                    color = Ink.DIM.ink(), fontSize = StoreDensity.T_CAPTION.sp, fontFamily = FontFamily.Monospace)
            }) {
            StoreRow.Actions(listOf(
                StoreVerb("Update", UPD, { ask("update", r.id) }, "store-webapps-update:${r.id}", live = idle && r.commit.isNotEmpty()),
                StoreVerb("Clear cache", Ink.GREY_FILL, { ask("clear_cache", r.id) }, "store-webapps-clear-cache:${r.id}", live = idle),
                StoreVerb("Clear data", RED, { ask("clear_data", r.id) }, "store-webapps-clear-data:${r.id}", live = idle),
                StoreVerb("Open in WebApps", MISS, { open(ctx, r.id) }, "store-webapps-open:${r.id}"),
            ))
        }
    }
}
