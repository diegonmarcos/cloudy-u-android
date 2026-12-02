package com.diegonmarcos.superapp.datamanager

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import com.diegonmarcos.superapp.uikit.CloudKitTheme
import com.diegonmarcos.superapp.uikit.KitPalette
import com.diegonmarcos.superapp.uikit.LocalKitPalette
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Test tags of the Data Usage page: one per card and per filter chip. */
object DataUsageTags {
    const val PAGE = "dm:page"
    const val PERMS = "dm:perms"
    const val SUMMARY = "dm:summary"
    const val BY_SIM = "dm:by-sim"
    const val BY_APP = "dm:by-app"
    const val STORED = "dm:stored"
    const val STORED_SIM = "dm:stored-sim"
    const val STORED_APPS = "dm:stored-apps"
    const val LINKS = "dm:links"
    fun source(id: String) = "dm:source:$id"
    fun apps(id: String) = "dm:apps:$id"
    fun range(id: String) = "dm:range:$id"
    fun month(key: String) = "dm:month:$key"
    fun link(i: Int) = "dm:link:$i"
}

/**
 * #2032 THE Data Usage page, one implementation with three entry points: Configs > Watchtower - Obsv > X-Ray Device > Data
 * usage (a child page, the way Battery is), Notify > Boards > Data (drawn inline, [scroll] false) and the Data badge's
 * button (the [DataUsageDialog] host). It is what the dialog drew before (live periods, stored months, the per-network
 * summary with its mobile-share bar, By SIM, By app with the day-by-day drill-down, every note), plus the top filters of
 * [DataUsageFilters] (Source, Apps, Range, Months, all combinable), [links] to the related pages (Cloud Dialer > Configs >
 * Usage) and an [estimations] slot the host fills.
 */
object DataUsagePage {

    /** The page's own palette (the dm_* colour resources), as the dialog has always drawn it. */
    @Composable
    fun palette(): KitPalette = KitPalette(
        surface = colorResource(R.color.dm_card),
        surfaceSelected = colorResource(R.color.dm_active),
        textPrimary = colorResource(R.color.dm_text),
        textSecondary = colorResource(R.color.dm_text_dim),
        accent = colorResource(R.color.dm_accent),
        hairline = colorResource(R.color.dm_idle),
        tileInk = colorResource(R.color.dm_text),
    )

    /** A related page the host can open from here. */
    data class Link(val label: String, val open: () -> Unit)

    /** #2032 Cloud Dialer: its package in the fleet and the Configs page its usage view is (route `usage`, the SIM allowance
     *  page is `sim`). The Dialer's launcher activity forwards [DIALER_PAGE_EXTRA] to its Configs. */
    const val DIALER_PKG = "com.diegonmarcos.comms.dialer"
    const val DIALER_PAGE_EXTRA = "dialer_configs_page"

