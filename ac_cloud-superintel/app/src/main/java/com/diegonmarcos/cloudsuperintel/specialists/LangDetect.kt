package com.diegonmarcos.cloudsuperintel.specialists

import java.util.Locale

/**
 * #2217 A3 `nlp/lang-detect` on the phone: whatlang's `detect` (the Combined method, no filter list) over the same tables
 * ([WhatlangData], generated from the crate the gateway locks), so Cloud SI answers what the gateway answers. Step for
 * step: script by counting code points (stop characters skipped, a hit moves its classifier one place up), a one-language
 * script answers at once, Mandarin may be Japanese, a multi-language script mixes the alphabet score and the trigram
 * score by the text's length, and the confidence is whatlang's `calculate_confidence`. No model file.
 * A port of whatlang (MIT, Copyright (c) Serhii Potapov and the whatlang contributors; the full notice is in [WhatlangData]).
 */
object LangDetect {
    data class Detected(val lang: String, val iso6391: String?, val script: String, val confidence: Double, val reliable: Boolean)

    private const val RELIABLE = 0.9
    private const val MAX_TRIGRAM_DISTANCE = 300
    private const val MAX_TOTAL_DISTANCE = MAX_TRIGRAM_DISTANCE * MAX_TRIGRAM_DISTANCE
    private const val TEXT_TRIGRAMS_SIZE = 600

    /** The gateway's ISO 639-1 table (c3-ml-core lang.rs), the same entries. */
    val ISO1: Map<String, String> = mapOf(
        "eng" to "en", "spa" to "es", "deu" to "de", "por" to "pt", "fra" to "fr", "ita" to "it", "nld" to "nl",
        "cat" to "ca", "glg" to "gl", "eus" to "eu", "pol" to "pl", "ces" to "cs", "slk" to "sk", "ron" to "ro",
        "hun" to "hu", "swe" to "sv", "dan" to "da", "nob" to "nb", "fin" to "fi", "ell" to "el", "tur" to "tr",
        "rus" to "ru", "ukr" to "uk", "bul" to "bg", "srp" to "sr", "hrv" to "hr", "slv" to "sl", "lit" to "lt",
        "lav" to "lv", "est" to "et", "ara" to "ar", "heb" to "he", "pes" to "fa", "hin" to "hi", "ben" to "bn",
        "urd" to "ur", "jpn" to "ja", "kor" to "ko", "cmn" to "zh", "vie" to "vi", "tha" to "th", "ind" to "id",
        "afr" to "af", "epo" to "eo", "lat" to "la",
    )

    private val MULTI = setOf("Latin", "Cyrillic", "Arabic", "Devanagari", "Hebrew")
    private val MOCK = mapOf("Arabic" to listOf("ara", "urd", "pes"), "Devanagari" to listOf("hin", "mar", "nep"), "Hebrew" to listOf("heb", "yid"))

    /** One profile: its trigrams (3 code points packed in a Long) in rank order. */
    private val PROFILES: Map<String, List<Pair<String, LongArray>>> by lazy {
        WhatlangData.PROFILES.mapValues { (_, langs) -> langs.map { (code, s) -> code to trigrams(s) } }
    }

    internal fun trigrams(s: String): LongArray {
        val cps = s.codePoints().toArray()
        require(cps.size % 3 == 0) { "a profile is whole trigrams" }
        return LongArray(cps.size / 3) { pack(cps[it * 3], cps[it * 3 + 1], cps[it * 3 + 2]) }
    }

    private fun pack(a: Int, b: Int, c: Int): Long = (a.toLong() shl 42) or (b.toLong() shl 21) or c.toLong()

    /** Inverted alphabet maps: sorted code points and, per code point, the languages whose alphabet has it. */
    private class Inverted(val chars: IntArray, val langs: List<List<String>>)

