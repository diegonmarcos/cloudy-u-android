package com.diegonmarcos.superapp.boards.markets

import android.content.Context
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.superapp.R
import com.diegonmarcos.superapp.launcher.NotifCard
import com.diegonmarcos.superapp.notificationcenter.BadgeClick
import java.util.Locale

/** #2046 Test tags of the reference layout of Notify > Boards > Markets. */
object MarketsLayoutTags {
    const val TICKER = "mkboard:ticker"
    fun ticker(symbol: String) = "mkboard:ticker:$symbol"
    const val TABS = "mkboard:tabs"
    fun tab(id: String) = "mkboard:tab:$id"
    fun tabSelected(id: String) = "mkboard:tab-selected:$id"
    const val QUOTES_AGE = "mkboard:quotes-age"
    const val OVERVIEW = "mkboard:overview"
    fun table(id: String) = "mkboard:table:$id"
    fun tableRow(id: String, symbol: String) = "mkboard:table:$id:row:$symbol"
    fun tablePct(id: String, symbol: String) = "mkboard:table:$id:pct:$symbol"
    fun sort(id: String) = "mkboard:table:$id:sort"
    fun spark(id: String, symbol: String) = "mkboard:spark:$id:$symbol"
    fun bondRow(symbol: String) = "mkboard:bonds:row:$symbol"
    fun range52(symbol: String) = "mkboard:bonds:range:$symbol"
    const val SECTORS = "mkboard:sectors"
    const val SECTORS_ERROR = "mkboard:sectors:error"
    fun sectorRow(symbol: String) = "mkboard:sectors:row:$symbol"
    fun heatTile(symbol: String) = "mkboard:sectors:tile:$symbol"
}

/**
 * #2046 Notify > Boards > Markets in the reference layout (Yahoo Finance Markets): the US futures ticker strip, the tabs
 * Overview | World Indices | Futures | Bonds | Currencies | Sectors | Crypto, the region index tables, the Assets tables,
 * the Bonds table with its 52-week range bar, the sector weights with the day-return heatmap. Every number is a quote the
 * declared keyless source answered (cached with its age); a symbol it has not answered shows a dash and why, never a guess.
 */
object MarketsLayout {
    val UP = Color(0xFF5BD39E)
    val DOWN = Color(0xFFFF5A5A)
    val LINK = Color(0xFFA1C9FF)
    private val GRID = Color(0x33FFFFFF)

    fun pctColor(v: Double?): Color = when { v == null || v == 0.0 -> NotifCard.body; v > 0 -> UP; else -> DOWN }

    private fun open(ctx: Context, url: String) { if (url.isNotBlank()) runCatching { BadgeClick.pi(ctx, url).send() } }

    @Composable
    private fun tabLabel(id: String): String = when (id) {
        "overview" -> stringResource(R.string.mkboard_tab_overview)
        "world_indices" -> stringResource(R.string.mkboard_tab_world)
        "futures" -> stringResource(R.string.mkboard_tab_futures)
        "bonds" -> stringResource(R.string.mkboard_tab_bonds)
        "currencies" -> stringResource(R.string.mkboard_tab_currencies)
        "sectors" -> stringResource(R.string.mkboard_tab_sectors)
        "crypto" -> stringResource(R.string.mkboard_tab_crypto)
        else -> id
    }

