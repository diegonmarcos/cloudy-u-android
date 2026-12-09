package com.diegonmarcos.superapp.launcher

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.diegonmarcos.superapp.R
import com.diegonmarcos.superapp.notificationcenter.BackgroundSection
import com.diegonmarcos.superapp.ui.Haptics
import kotlinx.coroutines.delay
import java.text.DateFormat
import java.util.Date

/** #2055 test tags of Notify > Cards > Background. */
object BackgroundTags {
    const val PANEL = "bg:panel"
    const val SUMMARY = "bg:summary"
    const val LISTENER_OFF = "bg:listener-off"
    fun row(pkg: String) = "bg:row:$pkg"
    fun state(pkg: String) = "bg:state:$pkg"
    fun card(pkg: String, i: Int) = "bg:card:$pkg:$i"
    fun action(pkg: String, label: String) = "bg:action:$pkg:$label"
    fun open(pkg: String) = "bg:open:$pkg"
    fun settings(pkg: String) = "bg:settings:$pkg"
    /** #2060 the card's app row, its fold control and its "+N" (folded) */
    fun header(pkg: String) = "bg:header:$pkg"
    fun toggle(pkg: String) = "bg:toggle:$pkg"
    fun more(pkg: String) = "bg:more:$pkg"
    /** #2060 where a row's fold is remembered (BadgeCollapse's store, apart from the badge ids) */
    fun foldKey(pkg: String) = "bg:$pkg"
}

/**
 * #2055 kind=background_apps: one row per fleet app with background cards ([BackgroundSection]). Re-read every 2 s while
 * shown (the shade moves on its own: a sync starts, a VPN stops), and on every change the notification listener records.
 */
@Composable
internal fun BackgroundAppsBody(refreshMs: Long = 2_000L) {
    val ctx = LocalContext.current
    var snap by remember { mutableStateOf(runCatching { BackgroundSection.snapshot(ctx) }.getOrNull()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(refreshMs)
            snap = runCatching { BackgroundSection.snapshot(ctx) }.getOrNull() ?: snap
        }
    }
    BackgroundAppsList(snap ?: BackgroundSection.Snapshot(emptyList(), false))
}

@Composable
internal fun BackgroundAppsList(s: BackgroundSection.Snapshot) {
    val ctx = LocalContext.current
    Column(Modifier.fillMaxWidth().testTag(BackgroundTags.PANEL), verticalArrangement = Arrangement.spacedBy(NotifCard.gap)) {
        val running = s.rows.count { it.state == BackgroundSection.State.RUNNING }
        Text(stringResource(R.string.bg_summary, s.rows.size, running, s.rows.sumOf { it.liveCount }),
            color = NotifCard.meta, fontSize = NotifCard.metaSp, modifier = Modifier.padding(horizontal = 8.dp).testTag(BackgroundTags.SUMMARY))
        if (!s.listenerConnected) {
            ShadeCardBox(ShadeCard.BACKGROUND, modifier = Modifier.padding(NotifCard.pad).testTag(BackgroundTags.LISTENER_OFF)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.bg_listener_off), color = NotifCard.body, fontSize = NotifCard.bodySp, modifier = Modifier.weight(1f))
                BgPill(stringResource(R.string.bg_listener_grant), "bg:listener-grant") {
                    // #2056 (perms guard P7) the notification access is granted in Configs > Perms only: the pill opens it at that row
                    runCatching { com.diegonmarcos.superapp.perms.PermsLink.open(ctx, "notifications", listOf("notification_listener")) }
                }
            }
            }
        }
        if (s.rows.isEmpty()) Text(stringResource(R.string.bg_none), color = NotifCard.body, fontSize = NotifCard.bodySp, modifier = Modifier.padding(8.dp))
        s.rows.forEach { BackgroundRow(it) }
    }
}

/**
 * #2060 one fleet app as ONE notification-centre card (ShadeCard.kt), exactly as Persistents and All draw theirs: the app's
 * glyph, its name, the newest card's time, its state, the fold control; then its package (and the not-declared marker) and
 * one entry per card (title, text, lines, what it is, its own buttons), then Open / Notifications. Opened by default (every
 * card shows, as before); folded it shows the newest card and "+N", as the shade folds a group. The fold is remembered.
 */
