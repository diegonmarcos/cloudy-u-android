package com.diegonmarcos.cloudc3.pages

import android.content.Context
import android.os.Bundle
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.diegonmarcos.cloudc3.Declarations
import com.diegonmarcos.cloudc3.R
import com.diegonmarcos.superapp.ops.charts.OpsBar
import com.diegonmarcos.superapp.ops.charts.OpsBarList
import com.diegonmarcos.superapp.ops.charts.OpsColumn
import com.diegonmarcos.superapp.ops.charts.OpsDataTable
import com.diegonmarcos.superapp.ops.charts.OpsDonut
import com.diegonmarcos.superapp.ops.charts.OpsKpiCard
import com.diegonmarcos.superapp.ops.charts.OpsPanel
import com.diegonmarcos.superapp.ops.charts.OpsRow
import com.diegonmarcos.superapp.ops.charts.OpsSlice
import com.diegonmarcos.superapp.uikit.KitComposeFragment
import com.diegonmarcos.superapp.uikit.KitDensity
import com.diegonmarcos.superapp.uikit.KitPalette
import com.diegonmarcos.superapp.uikit.LocalKitPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Test tags of the Alerts pages (one place, read by AlertsRenderTest). */
object AlertsTags {
    const val HEADER = "alerts_header"
    const val KPIS = "alerts_kpis"
    const val SPLIT = "alerts_split"
    const val GROUPS = "alerts_groups"
    const val TABLE = "alerts_table"
    const val SKIPPED = "alerts_skipped"
    const val DETAIL = "alerts_detail"
    const val MESSAGES = "alerts_messages"
    fun field(f: String) = "alerts_field:$f"
}

/** What one channel's messages are: still loading, read, or why not. */
sealed class AlertMessages {
    object Loading : AlertMessages()
    data class Ok(val messages: List<Alerts.Message>) : AlertMessages()
    data class Failed(val why: String) : AlertMessages()
}

/** This phone's last read of each channel (epoch seconds), kept in the app's own SharedPreferences. */
class AlertsReadStore(ctx: Context) {
    private val prefs = ctx.applicationContext.getSharedPreferences("c3_alerts_read", Context.MODE_PRIVATE)
    fun all(): Map<String, Long> = prefs.all.mapNotNull { (k, v) -> (v as? Long)?.let { k to it } }.toMap()
    fun mark(id: String, epochS: Long) { prefs.edit().putLong(id, epochS).apply() }
}

/**
 * #2119 Obsv > Alerts > Channels Apps | Channels Websites | Channels Infra: one page per declared section ([ARG_SECTION]). Reads the
 * catalogue live from c3-infra-api (the declared `source`, mesh first then the public route with the bearer, via [ApiFleetLive]);
 * when the API does not answer, the baked catalogue (data/alert_channels.json) is drawn with every status unknown and the reason.
 */
class AlertsFragment : KitComposeFragment() {
    override fun palette(): KitPalette = c3KitPalette(requireContext())

    @Composable
    override fun Content() {
        val ctx = LocalContext.current
        val section = arguments?.getString(ARG_SECTION).orEmpty()
        val decl = remember { Alerts.decl(Declarations.uiSectionsJson) }
        val live = remember { ApiFleetLive(ctx) }
        val store = remember { AlertsReadStore(ctx) }
        val reads = remember { mutableStateMapOf<String, Long>().apply { putAll(store.all()) } }
        val messages = remember { mutableStateMapOf<String, AlertMessages>() }
        var snap by remember { mutableStateOf<Alerts.Snapshot?>(null) }
        var refresh by remember { mutableIntStateOf(0) }
        LaunchedEffect(refresh) {
            snap = when (val r = live.get(decl.source)) {
                is FleetLive.Result.Body -> runCatching { Alerts.parseLive(r.text) }.getOrElse { Alerts.parseBaked(Declarations.alertChannels, "answer not readable: ${it.message}") }
                is FleetLive.Result.Failed -> Alerts.parseBaked(Declarations.alertChannels, r.why)
            }
        }
        val s = snap ?: Alerts.parseBaked(Declarations.alertChannels, stringResource(R.string.alerts_loading))
        AlertsBody(section, s, reads, System.currentTimeMillis() / 1000, messages,
            onOpen = { c ->
                if (messages[c.id] !is AlertMessages.Ok) {
                    messages[c.id] = AlertMessages.Loading
                    messages[c.id] = when (val r = withContext(Dispatchers.IO) { live.get(Alerts.messagesPath(decl, c.id)) }) {
                        is FleetLive.Result.Body -> runCatching { AlertMessages.Ok(Alerts.parseMessages(r.text)) }.getOrElse { AlertMessages.Failed("answer not readable: ${it.message}") }
                        is FleetLive.Result.Failed -> AlertMessages.Failed(r.why)
                    }
                }
                val newest = (messages[c.id] as? AlertMessages.Ok)?.messages?.maxOfOrNull { it.time } ?: c.lastTime
                if (newest != null) { store.mark(c.id, newest); reads[c.id] = newest }
            },
            onRefresh = { messages.clear(); refresh++ })
    }

