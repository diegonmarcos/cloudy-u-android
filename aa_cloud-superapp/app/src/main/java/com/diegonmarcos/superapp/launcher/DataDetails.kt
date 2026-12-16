package com.diegonmarcos.superapp.launcher

import android.app.Dialog
import android.content.Context
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.DialogFragment
import com.diegonmarcos.superapp.datamanager.DataUsageProvider
import com.diegonmarcos.superapp.network.DataBadgeModel
import com.diegonmarcos.superapp.network.DataCategories
import com.diegonmarcos.superapp.network.DataCategories.Cat
import com.diegonmarcos.superapp.network.DataCategories.Period
import com.diegonmarcos.superapp.network.DataCategories.Source
import java.time.ZoneId

/** Test tags of the Data usage details view (#2127). */
internal object DataDetailsTags {
    const val PAGE = "data-details"
    const val CLOSE = "data-details-close"
    const val TOTAL = "data-details-total"
    const val RANGE = "data-details-range"
    const val CHART = "data-details-chart"
    const val LIST = "data-details-list"
    const val NO_ACCESS = "data-details-no-access"
    fun tab(p: Period) = "data-details-tab:${p.name}"
    fun source(s: Source) = "data-details-source:${s.name}"
    fun bar(i: Int) = "data-details-bar:$i"
    fun row(c: Cat) = "data-details-row:${c.name}"
    fun rowAmount(c: Cat) = "data-details-amount:${c.name}"
    fun rowPercent(c: Cat) = "data-details-percent:${c.name}"
    fun rowBar(c: Cat) = "data-details-rowbar:${c.name}"
}

/**
 * #2127 reads the per-app NetworkStats bytes of every window of a period (libs:datamanager's DataUsageProvider, the engine
 * behind the Data card and Configs > About > Data Usage) and folds them by category ([DataCategories.report]). Blocking:
 * the caller runs it off the main thread. A missing Usage Access answers null, never zeroes.
 */
internal object DataDetailsReader {
    fun bytesOf(t: DataUsageProvider.Totals, s: Source): Long = when (s) { Source.MOBILE -> t.mobile; Source.WIFI -> t.wifi; Source.ALL -> t.total }

    fun read(ctx: Context, period: Period, source: Source, nowMs: Long = System.currentTimeMillis()): DataCategories.Report? {
        if (!DataUsageProvider.hasUsageAccess(ctx)) return null
        val wins = DataCategories.windows(period, nowMs, ZoneId.systemDefault())
        val apps = wins.map { w -> DataUsageProvider.perApp(ctx, w.startMs, w.endMs).map { it.pkg to bytesOf(it.totals, source) } }
        return DataCategories.report(period, source, wins, apps)
    }
}

/** The text under the total: what window it covers. */
internal fun dataDetailsRange(period: Period, source: Source): String = when (period) {
    Period.DAY -> "Today"
    Period.WEEK -> "Last 7 days"
    Period.MONTH -> "This month"
} + " · " + source.label

private val DETAILS_BG = Color(0xFF111114)

/**
 * The view: Day / Week / Month tabs (and the Mobile / Wi-Fi / All source), the period total, the stacked bar chart (one bar per
 * hour, day or day of the month, split by category) and the "By category" list: icon, name, amount, percent and a bar per row.
 * [report] null = still reading; [hasAccess] false = the Usage Access sentence instead of numbers.
 */
