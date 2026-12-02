package com.diegonmarcos.superapp.datamanager

import java.util.Calendar

/**
 * #2032 the Data Usage page's top filters, PURE (no Android): Source (multi-select: Wi-Fi and one chip per real
 * subscription, physical or embedded), Apps (All | Cloudy | Phone), Range (Today | This week | This month | Last 7 days |
 * Last 30 days) and Months (one chip per stored month; a month replaces the range). All of them combine.
 *
 * What a source can split is a platform fact, not a choice: NetworkStatsManager answers per app per TRANSPORT (mobile or
 * Wi-Fi), never per app per SIM, and on Android 10+ the per-SIM device total too is restricted (subscriber id). So a SIM
 * source selects the mobile transport of an app, and [perAppSimNote] says plainly that the app list cannot be split per
 * SIM; nothing is divided by an invented ratio.
 */
object DataUsageFilters {

    enum class Range(val label: String) { TODAY("Today"), THIS_WEEK("This week"), THIS_MONTH("This month"), LAST_7("Last 7 days"), LAST_30("Last 30 days") }

    enum class Apps(val label: String) { ALL("All"), CLOUDY("Cloudy"), PHONE("Phone") }

    const val WIFI = "wifi"
    fun sub(subId: Int) = "sub:$subId"

    /** [sources] empty = All. [month] non-null = a stored month (yyyy-MM), which replaces [range]. */
    data class State(
        val sources: Set<String> = emptySet(),
        val apps: Apps = Apps.ALL,
        val range: Range = Range.TODAY,
        val month: String? = null,
    ) {
        val allSources: Boolean get() = sources.isEmpty()
        val wifi: Boolean get() = allSources || WIFI in sources
        val mobile: Boolean get() = allSources || sources.any { it.startsWith("sub:") }
        fun hasSub(subId: Int) = allSources || sub(subId) in sources
    }

    /** Multi-select toggle: tapping All clears the set; the last chip off returns to All. */
    fun toggle(s: State, source: String?): State = when {
        source == null -> s.copy(sources = emptySet())
        source in s.sources -> s.copy(sources = s.sources - source)
        else -> s.copy(sources = s.sources + source)
    }

    /** The chip label of a subscription: "SIM 1", "eSIM 2" (embedded profiles counted on their own), with the carrier. */
    fun subLabel(slotIndex: Int, embedded: Boolean, ordinal: Int, carrier: String): String {
        val kind = if (embedded) "eSIM $ordinal" else "SIM ${slotIndex + 1}"
        return if (carrier.isBlank()) kind else "$kind · $carrier"
    }

    /** Fleet apps (the Cloudy split): this fleet's own packages; every other app is Phone. */
    fun isCloudy(pkg: String): Boolean = pkg.startsWith("com.diegonmarcos.") || pkg.startsWith("cld.")

    fun appIncluded(pkg: String, apps: Apps): Boolean = when (apps) {
        Apps.ALL -> true
        Apps.CLOUDY -> isCloudy(pkg)
        Apps.PHONE -> !isCloudy(pkg)
    }

    /** The bytes of [t] the selected sources cover (per transport: Wi-Fi, mobile). */
    fun bytes(t: DataUsageProvider.Totals, s: State): Long = (if (s.wifi) t.wifi else 0L) + (if (s.mobile) t.mobile else 0L)

    /** A view of [t] with the unselected transport zeroed, so the summary rows read what the filter covers. */
    fun view(t: DataUsageProvider.Totals, s: State): DataUsageProvider.Totals = DataUsageProvider.Totals(
        mobileRx = if (s.mobile) t.mobileRx else 0L, mobileTx = if (s.mobile) t.mobileTx else 0L,
        wifiRx = if (s.wifi) t.wifiRx else 0L, wifiTx = if (s.wifi) t.wifiTx else 0L,
    )

    /** The app list after the Apps and Source filters: apps with no bytes in the selected sources drop out, ranked again. */
    fun apps(list: List<DataUsageProvider.AppUsage>, s: State): List<DataUsageProvider.AppUsage> =
        list.filter { appIncluded(it.pkg, s.apps) && bytes(it.totals, s) > 0 }.sortedByDescending { bytes(it.totals, s) }

    /** True when the selection names some SIMs but not all of them: the per-app list then shows all mobile traffic. */
    fun perAppSimNote(s: State, subIds: List<Int>): Boolean =
        !s.allSources && s.sources.any { it.startsWith("sub:") } && subIds.any { !s.hasSub(it) }

    /** Start of the [range] window ending [now]. This week starts on the locale's first day of the week. */
    fun windowStart(range: Range, now: Long, cal: Calendar = Calendar.getInstance()): Long {
        cal.timeInMillis = now
        cal.set(Calendar.HOUR_OF_DAY, 0); cal.set(Calendar.MINUTE, 0); cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0)
        when (range) {
            Range.TODAY -> Unit
            Range.THIS_WEEK -> while (cal.get(Calendar.DAY_OF_WEEK) != cal.firstDayOfWeek) cal.add(Calendar.DAY_OF_YEAR, -1)
            Range.THIS_MONTH -> cal.set(Calendar.DAY_OF_MONTH, 1)
            Range.LAST_7 -> cal.add(Calendar.DAY_OF_YEAR, -6)
            Range.LAST_30 -> cal.add(Calendar.DAY_OF_YEAR, -29)
        }
        return cal.timeInMillis
    }
}