    companion object {
        const val ARG_SECTION = "section"
        fun newInstance(section: String) = AlertsFragment().apply { arguments = Bundle().apply { putString(ARG_SECTION, section) } }
    }
}

/** The page body: header, KPI cards, status split, posts per group, the channel table (a tap opens the messages), the skipped list. */
@Composable
fun AlertsBody(
    section: String, snap: Alerts.Snapshot, reads: Map<String, Long>, nowS: Long, messages: SnapshotStateMap<String, AlertMessages>,
    onOpen: suspend (Alerts.Channel) -> Unit, onRefresh: () -> Unit,
) {
    val p = LocalKitPalette.current
    val chans = Alerts.inSection(snap, section)
    val (up, down, unknown) = Alerts.split(chans)
    val unreadTotal = chans.sumOf { Alerts.unread(it, reads[it.id]) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        val sub = listOfNotNull(
            if (snap.live) stringResource(R.string.alerts_live, snap.generatedAt) else stringResource(R.string.alerts_baked),
            snap.keyHeld?.let { if (it) stringResource(R.string.alerts_key_held) else stringResource(R.string.alerts_key_missing) },
            snap.lastProbeRun?.let { stringResource(R.string.alerts_last_probe, Alerts.age(nowS, it / 1000)) },
            snap.lastReport?.let { stringResource(R.string.alerts_last_report, Alerts.age(nowS, it / 1000)) },
        ).joinToString(" · ")
        OpsPanel(stringResource(R.string.alerts_title, chans.size), subtitle = sub, error = snap.why ?: snap.readError, retryLabel = stringResource(R.string.alerts_retry),
            onRetry = onRefresh, tag = AlertsTags.HEADER) {
            Row(Modifier.fillMaxWidth().testTag(AlertsTags.KPIS), horizontalArrangement = Arrangement.spacedBy(KitDensity.small)) {
                val spark = Alerts.perDay(chans, nowS)
                OpsKpiCard(stringResource(R.string.alerts_kpi_channels), "${chans.size}", null, spark, Modifier.weight(1f))
                OpsKpiCard(stringResource(R.string.alerts_kpi_down), "$down", null, emptyList(), Modifier.weight(1f), lowerIsBetter = true)
                OpsKpiCard(stringResource(R.string.alerts_kpi_unknown), "$unknown", null, emptyList(), Modifier.weight(1f), lowerIsBetter = true)
                OpsKpiCard(stringResource(R.string.alerts_kpi_unread), "$unreadTotal", null, emptyList(), Modifier.weight(1f))
            }
        }
        OpsPanel(stringResource(R.string.alerts_split), tag = AlertsTags.SPLIT) {
            OpsDonut(listOf(OpsSlice(Alerts.UP, up.toDouble(), p.ok), OpsSlice(Alerts.DOWN, down.toDouble(), p.bad), OpsSlice(Alerts.UNKNOWN, unknown.toDouble(), p.warn)),
                "$down", stringResource(R.string.alerts_kpi_down))
        }
        val groups = Alerts.byGroup(chans)
        val top = groups.maxOfOrNull { it.second }?.takeIf { it > 0 } ?: 1L
        OpsPanel(stringResource(R.string.alerts_groups), tag = AlertsTags.GROUPS) {
            OpsBarList(groups.map { (g, n) -> OpsBar(g, "$n", n.toDouble() / top) }, tag = "${AlertsTags.GROUPS}:bars")
        }
        val cols = listOf(
            OpsColumn("status", stringResource(R.string.alerts_col_status)), OpsColumn("unread", stringResource(R.string.alerts_col_unread)),
            OpsColumn("last", stringResource(R.string.alerts_col_last)), OpsColumn("posts", stringResource(R.string.alerts_col_posts)),
            OpsColumn("latency", stringResource(R.string.alerts_col_latency)), OpsColumn("http", stringResource(R.string.alerts_col_http)),
            OpsColumn("tls", stringResource(R.string.alerts_col_tls)), OpsColumn("crashes", stringResource(R.string.alerts_col_crashes)),
        )
        val byId = chans.associateBy { it.id }
        val rows = chans.map { c ->
            OpsRow(c.id, c.label, mapOf(
                "status" to Alerts.statusCode(c.status), "unread" to Alerts.unread(c, reads[c.id]).toDouble(),
                "last" to c.lastTime?.let { (nowS - it).toDouble() }, "posts" to c.count7d.toDouble(), "latency" to c.latencyMs?.toDouble(),
                "http" to c.http?.toDouble(), "tls" to c.tlsDays?.toDouble(), "crashes" to c.crashes?.toDouble(),
            ), share = 0.0, lead = c.status, note = listOfNotNull(c.group, c.kind, c.statusReason).joinToString(" · "))
        }
        OpsPanel(stringResource(R.string.alerts_table), subtitle = stringResource(R.string.alerts_table_hint), tag = AlertsTags.TABLE) {
            OpsDataTable(rows, cols, nameLabel = stringResource(R.string.alerts_col_name), searchHint = stringResource(R.string.alerts_search),
                emptyText = stringResource(R.string.alerts_empty), initialSort = "status", tag = "${AlertsTags.TABLE}:rows",
                format = { col, v -> when (col) {
                    "status" -> Alerts.statusName(v)
                    "last" -> if (v == null) "–" else Alerts.age(nowS, nowS - v.toLong())
                    else -> if (v == null) "–" else v.toLong().toString()
                } },
                drill = { r -> byId[r.key]?.let { c -> ChannelDetail(c, reads[c.id], nowS, messages[c.id], onOpen) } })
        }
        if (snap.skipped.isNotEmpty() && section == "websites") {
            OpsPanel(stringResource(R.string.alerts_skipped, snap.skipped.size), tag = AlertsTags.SKIPPED) {
                snap.skipped.forEach { k -> Text("${k.id} · ${k.why} · ${k.source}", color = p.textSecondary, fontSize = KitDensity.caption) }
            }
        }
    }
}