@Composable
internal fun DataDetailsPage(
    period: Period, source: Source, report: DataCategories.Report?, hasAccess: Boolean,
    onPeriod: (Period) -> Unit, onSource: (Source) -> Unit, onClose: () -> Unit,
) {
    Column(Modifier.fillMaxSize().background(DETAILS_BG).testTag(DataDetailsTags.PAGE)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(36.dp).clip(CircleShape).background(NotifCard.pill).clickable(onClick = onClose)
                .semantics { role = Role.Button; contentDescription = "Close" }.testTag(DataDetailsTags.CLOSE), contentAlignment = Alignment.Center) {
                Text("‹", color = NotifCard.title, fontSize = 22.sp, fontFamily = NotifCard.font)
            }
            Text("Data usage details", color = NotifCard.title, fontSize = 20.sp, fontWeight = FontWeight.SemiBold,
                fontFamily = NotifCard.font, modifier = Modifier.padding(start = 12.dp))
        }
        Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(NotifCard.pill).padding(4.dp)) {
                for (p in Period.values()) Text(p.label, color = if (p == period) Color.Black else NotifCard.title, fontSize = 14.sp,
                    fontWeight = FontWeight.Medium, fontFamily = NotifCard.font, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier.weight(1f).clip(RoundedCornerShape(18.dp))
                        .background(if (p == period) Color(0xFF8AB4F8) else Color.Transparent)
                        .clickable { onPeriod(p) }.padding(vertical = 8.dp).testTag(DataDetailsTags.tab(p)))
            }
            Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (s in Source.values()) Text(s.label, color = if (s == source) Color.Black else NotifCard.body, fontSize = 12.sp,
                    fontFamily = NotifCard.font, modifier = Modifier.clip(RoundedCornerShape(14.dp))
                        .background(if (s == source) Color(0xFF8AB4F8) else NotifCard.pill)
                        .clickable { onSource(s) }.padding(horizontal = 12.dp, vertical = 6.dp).testTag(DataDetailsTags.source(s)))
            }
            when {
                !hasAccess -> Text("Data usage is read from the system's network statistics, which needs the Usage Access special permission. " +
                    "Open the Data card's Grant access button, pick Cloud SuperApp and switch it on.", color = NotifCard.body, fontSize = 14.sp,
                    fontFamily = NotifCard.font, modifier = Modifier.padding(top = 24.dp).testTag(DataDetailsTags.NO_ACCESS))
                report == null -> Text("Reading the network statistics…", color = NotifCard.meta, fontSize = 14.sp, fontFamily = NotifCard.font,
                    modifier = Modifier.padding(top = 24.dp))
                else -> DetailsBody(report)
            }
            Box(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun DetailsBody(r: DataCategories.Report) {
    Text(DataBadgeModel.bytes(r.total), color = NotifCard.title, fontSize = 34.sp, fontWeight = FontWeight.SemiBold, fontFamily = NotifCard.font,
        modifier = Modifier.padding(top = 18.dp).testTag(DataDetailsTags.TOTAL))
    Text(dataDetailsRange(r.period, r.source), color = NotifCard.meta, fontSize = 13.sp, fontFamily = NotifCard.font,
        modifier = Modifier.testTag(DataDetailsTags.RANGE))
    StackedChart(r)
    Text("By category", color = NotifCard.title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, fontFamily = NotifCard.font,
        modifier = Modifier.padding(top = 20.dp, bottom = 4.dp))
    Column(Modifier.fillMaxWidth().testTag(DataDetailsTags.LIST)) {
        for (row in r.rows) CategoryRow(row)
    }
}

private const val CHART_DP = 140

/** One stacked bar per bucket, each segment a category (bottom to top in the list's order), scaled to the largest bucket. */
@Composable
private fun StackedChart(r: DataCategories.Report) {
    val max = (r.buckets.maxOfOrNull { it.total } ?: 0L).coerceAtLeast(1L)
    Row(Modifier.fillMaxWidth().padding(top = 16.dp).height(CHART_DP.dp).testTag(DataDetailsTags.CHART), verticalAlignment = Alignment.Bottom) {
        r.buckets.forEachIndexed { i, b ->
            Column(Modifier.weight(1f).fillMaxHeight().padding(horizontal = 1.dp).testTag(DataDetailsTags.bar(i)), verticalArrangement = Arrangement.Bottom) {
                for (c in Cat.values().reversed()) {
                    val v = b.byCat[c] ?: 0L
                    if (v > 0) Box(Modifier.fillMaxWidth().height((CHART_DP * v.toDouble() / max).coerceAtLeast(1.0).dp).background(Color(c.color)))
                }
            }
        }
    }
    Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
        for (b in r.buckets) Text(b.label, color = NotifCard.meta, fontSize = 10.sp, fontFamily = NotifCard.font, maxLines = 1, softWrap = false,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center, overflow = TextOverflow.Clip, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun CategoryRow(row: DataCategories.Row) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp).testTag(DataDetailsTags.row(row.cat)), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(40.dp).clip(CircleShape).background(Color(row.cat.color).copy(alpha = 0.22f)), contentAlignment = Alignment.Center) {
            Text(row.cat.glyph, color = Color(row.cat.color), fontSize = 18.sp)
        }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Row(Modifier.fillMaxWidth()) {
                Text(row.cat.label, color = NotifCard.title, fontSize = 15.sp, fontFamily = NotifCard.font, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Text(DataBadgeModel.bytes(row.bytes), color = NotifCard.title, fontSize = 15.sp, fontFamily = NotifCard.font,
                    modifier = Modifier.padding(start = 8.dp).testTag(DataDetailsTags.rowAmount(row.cat)))
                Text("${row.percent}%", color = NotifCard.meta, fontSize = 13.sp, fontFamily = NotifCard.font,
                    modifier = Modifier.width(44.dp).padding(start = 8.dp).testTag(DataDetailsTags.rowPercent(row.cat)),
                    textAlign = androidx.compose.ui.text.style.TextAlign.End)
            }
            Row(Modifier.fillMaxWidth().padding(top = 6.dp).height(6.dp).clip(CircleShape).background(NotifCard.pill).testTag(DataDetailsTags.rowBar(row.cat))) {
                val f = row.frac.coerceIn(0f, 1f)
                if (f > 0.001f) Box(Modifier.weight(f).fillMaxHeight().background(Color(row.cat.color)))
                if (1f - f > 0.001f) Box(Modifier.weight(1f - f).fillMaxHeight())
            }
        }
    }
}