    /** The US futures strip: name, last, change and change %, the intraday sparkline. */
    @Composable
    fun Ticker(l: MarketsFull.Layout, d: MarketsFull.Decl, m: MarketsBoard.Model) {
        val ctx = LocalContext.current
        Row(Modifier.fillMaxWidth().clip(NotifCard.shape).background(NotifCard.surface).padding(horizontal = 12.dp, vertical = 10.dp)
            .testTag(MarketsLayoutTags.TICKER), verticalAlignment = Alignment.CenterVertically) {
            Text("◉ " + l.tickerTitle, color = NotifCard.title, fontSize = NotifCard.bodySp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(end = 12.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                for ((sym, label) in l.ticker) {
                    val i = d.bySymbol[sym]
                    val q = m.data?.quotes?.get(sym)
                    Column(Modifier.clickable { open(ctx, i?.url.orEmpty()) }.testTag(MarketsLayoutTags.ticker(sym))) {
                        Text(label, color = NotifCard.title, fontSize = NotifCard.metaSp, fontWeight = FontWeight.Medium, maxLines = 1)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(MarketsFull.fmt(q?.price, i?.decimals ?: 2), color = NotifCard.title, fontSize = NotifCard.metaSp)
                            Spark(m.data?.series?.get(sym).orEmpty(), q?.previousClose, q?.change, Modifier.padding(start = 6.dp).width(48.dp).height(18.dp))
                        }
                        Text(MarketsFull.signed(q?.change, i?.decimals ?: 2) + " " + MarketsFull.signed(q?.changePct, 2, "%"),
                            color = pctColor(q?.changePct), fontSize = NotifCard.metaSp, maxLines = 1)
                    }
                }
            }
        }
    }

