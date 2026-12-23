package com.diegonmarcos.cloudsuperintel.specialists

/**
 * #2217 A3 extended grapheme clusters exactly as unicode-segmentation (the crate HF tokenizers uses in the C3 ML Routing
 * gateway) cuts them: its own table ([GraphemeData], generated from the version the gateway locks) and its pair rules
 * (grapheme.rs check_pair: GB3-GB13 with GB9c's InCB=Linker look-back and GB11's emoji ZWJ look-back). Android's
 * BreakIterator follows the phone's ICU, so it is not used: a different cluster changes e5-small's token ids.
 */
internal object Graphemes {
    private const val ANY = 0
    private val CR = GraphemeData.CATS.indexOf("CR")
    private val LF = GraphemeData.CATS.indexOf("LF")
    private val CONTROL = GraphemeData.CATS.indexOf("Control")
    private val EXTEND = GraphemeData.CATS.indexOf("Extend")
    private val EXT_PICT = GraphemeData.CATS.indexOf("Extended_Pictographic")
    private val INCB_CONSONANT = GraphemeData.CATS.indexOf("InCB_Consonant")
    private val L = GraphemeData.CATS.indexOf("L")
    private val LV = GraphemeData.CATS.indexOf("LV")
    private val LVT = GraphemeData.CATS.indexOf("LVT")
    private val PREPEND = GraphemeData.CATS.indexOf("Prepend")
    private val RI = GraphemeData.CATS.indexOf("Regional_Indicator")
    private val SPACING = GraphemeData.CATS.indexOf("SpacingMark")
    private val T = GraphemeData.CATS.indexOf("T")
    private val V = GraphemeData.CATS.indexOf("V")
    private val ZWJ = GraphemeData.CATS.indexOf("ZWJ")

    init {
        require(listOf(CR, LF, CONTROL, EXTEND, EXT_PICT, INCB_CONSONANT, L, LV, LVT, PREPEND, RI, SPACING, T, V, ZWJ).all { it > 0 }) {
            "GraphemeData does not carry every category the rules name"
        }
    }

    fun category(cp: Int): Int {
        var lo = 0
        var hi = GraphemeData.LO.size - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            when {
                cp < GraphemeData.LO[mid] -> hi = mid - 1
                cp > GraphemeData.HI[mid] -> lo = mid + 1
                else -> return GraphemeData.CAT[mid].toInt()
            }
        }
        return ANY
    }

    private fun isLinker(cp: Int): Boolean {
        val r = GraphemeData.INCB_LINKERS
        var i = 0
        while (i < r.size) {
            if (cp >= r[i] && cp <= r[i + 1]) return true
            i += 2
        }
        return false
    }

    /** InCB=Extend: gcb Extend or ZWJ, minus the linkers and U+200C (grapheme.rs is_incb_extend). */
    private fun isIncbExtend(cat: Int, cp: Int): Boolean = (cat == EXTEND || cat == ZWJ) && cp != 0x200C && !isLinker(cp)

    /** Whether there is a boundary between cps[i - 1] and cps[i]. */
    private fun isBreak(cps: IntArray, cats: IntArray, i: Int): Boolean {
        val b = cats[i - 1]
        val a = cats[i]
        if (b == CR && a == LF) return false                                       // GB3
        if (b == CONTROL || b == CR || b == LF) return true                         // GB4
        if (a == CONTROL || a == CR || a == LF) return true                         // GB5
        if (b == L && (a == L || a == V || a == LV || a == LVT)) return false       // GB6
        if ((b == LV || b == V) && (a == V || a == T)) return false                 // GB7
        if ((b == LVT || b == T) && a == T) return false                            // GB8
        if (a == EXTEND || a == ZWJ) return false                                   // GB9
        if (a == SPACING) return false                                              // GB9a
        if (b == PREPEND) return false                                              // GB9b
        if (a == INCB_CONSONANT) {                                                  // GB9c
            var j = i - 1
            while (j >= 0) {
                if (isIncbExtend(cats[j], cps[j])) { j--; continue }
                return !isLinker(cps[j])
            }
            return true
        }
        if (b == ZWJ && a == EXT_PICT) {                                            // GB11
            var j = i - 2
            while (j >= 0) {
                if (cats[j] == EXTEND) { j--; continue }
                return cats[j] != EXT_PICT
            }
            return true
        }
        if (b == RI && a == RI) {                                                   // GB12, GB13
            var n = 0
            var j = i - 1
            while (j >= 0 && cats[j] == RI) { n++; j-- }
            return n % 2 == 0
        }
        return true                                                                 // GB999
    }

    /** The clusters of [s], in order (their concatenation is [s]). */
    fun split(s: String): List<String> {
        if (s.isEmpty()) return emptyList()
        val cps = s.codePoints().toArray()
        val cats = IntArray(cps.size) { category(cps[it]) }
        val out = ArrayList<String>()
        var start = 0 // char index of the current cluster
        var at = Character.charCount(cps[0])
        for (i in 1 until cps.size) {
            if (isBreak(cps, cats, i)) {
                out.add(s.substring(start, at))
                start = at
            }
            at += Character.charCount(cps[i])
        }
        out.add(s.substring(start))
        return out
    }
}
