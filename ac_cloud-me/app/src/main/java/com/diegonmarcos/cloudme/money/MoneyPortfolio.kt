package com.diegonmarcos.cloudme.money

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val SHORT = DateTimeFormatter.ofPattern("d MMM", Locale.US)
private val RANGES = listOf("1M", "3M", "YTD", "1Y", "3Y", "Max")

private const val COLUMNS = "CSV columns: ticker, quantity, cost (per unit), sleeve. Optional: name, currency, price (manual, for what no quote lists), yield_pct, duration, ytm, fee_pct, maturity, rating, country, sector, pe, region (US or other), style (growth or value), next_income, per_year."

private fun tone(v: Double) = if (v > 0) M.green else if (v < 0) M.red else M.mute

/**
 * #2409 Portfolio: every figure from the positions and their closes. #2434 Until positions are imported it analyses the declared
 * sample, badged SAMPLE; the import card brings the sample back beside real positions with its "Show sample" switch.
 */
@Composable
internal fun Portfolio(decl: MoneyDecl, switch: @Composable () -> Unit) {
    val ctx = LocalContext.current
    var version by remember { mutableIntStateOf(0) }
    var said by rememberSaveable { mutableStateOf("") }
    var asked by rememberSaveable { mutableStateOf(false) }
    val positions = remember(version) { MoneyStore.positions(ctx, decl) }
    val sample = Sample.shown(positions.isNotEmpty(), asked)
    // kept with which source it prices, so sample figures are never drawn without their badge while the other loads
    var priced by remember { mutableStateOf<Pair<Boolean, Market>?>(null) }
    LaunchedEffect(version, sample) { priced = sample to withContext(Dispatchers.IO) { if (sample) Market.sample(MoneyStore.sample(ctx), decl) else Market.load(ctx, decl, positions) } }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        said = runCatching { MoneyStore.importPositions(ctx, decl, ctx.contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() }) }.getOrElse { "Import failed: ${it.message}" }
        asked = false
        priced = null
        version++
    }
    val choose = { pick.launch(arrayOf("text/*", "application/csv", "application/octet-stream")) }

    val m = priced?.takeIf { it.first == sample }?.second
    if (m == null) {
        Hero(switch) {
            BigAmount(decl.base, null)
            Text(if (sample) "loading the sample\u2026" else "pricing ${positions.size} positions\u2026", color = M.soft, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp, bottom = 8.dp))
        }
    } else Priced(decl, switch, m, sample)
    Panel(Modifier.fillMaxWidth().padding(12.dp).testTag("me:money:import:card"), "Import your positions") {
        Text("Targets " + decl.sleeves.joinToString(" \u00b7 ") { "${it.label} ${it.target.toInt()}%" } + " \u00b7 band \u00b1${decl.bandPt.toInt()} pt \u00b7 benchmark ${decl.benchmarkLabel}", color = M.soft, fontSize = 12.sp)
        Text(COLUMNS, color = M.mute, fontSize = 11.sp, modifier = Modifier.padding(vertical = 6.dp))
        Text("Sleeve ids: " + decl.sleeves.joinToString(", ") { it.id }, color = M.mute, fontSize = 11.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            ImportButton(choose)
            if (positions.isNotEmpty()) {
                Text("Remove positions", color = M.red, fontSize = 12.sp, modifier = Modifier.testTag("me:money:remove").clickable { MoneyStore.removePositions(ctx); asked = false; priced = null; version++ }.padding(10.dp))
                Text("Show sample: " + if (asked) "on" else "off", color = M.blue, fontSize = 12.sp,
                    modifier = Modifier.testTag("me:money:showsample").semantics { selected = asked }.clickable { asked = !asked }.padding(10.dp))
            }
        }
        if (said.isNotEmpty()) Text(said, color = M.amber, fontSize = 12.sp)
    }
}

@Composable
private fun ImportButton(onClick: () -> Unit) {
    Text("Import positions (CSV)", color = M.bg, fontSize = 13.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(vertical = 8.dp).testTag("me:money:positions").clip(RoundedCornerShape(14.dp)).background(M.teal).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 9.dp))
}