    private fun invert(alphabets: List<Pair<String, String>>): Inverted {
        val map = HashMap<Int, MutableList<String>>()
        for ((lang, a) in alphabets) a.codePoints().forEach { map.getOrPut(it) { ArrayList() }.add(lang) }
        val sorted = map.keys.sorted()
        return Inverted(sorted.toIntArray(), sorted.map { map.getValue(it) })
    }

    private val LATIN_MAP by lazy { invert(WhatlangData.LATIN_ALPHABETS) }
    private val CYRILLIC_MAP by lazy { invert(WhatlangData.CYRILLIC_ALPHABETS) }

    /** whatlang utils::is_stop_char. */
    internal fun isStop(cp: Int): Boolean = cp in 0x00..0x40 || cp in 0x5B..0x60 || cp in 0x7B..0x7E

    private fun inScript(ranges: IntArray, cp: Int): Boolean {
        var i = 0
        while (i < ranges.size) { if (cp >= ranges[i] && cp <= ranges[i + 1]) return true; i += 2 }
        return false
    }

    /** raw_detect_script: per-script counts, the classifier that hit moves one place up; sorted by count, highest first. */
    internal fun scriptCounts(text: String): List<Pair<String, Int>> {
        val counters = WhatlangData.SCRIPTS.map { arrayOf<Any>(it.first, it.second, 0) }.toMutableList()
        text.codePoints().forEach { cp ->
            if (isStop(cp)) return@forEach
            for (i in counters.indices) {
                @Suppress("UNCHECKED_CAST")
                if (inScript(counters[i][1] as IntArray, cp)) {
                    counters[i][2] = (counters[i][2] as Int) + 1
                    if (i > 0) { val t = counters[i - 1]; counters[i - 1] = counters[i]; counters[i] = t }
                    break
                }
            }
        }
        return counters.map { (it[0] as String) to (it[2] as Int) }.sortedByDescending { it.second }
    }

    private fun lower(text: String): String = text.lowercase(Locale.ROOT)

    /** core::calculate_confidence. */
    internal fun confidence(highest: Double, second: Double, count: Int): Double {
        if (highest == 0.0) return 0.0
        if (second == 0.0) return highest
        val confidentRate = (3.0 / count.toDouble()) + 0.015
        val rate = (highest - second) / second
        return if (rate > confidentRate) 1.0 else rate / confidentRate
    }

    private class Alphabet(val count: Int, val scores: List<Pair<String, Double>>)

    private fun alphabetScores(script: String, map: Inverted, text: String): Alphabet {
        val scriptLangs = WhatlangData.SCRIPT_LANGS.getValue(script)
        val charScores = IntArray(map.chars.size)
        var maxRaw = 0
        text.codePoints().forEach { cp ->
            if (isStop(cp)) return@forEach
            maxRaw += 1
            val pos = java.util.Arrays.binarySearch(map.chars, cp)
            if (pos >= 0) charScores[pos] += 2
        }
        val langScores = HashMap<String, Int>()
        var common = 0
        for (pos in charScores.indices) {
            val cs = charScores[pos]
            if (cs > 0) {
                val langs = map.langs[pos]
                if (langs.size == scriptLangs.size) common += cs else langs.forEach { langScores[it] = (langScores[it] ?: 0) + cs }
            }
        }
        val raw = scriptLangs.map { l -> l to maxOf(0, (langScores[l] ?: 0) + common - maxRaw) }.sortedByDescending { it.second }
        return Alphabet(maxRaw, raw.map { (l, s) -> l to s.toDouble() / maxRaw.toDouble() })
    }

    private fun alphabet(script: String, text: String): Alphabet = when (script) {
        "Cyrillic" -> alphabetScores(script, CYRILLIC_MAP, text)
        "Latin" -> alphabetScores(script, LATIN_MAP, text)
        else -> Alphabet(1, MOCK.getValue(script).map { it to 1.0 })
    }

    private class Trigrams(val count: Int, val scores: List<Pair<String, Double>>)

