package com.diegonmarcos.superapp.devcontrol

import android.content.Context
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.superapp.datamanager.DataUsageFilters
import com.diegonmarcos.superapp.datamanager.DataUsagePage
import com.diegonmarcos.superapp.datamanager.DataUsageProvider
import com.diegonmarcos.superapp.devtools.FleetIpc
import com.diegonmarcos.superapp.uikit.LocalKitPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * #2032 Cloud Dialer's per-SIM plan over the fleet IPC door: `sim/allowances` reads, `sim/allowance-set` writes. The plan
 * lives in ONE store, Cloud Dialer's (Configs > SIM's dataAllowance); this app keeps no copy.
 */
object DialerPlans {
    const val OP_LIST = "sim/allowances"
    const val OP_SET = "sim/allowance-set"

    data class Answer(val plans: List<DataPlanEstimates.Plan>?, val why: String?)

    /** Blocking: call off the main thread. */
    fun read(ctx: Context): Answer {
        if (!FleetIpc.hasDoor(ctx, DataUsagePage.DIALER_PKG)) return Answer(null, "Cloud Dialer is not installed: no plan size to read")
        val r = FleetIpc.call(ctx, DataUsagePage.DIALER_PKG, OP_LIST, emptyMap(), httpFallback = false)
        if (!r.ok) return Answer(null, "Cloud Dialer did not answer the plan sizes (${r.status}${r.note.takeIf { it.isNotBlank() }?.let { " $it" }.orEmpty()})")
        return DataPlanEstimates.parseDialer(r.body)?.let { Answer(it, null) } ?: Answer(null, "Cloud Dialer's answer does not parse")
    }

    /** Writes one SIM's plan into Cloud Dialer's store; null = saved, else the reason. Blocking. */
    fun write(ctx: Context, key: String, value: String): String? {
        val r = FleetIpc.call(ctx, DataUsagePage.DIALER_PKG, OP_SET, mapOf("key" to key, "value" to value.trim()), httpFallback = false)
        if (!r.ok) return "Cloud Dialer refused (${r.status})"
        return runCatching { org.json.JSONObject(r.body).let { if (it.optBoolean("ok")) null else it.optString("error", "refused") } }
            .getOrDefault("Cloud Dialer's answer does not parse")
    }
}

object DataPlanTags {
    const val CARD = "dm:estimations"
    const val NO_PLANS = "dm:estimations:why"
    fun row(source: String) = "dm:estimations:row:$source"
    fun field(key: String) = "dm:estimations:plan:$key"
    fun save(key: String) = "dm:estimations:save:$key"
}

/**
 * The Estimations table under the Data Usage page (installed into libs:datamanager's estimations slot by [install]): per
 * SIM / eSIM selected in Source, then the total. Mobile use is measured over each plan cycle (Cloud Dialer's renewal date,
 * else the calendar month). Each SIM row carries a plan-size field that writes through Cloud Dialer's op.
 */
object DataPlanEstimations {

    fun install() {
        com.diegonmarcos.superapp.datamanager.DataUsageDialog.estimationsSlot = { f -> Table(f) }
    }

    data class Model(val rows: List<Pair<DataPlanEstimates.Row, DataPlanEstimates.Plan?>>, val why: String?)

    /** Reads the plans and the usage of each plan cycle; the pure arithmetic is [DataPlanEstimates]. Blocking. */
    fun read(ctx: Context, f: DataUsageFilters.State, nowMs: Long = System.currentTimeMillis()): Model {
        val ans = DialerPlans.read(ctx)
        val monthStart = DataUsageProvider.startOfMonth(nowMs)
        val monthEnd = java.util.Calendar.getInstance().apply { timeInMillis = monthStart; add(java.util.Calendar.MONTH, 1) }.timeInMillis
        val subs = DataUsageProvider.subscriptionInfos(ctx).filter { f.hasSub(it.subId) }
        val rows = subs.map { s ->
            val esimOrdinal = subs.takeWhile { it !== s }.count { it.embedded } + 1
            val plan = ans.plans?.firstOrNull { it.subscriptionId == s.subId }
            val start = plan?.cycleStartMs?.takeIf { it > 0 } ?: monthStart
            val end = plan?.cycleEndMs?.takeIf { it > start } ?: monthEnd
            val u = DataUsageProvider.mobilePerSubscription(ctx, start, nowMs).firstOrNull { it.subId == s.subId }
            val used = u?.totals?.mobile ?: 0L
            val label = DataUsageFilters.subLabel(s.slot, s.embedded, esimOrdinal, s.carrier)
            DataPlanEstimates.row(label, DataPlanEstimates.kindOf(plan), plan?.bytes, used,
                DataPlanEstimates.estimate(used, start, end, nowMs), exact = u?.exact ?: true) to plan
        }
        val combined = DataUsageProvider.deviceTotals(ctx, monthStart, nowMs).mobile
        val total = DataPlanEstimates.total(rows.map { it.first }, combined, DataPlanEstimates.estimate(combined, monthStart, monthEnd, nowMs))
        return Model(rows + (total to null), ans.why)
    }

