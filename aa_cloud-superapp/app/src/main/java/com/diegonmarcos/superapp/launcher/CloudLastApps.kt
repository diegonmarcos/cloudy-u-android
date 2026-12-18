package com.diegonmarcos.superapp.launcher

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.diegonmarcos.superapp.apps.PhonePageFleet
import com.diegonmarcos.superapp.apps.RunningApps
import com.diegonmarcos.superapp.uikit.LocalKitPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * #2173 Cloud > Apps > Last Apps: the 28 apps the phone's own usage history (UsageStatsManager, via [RunningApps]) shows opened most
 * recently, newest first. Fleet apps are marked Cloud, every other installed app Phone; each row shows the last-opened time and a tap
 * opens the app. The rows sit on the page between the declared Quickmarks groups (the last is Projects) and Actions ([order]).
 * Pure parts ([rows], [stamp], [order]) are unit tested; only [CloudLastAppsRows] touches the device.
 */
internal object CloudLastApps {
    const val TITLE = "Last Apps"
    const val ACTIONS = "Actions"
    const val CAP = 28

    enum class Kind(val label: String) { CLOUD("Cloud"), PHONE("Phone") }
    data class Row(val pkg: String, val label: String, val kind: Kind, val openedAt: Long)

    fun rowTag(pkg: String) = "cloudlastapps:row:$pkg"
    const val TAG_EMPTY = "cloudlastapps:empty"

    /** The page's row titles, top to bottom: the declared groups, then Last Apps, then Actions. */
    fun order(groupTitles: List<String>): List<String> = groupTitles + TITLE + ACTIONS

    /** [opened] (package, time) newest first, one row per package, at most [cap]. [label] null = not installed here: no row (it cannot be opened). */
    fun rows(opened: List<Pair<String, Long>>, fleet: Set<String>, label: (String) -> String?, cap: Int = CAP): List<Row> =
        opened.groupBy({ it.first }, { it.second }).map { (pkg, ts) -> pkg to ts.max() }
            .sortedByDescending { it.second }
            .mapNotNull { (pkg, ts) -> label(pkg)?.let { Row(pkg, it, if (PhonePageFleet.isFleet(pkg, fleet)) Kind.CLOUD else Kind.PHONE, ts) } }
            .take(cap)

    /** "Dec 18, 14:32 · 5 min ago". */
    fun stamp(ts: Long, now: Long, zone: java.util.TimeZone = java.util.TimeZone.getDefault()): String {
        val abs = SimpleDateFormat("MMM d, HH:mm", Locale.US).also { it.timeZone = zone }.format(Date(ts))
        val min = ((now - ts).coerceAtLeast(0L)) / 60_000L
        val rel = when { min < 1 -> "just now"; min < 60 -> "$min min ago"; min < 1440 -> "${min / 60} h ago"; else -> "${min / 1440} d ago" }
        return "$abs \u00b7 $rel"
    }

    fun label(ctx: Context, pkg: String): String? = runCatching {
        ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(pkg, 0)).toString()
    }.getOrNull()

    fun open(ctx: Context, pkg: String) {
        if (!SelfTile.open(ctx, pkg)) runCatching { ctx.packageManager.getLaunchIntentForPackage(pkg)?.let { ctx.startActivity(it) } }
    }
}

/** The Last Apps rows of Cloud > Apps. Reads the real usage history; with no usage access the page says so instead of listing a guess. */
@Composable
internal fun CloudLastAppsRows() {
    val ctx = LocalContext.current
    val p = LocalKitPalette.current
    val rows by produceState<List<CloudLastApps.Row>?>(null) {
        value = withContext(Dispatchers.IO) {
            CloudLastApps.rows(RunningApps.loadLastOpenedAt(ctx), PhonePageFleet.forContext(ctx)) { CloudLastApps.label(ctx, it) }
        }
    }
    val list = rows ?: return
    val now = System.currentTimeMillis()
    Column(Modifier.fillMaxWidth()) {
        if (list.isEmpty()) Text("No opened apps in the phone's usage history (grant Usage access to list them)", color = p.textSecondary,
            style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(start = 4.dp, end = 4.dp, bottom = 8.dp).testTag(CloudLastApps.TAG_EMPTY))
        for (r in list) Row(Modifier.fillMaxWidth().clickable { CloudLastApps.open(ctx, r.pkg) }.padding(horizontal = 4.dp, vertical = 6.dp).testTag(CloudLastApps.rowTag(r.pkg))) {
            Column(Modifier.weight(1f)) {
                Text(r.label, color = p.textPrimary, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(CloudLastApps.stamp(r.openedAt, now), color = p.textSecondary, style = MaterialTheme.typography.labelSmall)
            }
            Text(r.kind.label, color = p.textSecondary, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(start = 8.dp))
        }
    }
}
