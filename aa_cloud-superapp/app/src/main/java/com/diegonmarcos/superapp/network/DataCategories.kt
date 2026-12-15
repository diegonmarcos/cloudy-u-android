package com.diegonmarcos.superapp.network

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

/**
 * #2127 the pure side of the Data usage details view (Android's "Data usage details": Day / Week / Month tabs, a stacked bar
 * chart per bucket by category, the period total and the "By category" list). Per-app NetworkStats bytes (libs:datamanager)
 * come in as (package, bytes); [categoryOf] maps each package to one of the seven categories; [report] folds the buckets.
 * No Android types: the mapping, the windows, the sums and the percentages are unit tested on the JVM.
 */
object DataCategories {

    /** The seven categories of Android's list, in its order. [glyph] is the icon of the row, [color] the bar's. */
    enum class Cat(val label: String, val glyph: String, val color: Int) {
        VPN_SECURITY("VPN & Security", "🛡", 0xFF7C4DFF.toInt()),
        BROWSING("Browsing", "🌐", 0xFF4DB6FF.toInt()),
        STREAMING("Streaming", "▶", 0xFFFF5C8D.toInt()),
        SOCIAL("Social", "💬", 0xFF3DDC97.toInt()),
        DOWNLOADS("Downloads & updates", "⬇", 0xFFFFB84D.toInt()),
        CALLS("Calls", "📞", 0xFF58C4FF.toInt()),
        OTHER("Other", "⋯", 0xFF9AA0A6.toInt()),
    }

    enum class Period(val label: String) { DAY("Day"), WEEK("Week"), MONTH("Month") }

    /** Which transport the chart counts: Android's screen is mobile data; Wi-Fi and both are offered too. */
    enum class Source(val label: String) { MOBILE("Mobile"), WIFI("Wi-Fi"), ALL("All") }

    private val EXACT: Map<Cat, Set<String>> = mapOf(
        Cat.VPN_SECURITY to setOf("com.wireguard.android", "org.torproject.android", "com.cloudflare.onedotonedotonedotone",
            "de.blinkt.openvpn", "net.openvpn.openvpn", "ch.protonvpn.android", "com.nordvpn.android", "com.expressvpn.vpn",
            "com.x8bit.bitwarden", "com.bitwarden.authenticator", "com.authy.authy", "com.google.android.apps.authenticator2",
            "com.samsung.android.knox.containercore", "com.avast.android.mobilesecurity", "org.strongswan.android",
            "com.tailscale.ipn", "net.mullvad.mullvadvpn", "com.privateinternetaccess.android"),
        Cat.BROWSING to setOf("com.android.chrome", "com.brave.browser", "com.sec.android.app.sbrowser", "com.microsoft.emmx",
            "com.duckduckgo.mobile.android", "com.vivaldi.browser", "com.kiwibrowser.browser", "com.google.android.googlequicksearchbox",
            "com.android.browser", "com.UCMobile.intl", "com.opera.browser", "com.opera.mini.native", "org.chromium.webview_shell"),
        Cat.STREAMING to setOf("com.google.android.youtube", "com.google.android.apps.youtube.music", "com.netflix.mediaclient",
            "com.spotify.music", "com.amazon.avod.thirdpartyclient", "com.disney.disneyplus", "tv.twitch.android.app",
            "com.aspiro.tidal", "deezer.android.app", "com.apple.android.music", "com.plexapp.android", "org.videolan.vlc",
            "com.google.android.videos", "com.google.android.music", "com.hbo.hbonow", "com.audible.application", "com.soundcloud.android",
            "com.google.android.apps.podcasts", "com.samsung.android.video", "com.sec.android.app.music"),
        Cat.SOCIAL to setOf("com.whatsapp", "com.whatsapp.w4b", "org.telegram.messenger", "org.thoughtcrime.securesms", "com.facebook.katana",
            "com.facebook.orca", "com.facebook.lite", "com.instagram.android", "com.twitter.android", "com.zhiliaoapp.musically",
            "com.snapchat.android", "com.discord", "com.linkedin.android", "com.reddit.frontpage", "com.pinterest", "org.joinmastodon.android",
            "com.google.android.apps.messaging", "com.samsung.android.messaging", "im.vector.app", "org.mozilla.social", "com.bumble.app"),
        Cat.DOWNLOADS to setOf("com.android.vending", "com.android.providers.downloads", "com.android.providers.downloads.ui",
            "com.google.android.packageinstaller", "com.android.packageinstaller", "com.sec.android.app.samsungapps", "org.fdroid.fdroid",
            "com.aurora.store", "com.google.android.gms.update", "com.sec.android.soagent",
            "com.wssyncmldm", "com.samsung.android.app.updatecenter", "com.android.updater", "com.google.android.apps.nbu.files"),
        Cat.CALLS to setOf("com.google.android.dialer", "com.android.phone", "com.samsung.android.dialer", "com.android.server.telecom",
            "com.skype.raider", "us.zoom.videomeetings", "com.google.android.apps.tachyon", "com.microsoft.teams", "org.jitsi.meet",
            "com.google.android.apps.meetings", "com.android.incallui", "com.samsung.android.incallui", "com.viber.voip"),
    )