    private fun b(v: Long?): String = v?.let { if (it < 0) "−" + DataUsageProvider.fmtBytes(-it) else DataUsageProvider.fmtBytes(it) } ?: "—"

    /** The cells of one row, in column order (unit tested through [DataPlanEstimates]). */
    fun cells(r: DataPlanEstimates.Row): List<String> {
        val plan = when (r.kind) {
            DataPlanEstimates.PlanKind.UNLIMITED -> "unlimited"
            DataPlanEstimates.PlanKind.NONE -> "no plan set"
            DataPlanEstimates.PlanKind.SIZED -> b(r.plan)
        }
        return listOf(r.source, plan, b(r.used) + (r.usedPct?.let { " ($it%)" }.orEmpty()),
            r.estimate?.let { b(it) + (r.estimatePct?.let { p -> " ($p%)" }.orEmpty()) } ?: "learning",
            b(r.available), b(r.leftAtEnd))
    }

    val HEADER = listOf("Source", "Plan", "Used this cycle", "Estimate at cycle end", "Available", "Left at cycle end")

    @Composable
    fun Table(f: DataUsageFilters.State) {
        val ctx = LocalContext.current
        var rev by remember { mutableIntStateOf(0) }
        val model by produceState<Model?>(null, f, rev) { value = withContext(Dispatchers.IO) { runCatching { read(ctx, f) }.getOrNull() } }
        val p = LocalKitPalette.current
        val scope = rememberCoroutineScope()
        DataUsagePage.Card("Estimations · plan size from Cloud Dialer", DataPlanTags.CARD) {
            val m = model
            if (m == null) { DataUsagePage.Small("Reading the plan sizes…"); return@Card }
            m.why?.let { Text(it, color = p.textSecondary, fontSize = 12.sp, modifier = Modifier.testTag(DataPlanTags.NO_PLANS)) }
            Column(Modifier.horizontalScroll(rememberScrollState())) {
                Row { HEADER.forEach { Text(it, color = p.textSecondary, fontSize = 11.sp, modifier = Modifier.width(118.dp).padding(end = 6.dp)) } }
                for ((r, _) in m.rows) Row(Modifier.padding(top = 4.dp).testTag(DataPlanTags.row(r.source))) {
                    cells(r).forEachIndexed { i, c ->
                        Text(c, color = if (r.over && i >= 3) Color.Red else p.textPrimary, fontSize = 12.sp,
                            fontFamily = if (i == 0) FontFamily.Default else FontFamily.Monospace,
                            modifier = Modifier.width(118.dp).padding(end = 6.dp))
                    }
                }
            }
            if (m.rows.any { it.first.over }) DataUsagePage.Small("Red: the estimate passes the plan before the cycle ends.")
            if (m.rows.any { !it.first.exact }) DataUsagePage.Small("Android 10+ gives one combined mobile figure for every SIM here, so each SIM's used and estimate are that combined figure.")
            // the plan-size field per SIM, written into Cloud Dialer's store (the one store)
            for ((r, plan) in m.rows) if (plan != null) {
                var text by remember(plan.key, plan.text) { mutableStateOf(plan.text) }
                var msg by remember(plan.key) { mutableStateOf<String?>(null) }
                Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                    OutlinedTextField(text, { text = it }, label = { Text("Plan size · ${r.source}") }, singleLine = true,
                        isError = !DataPlanEstimates.validPlanText(text), modifier = Modifier.weight(1f).testTag(DataPlanTags.field(plan.key)))
                    DataUsagePage.Pill("Save", modifier = Modifier.padding(start = 6.dp).testTag(DataPlanTags.save(plan.key))) {
                        if (!DataPlanEstimates.validPlanText(text)) { msg = "Use 20 GB, 500 MB, unlimited, or empty"; return@Pill }
                        scope.launch {
                            msg = withContext(Dispatchers.IO) { DialerPlans.write(ctx, plan.key, text) } ?: "Saved in Cloud Dialer"
                            rev++
                        }
                    }
                }
                msg?.let { DataUsagePage.Small(it) }
            }
            DataUsagePage.Small("The plan size lives in Cloud Dialer (Configs > SIM); this field writes there. Estimates use the month-to-date model over the plan cycle.")
        }
    }
}
