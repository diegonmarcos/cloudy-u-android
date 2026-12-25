package com.diegonmarcos.cloudme.money

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.cloudme.LocalProfileDetailRequest
import com.diegonmarcos.cloudme.Sections
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val DAY = DateTimeFormatter.ofPattern("EEE d MMM", Locale.US)
private val SHORT = DateTimeFormatter.ofPattern("d MMM", Locale.US)
private val MONTH = DateTimeFormatter.ofPattern("MMM yyyy", Locale.US)

private const val ANALYTICS = "trk-money-analytics"
private const val STATEMENTS = "trk-money-statements"

/**
 * #2409 Pers > Trackers > Money: Analytics | Statements | Portfolio are three big words of the page's own hero (they scroll with it; no
 * tab strip). The words and their ids are the tab's declared details, so a deep link to one opens on it.
 */
@Composable
fun MoneyPage(sectionId: String, tab: String, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val views = remember(sectionId, tab) { Sections.details(ctx, sectionId).filter { it.tab == tab } }
    val decl = remember { MoneyStore.decl(ctx) }
    val request = LocalProfileDetailRequest.current
    var selected by rememberSaveable(request) { mutableStateOf(views.firstOrNull { it.id == request }?.id ?: views.firstOrNull()?.id.orEmpty()) }
    val switch: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth().testTag("me:money:switch"), horizontalArrangement = Arrangement.spacedBy(0.dp)) {
            views.forEach { v ->
                val on = v.id == selected
                Column(Modifier.weight(1f).testTag("me:money:switch:${v.id}").semantics { this.selected = on }.clickable { selected = v.id }) {
                    Text(v.label, color = if (on) Color.White else M.dim, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
                    Text(decl.subtitles[v.id].orEmpty().uppercase(Locale.ROOT), color = M.mute, fontSize = 9.sp, maxLines = 1)
                    Box(Modifier.fillMaxWidth().padding(top = 6.dp).height(3.dp).background(if (on) M.teal else Color(0x14FFFFFF)))
                }
            }
        }
    }
    androidx.compose.runtime.key(selected) {
        Column(modifier.fillMaxSize().background(M.bg).verticalScroll(rememberScrollState()).testTag("me:money:page")) {
            when (selected) {
                ANALYTICS -> Analytics(decl, switch, sectionId, views.first { it.id == ANALYTICS })
                STATEMENTS -> Statements(switch, sectionId, views.first { it.id == ANALYTICS })
                else -> Portfolio(decl, switch)
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

/** The hero: the page's colour wash, the switch and whatever the view puts under it. */
@Composable
internal fun Hero(switch: @Composable () -> Unit, content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().testTag("me:money:hero")
            .background(Brush.linearGradient(listOf(Color(0xFF3A1446), M.bg, Color(0xFF0B5D4F)), start = Offset(0f, Float.POSITIVE_INFINITY), end = Offset(Float.POSITIVE_INFINITY, 0f)))
            .padding(start = 18.dp, end = 18.dp, top = 18.dp, bottom = 8.dp),
    ) {
        switch()
        content()
    }
}

@Composable
internal fun BigAmount(currency: String, v: Double?, size: Int = 64) {
    Row(Modifier.padding(top = 16.dp).testTag("me:money:amount"), verticalAlignment = Alignment.Bottom) {
        Text(M.symbol(currency), color = M.soft, fontSize = 26.sp, modifier = Modifier.padding(end = 4.dp, bottom = 8.dp))
        if (v == null) Text(M.DASH, color = M.mute, fontSize = size.sp, fontWeight = FontWeight.ExtraBold)
        else {
            val text = M.amount(kotlin.math.abs(v))
            Text((if (v < 0) "\u2212" else "") + text.dropLast(3), color = M.ink, fontSize = size.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
            Text(text.takeLast(3), color = M.soft, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(bottom = 8.dp))
        }
    }
}

/** The #2403 sample notice, its own words, shown while the figures are the sample ones. */
@Composable
private fun SampleNotice(sectionId: String, analytics: com.diegonmarcos.cloudme.Sections.Detail) {
    val ctx = LocalContext.current
    val note = remember { Sections.detailStack(ctx, sectionId, analytics).getJSONObject(0) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp).testTag("me:money:sample").clip(RoundedCornerShape(16.dp)).background(Color(0xFF2A2110)).padding(12.dp)) {
        Text(note.getString("title"), color = Color(0xFFF3E3B0), fontSize = 13.sp, fontWeight = FontWeight.Bold)
        Text(note.getString("body"), color = Color(0xFFCFC3A0), fontSize = 11.sp)
    }
}

// ── Analytics ───────────────────────────────────────────────────────────────────────────────────────

@Composable
private fun Analytics(decl: MoneyDecl, switch: @Composable () -> Unit, sectionId: String, detail: com.diegonmarcos.cloudme.Sections.Detail) {
    val ctx = LocalContext.current
    val (rows, sample) = remember { MoneyStore.payments(ctx) }
    val currency = "EUR"
    var periodId by rememberSaveable { mutableStateOf(decl.defaultPeriod) }
    val period = decl.periods.first { it.id == periodId }
    val w = Spend.window(rows, period.id, period.days)
    val rules = decl.rules
    val sum = Spend.summary(rows, w, rules)
    val cats = Spend.categories(rows, w, rules)
    val daily = Spend.cumulative(rows, w).let { c -> c.mapIndexed { i, v -> v - if (i == 0) 0.0 else c[i - 1] } }
    val colors = remember(rows) { rows.map { it.category }.distinct().sorted().mapIndexed { i, c -> c to M.series[i % M.series.size] }.toMap() }

    Hero(switch) {
        if (sample) Text("sample data", color = Color(0xFFF3E3B0), fontSize = 10.sp, modifier = Modifier.padding(top = 8.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xFF5C4A1C)).padding(horizontal = 8.dp, vertical = 3.dp))
        BigAmount(currency, sum.total)
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("spent \u00b7 ${period.label} \u00b7 to ${w.end.format(SHORT)}", color = M.soft, fontSize = 12.sp)
            Text(sum.changePct.v?.let { (if (it >= 0) "\u25b2 " else "\u25bc ") + M.pct(kotlin.math.abs(it), 0) } ?: "${M.DASH} ${sum.changePct.why}", color = if ((sum.changePct.v ?: 0.0) > 0) M.red else M.green, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Text("${M.money(currency, sum.dailyAvg, 2)} / day", color = M.soft, fontSize = 12.sp)
        }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            decl.periods.forEach { p ->
                val on = p.id == periodId
                Text(p.label, color = if (on) Color.White else M.mute, fontSize = 11.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                    modifier = Modifier.testTag("me:money:period:${p.id}").semantics { selected = on }.clip(RoundedCornerShape(10.dp)).background(if (on) M.line else Color.Transparent).clickable { periodId = p.id }.padding(horizontal = 8.dp, vertical = 4.dp))
            }
        }
        LineChart(listOf(Trace(daily, M.teal, width = 2.5f, fill = true)), Modifier.fillMaxWidth().height(110.dp).padding(top = 8.dp), level = sum.dailyAvg, levelColor = Color(0x66FFFFFF))
    }
    if (sample) SampleNotice(sectionId, detail)

    val prevNoSpend = sum.previous.v?.let { Spend.noSpendDays(rows, w.previous()) }
    val forecastNote = sum.forecast.v?.let { f -> sum.budget.v?.let { b -> if (f > b) "over budget ${M.money(currency, f - b)}" else "under budget ${M.money(currency, b - f)}" } ?: sum.budget.why }.orEmpty()
    val monthEnd = w.end.withDayOfMonth(w.end.lengthOfMonth())
    KpiGrid(
        listOf(
            kpi("income", "Income", sum.income, { M.money(currency, it) }),
            Kpi("spent", "Spent", M.money(currency, sum.total), sum.changePct.v?.let { M.signed(it, 0) + "%" } ?: sum.changePct.why),
            kpi("net", "Net", sum.net, { (if (it >= 0) "+" else "") + M.money(currency, it) }, "saved", M.green),
            kpi("savings", "Savings rate", sum.savingsRate, { M.pct(it) }),
            kpi("forecast", "Forecast \u00b7 ${monthEnd.format(SHORT)}", sum.forecast, { M.money(currency, it) }, forecastNote + if (decl.budgetsSample) " (sample budget)" else "",
                noteTone = if ((sum.forecast.v ?: 0.0) > (sum.budget.v ?: Double.MAX_VALUE)) M.red else M.mute),
            kpi("fixed", "Fixed / variable", sum.fixedShare, { "${Math.round(it)} / ${100 - Math.round(it)}" }, "% of spend"),
            kpi("median", "Median payment", sum.median, { M.money(currency, it, 2) }, "${sum.count} payments"),
            Kpi("largest", "Largest", sum.largest?.let { M.money(currency, it.amount, 2) }, sum.largest?.let { "${it.merchant} \u00b7 ${it.date.format(SHORT)}" } ?: Spend.NO_PAYMENTS),
            Kpi("nospend", "No-spend days", sum.noSpendDays.toString(), prevNoSpend?.let { "was $it" } ?: Spend.NO_EARLIER),
        ),
    )

    Section("Spend vs last period", "cumulative, ${M.symbol(currency)}")
    Panel(Modifier.fillMaxWidth().padding(horizontal = 12.dp).testTag("me:money:cumulative")) {
        val current = Spend.cumulative(rows, w)
        val previous = sum.previous.v?.let { Spend.cumulative(rows, w.previous()) }.orEmpty()
        val budget = sum.budget.v?.let { it * Spend.months(w) }
        // the forecast runs from today to the end of the month at the month's pace
        val left = monthEnd.dayOfMonth - w.end.dayOfMonth
        val pace = sum.forecast.v?.let { it / monthEnd.dayOfMonth } ?: 0.0
        val ahead = if (left > 0) (0..left).map { current.last() + pace * it } else emptyList()
        LineChart(
            listOf(Trace(previous, Color(0xFF5D6880)), Trace(current, M.teal, width = 3f), Trace(ahead, M.teal, dashed = true, from = current.size - 1)),
            Modifier.fillMaxWidth().height(120.dp), level = budget, levelColor = Color(0xFFE8590C),
        )
        Text(
            "solid: this period \u00b7 grey: " + (if (previous.isEmpty()) "previous ${M.DASH} ${sum.previous.why}" else "previous") + " \u00b7 dashed: forecast" +
                (budget?.let { " \u00b7 budget ${M.money(currency, it)}" + if (decl.budgetsSample) " (sample)" else "" } ?: ""),
            color = M.mute, fontSize = 10.sp,
        )
    }

    Section("Categories in depth", "vs previous period \u00b7 " + if (decl.budgetsSample) "sample budget" else "budget")
    Panel(Modifier.fillMaxWidth().padding(horizontal = 12.dp).testTag("me:money:categories")) {
        val widths = listOf(58.dp, 44.dp, 40.dp, 52.dp, 40.dp)
        Cells(listOf("Category", "Total", "Share", "\u0394 prev", "Trend", "Budget"), widths, header = true)
        cats.forEach { c ->
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(c.name, color = M.ink, fontSize = 11.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(M.amount(c.total), color = M.ink, fontSize = 11.sp, textAlign = TextAlign.End, modifier = Modifier.width(widths[0]))
                Text(M.pct(c.share), color = M.ink, fontSize = 11.sp, textAlign = TextAlign.End, modifier = Modifier.width(widths[1]))
                Text(c.changePct.v?.let { M.signed(it, 0) + "%" } ?: M.DASH, color = c.changePct.v?.let { if (it > 0) M.red else M.green } ?: M.mute, fontSize = 11.sp, textAlign = TextAlign.End, modifier = Modifier.width(widths[2]))
                LineChart(listOf(Trace(c.trend, colors[c.name] ?: M.teal, width = 1.5f)), Modifier.width(widths[3]).height(16.dp).padding(start = 6.dp))
                Text(c.budgetUsed.v?.let { M.pct(it, 0) } ?: M.DASH, color = c.budgetUsed.v?.let { if (it > 100) M.red else M.green } ?: M.mute, fontSize = 11.sp, textAlign = TextAlign.End, modifier = Modifier.width(widths[4]))
            }
        }
        if (sum.previous.v == null) Text("${M.DASH} ${sum.previous.why}", color = M.mute, fontSize = 10.sp)
    }

    Section("Patterns", "when and how you pay")
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp).testTag("me:money:patterns"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Panel(Modifier.weight(1f), "By weekday \u00b7 avg") {
                val avg = Spend.weekdayAverages(rows, w)
                Bars(avg, listOf("M", "T", "W", "T", "F", "S", "S"), M.blue, peak = M.red)
                val names = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")
                val top = avg.indices.maxByOrNull { avg[it] } ?: 0
                val low = avg.indices.filter { avg[it] > 0 }.minByOrNull { avg[it] } ?: top
                if (top != low) Text("${names[top]}s cost ${String.format(Locale.US, "%.1f", avg[top] / avg[low])}x a ${names[low]}", color = M.mute, fontSize = 10.sp)
            }
            Panel(Modifier.weight(1f).testTag("me:money:methods"), "Payment method") {
                val methods = Spend.methods(Spend.within(rows, w))
                if (methods.isEmpty()) Text("${M.DASH} no payment method in the source", color = M.mute, fontSize = 11.sp)
                SplitBar(methods.mapIndexed { i, m -> m.second to listOf(M.blue, M.violet, M.amber, M.teal)[i % 4] })
                methods.forEach { Line(it.first, M.pct(it.second, 0)) }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Panel(Modifier.weight(1f), "Top merchants") {
                Spend.topMerchants(Spend.within(rows, w)).forEach { Line(it.name, "${M.money(currency, it.total, 2)} \u00b7 ${it.times}x") }
            }
            val recurring = Spend.recurring(rows, rules)
            val monthly = recurring.sumOf { it.amount }
            Panel(Modifier.weight(1f).testTag("me:money:recurring"), "Recurring" + if (recurring.isEmpty()) "" else " \u00b7 ${M.money(currency, monthly)} / month") {
                if (recurring.isEmpty()) Text("${M.DASH} no monthly payment found", color = M.mute, fontSize = 11.sp)
                recurring.forEach { Line(it.merchant, "${M.money(currency, it.amount, 2)} \u00b7 next ${it.nextDue.format(SHORT)}") }
            }
        }
    }

    Section("Flags", "things worth a look")
    Flags(Spend.flags(rows, w, rules), "Nothing to flag in this period.")

    Section("By category", "size = share")
    Treemap(cats, colors, currency)
    ByCategoryTable(rows, currency, rules)

    Section("By day", "darker = more spent")
    Calendar(rows, w, currency)
    ByDayTable(rows, currency)
}