    /** Word fragments of a package name that place an app the lists above do not know (checked in this order). */
    private val HINTS: List<Pair<Cat, List<String>>> = listOf(
        Cat.VPN_SECURITY to listOf("vpn", "wireguard", "tunnel", "firewall", "antivirus", "security", "authenticator", "vault", "password"),
        Cat.CALLS to listOf("dialer", "telecom", "voip", "videocall", "meetings", "incallui"),
        Cat.BROWSING to listOf("browser", "chrome", "firefox", "webview"),
        Cat.STREAMING to listOf("youtube", "netflix", "music", "video", "podcast", "radio", "stream", "player", "twitch"),
        Cat.SOCIAL to listOf("messenger", "whatsapp", "telegram", "signal", "facebook", "instagram", "twitter", "social", "chat", "mastodon"),
        Cat.DOWNLOADS to listOf("download", "updater", "update", "vending", "installer", "fdroid", "store"),
    )

    /** The category of an app by package: the exact lists first, then the name's word fragments, else [Cat.OTHER]. */
    fun categoryOf(pkg: String): Cat {
        for ((c, set) in EXACT) if (pkg in set) return c
        val p = pkg.lowercase(Locale.US)
        for ((c, words) in HINTS) if (words.any { it in p }) return c
        return Cat.OTHER
    }

    /** One bar of the chart: its [label] under it, the window [startMs, endMs) it covers and its bytes per category. */
    data class Bucket(val label: String, val startMs: Long, val endMs: Long, val byCat: Map<Cat, Long>) {
        val total: Long get() = byCat.values.sum()
    }

    /** One row of the "By category" list. */
    data class Row(val cat: Cat, val bytes: Long, val percent: Int, val frac: Float)

    data class Report(val period: Period, val source: Source, val buckets: List<Bucket>, val rows: List<Row>, val total: Long)

    /** A window of a period: label, [start, end) in ms. */
    data class Win(val label: String, val startMs: Long, val endMs: Long)

    /**
     * The chart's windows for [period] ending at [nowMs] in [zone]: DAY = today's hours (00 .. current), WEEK = the last
     * seven days ending today, MONTH = every day of the calendar month so far. The last window ends at [nowMs].
     */
    fun windows(period: Period, nowMs: Long, zone: ZoneId): List<Win> {
        val now = Instant.ofEpochMilli(nowMs).atZone(zone)
        val today = now.toLocalDate()
        fun dayStart(d: LocalDate) = d.atStartOfDay(zone).toInstant().toEpochMilli()
        return when (period) {
            Period.DAY -> (0..now.hour).map { h ->
                val s = today.atStartOfDay(zone).plusHours(h.toLong()).toInstant().toEpochMilli()
                val e = if (h == now.hour) nowMs else today.atStartOfDay(zone).plusHours(h + 1L).toInstant().toEpochMilli()
                Win(if (h % 6 == 0) String.format(Locale.US, "%02d", h) else "", s, e)
            }
            Period.WEEK -> (6 downTo 0).map { back ->
                val d = today.minusDays(back.toLong())
                Win(dayLetter(d.dayOfWeek), dayStart(d), if (back == 0) nowMs else dayStart(d.plusDays(1)))
            }
            Period.MONTH -> (1..today.dayOfMonth).map { dom ->
                val d = today.withDayOfMonth(dom)
                Win(if (dom == 1 || dom % 5 == 0) dom.toString() else "", dayStart(d), if (dom == today.dayOfMonth) nowMs else dayStart(d.plusDays(1)))
            }
        }
    }

    private fun dayLetter(d: DayOfWeek) = d.getDisplayName(TextStyle.SHORT, Locale.US)

    /** Folds per-bucket app bytes into a [Report]: [apps] is one (package, bytes) list per window of [wins], in order. */
    fun report(period: Period, source: Source, wins: List<Win>, apps: List<List<Pair<String, Long>>>): Report {
        val buckets = wins.mapIndexed { i, w ->
            val by = LinkedHashMap<Cat, Long>()
            for ((pkg, bytes) in apps.getOrElse(i) { emptyList() }) if (bytes > 0) by.merge(categoryOf(pkg), bytes, Long::plus)
            Bucket(w.label, w.startMs, w.endMs, by)
        }
        val sum = LinkedHashMap<Cat, Long>().also { m -> Cat.values().forEach { m[it] = 0L } }
        for (b in buckets) for ((c, v) in b.byCat) sum.merge(c, v, Long::plus)
        val total = sum.values.sum()
        val rows = Cat.values().map { c -> Row(c, sum.getValue(c), percent(sum.getValue(c), total), if (total > 0) (sum.getValue(c).toDouble() / total).toFloat() else 0f) }
            .sortedWith(compareByDescending<Row> { it.bytes }.thenBy { it.cat.ordinal })
        return Report(period, source, buckets, rows, total)
    }

    /** Whole percent of [part] in [total]; 0 for an empty total. */
    fun percent(part: Long, total: Long): Int = if (total <= 0) 0 else Math.round(part.toDouble() * 100.0 / total).toInt()
}
