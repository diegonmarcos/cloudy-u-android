package com.diegonmarcos.superapp.configs

import android.content.Context
import com.diegonmarcos.superapp.R
import com.diegonmarcos.superapp.fleetconfigs.CacheChild
import com.diegonmarcos.superapp.fleetconfigs.CacheLoader
import com.diegonmarcos.superapp.fleetconfigs.CacheReading
import com.diegonmarcos.superapp.fleetconfigs.FleetCacheDetail
import com.diegonmarcos.superapp.fleetconfigs.FleetCacheDetails
import java.io.File
import java.util.Locale

/**
 * #2030 the SuperApp's own sections of Configs > Cache & Data (libs:ui-nav-bars FleetCacheDetails), read only when the page measures:
 *  - Data usage history: the permanent per-month ledger of libs:datamanager DataUsageHistoryStore (shared_prefs/data_usage_history.xml),
 *    one line per stored month, newest first, naming its mobile and Wi-Fi traffic and how many app and SIM rows it keeps. A line's
 *    size is the bytes that month's row takes in the ledger; the section's size and date are the ledger file's own.
 *  - Board caches: the last readings the boards draw (markets, weather fix, network usage, cloud data, ntfy topics, GitHub and
 *    Gitea feeds), one line per file with its size and date; a cache not written yet has no line.
 * Nothing here deletes anything.
 */
object SuperAppCacheDetails {
    const val USAGE: String = "data-usage-history"
    const val BOARDS: String = "board-caches"

    /** libs:datamanager DataUsageHistoryStore's preferences file and its three ledgers. */
    const val USAGE_PREFS: String = "data_usage_history"

    /** The words of the usage lines, from values/ and values-es/ strings. */
    class Labels(val mobile: String, val wifi: String, val apps: String, val sims: String)

    fun register(ctx: Context) {
        val app = ctx.applicationContext
        val prefsDir = File(app.filesDir.parentFile, "shared_prefs")
        val labels = Labels(
            app.getString(R.string.cache_detail_usage_mobile), app.getString(R.string.cache_detail_usage_wifi),
            app.getString(R.string.cache_detail_usage_apps), app.getString(R.string.cache_detail_usage_sims),
        )
        FleetCacheDetails.register(
            FleetCacheDetail(
                USAGE, app.getString(R.string.cache_detail_usage_title), app.getString(R.string.cache_detail_usage_note),
                CacheLoader { _ ->
                    val sp = app.getSharedPreferences(USAGE_PREFS, Context.MODE_PRIVATE)
                    val file = File(prefsDir, "$USAGE_PREFS.xml")
                    usage(sp.getString("months", "").orEmpty(), sp.getString("apps", "").orEmpty(), sp.getString("subs", "").orEmpty(),
                        file.length(), file.lastModified(), labels)
                },
            ),
        )
        val boards = listOf(
            app.getString(R.string.cache_detail_board_markets) to File(prefsDir, "markets_board_cache.xml"),
            app.getString(R.string.cache_detail_board_markets_last_good) to File(prefsDir, "markets_last_good.xml"),
            app.getString(R.string.cache_detail_board_weather) to File(prefsDir, "weather_last_fix.xml"),
            app.getString(R.string.cache_detail_board_net_usage) to File(prefsDir, "netusage.xml"),
            app.getString(R.string.cache_detail_board_cloud_data) to File(app.cacheDir, "cloud_data_consolidated.json"),
            app.getString(R.string.cache_detail_board_ntfy) to File(app.cacheDir, "ntfy_topics.json"),
            app.getString(R.string.cache_detail_board_github) to File(prefsDir, "gh_feed_cache.xml"),
            app.getString(R.string.cache_detail_board_gitea) to File(prefsDir, "gitea_feed_cache.xml"),
        )
        FleetCacheDetails.register(
            FleetCacheDetail(BOARDS, app.getString(R.string.cache_detail_boards_title), app.getString(R.string.cache_detail_boards_note),
                CacheLoader { _ -> boards(boards) }),
        )
    }

    /**
     * The ledger as lines: [months] holds `yyyy-MM|mobileRx|mobileTx|wifiRx|wifiTx` (oldest first), [apps] `yyyy-MM|pkg|bytes`,
     * [subs] `yyyy-MM|slot|carrier|rx|tx`. A malformed month row has no line. The reading's bytes and date are the ledger file's
     * ([fileBytes], [fileTime]); its entry count is the number of months.
     */
    fun usage(months: String, apps: String, subs: String, fileBytes: Long, fileTime: Long, labels: Labels): CacheReading {
        val appRows = rows(apps).groupingBy { it.substringBefore('|') }.eachCount()
        val subRows = rows(subs).groupingBy { it.substringBefore('|') }.eachCount()
        val kids = rows(months).mapNotNull { line ->
            val p = line.split('|')
            if (p.size < 5) return@mapNotNull null
            val n = p.subList(1, 5).map { it.trim().toLongOrNull() ?: return@mapNotNull null }
            val m = p[0]
            val a = appRows[m] ?: 0
            val s = subRows[m] ?: 0
            CacheChild(
                "$m · ${labels.mobile} ${size(n[0] + n[1])} · ${labels.wifi} ${size(n[2] + n[3])} · $a ${labels.apps} · $s ${labels.sims}",
                line.toByteArray(Charsets.UTF_8).size + 1L, 1L + a + s, 0L,
            )
        }.asReversed()
        return CacheReading(fileBytes, kids.size.toLong(), fileTime, kids)
    }

    /** One line per board cache file that exists, largest first. */
    fun boards(files: List<Pair<String, File>>): CacheReading {
        val kids = files.filter { it.second.isFile }.map { (label, f) -> CacheChild(label, f.length(), 1L, f.lastModified()) }
            .sortedByDescending { it.bytes }
        return CacheReading(kids.sumOf { it.bytes }, kids.size.toLong(), kids.maxOfOrNull { it.newest } ?: 0L, kids)
    }

    fun size(b: Long): String = when {
        b >= 1L shl 30 -> String.format(Locale.US, "%.1f GB", b / (1L shl 30).toDouble())
        b >= 1L shl 20 -> String.format(Locale.US, "%.1f MB", b / (1L shl 20).toDouble())
        b >= 1L shl 10 -> String.format(Locale.US, "%.1f KB", b / (1L shl 10).toDouble())
        else -> "$b B"
    }

    private fun rows(s: String): List<String> = s.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
}