@Composable
private fun Treemap(cats: List<CategoryRow>, colors: Map<String, Color>, currency: String) {
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 12.dp).height(240.dp).testTag("me:money:treemap")) {
        val tiles = Spend.treemap(cats.map { it.total }, 0f, 0f, maxWidth.value, maxHeight.value)
        cats.zip(tiles).forEach { (c, t) ->
            val color = colors[c.name] ?: M.teal
            Column(
                Modifier.offset(t.x.dp, t.y.dp).size(t.w.dp, t.h.dp).padding(3.dp).clip(RoundedCornerShape(16.dp))
                    .background(Brush.linearGradient(listOf(color, color.copy(alpha = 0.3f)))).padding(8.dp),
            ) {
                Text(c.name.uppercase(Locale.ROOT), color = Color.White, fontSize = 9.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(M.money(currency, c.total, 2), color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
                Text(M.pct(c.share), color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun TableToggle(tag: String, label: String, open: Boolean, onToggle: () -> Unit) {
    Text(if (open) "Hide the table" else label, color = M.blue, fontSize = 11.sp, modifier = Modifier.testTag(tag).clickable(onClick = onToggle).padding(horizontal = 18.dp, vertical = 8.dp))
}

/** The #2403 "Spent per category" table, over every record. */
@Composable
private fun ByCategoryTable(rows: List<Tx>, currency: String, rules: SpendRules) {
    var open by rememberSaveable { mutableStateOf(false) }
    TableToggle("me:money:table:category", "Show as table (category, total, share)", open) { open = !open }
    if (!open) return
    val all = Spend.window(rows, "all", null)
    Panel(Modifier.fillMaxWidth().padding(horizontal = 12.dp), "Spent per category ($currency) \u00b7 all records") {
        val widths = listOf(90.dp, 70.dp)
        Cells(listOf("Category", "Total", "Share"), widths, header = true)
        Spend.categories(rows, all, rules).forEach { Cells(listOf(it.name, M.table(it.total), String.format(Locale.US, "%.1f %%", it.share)), widths) }
    }
}

/** The #2403 "Spent per day" and "Spent per month" tables, over every record. */
@Composable
private fun ByDayTable(rows: List<Tx>, currency: String) {
    var open by rememberSaveable { mutableStateOf(false) }
    TableToggle("me:money:table:day", "Show as table (every date and total)", open) { open = !open }
    if (!open) return
    Panel(Modifier.fillMaxWidth().padding(horizontal = 12.dp), "Spent per month ($currency)") {
        val widths = listOf(90.dp, 110.dp)
        Cells(listOf("Month", "Total", "Days with spending"), widths, header = true)
        rows.groupBy { it.date.toString().take(7) }.toSortedMap(reverseOrder()).forEach { (m, l) -> Cells(listOf(m, M.table(l.sumOf { it.amount }), l.map { it.date }.distinct().size.toString()), widths) }
    }
    Spacer(Modifier.height(8.dp))
    Panel(Modifier.fillMaxWidth().padding(horizontal = 12.dp), "Spent per day ($currency) \u00b7 all records") {
        val widths = listOf(90.dp)
        Cells(listOf("Date", "Total"), widths, header = true)
        rows.groupBy { it.date }.toSortedMap(reverseOrder()).forEach { (d, l) -> Cells(listOf(d.toString(), M.table(l.sumOf { it.amount })), widths) }
    }
}

/** A week a row, Monday first; a tap on a day shows its total and payments. */
@Composable
private fun Calendar(rows: List<Tx>, w: Window, currency: String) {
    var picked by rememberSaveable { mutableStateOf("") }
    val byDay = Spend.within(rows, w).groupBy { it.date }
    val max = byDay.values.maxOfOrNull { l -> l.sumOf { it.amount } } ?: 0.0
    val shades = listOf(Color(0xFF0C2A24), Color(0xFF0F4F42), Color(0xFF127A63), Color(0xFF15A37F), Color(0xFF18C29A))
    val first = w.start.minusDays(w.start.dayOfWeek.value - 1L)
    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp).testTag("me:money:calendar"), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) { listOf("M", "T", "W", "T", "F", "S", "S").forEach { Text(it, color = M.mute, fontSize = 10.sp, textAlign = TextAlign.Center, modifier = Modifier.weight(1f)) } }
        generateSequence(first) { it.plusDays(7) }.takeWhile { !it.isAfter(w.end) }.forEach { monday ->
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                (0L..6L).forEach { i ->
                    val d = monday.plusDays(i)
                    if (d !in w) Box(Modifier.weight(1f).aspectRatio(1f).clip(RoundedCornerShape(9.dp)).background(Color(0xFF151A24)))
                    else {
                        val total = byDay[d]?.sumOf { it.amount } ?: 0.0
                        val shade = if (total <= 0) M.line else shades[((total / max) * (shades.size - 1)).toInt().coerceIn(0, shades.size - 1)]
                        Box(
                            Modifier.weight(1f).aspectRatio(1f).testTag("me:money:day:$d").clip(RoundedCornerShape(9.dp)).background(shade)
                                .then(if (picked == d.toString()) Modifier.border(2.dp, Color.White, RoundedCornerShape(9.dp)) else Modifier)
                                .clickable { picked = d.toString() }.padding(3.dp),
                            contentAlignment = Alignment.BottomEnd,
                        ) { Text(d.dayOfMonth.toString(), color = Color(0xCCFFFFFF), fontSize = 9.sp) }
                    }
                }
            }
        }
        Text("${M.symbol(currency)}0 to ${M.money(currency, max)} \u00b7 tap a day for its total and payments", color = M.mute, fontSize = 10.sp)
        picked.takeIf { it.isNotEmpty() }?.let { LocalDate.parse(it) }?.let { d ->
            val list = byDay[d].orEmpty()
            Panel(Modifier.fillMaxWidth().testTag("me:money:picked"), "${d.format(DAY)} \u00b7 ${M.money(currency, list.sumOf { it.amount }, 2)}") {
                if (list.isEmpty()) Text("Nothing spent.", color = M.mute, fontSize = 11.sp)
                list.forEach { Line("${it.merchant} \u00b7 ${it.category}", M.money(currency, it.amount, 2)) }
            }
        }
    }
}

// ── Statements ──────────────────────────────────────────────────────────────────────────────────────

@Composable
private fun Statements(switch: @Composable () -> Unit, sectionId: String, analytics: com.diegonmarcos.cloudme.Sections.Detail) {
    val ctx = LocalContext.current
    var version by remember { mutableIntStateOf(0) }
    val (rows, sample) = remember(version) { MoneyStore.payments(ctx) }
    var only by rememberSaveable { mutableStateOf("") }
    var said by rememberSaveable { mutableStateOf("") }
    val currency = "EUR"
    val months = rows.groupBy { it.date.toString().take(7) }.toSortedMap(reverseOrder())
    val latest = months[months.firstKey()].orEmpty()

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        said = runCatching { MoneyStore.importStatement(ctx, ctx.contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() }) }.getOrElse { "Import failed: ${it.message}" }
        version++
    }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        said = runCatching { ctx.contentResolver.openOutputStream(uri, "wt")!!.bufferedWriter().use { it.write(Csv.statement(rows)) }; "Exported ${rows.size} payments" }.getOrElse { "Export failed: ${it.message}" }
    }

    Hero(switch) {
        BigAmount(currency, -latest.sumOf { it.amount }, 52)
        Text("${months.firstKey()} \u00b7 ${latest.size} payments \u00b7 ${months.size} statements" + if (sample) " \u00b7 sample data" else "", color = M.soft, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp, bottom = 8.dp))
    }
    if (sample) SampleNotice(sectionId, analytics)

    Section("Statement files", "swipe")
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp).testTag("me:money:files"), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        val tile = Modifier.width(150.dp).height(132.dp).clip(RoundedCornerShape(24.dp))
        months.forEach { (m, l) ->
            val on = only == m
            Column(tile.testTag("me:money:file:$m").background(M.card).border(1.dp, if (on) M.teal else M.line, RoundedCornerShape(24.dp)).clickable { only = if (on) "" else m }.padding(14.dp)) {
                Text(l.first().date.format(MONTH), color = M.ink, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
                Text("${l.size} rows" + if (sample) " \u00b7 sample" else "", color = M.mute, fontSize = 11.sp)
                Spacer(Modifier.weight(1f))
                Text(if (on) "Show all" else "Open \u2192", color = M.teal, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
        listOf<Triple<String, String, () -> Unit>>(
            Triple("me:money:import", "Import statement") { pick.launch(arrayOf("text/*", "application/csv", "application/octet-stream")) },
            Triple("me:money:export", "Export CSV") { save.launch(if (sample) "money-sample.csv" else "money.csv") },
        ).forEach { (tag, label, act) ->
            Column(tile.testTag(tag).border(2.dp, M.line, RoundedCornerShape(24.dp)).clickable(onClick = act).padding(14.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                Text(if (tag.endsWith("import")) "+" else "\u2193", color = M.teal, fontSize = 32.sp, fontWeight = FontWeight.Bold)
                Text(label, color = M.mute, fontSize = 12.sp)
            }
        }
    }
    if (said.isNotEmpty()) Text(said, color = M.amber, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp))

    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp).testTag("me:money:stream")) {
        months.filter { only.isEmpty() || it.key == only }.forEach { (m, list) ->
            Text("Statement $m ($currency)", color = M.ink, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(start = 6.dp, top = 18.dp))
            Text("Month total ${M.table(list.sumOf { it.amount })}", color = M.soft, fontSize = 12.sp, modifier = Modifier.padding(start = 6.dp))
            list.groupBy { it.date }.toSortedMap(reverseOrder()).forEach { (d, day) ->
                Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp, top = 12.dp, bottom = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(d.format(DAY), color = M.ink, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold)
                    Text(M.table(day.sumOf { it.amount }), color = M.soft, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
                day.sortedByDescending { it.merchant }.forEach { t ->
                    Row(Modifier.fillMaxWidth().testTag("me:money:tx").padding(bottom = 6.dp).clip(RoundedCornerShape(20.dp)).background(M.card).border(1.dp, M.line, RoundedCornerShape(20.dp)).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(42.dp).clip(RoundedCornerShape(15.dp)).background(M.line), contentAlignment = Alignment.Center) { Text(t.category.take(1), color = M.teal, fontSize = 18.sp, fontWeight = FontWeight.Bold) }
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            Text(t.merchant, color = M.ink, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${t.category} \u00b7 ${t.method.ifBlank { "method ${M.DASH} not in the source" }}", color = M.mute, fontSize = 11.sp)
                        }
                        Text("\u2212" + M.table(t.amount), color = M.ink, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                    }
                }
            }
        }
    }
}