@Composable
private fun Priced(decl: MoneyDecl, switch: @Composable () -> Unit, m: Market, sample: Boolean) {
    val ctx = LocalContext.current
    val cur = decl.base
    val held = m.held.sortedByDescending { it.value }
    val total = Folio.totalValue(held)
    val invested = held.sumOf { it.invested }
    val today = held.mapNotNull { it.today }.takeIf { it.isNotEmpty() }?.sum()
    val series = m.seriesOf(held)
    val asOf = series.lastOrNull()?.date
    val now = LocalDate.now()
    var range by rememberSaveable { mutableStateOf("1Y") }
    val (bonds, equities) = held.partition { h -> decl.sleeves.any { it.id == h.p.sleeve && it.bond } }
    val income = Folio.yearIncome(held)
    val alloc = Folio.allocation(held, decl.sleeves)

    val mark = if (sample) " \u00b7 SAMPLE" else ""

    Hero(switch) {
        if (sample) SampleBadge()
        BigAmount(cur, total, 52)
        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("invested ${M.money(cur, invested)}", color = M.soft, fontSize = 12.sp)
            val gain = total - invested
            Text((if (gain >= 0) "+" else "") + M.money(cur, gain) + if (invested > 0) " \u00b7 " + M.signed(gain / invested * 100, 2) + "%" else "", color = tone(gain), fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
        Text(today?.let { "today " + M.money(cur, it) + (if (total - it > 0) " (" + M.signed(it / (total - it) * 100, 2) + "%)" else "") } ?: "today ${M.DASH} no previous close", color = M.soft, fontSize = 12.sp)
        if (m.unpriced.isNotEmpty()) Text("not priced, left out: ${m.unpriced.joinToString()}", color = M.amber, fontSize = 11.sp)

        val shown = Folio.range(series, range)
        if (shown.size < 2) Text("chart ${M.DASH} ${Folio.NO_HISTORY}", color = M.mute, fontSize = 11.sp, modifier = Modifier.padding(vertical = 8.dp))
        else {
            val bench = Folio.range(m.bench, range).filter { !it.date.isBefore(shown.first().date) }
            // the benchmark on the portfolio's scale: both start at the value of the first shown day
            val from = bench.firstOrNull()
            val scaled = if (from == null) emptyList() else {
                val at = shown.last { !it.date.isAfter(from.date) }.v
                bench.map { it.v / from.v * at }
            }
            LineChart(
                listOf(Trace(shown.map { it.v }, M.blue, width = 2.5f, fill = true), Trace(scaled, M.mute, dashed = true, from = if (from == null) 0 else shown.indexOfLast { !it.date.isAfter(from.date) })),
                Modifier.fillMaxWidth().height(110.dp).padding(top = 8.dp), zeroBased = false,
            )
            Text("today's quantities and FX \u00b7 ${M.pct(m.coverage, 0)} of the value has history \u00b7 to $asOf \u00b7 " + if (scaled.isEmpty()) "benchmark ${M.DASH} no history" else "dashed: benchmark ${decl.benchmarkLabel}", color = M.mute, fontSize = 10.sp)
        }
        Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            RANGES.forEach { r ->
                Text(r, color = if (r == range) Color.White else M.mute, fontSize = 11.sp, fontWeight = if (r == range) FontWeight.Bold else FontWeight.Normal,
                    modifier = Modifier.testTag("me:money:range:$r").semantics { selected = r == range }.clickable { range = r }.padding(horizontal = 8.dp, vertical = 4.dp))
            }
        }
    }

    if (sample) Text("Sample portfolio \u2014 import your positions to replace it", color = Color(0xFFF3E3B0), fontSize = 12.sp,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp).testTag("me:money:sample:notice").clip(RoundedCornerShape(16.dp)).background(Color(0xFF2A2110)).padding(12.dp))

    val ret = Folio.yearReturn(series)
    val bench = Folio.yearReturn(m.bench)
    val vol = Folio.volatility(series)
    val (dd, ddAt) = Folio.maxDrawdown(series)
    val duration = Folio.weighted(bonds, { it.duration }, "no duration in the positions")
    val ytm = Folio.weighted(bonds, { it.ytm }, "no ytm in the positions")
    val fees = Folio.weighted(held, { it.feePct }, "no fee_pct in the positions")
    val equityShare = if (total > 0) Folio.totalValue(equities) / total * 100 else 0.0
    KpiGrid(
        listOf(
            kpi("return", "1Y return", ret, { M.signed(it) + "%" }, bench.v?.let { "bench " + M.signed(it) + "%" } ?: "bench ${M.DASH} ${bench.why}", tone = tone(ret.v ?: 0.0)),
            kpi("income", "Income / yr", income, { M.money(cur, it) }, income.v?.let { M.pct(it / total * 100, 2) + " yield" }.orEmpty()),
            kpi("volatility", "Volatility", vol, { M.pct(it) }, "annualised"),
            kpi("sharpe", "Sharpe", Folio.sharpe(series, decl.riskFreePct), { String.format(Locale.US, "%.2f", it) }, "rf ${M.pct(decl.riskFreePct)}"),
            kpi("drawdown", "Max drawdown", dd, { M.pct(it) }, ddAt?.format(DateTimeFormatter.ofPattern("MMM yyyy", Locale.US)).orEmpty(), tone = M.red),
            kpi("beta", "Beta (${decl.market})", Folio.beta(series, m.marketIndex), { String.format(Locale.US, "%.2f", it) }, "equity ${M.pct(equityShare, 0)}"),
            kpi("duration", "Duration", duration, { String.format(Locale.US, "%.1f y", it) }, "bond sleeve"),
            kpi("ytm", "YTM", ytm, { M.pct(it) }, "bond sleeve"),
            kpi("fees", "Fees", fees, { M.pct(it, 2) }, fees.v?.let { "${M.money(cur, it / 100 * total)} / yr" }.orEmpty()),
        ),
    )

    Section("Allocation", "target vs now \u00b7 drift$mark")
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp).testTag("me:money:allocation"), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(140.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(140.dp)) {
                val w = 24.dp.toPx()
                val box = Size(size.width - w, size.height - w)
                val corner = Offset(w / 2, w / 2)
                drawArc(M.line, 0f, 360f, false, corner, box, style = Stroke(w))
                var at = -90f
                alloc.forEach { a -> val sweep = (a.weight * 3.6).toFloat(); drawArc(color(a.sleeve.color), at, sweep, false, corner, box, style = Stroke(w)); at += sweep }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(M.money(cur, total / 1000) + "k", color = M.ink, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold)
                Text("${alloc.size} sleeves", color = M.mute, fontSize = 9.sp)
            }
        }
        Column(Modifier.weight(1f)) {
            alloc.forEach { a ->
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).background(color(a.sleeve.color)))
                    Column(Modifier.weight(1f).padding(horizontal = 6.dp)) {
                        Text(a.sleeve.label, color = M.ink, fontSize = 11.sp)
                        Text("target ${a.sleeve.target.toInt()}%", color = M.mute, fontSize = 10.sp)
                    }
                    Text(M.pct(a.weight), color = M.ink, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Text(" " + M.signed(a.drift), color = if (kotlin.math.abs(a.drift) > decl.bandPt) M.red else M.mute, fontSize = 11.sp)
                }
            }
            val trades = Folio.rebalance(alloc, decl.bandPt)
            Text(
                if (trades.isEmpty()) "Inside the \u00b1${decl.bandPt.toInt()} pt band: no trade." else "Rebalance: " + trades.joinToString(", ") { (if (it.amount > 0) "buy " else "sell ") + M.money(cur, kotlin.math.abs(it.amount)) + " " + it.sleeve.label },
                color = M.amber, fontSize = 11.sp, modifier = Modifier.testTag("me:money:rebalance"),
            )
        }
    }

    Section("Holdings", "${held.size} positions$mark")
    Panel(Modifier.fillMaxWidth().padding(horizontal = 12.dp).testTag("me:money:holdings")) {
        val widths = listOf(64.dp, 44.dp, 52.dp, 40.dp, 52.dp)
        Cells(listOf("Holding", "Value", "Wt", "P&L", "Yield", "1Y"), widths, header = true)
        held.forEach { h ->
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp).testTag("me:money:holding:${h.p.ticker}"), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(h.p.ticker, color = M.ink, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    if (h.p.name.isNotEmpty()) Text(h.p.name, color = M.mute, fontSize = 9.sp, maxLines = 1)
                }
                Text(M.amount(h.value, 0), color = M.ink, fontSize = 11.sp, textAlign = TextAlign.End, modifier = Modifier.width(widths[0]))
                Text(M.pct(h.value / total * 100), color = M.ink, fontSize = 11.sp, textAlign = TextAlign.End, modifier = Modifier.width(widths[1]))
                Text(h.pnlPct?.let { M.signed(it) + "%" } ?: M.DASH, color = tone(h.pnlPct ?: 0.0), fontSize = 11.sp, textAlign = TextAlign.End, modifier = Modifier.width(widths[2]))
                Text(h.p.yieldPct?.let { M.pct(it) } ?: M.DASH, color = M.ink, fontSize = 11.sp, textAlign = TextAlign.End, modifier = Modifier.width(widths[3]))
                val year = Folio.range(m.histories[h.p.ticker].orEmpty(), "1Y")
                if (year.size < 2) Text(M.DASH, color = M.mute, fontSize = 11.sp, textAlign = TextAlign.End, modifier = Modifier.width(widths[4]))
                else LineChart(listOf(Trace(year.map { it.v }, color(decl.sleeves.first { it.id == h.p.sleeve }.color), width = 1.5f)), Modifier.width(widths[4]).height(16.dp).padding(start = 6.dp), zeroBased = false)
            }
        }
    }

    Section("Fixed income in depth", M.money(cur, Folio.totalValue(bonds) / 1000) + "k$mark")
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp).testTag("me:money:fixedincome"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Panel(Modifier.weight(1f), "Maturity ladder \u00b7 k") {
                val ladder = Folio.ladder(bonds, now)
                if (ladder.all { it == 0.0 }) Text("${M.DASH} no maturity in the positions", color = M.mute, fontSize = 11.sp)
                else {
                    Bars(ladder, Folio.LADDER, M.blue)
                    Text(ladder.joinToString(" \u00b7 ") { M.amount(it / 1000, 0) }, color = M.soft, fontSize = 10.sp)
                }
            }
            Exposure("Credit rating", Folio.exposure(bonds) { p -> Folio.ratingBucket(p.rating) }, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Exposure("Country exposure", Folio.exposure(bonds) { it.country }, Modifier.weight(1f))
            Exposure("Currency exposure", Folio.exposure(bonds) { it.currency }, Modifier.weight(1f))
        }
    }

    Section("Equities in depth", M.money(cur, Folio.totalValue(equities) / 1000) + "k \u00b7 ${M.pct(equityShare, 0)}$mark")
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp).testTag("me:money:equities"), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Exposure("Sector", Folio.exposure(equities) { it.sector }, Modifier.weight(1f))
        Panel(Modifier.weight(1f), "Valuation & style") {
            fun line(f: Fig, format: (Double) -> String) = f.v?.let(format) ?: M.DASH
            Line("Forward P/E", line(Folio.weighted(equities, { it.pe }, "no pe")) { String.format(Locale.US, "%.1f", it) })
            Line("Dividend yield", line(Folio.weighted(equities, { it.yieldPct }, "no yield")) { M.pct(it) })
            Line("Top 10 weight", line(Folio.topWeight(equities, 10)) { M.pct(it, 0) })
            fun split(key: (Position) -> String, first: String): String {
                val known = equities.filter { key(it.p).isNotBlank() }
                val all = Folio.totalValue(known)
                if (all <= 0) return M.DASH
                val a = Math.round(Folio.totalValue(known.filter { key(it.p).equals(first, true) }) / all * 100)
                return "$a / ${100 - a}"
            }
            Line("US / ex-US", split({ it.region }, "US"))
            Line("Growth / value", split({ it.style }, "growth"))
        }
    }

    val calendar = Folio.incomeCalendar(held, now)
    Section("Income calendar", "next 90 days" + (if (calendar.isEmpty()) "" else " \u00b7 ${M.money(cur, calendar.sumOf { it.amount })}") + mark)
    Panel(Modifier.fillMaxWidth().padding(horizontal = 12.dp).testTag("me:money:calendar:income")) {
        if (calendar.isEmpty()) Text("${M.DASH} no next_income, per_year and yield_pct in the positions", color = M.mute, fontSize = 11.sp)
        calendar.take(5).forEach { Line("${it.date.format(SHORT)} \u00b7 ${it.ticker}", M.money(cur, it.amount)) }
        if (calendar.size > 5) Line("+ ${calendar.size - 5} more payments", M.money(cur, calendar.drop(5).sumOf { it.amount }), M.mute)
    }

    Section("Risk & stress", "what if$mark")
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp).testTag("me:money:stress"), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Panel(Modifier.weight(1f), "Scenarios") {
            decl.scenarios.forEach { s ->
                val f = Folio.stress(held, decl.sleeves, s, decl.base)
                Line(s.label, f.v?.let { (if (it > 0) "+" else "") + M.money(cur, it) } ?: M.DASH, tone(f.v ?: 0.0))
                if (f.v == null) Text(f.why, color = M.mute, fontSize = 10.sp)
            }
        }
        Panel(Modifier.weight(1f).testTag("me:money:correlation"), "Correlation \u00b7 1Y daily") {
            val by = decl.sleeves.map { s -> s to m.seriesOf(held.filter { it.p.sleeve == s.id }) }
            val widths = List(by.size) { 40.dp }
            Cells(listOf("") + by.map { it.first.label.take(6) }, widths, header = true)
            by.forEach { (s, a) ->
                val values = by.map { Folio.correlation(a, it.second) }
                Cells(listOf(s.label) + values.map { f -> f.v?.let { String.format(Locale.US, "%.2f", it) } ?: M.DASH }, widths)
            }
        }
    }

    val flags = ArrayList<Flag>()
    alloc.filter { kotlin.math.abs(it.drift) > decl.bandPt }.forEach { flags += Flag("drift", "Drift above ${decl.bandPt.toInt()} pt on ${it.sleeve.label}", "rebalance band is \u00b1${decl.bandPt.toInt()} pt; suggested trades above") }
    held.forEach { h -> Folio.yearReturn(m.histories[h.p.ticker].orEmpty()).v?.takeIf { it < decl.loserPct }?.let { flags += Flag("loser", "${h.p.ticker} ${M.signed(it)}% over 12 months", "below the ${M.signed(decl.loserPct)}% line") } }
    Folio.topWeight(equities, decl.topN).v?.takeIf { it > decl.topLimitPct }?.let { flags += Flag("concentration", "Top ${decl.topN} equity positions are ${M.pct(it, 0)} of equities", "above your ${M.pct(decl.topLimitPct, 0)} limit") }
    val (rows, sampleSpending) = remember { MoneyStore.payments(ctx) }
    val all = Spend.window(rows, "all", null)
    Folio.incomeCover(income, rows.sumOf { it.amount } / Spend.months(all)).v?.let {
        flags += Flag("good", "A year of income covers ${String.format(Locale.US, "%.1f", it)} months of your average spending", if (sampleSpending) "spending is the sample data" else "")
    }
    Section("Flags", "portfolio$mark")
    Flags(flags, "Nothing to flag.")
    Spacer(Modifier.height(8.dp))
}

private fun color(hex: String): Color = Color(("FF" + hex.removePrefix("#")).toLong(16))
