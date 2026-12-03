package com.diegonmarcos.superapp.boards.markets

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.diegonmarcos.superapp.R
import com.diegonmarcos.superapp.launcher.NotifCard
import com.diegonmarcos.superapp.notificationcenter.BadgeClick
import com.diegonmarcos.superapp.notificationcenter.BadgeServices
import com.diegonmarcos.superapp.notificationcenter.MarketsBadgeLines
import com.diegonmarcos.superapp.notificationcenter.MarketsBadgeService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Test tags of Notify > Boards > Markets: one per drawn field, so the parity tests compare ids, not pixels. */
object MarketsBoardTags {
    const val BOARD = "mkboard"
    const val NO_DECL = "mkboard:no-decl"
    const val BADGE_STATE = "mkboard:badge-state"
    fun card(id: String) = "mkboard:section:$id"
    fun badge(id: String) = "mkboard:badge:$id"
    fun assetClass(id: String) = "mkboard:class:$id"
    fun row(symbol: String) = "mkboard:row:$symbol"
    fun cell(symbol: String, field: String) = "mkboard:cell:$symbol:$field"
    fun quoteError(symbol: String) = "mkboard:quote-error:$symbol"
    fun curve(id: String) = "mkboard:curve:$id"
    fun chart(id: String) = "mkboard:chart:$id"
    fun tenor(id: String, point: String, tenor: String) = "mkboard:tenor:$id:$point:$tenor"
    fun spread(id: String, point: String, which: String) = "mkboard:spread:$id:$point:$which"
    fun curveError(id: String) = "mkboard:curve-error:$id"
    fun policy(id: String) = "mkboard:policy:$id"
    fun rate(id: String, i: Int) = "mkboard:rate:$id:$i"
    fun source(id: String) = "mkboard:source:$id"
}

/**
 * #2033 (point 6) Notify > Boards > Markets: a FULL market data page, never just the badge card.
 *
 * Top to bottom: every line, value and button of the persistent Markets badge ([MarketsBadgeLines], the list the badge
 * posts); every declared instrument as a full table grouped by asset class (last, change, % change, day range, previous
 * close, 52-week range, volume, quote time and age, source); the government yield curves (chart of today, 1 week, 1 month
 * and 1 year ago, the tenor table 1M..30Y for each point, the 2s10s and 3M10Y spreads); the policy rates; and the sources
 * with their endpoints, terms and the attribution each one asks for. Every source is declared in build.json
 * (ui.notification_center.markets_board) and keyless; one that cannot answer shows its reason.
 */
object MarketsBoard {

    /** [badgeState]: whether the badge is in the shade and, when not, why (the live / not posted state its #2017 card showed). */
    data class Model(val badge: MarketsBadgeLines.Badge, val decl: MarketsFull.Decl?, val data: MarketsBoardRepo.Data?, val nowMs: Long,
                     val badgeState: String = "")

    /** Test seam: a Robolectric render supplies its own model (fake source). */
    @Volatile var override: ((Context) -> Model)? = null

    fun read(ctx: Context, fetch: Boolean = true): Model {
        override?.let { return it(ctx) }
        val decl = MarketsFull.parseDecl(BadgeServices.declaredJson)
        val badge = MarketsBadgeService.boardLines(ctx)
        val data = decl?.let { runCatching { MarketsBoardRepo(ctx).load(it, fetch = fetch) }.getOrNull() }
        val state = runCatching {
            val b = BadgeServices.declared.first { it.id == MarketsBadgeService.BADGE_ID }
            val st = BadgeServices.status(ctx, b)
            if (st.state == BadgeServices.State.LIVE) "live" else listOf("not posted", st.reason).filter { it.isNotBlank() }.joinToString(" · ")
        }.getOrDefault("")
        return Model(badge, decl, data, System.currentTimeMillis(), state)
    }

    /** The colours of the four comparison points (named colours, no palette of its own). */
    val POINT_COLORS = mapOf("today" to Color.White, "1w" to Color.Cyan, "1m" to Color.Yellow, "1y" to Color.Magenta)