    @Composable
    fun Tabs(l: MarketsFull.Layout, selected: String, onSelect: (String) -> Unit) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 4.dp).testTag(MarketsLayoutTags.TABS),
            horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            for (t in l.tabs) {
                val on = t == selected
                Column(Modifier.clickable { onSelect(t) }.testTag(if (on) MarketsLayoutTags.tabSelected(t) else MarketsLayoutTags.tab(t)),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(tabLabel(t), color = if (on) LINK else NotifCard.title, fontSize = NotifCard.bodySp,
                        fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium, modifier = Modifier.padding(vertical = 6.dp))
                    Box(Modifier.width(40.dp).height(2.dp).background(if (on) LINK else Color.Transparent))
                }
            }
        }
    }

    /** The age of the cached quotes (newest and oldest answer) and the source, under the tabs. */
    @Composable
    fun QuotesAge(d: MarketsFull.Decl, m: MarketsBoard.Model) {
        val got = m.data?.quotes?.values?.mapNotNull { it.fetchedMs.takeIf { t -> t > 0 } }.orEmpty()
        val text = if (got.isEmpty()) stringResource(R.string.mkboard_quotes_none, d.quoteSource)
        else stringResource(R.string.mkboard_quotes_age, d.quoteSource, MarketsFull.age(m.nowMs, got.maxOf { it }), MarketsFull.age(m.nowMs, got.minOf { it }),
            got.size, d.instruments.size, d.refreshMinutes)
        Text(text, color = NotifCard.meta, fontSize = NotifCard.metaSp, modifier = Modifier.padding(top = 2.dp).testTag(MarketsLayoutTags.QUOTES_AGE))
    }

    @Composable
    private fun H1(text: String) = Text(text, color = NotifCard.title, fontSize = 24.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(top = 8.dp))

    @Composable
    private fun H2(text: String) = Text(text, color = NotifCard.title, fontSize = 19.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(top = 10.dp, bottom = 4.dp))

    /** Overview: World Indices (one table per region), Assets (Commodities, Currencies, US Treasury Bonds), Sectors. */
    @Composable
    fun Overview(l: MarketsFull.Layout, d: MarketsFull.Decl, m: MarketsBoard.Model) {
        Column(Modifier.fillMaxWidth().testTag(MarketsLayoutTags.OVERVIEW)) {
            H1(stringResource(R.string.mkboard_overview))
            H2(stringResource(R.string.mkboard_tab_world) + " →")
            Carousel(l.worldIndices, d, m)
            H2(stringResource(R.string.mkboard_assets))
            Carousel(l.assets, d, m)
            H2(stringResource(R.string.mkboard_tab_sectors) + " →")
            Sectors(m)
        }
    }

    /** The tables of a group list side by side, scrolled sideways like the reference's pager. */
    @Composable
    private fun Carousel(groups: List<MarketsFull.Group>, d: MarketsFull.Decl, m: MarketsBoard.Model) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            for (g in groups) Column(Modifier.width(340.dp)) { Table(g, d, m) }
        }
    }

    /** A tab other than Overview: its declared tables (World Indices = the regions), Bonds = the Bonds table + [rates]. */
    @Composable
    fun TabBody(tab: String, l: MarketsFull.Layout, d: MarketsFull.Decl, m: MarketsBoard.Model, rates: @Composable () -> Unit) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(NotifCard.gap)) {
            H1(tabLabel(tab))
            when (tab) {
                "world_indices" -> { for (g in l.worldIndices) Table(g, d, m) }
                "sectors" -> Sectors(m)
                "bonds" -> {
                    for (g in l.tabGroups["bonds"].orEmpty()) BondsTable(g, d, m)
                    rates()
                }
                else -> { for (g in l.tabGroups[tab].orEmpty()) Table(g, d, m) }
            }
        }
    }

    /** One table: symbol (the declared name), intraday sparkline, price, change % (tap the header to sort). */
    @Composable
    fun Table(g: MarketsFull.Group, d: MarketsFull.Decl, m: MarketsBoard.Model) {
        val ctx = LocalContext.current
        var sort by rememberSaveable(g.id) { mutableStateOf(0) }
        val quotes = m.data?.quotes.orEmpty()
        Column(Modifier.fillMaxWidth().padding(top = 4.dp).testTag(MarketsLayoutTags.table(g.id))) {
            Text(g.label, color = NotifCard.title, fontSize = NotifCard.bodySp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 6.dp))
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).border(1.dp, GRID, RoundedCornerShape(6.dp))) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.mkboard_col_symbol), color = NotifCard.body, fontSize = NotifCard.metaSp, modifier = Modifier.weight(1f))
                    Text(stringResource(R.string.mkboard_col_price), color = NotifCard.body, fontSize = NotifCard.metaSp, textAlign = TextAlign.End,
                        modifier = Modifier.width(150.dp))
                    Text((when (sort) { 1 -> "⌄ "; 2 -> "⌃ "; else -> "" }) + stringResource(R.string.mkboard_col_change_pct), color = NotifCard.body,
                        fontSize = NotifCard.metaSp, textAlign = TextAlign.End,
                        modifier = Modifier.width(76.dp).clickable { sort = (sort + 1) % 3 }.testTag(MarketsLayoutTags.sort(g.id)))
                }
                for (sym in MarketsFull.sorted(g.symbols, quotes, sort)) {
                    val i = d.bySymbol[sym]
                    val q = quotes[sym]
                    Box(Modifier.fillMaxWidth().height(1.dp).background(GRID))
                    Row(Modifier.fillMaxWidth().clickable { open(ctx, i?.url.orEmpty()) }.padding(horizontal = 8.dp, vertical = 9.dp)
                        .testTag(MarketsLayoutTags.tableRow(g.id, sym)), verticalAlignment = Alignment.CenterVertically) {
                        Text(i?.label ?: sym, color = LINK, fontSize = NotifCard.bodySp, fontWeight = FontWeight.Medium, maxLines = 1,
                            overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Spark(m.data?.series?.get(sym).orEmpty(), q?.previousClose, q?.change,
                            Modifier.padding(horizontal = 6.dp).width(52.dp).height(20.dp).testTag(MarketsLayoutTags.spark(g.id, sym)))
                        Text(MarketsFull.fmt(q?.price, i?.decimals ?: 2), color = NotifCard.title, fontSize = NotifCard.bodySp, textAlign = TextAlign.End,
                            maxLines = 1, modifier = Modifier.width(92.dp))
                        Text(MarketsFull.signed(q?.changePct, 2, "%"), color = pctColor(q?.changePct), fontSize = NotifCard.bodySp,
                            textAlign = TextAlign.End, maxLines = 1, modifier = Modifier.width(76.dp).testTag(MarketsLayoutTags.tablePct(g.id, sym)))
                    }
                    val err = q?.error
                    if (q?.price == null && err != null) Text(stringResource(R.string.mkboard_quote_error, i?.label ?: sym, err),
                        color = NotifCard.meta, fontSize = NotifCard.metaSp, modifier = Modifier.padding(start = 8.dp, bottom = 4.dp))
                }
            }
        }
    }

    /** The Bonds table: symbol, name, sparkline, price, change, change %, the 52-week range bar with the price marked. */
    @Composable
    fun BondsTable(g: MarketsFull.Group, d: MarketsFull.Decl, m: MarketsBoard.Model) {
        val ctx = LocalContext.current
        val quotes = m.data?.quotes.orEmpty()
        Column(Modifier.fillMaxWidth().testTag(MarketsLayoutTags.table(g.id))) {
            Text(g.label, color = NotifCard.title, fontSize = 19.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 6.dp))
            Column(Modifier.clip(RoundedCornerShape(6.dp)).border(1.dp, GRID, RoundedCornerShape(6.dp)).horizontalScroll(rememberScrollState())) {
                Row(Modifier.padding(horizontal = 8.dp, vertical = 8.dp)) {
                    for ((t, w) in listOf(R.string.mkboard_col_symbol to 70, R.string.mkboard_col_name to 170, 0 to 60, R.string.mkboard_col_price to 72,
                            R.string.mkboard_col_change to 64, R.string.mkboard_col_change_pct to 76, R.string.mkboard_col_52w to 150))
                        Text(if (t == 0) "" else stringResource(t), color = NotifCard.body, fontSize = NotifCard.metaSp,
                            textAlign = if (w == 170 || w == 70) TextAlign.Start else TextAlign.End, modifier = Modifier.width(w.dp))
                }
                for (sym in g.symbols) {
                    val i = d.bySymbol[sym]
                    val q = quotes[sym]
                    val n = i?.decimals ?: 2
                    Box(Modifier.width(662.dp).height(1.dp).background(GRID))
                    Row(Modifier.clickable { open(ctx, i?.url.orEmpty()) }.padding(horizontal = 8.dp, vertical = 9.dp).testTag(MarketsLayoutTags.bondRow(sym)),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(sym, color = LINK, fontSize = NotifCard.bodySp, maxLines = 1, modifier = Modifier.width(70.dp))
                        Text(q?.name ?: i?.label ?: sym, color = NotifCard.title, fontSize = NotifCard.bodySp, maxLines = 1,
                            overflow = TextOverflow.Ellipsis, modifier = Modifier.width(170.dp).padding(end = 6.dp))
                        Spark(m.data?.series?.get(sym).orEmpty(), q?.previousClose, q?.change, Modifier.width(60.dp).height(20.dp).padding(end = 6.dp))
                        Text(MarketsFull.fmt(q?.price, minOf(n, 2)), color = NotifCard.title, fontSize = NotifCard.bodySp, textAlign = TextAlign.End, modifier = Modifier.width(72.dp))
                        Text(MarketsFull.signed(q?.change, minOf(n, 2)), color = pctColor(q?.change), fontSize = NotifCard.bodySp, textAlign = TextAlign.End, modifier = Modifier.width(64.dp))
                        Text(MarketsFull.signed(q?.changePct, 2, "%"), color = pctColor(q?.changePct), fontSize = NotifCard.bodySp, textAlign = TextAlign.End, modifier = Modifier.width(76.dp))
                        Range52(q, minOf(n, 2), Modifier.width(150.dp).padding(start = 12.dp).testTag(MarketsLayoutTags.range52(sym)))
                    }
                }
            }
        }
    }

    /** A 52-week range bar: the low and high the source gives, a marker at the price; nothing drawn without both ends. */
    @Composable
    private fun Range52(q: MarketsFull.Quote?, decimals: Int, modifier: Modifier) {
        val lo = q?.low52; val hi = q?.high52; val p = q?.price
        Column(modifier) {
            if (lo == null || hi == null || p == null || hi <= lo) { Text("—", color = NotifCard.body, fontSize = NotifCard.metaSp); return@Column }
            val f = ((p - lo) / (hi - lo)).toFloat().coerceIn(0f, 1f)
            Canvas(Modifier.fillMaxWidth().height(12.dp)) {
                val y = size.height * 0.7f
                drawLine(NotifCard.body, Offset(0f, y), Offset(size.width, y), strokeWidth = 3f)
                drawCircle(LINK, radius = size.height * 0.32f, center = Offset(size.width * f, size.height * 0.35f))
            }
            Row(Modifier.fillMaxWidth()) {
                Text(MarketsFull.fmt(lo, decimals), color = NotifCard.body, fontSize = 10.sp, modifier = Modifier.weight(1f))
                Text(MarketsFull.fmt(hi, decimals), color = NotifCard.body, fontSize = 10.sp)
            }
        }
    }

    /** An intraday sparkline: the source's closes, green above the previous close and red below, the previous close dotted. */
    @Composable
    fun Spark(series: List<Double>, previousClose: Double?, change: Double?, modifier: Modifier) {
        Canvas(modifier) {
            if (series.size < 2) {
                if (previousClose != null) drawLine(NotifCard.meta, Offset(0f, size.height / 2), Offset(size.width, size.height / 2),
                    strokeWidth = 2f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(3f, 4f)))
                return@Canvas
            }
            val all = series + listOfNotNull(previousClose)
            val lo = all.minOf { it }; val hi = all.maxOf { it }
            val span = (hi - lo).takeIf { it > 0 } ?: 1.0
            fun y(v: Double) = (size.height * (1 - (v - lo) / span)).toFloat()
            val c = if ((change ?: (series.last() - series.first())) >= 0) UP else DOWN
            previousClose?.let { pc -> drawLine(NotifCard.meta, Offset(0f, y(pc)), Offset(size.width, y(pc)), strokeWidth = 2f,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(3f, 4f))) }
            val step = size.width / (series.size - 1)
            val path = Path().apply { moveTo(0f, y(series[0])); for (k in 1 until series.size) lineTo(step * k, y(series[k])) }
            drawPath(path, c, style = Stroke(width = 3f))
        }
    }

    /** Sectors: market weight (and day return) per sector, then the day-return heatmap whose tile areas are the weights. */
    @Composable
    fun Sectors(m: MarketsBoard.Model) {
        val s = m.data?.sectors
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).border(1.dp, GRID, RoundedCornerShape(6.dp)).padding(10.dp)
            .testTag(MarketsLayoutTags.SECTORS)) {
            if (s == null || s.rows.all { it.level == null }) {
                Text(stringResource(R.string.mkboard_sectors_none, s?.error ?: MarketsBoardRepo.NOT_FETCHED), color = NotifCard.meta,
                    fontSize = NotifCard.metaSp, modifier = Modifier.testTag(MarketsLayoutTags.SECTORS_ERROR))
                return@Column
            }
            Row(Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
                Text(stringResource(R.string.mkboard_col_sector), color = NotifCard.body, fontSize = NotifCard.metaSp, modifier = Modifier.weight(1f))
                Text(stringResource(R.string.mkboard_col_weight), color = NotifCard.body, fontSize = NotifCard.metaSp, textAlign = TextAlign.End, modifier = Modifier.width(96.dp))
                Text(stringResource(R.string.mkboard_col_day), color = NotifCard.body, fontSize = NotifCard.metaSp, textAlign = TextAlign.End, modifier = Modifier.width(76.dp))
            }
            Row(Modifier.fillMaxWidth().background(Color(0xFF2F4A8A)).padding(horizontal = 4.dp, vertical = 7.dp)) {
                Text(stringResource(R.string.mkboard_all_sectors), color = NotifCard.title, fontSize = NotifCard.bodySp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Text(String.format(Locale.US, "%.2f%%", s.rows.mapNotNull { it.weightPct }.sum()), color = NotifCard.title, fontSize = NotifCard.bodySp,
                    textAlign = TextAlign.End, modifier = Modifier.width(96.dp))
                Box(Modifier.width(76.dp))
            }
            for (r in s.rows.sortedByDescending { it.weightPct ?: -1.0 }) Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 7.dp, bottom = 7.dp)
                .testTag(MarketsLayoutTags.sectorRow(r.symbol))) {
                Text(r.label, color = NotifCard.title, fontSize = NotifCard.bodySp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                Text(r.weightPct?.let { String.format(Locale.US, "%.2f%%", it) } ?: "—", color = NotifCard.title, fontSize = NotifCard.bodySp,
                    textAlign = TextAlign.End, modifier = Modifier.width(96.dp))
                Text(MarketsFull.signed(r.dayPct, 2, "%"), color = pctColor(r.dayPct), fontSize = NotifCard.bodySp, textAlign = TextAlign.End,
                    modifier = Modifier.width(76.dp))
            }
            Text(stringResource(R.string.mkboard_all_sectors), color = NotifCard.title, fontSize = NotifCard.bodySp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 12.dp, bottom = 6.dp))
            Heatmap(s.rows)
            Legend()
            Text(stringResource(R.string.mkboard_sectors_note), color = NotifCard.meta, fontSize = NotifCard.metaSp, modifier = Modifier.padding(top = 6.dp))
            s.error?.let { Text(stringResource(R.string.mkboard_last_error, it), color = NotifCard.meta, fontSize = NotifCard.metaSp) }
            if (s.fetchedMs > 0) Text(MarketsBoard.sourceLine(stringResource(R.string.mkboard_sectors_source), s.fetchedMs, m.nowMs),
                color = NotifCard.meta, fontSize = NotifCard.metaSp)
        }
    }

    @Composable
    private fun Heatmap(rows: List<MarketsFull.Sector>) {
        BoxWithConstraints(Modifier.fillMaxWidth().height(340.dp)) {
            val w = maxWidth; val h = maxHeight
            val tiles = MarketsFull.treemap(rows.map { it.weightPct ?: 0.0 }, (w.value / h.value))
            for (t in tiles) {
                val r = rows[t.index]
                val area = t.w * t.h
                Box(Modifier.offset(x = w * t.x, y = h * t.y).size(w * t.w, h * t.h).padding(1.dp)
                    .background(Color(MarketsFull.heat(r.dayPct))).testTag(MarketsLayoutTags.heatTile(r.symbol)),
                    contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(2.dp)) {
                        val big = (11 + 22 * kotlin.math.sqrt(area.toDouble())).sp
                        Text(r.label, color = Color.White, fontSize = big, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center, lineHeight = big)
                        Text(MarketsFull.signed(r.dayPct, 2, "%"), color = Color.White, fontSize = (big.value * 0.8f).sp, maxLines = 1)
                    }
                }
            }
        }
    }

    @Composable
    private fun Legend() {
        val steps = listOf(-3.0, -2.4, -1.8, -1.2, -0.6, 0.0, 0.6, 1.2, 1.8, 2.4, 3.0)
        Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
            for (v in steps) Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.fillMaxWidth().height(8.dp).background(Color(MarketsFull.heat(v))))
                Text(when (v) { -3.0 -> "≤-3"; 3.0 -> "≥3"; else -> String.format(Locale.US, "%.1f", v) }, color = NotifCard.body, fontSize = 9.sp, maxLines = 1)
            }
        }
    }
}