@Composable
private fun BackgroundRow(r: BackgroundSection.Row) {
    val ctx = LocalContext.current
    val hostView = LocalView.current
    var collapsed by remember(r.pkg) { mutableStateOf(BadgeCollapse.isCollapsed(ctx, BackgroundTags.foldKey(r.pkg))) }
    val flip: () -> Unit = { Haptics.tap(hostView); collapsed = !collapsed; BadgeCollapse.set(ctx, BackgroundTags.foldKey(r.pkg), collapsed) }
    val tint = appTint(r.pkg, r.label)
    val newest = r.cards.mapNotNull { it.live?.at }.filter { it > 0 }.maxOrNull()
    val (stateText, stateTint) = when (r.state) {
        BackgroundSection.State.RUNNING -> stringResource(R.string.bg_state_running, r.liveCount) to Color(0xFF66BB6A)
        BackgroundSection.State.IDLE -> stringResource(R.string.bg_state_idle) to NotifCard.meta
        BackgroundSection.State.NOT_INSTALLED -> stringResource(R.string.bg_state_not_installed) to Color(0xFFE57373)
    }
    val stacked = r.cards.size > 1
    ShadeCardBox(ShadeCard.BACKGROUND,
        modifier = Modifier.semantics(mergeDescendants = true) {}.padding(bottom = 12.dp).testTag(BackgroundTags.row(r.pkg))) {
        ShadeCardHeader(
            glyph = { AppGlyph(r.pkg, r.label, tint) },
            appName = r.label,
            time = newest?.let { AggregatorModel.shortAgo(System.currentTimeMillis() - it) },
            modifier = Modifier.testTag(BackgroundTags.header(r.pkg)),
        ) {
            Text(stateText, color = stateTint, fontSize = NotifCard.metaSp, maxLines = 1, modifier = Modifier.testTag(BackgroundTags.state(r.pkg)))
            if (stacked && collapsed) Text(AggregatorModel.countPill(r.cards.size - 1), color = NotifCard.title, fontSize = 12.sp,
                fontWeight = FontWeight.Medium, fontFamily = NotifCard.font,
                modifier = Modifier.padding(start = 6.dp).clip(NotifCard.pillShape).background(NotifCard.pill)
                    .padding(horizontal = 8.dp, vertical = 2.dp).testTag(BackgroundTags.more(r.pkg)))
            ShadeCardChevron(expanded = !collapsed, tag = BackgroundTags.toggle(r.pkg), onClick = flip)
        }
        Text(r.pkg + if (r.declared) "" else "  ·  " + stringResource(R.string.bg_not_declared),
            color = if (r.declared) NotifCard.meta else Color(0xFFFFB74D), fontSize = NotifCard.metaSp,
            modifier = Modifier.padding(horizontal = NotifCard.pad))
        // folded: the newest card only (the live one posted last, else the first), as the shade folds a group
        val shownIdx = if (collapsed && stacked) listOf(r.cards.indices.maxByOrNull { r.cards[it].live?.at ?: -1L } ?: 0) else r.cards.indices.toList()
        shownIdx.forEachIndexed { n, i ->
            if (n > 0) Box(Modifier.padding(top = 8.dp)) { ShadeCardDivider() }
            BackgroundCardLine(r.pkg, i, r.cards[i])
        }
        if (r.state != BackgroundSection.State.NOT_INSTALLED) ShadeCardActions(listOf(
            ShadeAction(stringResource(R.string.bg_open), BackgroundTags.open(r.pkg)) {
                runCatching { ctx.packageManager.getLaunchIntentForPackage(r.pkg)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)?.let(ctx::startActivity) }
            },
            ShadeAction(stringResource(R.string.bg_notifications), BackgroundTags.settings(r.pkg)) {
                runCatching {
                    ctx.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, r.pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            },
        ))
    }
}

/** #2060 one card of a Background app, as one entry of the shared notification-centre card ([ShadeCardEntry]). */
@Composable
private fun BackgroundCardLine(pkg: String, i: Int, c: BackgroundSection.RowCard) {
    Column(Modifier.fillMaxWidth().padding(top = 4.dp).semantics(mergeDescendants = true) {}.testTag(BackgroundTags.card(pkg, i))) {
        val l = c.live
        val d = c.decl
        if (l != null) {
            val flags = listOfNotNull(
                if (l.foreground) stringResource(R.string.bg_flag_foreground) else null,
                if (l.ongoing) stringResource(R.string.bg_flag_ongoing) else null,
                if (l.hub) stringResource(R.string.bg_flag_hub) else null,
                if (l.at > 0) stringResource(R.string.bg_posted_at, DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(l.at))) else null,
            )
            val meta = stringResource(R.string.bg_card_meta, d?.label ?: stringResource(R.string.bg_card_undeclared), l.channel) +
                (if (flags.isEmpty()) "" else "  ·  " + flags.joinToString("  ·  "))
            ShadeCardEntry(
                title = l.title.ifBlank { d?.label ?: l.channel },
                text = l.text,
                lines = l.lines,
                meta = listOfNotNull(meta, d?.what?.takeIf { it.isNotBlank() }),
            )
            ShadeCardActions(l.actions.map { a -> ShadeAction(a.label, BackgroundTags.action(pkg, a.label)) { runCatching { a.intent?.send() } } })
        } else if (d != null) {
            ShadeCardEntry(
                title = d.label,
                meta = listOfNotNull(
                    stringResource(R.string.bg_card_not_posted, d.channel),
                    d.what.takeIf { it.isNotBlank() },
                    if (d.controls.isNotEmpty()) stringResource(R.string.bg_controls_declared, d.controls.joinToString(", ")) else null,
                ),
            )
        }
    }
}

@Composable
private fun BgPill(label: String, tag: String, onClick: () -> Unit) {
    Text(label, color = NotifCard.title, fontSize = NotifCard.actionSp,
        modifier = Modifier.clip(NotifCard.actionShape).background(NotifCard.pill).clickable(onClick = onClick)
            .height(NotifCard.actionHeight).padding(horizontal = 14.dp, vertical = 8.dp).testTag(tag))
}