    @Composable
    fun Board(modifier: Modifier = Modifier) {
        val ctx = LocalContext.current
        // first the cache at once, then the fetch of whatever is older than the declared cadence
        val model by produceState<Model?>(null) {
            value = withContext(Dispatchers.IO) { runCatching { read(ctx, fetch = false) }.getOrNull() }
            value = withContext(Dispatchers.IO) { runCatching { read(ctx, fetch = true) }.getOrNull() } ?: value
        }
        Column(modifier.fillMaxWidth().testTag(MarketsBoardTags.BOARD)) {
            val m = model
            if (m == null) Cap(stringResource(R.string.mkboard_loading)) else Content(m)
        }
    }

    /** [badgeLine] filters the badge lines drawn: always true in the app; the parity test's mutation drops one. */
    @Composable
    fun Content(m: Model, badgeLine: (MarketsBadgeLines.Line) -> Boolean = { true }) {
        val ctx = LocalContext.current
        var tab by rememberSaveable { mutableStateOf("overview") }
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(NotifCard.gap)) {
            // #2046 the reference layout on top: the futures ticker strip, the tabs, the quotes' age; Overview then draws the
            // region / asset tables and the sectors, followed by everything #2033 drew (kept, rule 16); another tab draws its view.
            val decl = m.decl
            val lay = decl?.layout
            if (decl != null && lay != null) {
                MarketsLayout.Ticker(lay, decl, m)
                MarketsLayout.Tabs(lay, tab) { tab = it }
                MarketsLayout.QuotesAge(decl, m)
                if (tab != "overview" && tab in lay.tabs) {
                    MarketsLayout.TabBody(tab, lay, decl, m) {
                        for (cv in m.data?.curves.orEmpty()) CurveCard(cv)
                        PolicyCard(m)
                    }
                    return@Column
                }
                MarketsLayout.Overview(lay, decl, m)
            }
            Card(MarketsBoardTags.card("badge"), stringResource(R.string.mkboard_badge)) {
                if (m.badgeState.isNotBlank()) Text(stringResource(R.string.mkboard_badge_state, m.badgeState), color = NotifCard.meta,
                    fontSize = NotifCard.metaSp, modifier = Modifier.padding(top = 2.dp).testTag(MarketsBoardTags.BADGE_STATE))
                for (l in m.badge.lines) if (badgeLine(l)) {
                    val url = l.url
                    val prefix = when {
                        l.id.startsWith(MarketsBadgeLines.ACTION) -> stringResource(R.string.mkboard_button) + ": "
                        l.id == MarketsBadgeLines.TAP -> stringResource(R.string.mkboard_tap) + ": "
                        l.id == MarketsBadgeLines.SUB_TEXT -> stringResource(R.string.mkboard_info_line) + ": "
                        else -> ""
                    }
                    Text(prefix + l.text, color = if (l.id == MarketsBadgeLines.TITLE) NotifCard.title else NotifCard.body,
                        fontSize = if (l.id == MarketsBadgeLines.TITLE) NotifCard.titleSp else NotifCard.bodySp,
                        fontWeight = if (l.id == MarketsBadgeLines.TITLE || url != null) FontWeight.SemiBold else FontWeight.Normal,
                        modifier = Modifier.fillMaxWidth().padding(top = 3.dp)
                            .then(if (url != null) Modifier.clickable { open(ctx, url) } else Modifier)
                            .testTag(MarketsBoardTags.badge(l.id)))
                }
            }
            val d = m.decl
            if (d == null) {
                Card(MarketsBoardTags.NO_DECL, stringResource(R.string.mkboard_full)) { Cap(stringResource(R.string.mkboard_no_decl)) }
                return@Column
            }
            for (c in d.classes) AssetTable(c, d, m)
            for (cv in m.data?.curves.orEmpty()) CurveCard(cv)
            PolicyCard(m)
            Card(MarketsBoardTags.card("sources"), stringResource(R.string.mkboard_sources)) {
                KV(d.quoteSource, d.quoteEndpoint + (if (d.quoteTerms.isNotBlank()) " · " + d.quoteTerms else ""), MarketsBoardTags.source("quotes"))
                if (d.batchEndpoint.isNotBlank()) KV(stringResource(R.string.mkboard_src_batch, d.batchMax), d.batchEndpoint, MarketsBoardTags.source("quotes_batch"))
                d.layout?.takeIf { it.sectorsEndpoint.isNotBlank() }?.let { KV(it.sectorsSource, it.sectorsEndpoint, MarketsBoardTags.source("sectors")) }
                for (cv in d.curves) KV(cv.source, cv.endpoint + " · " + cv.terms, MarketsBoardTags.source(cv.id))
                for (p in d.policies) KV(p.source, p.endpoint + " · " + p.terms, MarketsBoardTags.source(p.id))
                KV(stringResource(R.string.mkboard_refresh), stringResource(R.string.mkboard_refresh_fmt, d.refreshMinutes), MarketsBoardTags.source("refresh"))
            }
        }
    }

    /** The policy rates (ECB key rates, NY Fed EFFR and the FOMC range): on Overview and on the Bonds tab. */
    @Composable
    private fun PolicyCard(m: Model) {
        val pols = m.data?.policies.orEmpty()
        if (pols.isNotEmpty()) Card(MarketsBoardTags.card("policy"), stringResource(R.string.mkboard_policy)) {
            for (p in pols) Column(Modifier.fillMaxWidth().padding(top = 6.dp).testTag(MarketsBoardTags.policy(p.policy.id))) {
                Text(p.policy.label, color = NotifCard.title, fontSize = NotifCard.bodySp, fontWeight = FontWeight.Medium)
                if (p.rates.isEmpty()) Cap(stringResource(R.string.mkboard_no_answer, p.policy.source, p.error ?: MarketsBoardRepo.NOT_FETCHED))
                for ((i, r) in p.rates.withIndex()) KV(r.label, "${r.value} · ${r.date}", MarketsBoardTags.rate(p.policy.id, i))
                p.error?.let { if (p.rates.isNotEmpty()) Cap(stringResource(R.string.mkboard_last_error, it)) }
                Cap(sourceLine(p.policy.source, p.fetchedMs, m.nowMs) + " · " + p.policy.attribution)
            }
        }
    }

    fun sourceLine(source: String, fetchedMs: Long, nowMs: Long): String =
        if (fetchedMs <= 0L) source else "$source · ${at(fetchedMs)} (${MarketsFull.age(nowMs, fetchedMs)} ago)"

    private fun at(ms: Long): String = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(ms))

    /** One quote field as drawn. */
    fun field(q: MarketsFull.Quote?, i: MarketsFull.Instrument, f: String, nowMs: Long, source: String): String {
        if (q == null) return "—"
        val n = i.decimals
        return when (f) {
            "last" -> MarketsFull.fmt(q.price, n) + (q.currency?.let { " $it" }.orEmpty())
            "change" -> MarketsFull.signed(q.change, n)
            "change_pct" -> MarketsFull.signed(q.changePct, 2, "%")
            "day_range" -> if (q.dayLow == null && q.dayHigh == null) "—" else "${MarketsFull.fmt(q.dayLow, n)} – ${MarketsFull.fmt(q.dayHigh, n)}"
            "previous_close" -> MarketsFull.fmt(q.previousClose, n)
            "range_52w" -> if (q.low52 == null && q.high52 == null) "—" else "${MarketsFull.fmt(q.low52, n)} – ${MarketsFull.fmt(q.high52, n)}"
            "volume" -> MarketsFull.volume(q.volume)
            "time" -> if (q.asOfMs > 0) at(q.asOfMs) else "—"
            "age" -> MarketsFull.age(nowMs, q.asOfMs)
            "source" -> listOfNotNull(source, q.exchange).joinToString(" · ")
            else -> "—"
        }
    }

    @Composable
    private fun AssetTable(c: MarketsFull.AssetClass, d: MarketsFull.Decl, m: Model) {
        val ctx = LocalContext.current
        Card(MarketsBoardTags.assetClass(c.id), c.label) {
            Column(Modifier.horizontalScroll(rememberScrollState())) {
                Row {
                    Head(stringResource(R.string.mkboard_instrument), 150)
                    for (f in MarketsFull.QUOTE_FIELDS) Head(label(f), width(f))
                }
                for (i in c.instruments) {
                    val q = m.data?.quotes?.get(i.symbol)
                    Row(Modifier.testTag(MarketsBoardTags.row(i.symbol))) {
                        Text("${i.label}\n${i.symbol}", color = NotifCard.title, fontSize = NotifCard.metaSp, maxLines = 2,
                            modifier = Modifier.width(150.dp).padding(end = 6.dp, top = 3.dp)
                                .then(if (i.url.isNotBlank()) Modifier.clickable { open(ctx, i.url) } else Modifier))
                        for (f in MarketsFull.QUOTE_FIELDS) Cell(field(q, i, f, m.nowMs, d.quoteSource), width(f), MarketsBoardTags.cell(i.symbol, f),
                            when { f.startsWith("change") && (q?.change ?: 0.0) > 0 -> Color.Green; f.startsWith("change") && (q?.change ?: 0.0) < 0 -> Color.Red; else -> NotifCard.body })
                    }
                    q?.error?.let { e -> Text(stringResource(R.string.mkboard_quote_error, i.label, e), color = NotifCard.meta, fontSize = NotifCard.metaSp,
                        modifier = Modifier.padding(bottom = 2.dp).testTag(MarketsBoardTags.quoteError(i.symbol))) }
                }
            }
        }
    }

    private fun width(f: String) = when (f) { "day_range", "range_52w" -> 170; "time" -> 130; "source" -> 190; else -> 96 }

    @Composable
    private fun label(f: String): String = stringResource(when (f) {
        "last" -> R.string.mkboard_f_last; "change" -> R.string.mkboard_f_change; "change_pct" -> R.string.mkboard_f_change_pct
        "day_range" -> R.string.mkboard_f_day_range; "previous_close" -> R.string.mkboard_f_prev_close; "range_52w" -> R.string.mkboard_f_52w
        "volume" -> R.string.mkboard_f_volume; "time" -> R.string.mkboard_f_time; "age" -> R.string.mkboard_f_age
        else -> R.string.mkboard_f_source
    })

    @Composable
    private fun CurveCard(cv: MarketsBoardRepo.CurveData) {
        val id = cv.curve.id
        val snaps = MarketsFull.snapshots(cv.history)
        Card(MarketsBoardTags.curve(id), cv.curve.label) {
            if (snaps.isEmpty()) {
                Text(stringResource(R.string.mkboard_no_answer, cv.curve.source, cv.error ?: MarketsBoardRepo.NOT_FETCHED), color = NotifCard.meta,
                    fontSize = NotifCard.metaSp, modifier = Modifier.padding(top = 4.dp).testTag(MarketsBoardTags.curveError(id)))
                return@Card
            }
            CurveChart(id, snaps)
            // legend
            Row(Modifier.padding(top = 4.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                for (s in snaps) Text("● ${pointLabel(s.point)} ${s.date}", color = POINT_COLORS[s.point] ?: NotifCard.body, fontSize = NotifCard.metaSp)
            }
            val published = cv.curve.tenors.map { it.second }.toSet()
            Column(Modifier.horizontalScroll(rememberScrollState()).padding(top = 6.dp)) {
                Row {
                    Head(stringResource(R.string.mkboard_tenor), 64)
                    for (s in snaps) Head("${pointLabel(s.point)}\n${s.date}", 96)
                }
                for (t in MarketsFull.TENORS) Row {
                    Cell(t, 64, null, NotifCard.title)
                    for (s in snaps) Cell(
                        if (t !in published) stringResource(R.string.mkboard_not_published) else s.yields[t]?.let { String.format(Locale.US, "%.3f%%", it) } ?: "—",
                        96, MarketsBoardTags.tenor(id, s.point, t), NotifCard.body)
                }
                for ((which, long, short) in listOf(Triple("2s10s", "10Y", "2Y"), Triple("3m10y", "10Y", "3M"))) Row {
                    Cell(if (which == "2s10s") "2s10s" else "3M10Y", 64, null, NotifCard.title)
                    for (s in snaps) Cell(MarketsFull.spreadBp(s.yields, long, short)?.let { String.format(Locale.US, "%+.0f bp", it) } ?: "—",
                        96, MarketsBoardTags.spread(id, s.point, which), NotifCard.body)
                }
            }
            cv.error?.let { Cap(stringResource(R.string.mkboard_last_error, it)) }
            Cap(sourceLine(cv.curve.source, cv.fetchedMs, System.currentTimeMillis()) + " · " + cv.curve.attribution)
        }
    }

    @Composable
    private fun pointLabel(p: String): String = stringResource(when (p) {
        "today" -> R.string.mkboard_p_today; "1w" -> R.string.mkboard_p_1w; "1m" -> R.string.mkboard_p_1m; else -> R.string.mkboard_p_1y
    })

    /** The curves drawn on the tenor grid (evenly spaced tenors, the y axis from the lowest to the highest yield shown). */
    @Composable
    fun CurveChart(id: String, snaps: List<MarketsFull.Snapshot>) {
        val all = snaps.flatMap { it.yields.values }
        val lo = (all.minOrNull() ?: 0.0) - 0.1
        val hi = (all.maxOrNull() ?: 1.0) + 0.1
        Column(Modifier.fillMaxWidth().padding(top = 6.dp)) {
            Row { Text(String.format(Locale.US, "%.2f%%", hi), color = NotifCard.meta, fontSize = NotifCard.metaSp) }
            Canvas(Modifier.fillMaxWidth().height(150.dp).clip(NotifCard.pillShape).background(NotifCard.pill).testTag(MarketsBoardTags.chart(id))) {
                val n = MarketsFull.TENORS.size
                fun x(t: String) = size.width * (MarketsFull.TENORS.indexOf(t) + 0.5f) / n
                fun y(v: Double) = (size.height * (1 - (v - lo) / (hi - lo))).toFloat()
                for (s in snaps.reversed()) {
                    val pts = MarketsFull.TENORS.mapNotNull { t -> s.yields[t]?.let { Offset(x(t), y(it)) } }
                    if (pts.size < 2) continue
                    val path = Path().apply { moveTo(pts[0].x, pts[0].y); for (p in pts.drop(1)) lineTo(p.x, p.y) }
                    drawPath(path, POINT_COLORS[s.point] ?: Color.White, style = Stroke(width = if (s.point == "today") 5f else 3f))
                    for (p in pts) drawCircle(POINT_COLORS[s.point] ?: Color.White, radius = 4f, center = p)
                }
            }
            Row(Modifier.fillMaxWidth()) {
                for (t in MarketsFull.TENORS) Text(t, color = NotifCard.meta, fontSize = NotifCard.metaSp, maxLines = 1, modifier = Modifier.weight(1f))
            }
            Text(String.format(Locale.US, "%.2f%%", lo), color = NotifCard.meta, fontSize = NotifCard.metaSp)
        }
    }

    private fun open(ctx: Context, url: String) { runCatching { BadgeClick.pi(ctx, url).send() } }

    @Composable
    private fun Card(tag: String, title: String, body: @Composable () -> Unit) {
        Column(Modifier.fillMaxWidth().clip(NotifCard.shape).background(NotifCard.surface)
            .padding(horizontal = NotifCard.pad, vertical = 12.dp).testTag(tag)) {
            Text(title, color = NotifCard.title, fontSize = NotifCard.titleSp, fontWeight = FontWeight.SemiBold)
            body()
        }
    }

    @Composable
    private fun KV(label: String, value: String, tag: String) {
        Row(Modifier.fillMaxWidth().padding(top = 3.dp).testTag(tag)) {
            Text(label, color = NotifCard.meta, fontSize = NotifCard.metaSp, modifier = Modifier.weight(0.4f).padding(end = 8.dp))
            Text(value, color = NotifCard.body, fontSize = NotifCard.metaSp, modifier = Modifier.weight(0.6f))
        }
    }

    @Composable
    private fun Cap(text: String) = Text(text, color = NotifCard.meta, fontSize = NotifCard.metaSp, modifier = Modifier.padding(top = 4.dp))

    @Composable
    private fun Head(text: String, w: Int) = Text(text, color = NotifCard.meta, fontSize = NotifCard.metaSp, fontWeight = FontWeight.Medium,
        maxLines = 2, modifier = Modifier.width(w.dp).padding(end = 6.dp, bottom = 4.dp))

    @Composable
    private fun Cell(text: String, w: Int, tag: String?, color: Color) = Text(text, color = color, fontSize = NotifCard.metaSp,
        fontFamily = FontFamily.Monospace, maxLines = 2,
        modifier = Modifier.width(w.dp).padding(end = 6.dp, top = 3.dp).then(if (tag != null) Modifier.testTag(tag) else Modifier))
}