    /** The Dialer page [page] as an intent, or null when Cloud Dialer is not installed (the link is then not drawn). */
    fun dialerIntent(ctx: android.content.Context, page: String): android.content.Intent? =
        runCatching { ctx.packageManager.getLaunchIntentForPackage(DIALER_PKG) }.getOrNull()
            ?.putExtra(DIALER_PAGE_EXTRA, page)
            ?.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)

    /** The related pages every host draws: Cloud Dialer > Configs > Usage (per-SIM usage against the allowance) and > SIM. */
    fun defaultLinks(ctx: android.content.Context): List<Link> = listOfNotNull(
        dialerIntent(ctx, "usage")?.let { i -> Link("Cloud Dialer: SIM usage") { runCatching { ctx.startActivity(i) } } },
        dialerIntent(ctx, "sim")?.let { i -> Link("Cloud Dialer: SIM allowance") { runCatching { ctx.startActivity(i) } } },
    )

    private class UiState {
        var filters by mutableStateOf(DataUsageFilters.State())
        var expandedUid by mutableStateOf<Int?>(null)
        var revision by mutableIntStateOf(0)
    }

    /**
     * [openPerms] opens the host's Permissions page on the given catalogue ids; [onClose] draws the ✕ (dialog host only);
     * [scroll] false when the host already scrolls (the Notify board); [revision] bumps re-read every provider (onResume).
     */
    @Composable
    fun Page(
        openPerms: (List<String>) -> Unit,
        onClose: (() -> Unit)? = null,
        scroll: Boolean = true,
        revision: Int = 0,
        links: List<Link> = emptyList(),
        estimations: (@Composable (DataUsageFilters.State) -> Unit)? = null,
    ) {
        CloudKitTheme(palette()) {
            val ui = remember { UiState() }
            Body(ui, openPerms, onClose, scroll, revision, links, estimations)
        }
    }

    @Composable
    private fun Body(
        ui: UiState, openPerms: (List<String>) -> Unit, onClose: (() -> Unit)?, scroll: Boolean, revisionIn: Int,
        links: List<Link>, estimations: (@Composable (DataUsageFilters.State) -> Unit)?,
    ) {
        val ctx = LocalContext.current
        val rev = ui.revision + revisionIn
        val f = ui.filters
        Column(
            Modifier.fillMaxWidth().background(colorResource(R.color.dm_bg))
                .then(if (scroll) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                .padding(start = 16.dp, end = 16.dp, top = if (onClose != null) 24.dp else 8.dp, bottom = 48.dp)
                .testTag(DataUsageTags.PAGE)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Data Usage", color = LocalKitPalette.current.textPrimary, fontSize = 22.sp,
                    fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                if (onClose != null) Text("✕", color = LocalKitPalette.current.textSecondary, fontSize = 20.sp,
                    modifier = Modifier.clickable { onClose() }
                        .padding(start = 12.dp, top = 4.dp, end = 4.dp, bottom = 4.dp))
            }

            if (links.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(top = 8.dp).horizontalScroll(rememberScrollState()).testTag(DataUsageTags.LINKS)) {
                links.forEachIndexed { i, l -> Pill(l.label + " ›", modifier = Modifier.padding(end = 6.dp).testTag(DataUsageTags.link(i))) { l.open() } }
            }

            // Usage access is the ONE hard gate; the host's Permissions page grants it (#1274).
            if (!DataUsageProvider.hasUsageAccess(ctx)) {
                Card("Permissions needed: Usage access", DataUsageTags.PERMS) {
                    Small("Per-app data usage is read from NetworkStatsManager, which needs the Usage Access special grant. It's the same grant the battery per-app estimate and the Phone smart folders use — granting it once unlocks all of them.")
                    Pill(com.diegonmarcos.superapp.perms.PermsBanner.BUTTON) { openPerms(listOf("usage_access")) }
                    Pill("Recheck") { ui.revision++ }
                }
                return@Column
            }

            // ── #2032 Source: All | Wi-Fi | one chip per real subscription (physical and embedded) ──
            val subs = remember(rev) { runCatching { DataUsageProvider.subscriptionInfos(ctx) }.getOrDefault(emptyList()) }
            Small("Source")
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                Pill("All", active = f.allSources, modifier = Modifier.padding(end = 6.dp).testTag(DataUsageTags.source("all"))) {
                    ui.filters = DataUsageFilters.toggle(f, null); ui.expandedUid = null
                }
                Pill("Wi-Fi", active = DataUsageFilters.WIFI in f.sources, modifier = Modifier.padding(end = 6.dp).testTag(DataUsageTags.source(DataUsageFilters.WIFI))) {
                    ui.filters = DataUsageFilters.toggle(f, DataUsageFilters.WIFI); ui.expandedUid = null
                }
                var esim = 0
                subs.forEach { s ->
                    if (s.embedded) esim++
                    val id = DataUsageFilters.sub(s.subId)
                    Pill(DataUsageFilters.subLabel(s.slot, s.embedded, esim, s.carrier), active = id in f.sources,
                        modifier = Modifier.padding(end = 6.dp).testTag(DataUsageTags.source(id))) {
                        ui.filters = DataUsageFilters.toggle(f, id); ui.expandedUid = null
                    }
                }
            }
            if (!DataUsageProvider.hasPhoneState(ctx))
                Small("SIM / eSIM chips need the Phone permission (READ_PHONE_STATE) to list your subscriptions; Wi-Fi and the aggregate mobile figure work without it.")

            // ── Apps: All | Cloudy (fleet apps) | Phone (other apps) ──
            Small("Apps")
            Row(Modifier.fillMaxWidth()) {
                DataUsageFilters.Apps.values().forEach { a ->
                    Pill(a.label, active = f.apps == a, modifier = Modifier.weight(1f).padding(end = 6.dp).testTag(DataUsageTags.apps(a.name))) {
                        ui.filters = f.copy(apps = a); ui.expandedUid = null
                    }
                }
            }

            // ── Range (live windows) ──
            Small("Range")
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 2.dp)) {
                DataUsageFilters.Range.values().forEach { r ->
                    Pill(r.label, active = f.month == null && f.range == r, modifier = Modifier.padding(end = 6.dp).testTag(DataUsageTags.range(r.name))) {
                        ui.filters = f.copy(range = r, month = null); ui.expandedUid = null
                    }
                }
            }

            // ── Months: the stored-month picker — the history the OS no longer has ──
            val stored = remember(rev) { runCatching { DataUsageHistoryStore.months(ctx) }.getOrDefault(emptyList()) }
            if (stored.isNotEmpty()) {
                Small("Stored months — kept beyond the OS's ~90-day retention")
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    stored.forEach { m ->
                        Pill(DataUsageHistoryStore.monthLabel(m.month),
                            active = f.month == m.month, modifier = Modifier.padding(end = 6.dp).testTag(DataUsageTags.month(m.month))) {
                            ui.filters = f.copy(month = m.month); ui.expandedUid = null
                        }
                    }
                }
            }

            val month = f.month
            if (month != null) StoredMonth(ui, month, rev) else Live(ui, rev, subs, openPerms)
            estimations?.invoke(f)
        }
    }

    // ── stored month ──────────────────────────────────────────────────
    @Composable
    private fun StoredMonth(ui: UiState, month: String, rev: Int) {
        val ctx = LocalContext.current
        val f = ui.filters
        val row = remember(month, rev) {
            runCatching { DataUsageHistoryStore.months(ctx) }.getOrDefault(emptyList())
                .firstOrNull { it.month == month }
        }
        val label = DataUsageHistoryStore.monthLabel(month)

        Card("$label  ·  stored", DataUsageTags.STORED) {
            if (row == null) { Small("No stored row."); return@Card }
            val t = DataUsageFilters.view(row.totals, f)
            Big(DataUsageProvider.fmtBytes(t.total), if (f.allSources) "whole device, mobile + Wi-Fi" else "selected sources")
            Line("Mobile", DataUsageProvider.fmtBytes(t.mobile))
            Split(t.mobileRx, t.mobileTx)
            Line("Wi-Fi", DataUsageProvider.fmtBytes(t.wifi))
            Split(t.wifiRx, t.wifiTx)
            if (t.total > 0) Bar(t.mobile, t.total, colorResource(R.color.dm_bar_mobile))
            Small("Month totals are exact and kept permanently — the OS itself may no longer hold this month.")
        }

        val subs = remember(month, rev) {
            runCatching { DataUsageHistoryStore.subsOf(ctx, month) }.getOrDefault(emptyList())
        }
        if (subs.isNotEmpty() && f.mobile) {
            Card("By SIM  ·  $label", DataUsageTags.STORED_SIM) {
                val peak = subs.maxOf { it.total }.coerceAtLeast(1L)
                subs.forEach { s ->
                    Line("${s.label}  (slot ${s.slot + 1})", DataUsageProvider.fmtBytes(s.total))
                    Split(s.rx, s.tx)
                    Bar(s.total, peak, colorResource(R.color.dm_bar_sim))
                }
                Small("Carrier and slot are recorded at the time of the month, so history stays readable across SIM swaps.")
            }
        }

        val apps = remember(month, rev, f.apps) {
            runCatching { DataUsageHistoryStore.appsOf(ctx, month) }.getOrDefault(emptyList())
                .filter { DataUsageFilters.appIncluded(it.pkg, f.apps) }
        }
        Card("By app  ·  top ${DataUsageHistoryStore.TOP_APPS} of $label", DataUsageTags.STORED_APPS) {
            if (apps.isEmpty()) {
                Small("No stored per-app rows for this month — they're kept for the most recent ${DataUsageHistoryStore.MAX_APP_MONTHS} months only.")
                return@Card
            }
            val peak = apps.first().bytes.coerceAtLeast(1L)
            apps.forEach { a ->
                StoredAppRow(a.pkg, a.bytes)
                Bar(a.bytes, peak, colorResource(R.color.dm_bar_app))
            }
            Small("Only the top ${DataUsageHistoryStore.TOP_APPS} apps are stored per month; the month total above stays exact regardless.")
            if (!f.allSources) Small("Stored months keep one figure per app (mobile + Wi-Fi together), so the Source filter does not split this list.")
        }
    }

    // ── live window ───────────────────────────────────────────────────
    @Composable
    private fun Live(ui: UiState, rev: Int, subsInfo: List<DataUsageProvider.Sub>, openPerms: (List<String>) -> Unit) {
        val ctx = LocalContext.current
        val f = ui.filters
        val range = f.range
        val now = remember(range, rev) { System.currentTimeMillis() }
        val start = remember(range, now) { DataUsageFilters.windowStart(range, now) }
        val device = remember(range, rev) {
            runCatching { DataUsageProvider.deviceTotals(ctx, start, now) }
                .getOrDefault(DataUsageProvider.Totals())
        }
        val allApps = remember(range, rev) {
            runCatching { DataUsageProvider.perApp(ctx, start, now) }.getOrDefault(emptyList())
        }
        val apps = DataUsageFilters.apps(allApps, f)

        // 1) Summary — the per-network-type axis.
        Card("${range.label}  ·  since ${fmtStamp(start)}", DataUsageTags.SUMMARY) {
            val d = DataUsageFilters.view(device, f)
            Big(DataUsageProvider.fmtBytes(d.total), if (f.allSources) "whole device, mobile + Wi-Fi" else "selected sources")
            Line("Mobile", DataUsageProvider.fmtBytes(d.mobile))
            Split(d.mobileRx, d.mobileTx)
            Line("Wi-Fi", DataUsageProvider.fmtBytes(d.wifi))
            Split(d.wifiRx, d.wifiTx)
            if (d.total > 0) {
                Bar(d.mobile, d.total, colorResource(R.color.dm_bar_mobile))
                Small("orange bar = mobile share of the period")
            }
            Small("Device totals come from querySummaryForDevice, so they include traffic no app owns (tethering, kernel sockets) and read slightly higher than the per-app sum below.")
        }

        // 2) Per-SIM breakdown.
        if (f.mobile) SimCard(f, start, now, rev, openPerms)

        // 3) Per-app ranked list with drill-down.
        Card("By app  ·  ${apps.size} apps with traffic", DataUsageTags.BY_APP) {
            if (apps.isEmpty()) {
                Small("No per-app traffic recorded in this window.")
                return@Card
            }
            val peak = DataUsageFilters.bytes(apps.first().totals, f).coerceAtLeast(1L)
            apps.forEach { a ->
                AppRow(a, DataUsageFilters.bytes(a.totals, f)) { ui.expandedUid = if (ui.expandedUid == a.uid) null else a.uid }
                Bar(DataUsageFilters.bytes(a.totals, f), peak, colorResource(R.color.dm_bar_app))
                if (ui.expandedUid == a.uid) DrillDown(a, start, now)
            }
            Small("Tap an app for its day-by-day breakdown. Apps sharing a Linux uid are reported by the kernel as one bucket and can't be split apart.")
            if (DataUsageFilters.perAppSimNote(f, subsInfo.map { it.subId }))
                Small("Android reports app traffic per network type, not per SIM: with some SIMs selected, each app shows its whole mobile traffic.")
        }
    }

    /** Per-subscription card, with a Permissions banner when READ_PHONE_STATE
     *  is missing. Degrades to the aggregate mobile figure, never hides. */
    @Composable
    private fun SimCard(f: DataUsageFilters.State, start: Long, end: Long, rev: Int, openPerms: (List<String>) -> Unit) {
        val ctx = LocalContext.current
        Card("By SIM", DataUsageTags.BY_SIM) {
            if (!DataUsageProvider.hasPhoneState(ctx)) {
                Small("Permissions needed: Phone. Splitting mobile data per SIM / eSIM needs it (READ_PHONE_STATE) to list your active subscriptions. Without it only the aggregate mobile total above is available.")
                Pill(com.diegonmarcos.superapp.perms.PermsBanner.BUTTON) { openPerms(listOf("phone_state")) }
                return@Card
            }
            val all = remember(start, rev) {
                runCatching { DataUsageProvider.mobilePerSubscription(ctx, start, end) }
                    .getOrDefault(emptyList())
            }
            val subs = all.filter { f.hasSub(it.subId) }
            if (subs.isEmpty()) {
                Small(if (all.isEmpty()) "No active mobile subscription — Wi-Fi only, or no SIM present." else "No SIM selected in Source.")
                return@Card
            }
            // Chips only earn their space once there's more than one SIM.
            if (subs.size > 1) {
                Row(Modifier.fillMaxWidth()) {
                    subs.forEach { s ->
                        Pill("${simName(s)} · ${DataUsageProvider.fmtBytes(s.totals.mobile)}",
                            active = true, modifier = Modifier.weight(1f).padding(end = 6.dp)) { }
                    }
                }
            }
            val peak = subs.maxOf { it.totals.mobile }.coerceAtLeast(1L)
            subs.forEach { s ->
                Line("${simName(s)}  (slot ${s.slot + 1})", DataUsageProvider.fmtBytes(s.totals.mobile))
                Split(s.totals.mobileRx, s.totals.mobileTx)
                Bar(s.totals.mobile, peak, colorResource(R.color.dm_bar_sim))
            }
            if (subs.any { !it.exact }) {
                Small("⚠ Android 10+ restricts the subscriber id (IMSI) to privileged apps, so an exact per-SIM split isn't possible here — each subscription shows the COMBINED mobile total, not its own share. The monthly ledger stores that same honest figure rather than inventing a division.")
            } else {
                Small("Per-subscription totals, folded into the monthly ledger labelled by carrier + slot so they survive SIM swaps.")
            }
        }
    }

    private fun simName(s: DataUsageProvider.SubUsage): String =
        s.carrier.ifBlank { "SIM ${s.slot + 1}" }

    /** Expanded per-app daily breakdown for the selected live window. */
    @Composable
    private fun DrillDown(a: DataUsageProvider.AppUsage, start: Long, end: Long) {
        val ctx = LocalContext.current
        Column(Modifier.padding(start = 10.dp, top = 6.dp, bottom = 10.dp)) {
            Line("Mobile", DataUsageProvider.fmtBytes(a.totals.mobile))
            Split(a.totals.mobileRx, a.totals.mobileTx)
            Line("Wi-Fi", DataUsageProvider.fmtBytes(a.totals.wifi))
            Split(a.totals.wifiRx, a.totals.wifiTx)
            Small("Daily —")
            val daily = remember(a.uid, start) {
                runCatching { DataUsageProvider.dailyForUid(ctx, a.uid, start, end) }
                    .getOrDefault(emptyList())
            }
            val peak = daily.maxOfOrNull { it.totals.total }?.coerceAtLeast(1L) ?: 1L
            if (daily.isEmpty()) {
                Small("No daily buckets in this window.")
            } else {
                daily.forEach { d ->
                    Line(fmtDay(d.startMs), DataUsageProvider.fmtBytes(d.totals.total))
                    Bar(d.totals.total, peak, colorResource(R.color.dm_bar_day))
                }
            }
            Small(a.pkg)
        }
    }

    // ── tiny composable helpers (same idiom as EnergyUsageDialog) ───────
    @Composable
    fun Card(title: String, tag: String = "", body: @Composable () -> Unit) {
        val p = LocalKitPalette.current
        Text(title, color = p.accent, fontSize = 13.sp, fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(top = 18.dp, bottom = 6.dp))
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(p.surface).padding(12.dp)
            .then(if (tag.isNotEmpty()) Modifier.testTag(tag) else Modifier)) {
            body()
        }
    }

    @Composable
    private fun Big(value: String, sub: String) {
        val p = LocalKitPalette.current
        Text(value, color = p.textPrimary, fontSize = 26.sp, fontWeight = FontWeight.Medium)
        Text(sub, color = p.textPrimary.copy(alpha = 0.6f), fontSize = 12.sp,
            modifier = Modifier.padding(bottom = 6.dp))
    }

    @Composable
    fun Line(k: String, v: String, valueColor: Color? = null) {
        val p = LocalKitPalette.current
        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
            Text(k, color = p.textSecondary, fontSize = 13.sp, modifier = Modifier.weight(1f))
            Text(v, color = valueColor ?: p.textPrimary, fontSize = 13.sp, fontFamily = FontFamily.Monospace,
                textAlign = TextAlign.End)
        }
    }

    /** "↓ 12.4 MB   ↑ 900 KB" sub-line under a transport row. */
    @Composable
    private fun Split(rx: Long, tx: Long) {
        Text("↓ ${DataUsageProvider.fmtBytes(rx)}    ↑ ${DataUsageProvider.fmtBytes(tx)}",
            color = LocalKitPalette.current.textPrimary.copy(alpha = 0.53f), fontSize = 11.sp,
            fontFamily = FontFamily.Monospace, textAlign = TextAlign.End,
            modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp))
    }

    @Composable
    private fun AppRow(a: DataUsageProvider.AppUsage, bytes: Long, onClick: () -> Unit) {
        val p = LocalKitPalette.current
        Row(Modifier.fillMaxWidth().clickable { onClick() }.padding(vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically) {
            AppIcon(a.pkg)
            Text(a.label, color = p.textPrimary, fontSize = 14.sp, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Text(DataUsageProvider.fmtBytes(bytes), color = colorResource(R.color.dm_value),
                fontSize = 13.sp, fontFamily = FontFamily.Monospace)
        }
    }

    /** Row for a stored month — only pkg + bytes were kept, and the app may
     *  since have been uninstalled, so the label falls back to the package. */
    @Composable
    private fun StoredAppRow(pkg: String, bytes: Long) {
        val ctx = LocalContext.current
        val label = remember(pkg) {
            runCatching {
                ctx.packageManager.getApplicationLabel(
                    ctx.packageManager.getApplicationInfo(pkg, 0)).toString()
            }.getOrDefault(pkg)
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            AppIcon(pkg)
            Text(label, color = LocalKitPalette.current.textPrimary, fontSize = 14.sp, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Text(DataUsageProvider.fmtBytes(bytes), color = colorResource(R.color.dm_value),
                fontSize = 13.sp, fontFamily = FontFamily.Monospace)
        }
    }

    @Composable
    private fun AppIcon(pkg: String) {
        val ctx = LocalContext.current
        val bmp = remember(pkg) {
            runCatching { ctx.packageManager.getApplicationIcon(pkg).toBitmap(64, 64).asImageBitmap() }.getOrNull()
        }
        Box(Modifier.padding(end = 10.dp).size(28.dp)) {
            if (bmp != null) Image(bmp, contentDescription = null, modifier = Modifier.size(28.dp))
        }
    }

    /** Proportional horizontal bar — no drawing code and no charting dependency. */
    @Composable
    fun Bar(value: Long, peak: Long, color: Color) {
        val frac = (value.coerceIn(0L, peak).toFloat() / peak.coerceAtLeast(1L).toFloat()).coerceIn(0f, 1f)
        Box(Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 4.dp).height(4.dp)) {
            if (frac > 0f) Box(Modifier.fillMaxWidth(frac).height(4.dp).background(color))
        }
    }

    @Composable
    fun Pill(label: String, active: Boolean = false, modifier: Modifier = Modifier, onClick: () -> Unit) {
        val p = LocalKitPalette.current
        Text(label, color = p.textPrimary, fontSize = 12.sp, textAlign = TextAlign.Center,
            modifier = modifier.clip(RoundedCornerShape(20.dp))
                .background(if (active) p.surfaceSelected else p.hairline)
                .clickable { onClick() }
                .padding(horizontal = 10.dp, vertical = 8.dp))
    }

    @Composable
    fun Small(t: String) {
        Text(t, color = LocalKitPalette.current.textPrimary.copy(alpha = 0.47f), fontSize = 11.sp,
            modifier = Modifier.padding(top = 2.dp, bottom = 4.dp))
    }

    private fun fmtStamp(ts: Long): String =
        SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()).format(Date(ts))

    private fun fmtDay(ts: Long): String =
        SimpleDateFormat("EEE MMM d", Locale.getDefault()).format(Date(ts))
}
