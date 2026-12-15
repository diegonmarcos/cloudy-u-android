package com.diegonmarcos.cloudc3.pages

import android.os.Bundle
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.diegonmarcos.cloudc3.R
import com.diegonmarcos.cloudc3.cloud.OpsClient
import com.diegonmarcos.superapp.ops.charts.OpsBar
import com.diegonmarcos.superapp.ops.charts.OpsBarList
import com.diegonmarcos.superapp.ops.charts.OpsColumn
import com.diegonmarcos.superapp.ops.charts.OpsDataTable
import com.diegonmarcos.superapp.ops.charts.OpsDonut
import com.diegonmarcos.superapp.ops.charts.OpsKpiCard
import com.diegonmarcos.superapp.ops.charts.OpsPanel
import com.diegonmarcos.superapp.ops.charts.OpsRow
import com.diegonmarcos.superapp.ops.charts.OpsSlice
import com.diegonmarcos.superapp.ops.dagu.DaguPrefs
import com.diegonmarcos.superapp.uikit.KitComposeFragment
import com.diegonmarcos.superapp.uikit.KitDensity
import com.diegonmarcos.superapp.uikit.KitPalette
import com.diegonmarcos.superapp.uikit.LocalKitPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Test tags of the Probes and Checks pages (one place, read by the render test). */
object ProbesTags {
    const val FORM = "probes_form"
    const val SUGGEST = "probes_suggest"
    const val RUN = "probes_run"
    const val RESULT = "probes_result"
    const val HISTORY = "probes_history"
    const val CHECKS_HEADER = "checks_header"
    const val CHECKS_KPIS = "checks_kpis"
    const val CHECKS_SUITES = "checks_suites"
    const val CHECKS_TABLE = "checks_table"
    fun field(f: String) = "probes_field:$f"
    fun checkField(f: String) = "checks_field:$f"
}

private sealed class ProbeRun {
    object Idle : ProbeRun()
    object Running : ProbeRun()
    data class Done(val r: Probes.Result) : ProbeRun()
    data class Failed(val why: String) : ProbeRun()
}

private suspend fun bearer(ctx: android.content.Context): String = withContext(Dispatchers.IO) { runCatching { DaguPrefs(ctx).bearerToken }.getOrDefault("") }

/**
 * #2119 Obsv > Health > Probes: Ping URL | Ping IP | Probe service | Probe API ([ARG_MODE]). One console per mode: the target (with the
 * fleet's own targets from GET /tests/probe/targets as suggestions), the mode's own inputs (port; method, expected status, JSON field
 * check), Run, the answer with every field, and this session's earlier runs. The request goes to c3-infra-api POST /tests/probe/run.
 */
class ProbesFragment : KitComposeFragment() {
    override fun palette(): KitPalette = c3KitPalette(requireContext())

