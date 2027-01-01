package com.diegonmarcos.cloudmediacenter.sync

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/* The matcher, a port of libs:scraper Matcher (#1460): ISRC first, then title + artist (+ length) fuzzy. */
object Match {
    const val THRESHOLD = 0.79
    private const val MIN_TITLE = 0.70
    private const val MIN_ARTIST = 0.70

    // accented letters and the letter each decomposes to (what NFD plus dropping the marks gave the web page)
    private val PLAIN = listOf(
        "a" to "àáâãäåāăą", "c" to "çćĉċč", "d" to "ď", "e" to "èéêëēĕėęě", "g" to "ĝğġģ", "h" to "ĥ", "i" to "ìíîïĩīĭį",
        "j" to "ĵ", "k" to "ķ", "l" to "ĺļľ", "n" to "ñńņň", "o" to "òóôõöōŏő", "r" to "ŕŗř", "s" to "śŝşš", "t" to "ţť",
        "u" to "ùúûüũūŭůűų", "w" to "ŵ", "y" to "ýÿŷ", "z" to "źżž",
    ).flatMap { (plain, marked) -> marked.map { it to plain[0] } }.toMap()

    private val ISRC = Regex("^[A-Z]{2}[A-Z0-9]{3}[0-9]{7}$")
    private val BRACKETS = Regex("[(\\[{][^)\\]}]*[)\\]}]")
    private val EDITION = Regex("\\s-\\s.*(remaster|version|edit|mix|live|mono|stereo).*$")
    private val FEAT = Regex("\\b(feat|ft|featuring)\\b\\.?.*$")
    private val SPLIT = Regex("\\s*(?:,|&|;|/|\\bfeat\\.?|\\bft\\.?|\\band\\b|\\bx\\b)\\s*")

    fun isrc(raw: String): String = raw.uppercase().filter { it in 'A'..'Z' || it in '0'..'9' }.takeIf { ISRC.matches(it) }.orEmpty()

    fun norm(s: String): String {
        var t = s.lowercase().filterNot { it in '\u0300'..'\u036f' }.map { PLAIN[it] ?: it }.joinToString("")
        t = t.replace(BRACKETS, " ").replace(EDITION, "").replace(FEAT, "")
        return t.map { if (it in 'a'..'z' || it in '0'..'9' || it >= 'À') it else ' ' }.joinToString("").split(' ')
            .filter { it.isNotEmpty() }.joinToString(" ")
    }

    private fun dice(a: String, b: String): Double {
        if (a.length < 2 || b.length < 2) return 0.0
        val x = a.windowed(2).groupingBy { it }.eachCount()
        val y = b.windowed(2).groupingBy { it }.eachCount()
        val inter = x.entries.sumOf { min(it.value, y[it.key] ?: 0) }
        return 2.0 * inter / ((a.length - 1) + (b.length - 1))
    }

    private fun jaccard(a: String, b: String): Double {
        val x = a.split(' ').toSet()
        val y = b.split(' ').toSet()
        return x.count { it in y }.toDouble() / (x + y).size
    }

    fun sim(a: String, b: String): Double = when {
        a.isEmpty() || b.isEmpty() -> 0.0
        a == b -> 1.0
        else -> max(dice(a, b), jaccard(a, b))
    }

    fun artistSim(a: String, b: String): Double {
        var best = sim(norm(a), norm(b))
        a.lowercase().split(SPLIT).forEach { x ->
            b.lowercase().split(SPLIT).forEach { y ->
                val nx = norm(x)
                val ny = norm(y)
                if (nx.isNotEmpty() && ny.isNotEmpty()) best = max(best, sim(nx, ny))
            }
        }
        return best
    }

    private fun durationSim(a: Long, b: Long): Double? {
        if (a <= 0 || b <= 0) return null
        val d = abs(a - b)
        return if (d <= 2000) 1.0 else if (d >= 10000) 0.0 else 1 - (d - 2000) / 8000.0
    }

    fun score(a: SyncTrack, b: SyncTrack): Double? {
        val t = sim(norm(a.title), norm(b.title))
        val ar = artistSim(a.artist, b.artist)
        if (t < MIN_TITLE || ar < MIN_ARTIST) return null
        val d = durationSim(a.durationMs, b.durationMs) ?: return 0.6 * t + 0.4 * ar
        return 0.5 * t + 0.3 * ar + 0.2 * d
    }

    /** "isrc", "fuzzy" or "none". */
    fun how(src: SyncTrack, candidates: List<SyncTrack>, isrcs: Set<String>): String {
        val code = isrc(src.isrc)
        if (code.isNotEmpty() && code in isrcs) return "isrc"
        val top = candidates.maxOfOrNull { score(src, it) ?: 0.0 } ?: 0.0
        return if (top >= THRESHOLD) "fuzzy" else "none"
    }
}

/** Marks every track the local collection already has. */
fun matchPlaylist(playlist: SyncPlaylist, local: List<SyncTrack>): SyncPlaylist {
    val isrcs = local.mapNotNull { t -> Match.isrc(t.isrc).ifEmpty { null } }.toSet()
    // a title must score MIN_TITLE to count, so only titles sharing a first letter pair are compared
    val byStart = local.groupBy { Match.norm(it.title).take(1) }
    val items = playlist.items.map { it.copy(match = Match.how(it, byStart[Match.norm(it.title).take(1)].orEmpty(), isrcs)) }
    return playlist.copy(items = items, matched = items.count { it.match != "none" })
}