/** The stateful screen: reads off the main thread whenever the period or the source changes. */
@Composable
internal fun DataDetailsScreen(onClose: () -> Unit) {
    val ctx = LocalContext.current
    var period by remember { mutableStateOf(Period.WEEK) }
    var source by remember { mutableStateOf(Source.MOBILE) }
    val access = remember { DataUsageProvider.hasUsageAccess(ctx) }
    var report by remember { mutableStateOf<DataCategories.Report?>(null) }
    LaunchedEffect(period, source) {
        report = null
        report = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { DataDetailsReader.read(ctx, period, source) }.getOrNull() }
    }
    DataDetailsPage(period, source, report, access, onPeriod = { period = it }, onSource = { source = it }, onClose = onClose)
}

/** #2127 the full-screen host the Data card's tap opens ([com.diegonmarcos.superapp.notificationcenter.DataBadgeService.DETAILS_ACTION]). */
class DataDetailsDialog : DialogFragment() {
    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog = super.onCreateDialog(savedInstanceState).also {
        it.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(0xFF111114.toInt()))
    }

    override fun onStart() {
        super.onStart()
        dialog?.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
    }

    override fun onCreateView(inflater: LayoutInflater, c: ViewGroup?, s: Bundle?): View = ComposeView(inflater.context).apply {
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        setContent {
            // #2129 hosted under CloudKitTheme (the density guard: a bare Material root gets 24.sp text and 48dp controls)
            com.diegonmarcos.superapp.uikit.CloudKitTheme(com.diegonmarcos.superapp.ui.LauncherPalette.kit(context)) { DataDetailsScreen(onClose = { dismiss() }) }
        }
    }

    companion object { const val TAG = "data_details_dialog" }
}