    @Composable
    override fun Content() {
        val ctx = LocalContext.current
        val mode = Probes.modeOf(arguments?.getString(ARG_MODE))
        val p = LocalKitPalette.current
        val scope = rememberCoroutineScope()
        var targets by remember { mutableStateOf<Probes.Targets?>(null) }
        var targetsWhy by remember { mutableStateOf<String?>(null) }
        var target by remember { mutableStateOf("") }
        var port by remember { mutableStateOf("22") }
        var method by remember { mutableStateOf("GET") }
        var status by remember { mutableStateOf("") }
        var jsonPath by remember { mutableStateOf("") }
        var jsonEquals by remember { mutableStateOf("") }
        var run by remember { mutableStateOf<ProbeRun>(ProbeRun.Idle) }
        val history = remember { mutableStateListOf<Probes.Result>() }
        var refresh by remember { mutableIntStateOf(0) }
        LaunchedEffect(refresh) {
            val b = bearer(ctx)
            when (val r = withContext(Dispatchers.IO) { OpsClient.get(Probes.TARGETS_PATH, b, "probe targets") }) {
                is OpsClient.Outcome.Ok -> runCatching { Probes.parseTargets(r.body) }.onSuccess { targets = it; targetsWhy = null }.onFailure { targetsWhy = "answer not readable: ${it.message}" }
                is OpsClient.Outcome.Failed -> targetsWhy = EnginesModel.failureWhy(r.kind.name, r.message)
            }
        }
        val suggestions = targets?.let { Probes.suggestions(mode, it) }.orEmpty()
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            OpsPanel(stringResource(modeTitle(mode)), subtitle = stringResource(modeHint(mode)), error = targetsWhy, retryLabel = stringResource(R.string.probes_retry),
                onRetry = { refresh++ }, tag = ProbesTags.FORM) {
                OutlinedTextField(target, { target = it }, label = { Text(stringResource(modeTarget(mode))) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (mode == Probes.IP) OutlinedTextField(port, { port = it }, label = { Text(stringResource(R.string.probes_port)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (mode == Probes.API) {
                    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(KitDensity.small)) {
                        Probes.METHODS.forEach { m ->
                            Text(m, color = if (m == method) p.textPrimary else p.textSecondary, fontSize = KitDensity.caption,
                                fontWeight = if (m == method) FontWeight.Bold else FontWeight.Normal, modifier = Modifier.clickable { method = m }.padding(KitDensity.small))
                        }
                    }
                    OutlinedTextField(status, { status = it }, label = { Text(stringResource(R.string.probes_expect_status)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(jsonPath, { jsonPath = it }, label = { Text(stringResource(R.string.probes_json_path)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(jsonEquals, { jsonEquals = it }, label = { Text(stringResource(R.string.probes_json_equals)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
                val refused = Probes.requestJson(mode, target, port, method, status, jsonPath, jsonEquals).second
                Button(onClick = {
                    val (body, _) = Probes.requestJson(mode, target, port, method, status, jsonPath, jsonEquals)
                    if (body != null) scope.launch {
                        run = ProbeRun.Running
                        val b = bearer(ctx)
                        run = when (val r = withContext(Dispatchers.IO) { OpsClient.runProbe(body, b) }) {
                            is OpsClient.Outcome.Ok -> runCatching { Probes.parseResult(r.body) }.fold({ history.add(0, it); ProbeRun.Done(it) }, { ProbeRun.Failed("answer not readable: ${it.message}") })
                            is OpsClient.Outcome.Failed -> ProbeRun.Failed(EnginesModel.failureWhy(r.kind.name, r.message))
                        }
                    }
                }, enabled = refused == null && run !is ProbeRun.Running, modifier = Modifier.fillMaxWidth().testTag(ProbesTags.RUN)) {
                    Text(stringResource(if (run is ProbeRun.Running) R.string.probes_running else R.string.probes_run))
                }
                if (refused != null && target.isNotBlank()) Text(stringResource(R.string.probes_refused, refused), color = p.warn, fontSize = KitDensity.caption)
            }
            OpsPanel(stringResource(R.string.probes_suggest, suggestions.size), tag = ProbesTags.SUGGEST) {
                if (suggestions.isEmpty()) Text(stringResource(R.string.probes_no_suggest), color = p.textSecondary, fontSize = KitDensity.caption)
                suggestions.take(60).forEach { (label, value) ->
                    Text(label, color = p.textPrimary, fontSize = KitDensity.caption, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth().clickable {
                            target = value
                            if (mode == Probes.IP) targets?.ips?.firstOrNull { it.ip == value }?.let { port = it.port.toString() }
                        }.padding(vertical = 3.dp))
                }
            }
            when (val r = run) {
                is ProbeRun.Failed -> OpsPanel(stringResource(R.string.probes_result), error = r.why, tag = ProbesTags.RESULT) {}
                is ProbeRun.Done -> OpsPanel(stringResource(R.string.probes_result), subtitle = "${r.r.kind} · ${r.r.target}", tag = ProbesTags.RESULT) { ResultFields(r.r) }
                else -> {}
            }
            if (history.isNotEmpty()) OpsPanel(stringResource(R.string.probes_history, history.size), tag = ProbesTags.HISTORY) {
                history.forEach { h ->
                    val c = if (h.state == "up") p.ok else if (h.state == "down") p.bad else p.warn
                    Text("${h.state.uppercase()} · ${h.target}${h.latencyMs?.let { " · $it ms" } ?: ""}${h.http?.let { " · HTTP $it" } ?: ""}", color = c, fontSize = KitDensity.caption, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }

    private fun modeTitle(m: String) = when (m) { Probes.IP -> R.string.probes_title_ip; Probes.SERVICE -> R.string.probes_title_service; Probes.API -> R.string.probes_title_api; else -> R.string.probes_title_url }
    private fun modeHint(m: String) = when (m) { Probes.IP -> R.string.probes_hint_ip; Probes.SERVICE -> R.string.probes_hint_service; Probes.API -> R.string.probes_hint_api; else -> R.string.probes_hint_url }
    private fun modeTarget(m: String) = when (m) { Probes.IP -> R.string.probes_target_ip; Probes.SERVICE -> R.string.probes_target_service; Probes.API -> R.string.probes_target_api; else -> R.string.probes_target_url }

    companion object {
        const val ARG_MODE = "mode"
        fun newInstance(mode: String) = ProbesFragment().apply { arguments = Bundle().apply { putString(ARG_MODE, mode) } }
    }
}

/** Every field of one answer ([Probes.RESULT_FIELDS]), then each check the server ran. */
@Composable
private fun ResultFields(r: Probes.Result) {
    val p = LocalKitPalette.current
    val now = System.currentTimeMillis() / 1000
    Column(Modifier.fillMaxWidth()) {
        @Composable
        fun field(f: String, label: Int, value: String?, color: androidx.compose.ui.graphics.Color = p.textPrimary) = Row(Modifier.fillMaxWidth().testTag(ProbesTags.field(f))) {
            Text(stringResource(label), color = p.textSecondary, fontSize = KitDensity.caption, modifier = Modifier.weight(0.35f))
            Text(value ?: "–", color = color, fontSize = KitDensity.caption, modifier = Modifier.weight(0.65f), maxLines = 4, overflow = TextOverflow.Ellipsis)
        }
        field("state", R.string.probes_f_state, r.state, if (r.state == "up") p.ok else if (r.state == "down") p.bad else p.warn)
        field("reason", R.string.probes_f_reason, r.reason)
        field("http", R.string.probes_f_http, r.http?.toString())
        field("latency_ms", R.string.probes_f_latency, r.latencyMs?.let { "$it ms" })
        field("tls_days", R.string.probes_f_tls, r.tlsDays?.let { "$it d" })
        field("checked_at", R.string.probes_f_checked, Alerts.age(now, r.checkedAt?.let { it / 1000 }))
        Column(Modifier.fillMaxWidth().testTag(ProbesTags.field("checks"))) {
            Text(stringResource(R.string.probes_f_checks), color = p.textPrimary, fontSize = KitDensity.caption, fontWeight = FontWeight.SemiBold)
            r.checks.forEach { c ->
                Text("${when (c.ok) { true -> "PASS"; false -> "FAIL"; null -> "n/a" }} · ${c.name} · ${c.value}", fontSize = KitDensity.caption,
                    color = when (c.ok) { true -> p.ok; false -> p.bad; null -> p.textSecondary }, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/**
 * #2119 Obsv > Health > Checks: the full health checker. Every check of the Tests suites (connectivity, dns, tls, routes, containers,
 * wireguard, deploy) from c3-infra-api GET /tests/checks as one table: KPIs, the pass/fail split, per-suite bars, the sortable and
 * searchable table (failed first), and a tap opens every field of the check. A suite chip re-reads one suite.
 */
class ChecksFragment : KitComposeFragment() {
    override fun palette(): KitPalette = c3KitPalette(requireContext())

    @Composable
    override fun Content() {
        val ctx = LocalContext.current
        val p = LocalKitPalette.current
        var suite by remember { mutableStateOf("all") }
        var snap by remember { mutableStateOf<Checks.Snapshot?>(null) }
        var why by remember { mutableStateOf<String?>(null) }
        var refresh by remember { mutableIntStateOf(0) }
        LaunchedEffect(refresh, suite) {
            val b = bearer(ctx)
            when (val r = withContext(Dispatchers.IO) { OpsClient.get(Checks.path(suite), b, "checks") }) {
                is OpsClient.Outcome.Ok -> runCatching { Checks.parse(r.body) }.onSuccess { snap = it; why = null }.onFailure { why = "answer not readable: ${it.message}" }
                is OpsClient.Outcome.Failed -> why = EnginesModel.failureWhy(r.kind.name, r.message)
            }
        }
        val s = snap
        val now = System.currentTimeMillis() / 1000
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            OpsPanel(stringResource(R.string.checks_title, s?.total ?: 0), subtitle = s?.ranAt?.let { stringResource(R.string.checks_ran, Alerts.age(now, it / 1000), s?.timeMs ?: 0L) } ?: stringResource(R.string.alerts_loading),
                error = why, retryLabel = stringResource(R.string.probes_retry), onRetry = { refresh++ }, tag = ProbesTags.CHECKS_HEADER) {
                Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(KitDensity.small)) {
                    (listOf("all") + (s?.suites ?: emptyList())).forEach { name ->
                        Text(name, color = if (name == suite) p.textPrimary else p.textSecondary, fontSize = KitDensity.caption,
                            fontWeight = if (name == suite) FontWeight.Bold else FontWeight.Normal, modifier = Modifier.clickable { suite = name }.padding(KitDensity.small))
                    }
                }
                Row(Modifier.fillMaxWidth().testTag(ProbesTags.CHECKS_KPIS), horizontalArrangement = Arrangement.spacedBy(KitDensity.small)) {
                    OpsKpiCard(stringResource(R.string.checks_kpi_total), "${s?.total ?: 0}", null, emptyList(), Modifier.weight(1f))
                    OpsKpiCard(stringResource(R.string.checks_kpi_passed), "${s?.passed ?: 0}", null, emptyList(), Modifier.weight(1f))
                    OpsKpiCard(stringResource(R.string.checks_kpi_failed), "${s?.failed ?: 0}", null, emptyList(), Modifier.weight(1f), lowerIsBetter = true)
                    OpsKpiCard(stringResource(R.string.checks_kpi_time), "${s?.timeMs ?: 0} ms", null, emptyList(), Modifier.weight(1f), lowerIsBetter = true)
                }
            }
            val rows = s?.rows.orEmpty()
            OpsPanel(stringResource(R.string.checks_split), tag = ProbesTags.CHECKS_SUITES) {
                OpsDonut(listOf(OpsSlice("pass", (s?.passed ?: 0).toDouble(), p.ok), OpsSlice("fail", (s?.failed ?: 0).toDouble(), p.bad)), "${s?.failed ?: 0}", stringResource(R.string.checks_kpi_failed))
                val per = Checks.bySuite(rows)
                val top = per.maxOfOrNull { it.second + it.third }?.takeIf { it > 0 } ?: 1
                OpsBarList(per.map { (n, ok, bad) -> OpsBar("$n ($bad ${stringResource(R.string.checks_failed_short)})", "${ok + bad}", (ok + bad).toDouble() / top) }, tag = "${ProbesTags.CHECKS_SUITES}:bars")
            }
            val cols = listOf(OpsColumn("status", stringResource(R.string.alerts_col_status)), OpsColumn("time", stringResource(R.string.checks_col_time)))
            val byId = rows.associateBy { it.id }
            val opsRows = Checks.order(rows).map { c ->
                OpsRow(c.id, "${c.suite} · ${c.name}", mapOf("status" to (if (c.passed) 2.0 else 0.0), "time" to c.timeMs.toDouble()), share = 0.0,
                    lead = if (c.passed) "up" else "down", note = listOfNotNull(c.target, c.error).joinToString(" · "))
            }
            OpsPanel(stringResource(R.string.checks_table), subtitle = stringResource(R.string.alerts_table_hint), tag = ProbesTags.CHECKS_TABLE) {
                OpsDataTable(opsRows, cols, nameLabel = stringResource(R.string.alerts_col_name), searchHint = stringResource(R.string.alerts_search),
                    emptyText = stringResource(R.string.checks_empty), initialSort = "status", tag = "${ProbesTags.CHECKS_TABLE}:rows",
                    format = { col, v -> if (v == null) "–" else if (col == "status") Alerts.statusName(if (v == 0.0) 0.0 else 2.0) else "${v.toLong()} ms" },
                    drill = { r -> byId[r.key]?.let { CheckDetail(it) } })
            }
        }
    }

    companion object { fun newInstance() = ChecksFragment() }
}

/** One check: every field of its row ([Checks.ROW_FIELDS]). */
@Composable
fun CheckDetail(c: Checks.Row) {
    val p = LocalKitPalette.current
    Column(Modifier.fillMaxWidth().padding(KitDensity.small)) {
        @Composable
        fun field(f: String, label: Int, value: String?) = Row(Modifier.fillMaxWidth().testTag(ProbesTags.checkField(f))) {
            Text(stringResource(label), color = p.textSecondary, fontSize = KitDensity.caption, modifier = Modifier.weight(0.3f))
            Text(value ?: "–", color = p.textPrimary, fontSize = KitDensity.caption, modifier = Modifier.weight(0.7f), maxLines = 6, overflow = TextOverflow.Ellipsis)
        }
        field("suite", R.string.checks_f_suite, c.suite)
        field("name", R.string.checks_f_name, c.name)
        field("target", R.string.checks_f_target, c.target)
        field("passed", R.string.checks_f_passed, if (c.passed) "pass" else "fail")
        field("time_ms", R.string.checks_f_time, "${c.timeMs} ms")
        field("details", R.string.checks_f_details, c.details.ifEmpty { null })
        field("error", R.string.checks_f_error, c.error)
    }
}
