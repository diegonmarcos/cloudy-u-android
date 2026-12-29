package com.diegonmarcos.superapp.launcher

import android.content.Context
import com.diegonmarcos.superapp.apps.PhoneAppsFragment
import com.diegonmarcos.superapp.apps.PhonePageFleet
import com.diegonmarcos.superapp.apps.RunningApps
import com.diegonmarcos.superapp.apps.SuitePhoneAppsFragment
import com.diegonmarcos.superapp.apps.lastAppTiles
import com.diegonmarcos.superapp.apps.resolveInstalled
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * #2173 Cloud > Apps > Last Apps is Phone > Apps > Last Apps: the SAME data function ([RunningApps.loadLastOpened], the usage
 * history's most recently opened apps, newest first) and the SAME component (usageSection: one sideways-scrolling line of AppTile
 * icon tiles, drawn by SuitePhoneAppsFragment). The only differences: the fleet (Cloud) apps are included, and the cap is [CAP] (28).
 * Each tile is marked Cloud (fleet app) or Phone and shows its last-opened time ([caption]).
 * Only apps with a launcher activity get a tile (the launcher snapshot Phone > Apps draws), so no system package appears.
 * The page rows sit between the declared Quickmarks groups (the last is Projects) and Actions ([order]).
 */
internal object CloudLastApps {
    const val TITLE = "Last Apps"
    const val ACTIONS = "Actions"
    const val CAP = 28
    const val KEY = "g:lastapps"

    enum class Kind(val label: String) { CLOUD("Cloud"), PHONE("Phone") }

    /** The lines under a tile: kind, "Dec 18, 14:32", "5 min ago". No time known = the kind alone. */
    fun caption(pkg: String, openedAt: Long?, fleet: Set<String>, now: Long, zone: java.util.TimeZone = java.util.TimeZone.getDefault()): List<String> {
        val kind = if (PhonePageFleet.isFleet(pkg, fleet)) Kind.CLOUD else Kind.PHONE
        return listOf(kind.label) + (openedAt?.let { stamp(it, now, zone) } ?: emptyList())
    }

    fun stamp(ts: Long, now: Long, zone: java.util.TimeZone = java.util.TimeZone.getDefault()): List<String> {
        val abs = SimpleDateFormat("MMM d, HH:mm", Locale.US).also { it.timeZone = zone }.format(Date(ts))
        val min = ((now - ts).coerceAtLeast(0L)) / 60_000L
        val rel = when { min < 1 -> "just now"; min < 60 -> "$min min ago"; min < 1440 -> "${min / 60} h ago"; else -> "${min / 1440} d ago" }
        return listOf(abs, rel)
    }

    /** The page's row titles, top to bottom: the declared groups, then Last Apps, then Actions. */
    fun order(groupTitles: List<String>): List<String> = groupTitles + TITLE + ACTIONS

    /** Blocking (usage events, icons): call off the main thread. Fleet apps are not excluded; a package with no launcher activity has no tile. */
    fun tiles(ctx: Context): List<SuitePhoneAppsFragment.AppInfo> {
        val byPkg = PhoneAppsFragment.snapshot(ctx).associateBy { it.packageName }
        val fleet = PhonePageFleet.forContext(ctx)
        val at = RunningApps.loadLastOpenedAt(ctx).toMap()
        val now = System.currentTimeMillis()
        return lastAppTiles(RunningApps.loadLastOpened(ctx, emptySet()), CAP) { resolveInstalled(ctx, byPkg, it, pmFallback = false) }
            .map { it.copy(caption = caption(it.pkg, at[it.pkg], fleet, now)) }
    }
}
