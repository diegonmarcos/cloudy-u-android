package com.diegonmarcos.cloudmediacenter.pages

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/* #2263 the genre-over-time stream chart. Units are the web page's CSS pixels (dp on screen). */

const val GUTTER = 38f
const val TOP = 34f
const val TAG_H = 20f
private const val LANE = 80f
private const val COL = 44f

private fun lerp(pairs: List<Pair<Double, Double>>, x: Double): Double {
    if (x <= pairs.first().first) return pairs.first().second
    for (i in 1 until pairs.size) {
        if (x <= pairs[i].first) {
            val (ax, ay) = pairs[i - 1]
            val (bx, by) = pairs[i]
            return ay + (by - ay) * (x - ax) / (bx - ax)
        }
    }
    return pairs.last().second
}

fun GenreStream.unitOf(year: Double): Double = lerp(axis.map { it[0] to it[1] }, year)

fun GenreStream.yearOf(unit: Double): Double = lerp(axis.map { it[1] to it[0] }, unit)

/** The bands' left and right edges at a year, as fractions of the width, in the declared order. */
fun GenreStream.edges(year: Double): List<Pair<Double, Double>> {
    val values = bands.map { b -> lerp(years.mapIndexed { i, y -> y.toDouble() to b.shares[i] }, year) }
    val total = values.sum()
    var x = 0.0
    return values.map { v ->
        val from = x
        x += v / total
        from to x
    }
}

data class Artist(val name: String, val tracks: Int, val band: Int, val year: Int, val kind: String)

data class Unplaced(val name: String, val tracks: Int, val reason: String)

data class Places(val placed: List<Artist>, val cant: List<Unplaced>)

private fun JsonElement.part(i: Int): JsonPrimitive? = (this as? JsonArray)?.getOrNull(i) as? JsonPrimitive

private fun reason(v: JsonElement?): String = when {
    v == null -> "not looked up yet"
    v !is JsonArray -> "not found in Wikidata or MusicBrainz"
    v.part(0)?.takeIf { it.isString }?.contentOrNull.isNullOrEmpty() -> "genre unknown"
    (v.part(1)?.intOrNull ?: 0) == 0 -> "year unknown"
    else -> ""
}

/** Every library artist is in exactly one of placed / cant, most played first. */
fun places(lib: Library, meta: ArtistMeta, stream: GenreStream): Places {
    val bandOf = stream.bands.mapIndexed { i, b -> b.id to i }.toMap()
    val placed = mutableListOf<Artist>()
    val cant = mutableListOf<Unplaced>()
    lib.artists.forEach { (name, tracks) ->
        val v = meta.artists[name]
        val band = v?.part(0)?.contentOrNull?.let { bandOf[it] }
        val why = reason(v).ifEmpty { if (band == null) "genre unknown" else "" }
        if (why.isNotEmpty() || v == null || band == null) {
            cant += Unplaced(name, tracks.size, why)
        } else {
            placed += Artist(name, tracks.size, band, v.part(1)?.intOrNull ?: 0, v.part(2)?.contentOrNull.orEmpty())
        }
    }
    return Places(
        placed.sortedWith(compareByDescending<Artist> { it.tracks }.thenBy { it.name.lowercase() }),
        cant.sortedWith(compareByDescending<Unplaced> { it.tracks }.thenBy { it.name.lowercase() }),
    )
}

private fun frac(s: String): Double = (s.fold(0L) { h, c -> (h * 31 + c.code) and 0xffffffffL } % 997) / 997.0

data class Box(val x: Float, val y: Float, val w: Float, val h: Float)

data class Dot(val x: Float, val y: Float, val artist: Artist)

data class Tag(val box: Box, val artist: Artist)

data class More(val x: Float, val y: Float, val band: Int, val artists: List<Artist>)

data class Layout(val width: Float, val height: Float, val dots: List<Dot>, val tags: List<Tag>, val more: List<More>)

private class Grid {
    private val cells = HashMap<Pair<Int, Int>, MutableList<Box>>()

    private fun keys(r: Box): List<Pair<Int, Int>> {
        val out = mutableListOf<Pair<Int, Int>>()
        for (y in floor(r.y / TAG_H).toInt()..floor((r.y + r.h) / TAG_H).toInt()) {
            for (x in floor(r.x / 80).toInt()..floor((r.x + r.w) / 80).toInt()) out += x to y
        }
        return out
    }

    fun free(r: Box): Boolean = keys(r).none { k ->
        cells[k].orEmpty().any { o -> r.x < o.x + o.w && o.x < r.x + r.w && r.y < o.y + o.h && o.y < r.y + r.h }
    }

    fun take(r: Box) = keys(r).forEach { cells.getOrPut(it) { mutableListOf() }.add(r) }
}

/**
 * Dots for every artist; a label tag for as many as fit (most played first). The rest are counted in "+N" tags that sit in a
 * lane kept free every LANE units, one per COL column, so no tag ever covers another.
 */
fun chartLayout(placed: List<Artist>, stream: GenreStream, width: Float, zoom: Float): Layout {
    val w = width - GUTTER
    val height = TOP + stream.unitOf(stream.years.last().toDouble()).toFloat() * zoom + TAG_H
    val grid = Grid()
    val tags = mutableListOf<Tag>()
    val dots = mutableListOf<Dot>()
    val more = LinkedHashMap<Pair<Int, Int>, Pair<More, MutableList<Artist>>>()
    var lane = LANE - TAG_H
    while (lane < height + LANE) {
        grid.take(Box(GUTTER, lane, w, TAG_H))
        lane += LANE
    }
    val cache = HashMap<Int, List<Pair<Double, Double>>>()
    for (p in placed) {
        val e = cache.getOrPut(p.year) { stream.edges(p.year.toDouble()) }[p.band]
        val x = GUTTER + (e.first + (e.second - e.first) * frac(p.name)).toFloat() * w
        val y = TOP + stream.unitOf(p.year.toDouble()).toFloat() * zoom
        dots += Dot(x, y, p)
        val tw = min(150f, p.name.length * 6.2f + 14)
        var found: Box? = null
        for (step in intArrayOf(0, -1, 1, -2, 2)) {
            for (tx in floatArrayOf(x - tw / 2, x + 5, x - tw - 5)) {
                val r = Box(max(GUTTER, min(width - tw, tx)), y - TAG_H / 2 + step * TAG_H, tw, TAG_H - 2)
                if (r.y >= 0 && grid.free(r)) {
                    found = r
                    break
                }
            }
            if (found != null) break
        }
        if (found != null) {
            grid.take(found)
            tags += Tag(found, p)
            continue
        }
        val columns = floor(w / COL)
        val col = min(columns.toInt() - 1, floor((x - GUTTER) / COL).toInt())
        val row = floor(y / LANE).toInt()
        more.getOrPut(col to row) {
            More(GUTTER + col * (w / columns), row * LANE + LANE - TAG_H, p.band, emptyList()) to mutableListOf()
        }.second.add(p)
    }
    return Layout(width, height, dots, tags, more.values.map { it.first.copy(artists = it.second) })
}