/** One channel: every field of its row, then its messages (opening it marks it read). */
@Composable
fun ChannelDetail(c: Alerts.Channel, lastReadS: Long?, nowS: Long, msgs: AlertMessages?, onOpen: suspend (Alerts.Channel) -> Unit) {
    val p = LocalKitPalette.current
    LaunchedEffect(c.id) { onOpen(c) }
    Column(Modifier.fillMaxWidth().padding(KitDensity.small).testTag(AlertsTags.DETAIL)) {
        @Composable
        fun field(f: String, label: Int, value: String?) = Row(Modifier.fillMaxWidth().testTag(AlertsTags.field(f))) {
            Text(stringResource(label), color = p.textSecondary, fontSize = KitDensity.caption, modifier = Modifier.weight(0.35f))
            Text(value ?: "–", color = p.textPrimary, fontSize = KitDensity.caption, modifier = Modifier.weight(0.65f), maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
        field("name", R.string.alerts_f_name, "${c.label} (${c.name})")
        field("unread", R.string.alerts_f_unread, "${Alerts.unread(c, lastReadS)}")
        field("last_time", R.string.alerts_f_last_time, Alerts.age(nowS, c.lastTime))
        field("status", R.string.alerts_f_status, c.status)
        field("status_reason", R.string.alerts_f_status_reason, c.statusReason)
        field("status_since", R.string.alerts_f_status_since, Alerts.age(nowS, c.statusSince?.let { it / 1000 }))
        field("last_check", R.string.alerts_f_last_check, Alerts.age(nowS, c.lastCheck?.let { it / 1000 }))
        field("count_7d", R.string.alerts_f_count_7d, "${c.count7d}")
        field("last_title", R.string.alerts_f_last_title, c.lastTitle)
        field("last_priority", R.string.alerts_f_last_priority, c.lastPriority?.toString())
        field("latency_ms", R.string.alerts_f_latency, c.latencyMs?.toString())
        field("http", R.string.alerts_f_http, c.http?.toString())
        field("tls_days", R.string.alerts_f_tls, c.tlsDays?.toString())
        field("release_at", R.string.alerts_f_release, c.releaseAt)
        field("crashes", R.string.alerts_f_crashes, c.crashes?.toString())
        field("probes", R.string.alerts_f_probes, c.probes.joinToString("; ").ifEmpty { null })
        field("group", R.string.alerts_f_group, c.group)
        field("kind", R.string.alerts_f_kind, c.kind)
        field("desc", R.string.alerts_f_desc, c.desc)
        field("source", R.string.alerts_f_source, c.source)
        field("topic", R.string.alerts_f_topic, if (c.topic != null) stringResource(R.string.alerts_topic_held) else null)
        field("rss", R.string.alerts_f_rss, c.rss)
        Column(Modifier.fillMaxWidth().padding(top = KitDensity.small).testTag(AlertsTags.MESSAGES)) {
            Text(stringResource(R.string.alerts_messages), color = p.textPrimary, fontSize = KitDensity.caption, fontWeight = FontWeight.SemiBold)
            when (msgs) {
                null, AlertMessages.Loading -> Text(stringResource(R.string.alerts_loading), color = p.textSecondary, fontSize = KitDensity.caption)
                is AlertMessages.Failed -> Text(msgs.why, color = p.bad, fontSize = KitDensity.caption)
                is AlertMessages.Ok -> if (msgs.messages.isEmpty()) Text(stringResource(R.string.alerts_no_messages), color = p.textSecondary, fontSize = KitDensity.caption)
                else msgs.messages.forEach { m ->
                    val color = if (m.priority >= 4) p.bad else if (m.priority == 3L) p.textPrimary else p.textSecondary
                    Column(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                        Text("${Alerts.age(nowS, m.time)} · p${m.priority} · ${m.title ?: ""}", color = color, fontSize = KitDensity.caption, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(m.message, color = p.textSecondary, fontSize = KitDensity.caption, maxLines = 6, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