    private fun trigramScores(script: String, text: String): Trigrams {
        val occurrences = HashMap<Long, Int>()
        val cps = text.codePoints().map { if (isStop(it)) ' '.code else it }.toArray() + intArrayOf(' '.code)
        var c1 = ' '.code
        var c2 = cps[0]
        for (k in 1 until cps.size) {
            val c3 = cps[k]
            if (!(c2 == ' '.code && (c1 == ' '.code || c3 == ' '.code))) {
                val t = pack(c1, c2, c3)
                occurrences[t] = (occurrences[t] ?: 0) + 1
            }
            c1 = c2; c2 = c3
        }
        // (count, trigram) descending: count first, then the trigram's code points (Rust's derived Ord).
        val ranked = occurrences.entries.sortedWith(compareByDescending<Map.Entry<Long, Int>> { it.value }.thenByDescending { it.key })
        val positions = HashMap<Long, Int>()
        ranked.take(TEXT_TRIGRAMS_SIZE).forEachIndexed { i, e -> positions[e.key] = i }
        val unique = positions.size
        val distances = PROFILES.getValue(script).map { (lang, profile) ->
            var total = 0L
            profile.forEachIndexed { i, t -> total += positions[t]?.let { kotlin.math.abs(it - i).toLong() } ?: MAX_TRIGRAM_DISTANCE.toLong() }
            if (MAX_TRIGRAM_DISTANCE > unique) total -= (MAX_TRIGRAM_DISTANCE - unique).toLong() * MAX_TRIGRAM_DISTANCE
            lang to total.coerceIn(0L, MAX_TOTAL_DISTANCE.toLong())
        }.sortedBy { it.second }
        val maxDist = unique.toLong() * MAX_TRIGRAM_DISTANCE
        return Trigrams(unique, distances.map { (l, d) -> l to (maxDist - d).toDouble() / maxDist.toDouble() })
    }

    private fun combined(script: String, text: String): Pair<String, Double>? {
        val low = lower(text)
        val a = alphabet(script, low)
        val t = trigramScores(script, low)
        val all = LinkedHashSet<String>().apply { a.scores.forEach { add(it.first) }; t.scores.forEach { add(it.first) } }
        val aw = (-(a.count.toDouble() / 300.0) + 2.0 / 3.0).coerceIn(1.0 / 3.0, 2.0 / 3.0)
        val tw = 1.0 - aw
        val am = a.scores.toMap()
        val tm = t.scores.toMap()
        val scores = all.map { l -> l to ((am[l] ?: 0.0) * aw + (tm[l] ?: 0.0) * tw) }.sortedByDescending { it.second }
        val first = scores.firstOrNull() ?: return null
        val conf = scores.getOrNull(1)?.let { confidence(first.second, it.second, t.count) } ?: 1.0
        return first.first to conf
    }

    private fun mandarin(counts: List<Pair<String, Int>>): Pair<String, Double> {
        val c = counts.toMap()
        val m = c["Mandarin"] ?: 0
        val j = (c["Katakana"] ?: 0) + (c["Hiragana"] ?: 0)
        val pct = j.toDouble() / (m + j).toDouble()
        return when {
            pct > 0.2 -> "jpn" to 1.0
            pct > 0.05 -> "jpn" to 0.5
            pct > 0.02 -> "cmn" to 0.5
            else -> "cmn" to 1.0
        }
    }

    /** whatlang::detect, then the gateway's rounding: confidence to 4 decimals, reliable when over 0.9. Null = no script found. */
    fun detect(text: String): Detected? {
        val counts = scriptCounts(text)
        val top = counts.first()
        if (top.second <= 0) return null
        val script = top.first
        val (lang, conf) = when {
            script == "Mandarin" -> mandarin(counts)
            script in MULTI -> combined(script, text) ?: return null
            else -> WhatlangData.SCRIPT_LANGS.getValue(script).single() to 1.0
        }
        return Detected(lang, ISO1[lang], script, Math.round(conf * 1e4) / 1e4, conf > RELIABLE)
    }
}
