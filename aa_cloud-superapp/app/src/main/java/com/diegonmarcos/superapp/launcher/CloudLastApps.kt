package com.diegonmarcos.superapp.launcher

import android.content.Context
import com.diegonmarcos.superapp.apps.PhoneAppsFragment
import com.diegonmarcos.superapp.apps.RunningApps
import com.diegonmarcos.superapp.apps.SuitePhoneAppsFragment
import com.diegonmarcos.superapp.apps.lastAppTiles
import com.diegonmarcos.superapp.apps.resolveInstalled

/**
 * #2173 Cloud > Apps > Last Apps is Phone > Apps > Last Apps: the SAME data function ([RunningApps.loadLastOpened], the usage
 * history's most recently opened apps, newest first) and the SAME component (usageSection: one sideways-scrolling line of AppTile
 * icon tiles, drawn by SuitePhoneAppsFragment). The only differences: the fleet (Cloud) apps are included, and the cap is [CAP] (28).
 * Only apps with a launcher activity get a tile (the launcher snapshot Phone > Apps draws), so no system package appears.
 * The page rows sit between the declared Quickmarks groups (the last is Projects) and Actions ([order]).
 */
internal object CloudLastApps {
    const val TITLE = "Last Apps"
    const val ACTIONS = "Actions"
    const val CAP = 28
    const val KEY = "g:lastapps"

    /** The page's row titles, top to bottom: the declared groups, then Last Apps, then Actions. */
    fun order(groupTitles: List<String>): List<String> = groupTitles + TITLE + ACTIONS

    /** Blocking (usage events, icons): call off the main thread. Fleet apps are not excluded; a package with no launcher activity has no tile. */
    fun tiles(ctx: Context): List<SuitePhoneAppsFragment.AppInfo> {
        val byPkg = PhoneAppsFragment.snapshot(ctx).associateBy { it.packageName }
        return lastAppTiles(RunningApps.loadLastOpened(ctx, emptySet()), CAP) { resolveInstalled(ctx, byPkg, it, pmFallback = false) }
    }
}
