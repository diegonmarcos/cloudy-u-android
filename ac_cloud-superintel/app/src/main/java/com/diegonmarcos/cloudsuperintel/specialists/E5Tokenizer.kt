package com.diegonmarcos.cloudsuperintel.specialists

import org.json.JSONObject
import java.io.File
import java.util.Base64

/**
 * #2217 A3 e5-small's tokenizer on the phone: the C3 ML Routing gateway's (HF tokenizers 0.22.2 around its compact
 * Unigram, src/unigram.rs), step for step, so a vector made here is the gateway's vector.
 *
 * The pipeline tokenizer.json declares, each as HF runs it:
 *  - added tokens (`<s>`, `<pad>`, `</s>`, `<unk>`, `<mask>`; special, not normalised) are cut out of the raw text first,
 *    leftmost-longest;
 *  - normalizer Sequence: Precompiled (the SentencePiece charsmap: a Darts double-array trie plus a blob of normalised
 *    strings) over extended grapheme clusters ([Graphemes]: a cluster under 6 bytes is looked up as ONE key, and the
 *    trie's first, shortest, prefix match wins, as spm_precompiled does), then Replace ` {2,}` -> ` `;
 *  - pre-tokenizer Metaspace (replacement U+2581, prepend always, split MergedWithNext);
 *  - model Unigram (HF encode_optimized: candidates by increasing length, a node is replaced only by a strictly better
 *    path, the unknown fallback at min_score - 10 only when no single-character piece starts there, unknowns fused on
 *    the way back; equal pieces keep the LAST id), over flat storage (one byte arena, ends, scores, an open-addressing
 *    table): about 8 MB, never HF's 251 MiB trie;
 *  - post-processor TemplateProcessing single = `<s>` A `</s>`.
 * Gates (SpecialistsE5TokenizerTest): the gateway's canary file and the HF-made parity digests of tests/g4.rs's inputs
 * (test/fixtures/c3ml, kept equal to the gateway's by test-superintel-c3ml-sync.sh); each [Mutant] must fail them.
 * [selfCheck] runs the canary at every load: a tokenizer that disagrees is never used (fail closed, as the gateway).
 */
class E5Tokenizer private constructor(
    private val trie: IntArray,
    private val normalized: ByteArray,
    private val arena: ByteArray,
    private val ends: IntArray,
    private val scores: DoubleArray,
    private val table: IntArray,
    private val unkId: Int,
    private val minScore: Double,
    private val maxLen: Int,
    private val byteFallback: Boolean,
    private val added: List<Pair<String, Int>>,
    private val bos: Int,
    private val eos: Int,
    private val mutant: Mutant,
) {
    /** Deliberate faults, used only by the parity tests to prove the gates catch them. */
    enum class Mutant {
        NONE,
        /** An equal-scoring later candidate replaces the earlier one (`>=` for `>`). */
        TIE_BREAK_LATER,
        /** Unknown characters are not fused into one token. */
        NO_FUSE_UNK,
        /** The longest piece cannot be matched (lookup bounded one byte short). */
        MAX_LEN_SHORT,
        /** The Precompiled normalizer walks code points, not grapheme clusters. */
        NO_GRAPHEMES,
        /** The Replace ` {2,}` normalizer is skipped. */
        NO_SPACE_COLLAPSE,
    }

    val vocabSize: Int get() = scores.size

    /** The bytes the model holds (arena, ends, scores, table): a ratchet in the tests, about 8 MB. */
    val heapBytes: Long get() = arena.size + ends.size * 4L + scores.size * 8L + table.size * 4L

    /** The ids e5-small is fed for [text] (special tokens added, no truncation: the embedder cuts at its max_tokens). */
    fun encode(text: String): IntArray {
        val out = IntArrayBuilder()
        out.add(bos)
        for ((seg, id) in splitAdded(text)) {
            if (id >= 0) { out.add(id); continue }
            val n = normalize(seg)
            if (n.isEmpty()) continue
            var s = n.replace(' ', META)
            if (!s.startsWith(META)) s = META + s
            var start = 0
            for (i in 1..s.length) {
                if (i == s.length || s[i] == META) {
                    if (i > start) unigram(s.substring(start, i).toByteArray(Charsets.UTF_8), out)
                    start = i
                }
            }
        }
        out.add(eos)
        return out.toArray()
    }

    // ── added tokens ──
    private fun splitAdded(t: String): List<Pair<String, Int>> {
        val out = ArrayList<Pair<String, Int>>()
        var i = 0
        var last = 0
        while (i < t.length) {
            val m = added.firstOrNull { t.startsWith(it.first, i) }
            if (m != null) {
                if (last < i) out.add(t.substring(last, i) to -1)
                out.add(m)
                i += m.first.length
                last = i
            } else i++
        }
        if (last < t.length) out.add(t.substring(last) to -1)
        return out
    }

    // ── Precompiled + Replace ──
    private fun offset(u: Int): Int = (u ushr 10) shl ((u and (1 shl 9)) ushr 6)

    /** spm_precompiled transform: the normalised string of the FIRST (shortest) prefix of [key] the trie holds, or null. */
    private fun transform(key: ByteArray): String? {
        var pos = 0
        var u = trie[pos]
        pos = pos xor offset(u)
        for (b in key) {
            val c = b.toInt() and 0xFF
            if (c == 0) break
            pos = pos xor c
            if (pos < 0 || pos >= trie.size) return null
            u = trie[pos]
            if ((u and (Int.MIN_VALUE or 0xFF)) != c) return null
            pos = pos xor offset(u)
            if ((u ushr 8) and 1 == 1) {
                val at = trie[pos] and 0x7FFFFFFF
                var end = at
                while (end < normalized.size && normalized[end] != 0.toByte()) end++
                return String(normalized, at, end - at, Charsets.UTF_8)
            }
        }
        return null
    }

    internal fun normalize(s: String): String {
        val out = StringBuilder(s.length)
        val clusters = if (mutant == Mutant.NO_GRAPHEMES) s.codePoints().toArray().map { String(Character.toChars(it)) } else Graphemes.split(s)
        for (g in clusters) {
            val gb = g.toByteArray(Charsets.UTF_8)
            if (gb.size < 6) {
                val n = transform(gb)
                if (n != null) { out.append(n); continue }
            }
            var i = 0
            while (i < g.length) {
                val cp = g.codePointAt(i)
                val ch = String(Character.toChars(cp))
                out.append(transform(ch.toByteArray(Charsets.UTF_8)) ?: ch)
                i += Character.charCount(cp)
            }
        }
        return if (mutant == Mutant.NO_SPACE_COLLAPSE) out.toString() else SPACES.replace(out, " ")
    }

    // ── Unigram ──
    private fun hash(b: ByteArray, from: Int, to: Int): Long {
        var h = -0x340d631b7bdddcdbL // 0xcbf29ce484222325, FNV-1a 64
        for (i in from until to) {
            h = h xor (b[i].toLong() and 0xFF)
            h *= 0x100000001b3L
        }
        return h
    }

    private fun pieceEquals(id: Int, b: ByteArray, from: Int, to: Int): Boolean {
        val start = if (id == 0) 0 else ends[id - 1]
        val len = ends[id] - start
        if (len != to - from) return false
        for (k in 0 until len) if (arena[start + k] != b[from + k]) return false
        return true
    }

    private fun lookup(b: ByteArray, from: Int, to: Int): Int {
        val mask = table.size - 1
        var i = (hash(b, from, to).toInt()) and mask
        while (true) {
            val slot = table[i]
            if (slot == 0) return -1
            if (pieceEquals(slot - 1, b, from, to)) return slot - 1
            i = (i + 1) and mask
        }
    }

    private fun utf8Len(lead: Int): Int = when {
        lead < 0x80 -> 1
        lead < 0xE0 -> 2
        lead < 0xF0 -> 3
        else -> 4
    }

    private fun unigram(b: ByteArray, out: IntArrayBuilder) {
        val size = b.size
        if (size == 0) return
        val bestId = IntArray(size + 1)
        val bestScore = DoubleArray(size + 1)
        val startsAt = IntArray(size + 1) { -1 }
        val unkScore = minScore - K_UNK_PENALTY
        val ml = if (mutant == Mutant.MAX_LEN_SHORT) maxOf(0, maxLen - 1) else maxLen
        fun better(cand: Double, node: Int) =
            startsAt[node] < 0 || (if (mutant == Mutant.TIE_BREAK_LATER) cand >= bestScore[node] else cand > bestScore[node])
        var st = 0
        while (st < size) {
            val here = bestScore[st]
            val mblen = utf8Len(b[st].toInt() and 0xFF)
            var single = false
            for (len in 1..minOf(ml, size - st)) {
                val id = lookup(b, st, st + len)
                if (id < 0) continue
                val cand = scores[id] + here
                val node = st + len
                if (better(cand, node)) { bestScore[node] = cand; startsAt[node] = st; bestId[node] = id }
                if (!single && len == mblen) single = true
            }
            if (!single) {
                require(unkId >= 0) { "Encountered an unknown token but `unk_id` is missing" }
                val node = st + mblen
                val cand = unkScore + here
                if (better(cand, node)) { bestScore[node] = cand; startsAt[node] = st; bestId[node] = unkId }
            }
            st += mblen
        }
        // Back from the end: [from, to) byte spans, unknown runs fused.
        val spans = ArrayList<IntArray>()
        val fuse = mutant != Mutant.NO_FUSE_UNK
        var e = size
        var unkEnd = -1
        var unkStart = -1
        while (e > 0) {
            val s = startsAt[e]
            if (fuse && bestId[e] == unkId) {
                if (unkEnd < 0) unkEnd = e
                unkStart = s
            } else {
                if (unkEnd >= 0) { spans.add(intArrayOf(unkStart, unkEnd)); unkEnd = -1 }
                spans.add(intArrayOf(s, e))
            }
            e = s
        }
        if (unkEnd >= 0) spans.add(intArrayOf(unkStart, unkEnd))
        for (k in spans.indices.reversed()) {
            val (from, to) = spans[k][0] to spans[k][1]
            val id = lookup(b, from, to)
            if (id >= 0) { out.add(id); continue }
            if (byteFallback) {
                val ids = (from until to).map { lookup(("<0x%02X>".format(b[it].toInt() and 0xFF)).toByteArray(Charsets.UTF_8)) }
                if (ids.all { it >= 0 }) { ids.forEach(out::add); continue }
            }
            require(unkId >= 0) { "Encountered an unknown token but `unk_id` is missing" }
            out.add(unkId)
        }
    }

    private fun lookup(b: ByteArray): Int = lookup(b, 0, b.size)

    internal class IntArrayBuilder {
        private var a = IntArray(64)
        private var n = 0
        fun add(x: Int) { if (n == a.size) a = a.copyOf(n * 2); a[n++] = x }
        fun toArray(): IntArray = a.copyOf(n)
    }

    /** A canary case: a text and the ids HF's tokenizer gave it (data/e5-tokenizer-canary.json of the gateway). */
    data class CanaryCase(val text: String, val ids: IntArray)

    companion object {
        /** HF's K_UNK_PENALTY (tokenizers models/unigram/model.rs). */
        private const val K_UNK_PENALTY = 10.0
        private const val META = '\u2581'
        private val SPACES = Regex(" {2,}")

        /** Load tokenizer.json (the e5-small file the gateway serves). Refuses any pipeline other than the one ported here. */
        fun load(file: File, mutant: Mutant = Mutant.NONE): E5Tokenizer = load(file.readBytes(), mutant)

        fun load(json: ByteArray, mutant: Mutant = Mutant.NONE): E5Tokenizer {
            val r = TokenizerJson.read(json)
            val cm = Base64.getDecoder().decode(r.charsmap)
            val tsize = (cm[0].toInt() and 0xFF) or ((cm[1].toInt() and 0xFF) shl 8) or ((cm[2].toInt() and 0xFF) shl 16) or ((cm[3].toInt() and 0xFF) shl 24)
            require(tsize > 0 && tsize % 4 == 0 && 4 + tsize <= cm.size) { "precompiled_charsmap: bad trie size $tsize" }
            val trie = IntArray(tsize / 4) { i ->
                val o = 4 + i * 4
                (cm[o].toInt() and 0xFF) or ((cm[o + 1].toInt() and 0xFF) shl 8) or ((cm[o + 2].toInt() and 0xFF) shl 16) or ((cm[o + 3].toInt() and 0xFF) shl 24)
            }
            val normalized = cm.copyOfRange(4 + tsize, cm.size)
            val n = r.scores.size
            if (r.unkId != null) require(n > 0 && r.unkId < n) { "unk_id out of the vocabulary" }
            var cap = 1
            while (cap < maxOf(n, 1) * 2) cap = cap shl 1
            val min = r.scores.minOrNull() ?: Double.POSITIVE_INFINITY
            var maxLen = 0
            for (i in 0 until n) maxLen = maxOf(maxLen, r.ends[i] - (if (i == 0) 0 else r.ends[i - 1]))
            val special = r.added.sortedByDescending { it.first.length }
            val t = E5Tokenizer(trie, normalized, r.arena, r.ends, r.scores, IntArray(cap), r.unkId ?: -1, min, maxLen, r.byteFallback, special,
                r.bos, r.eos, mutant)
            for (id in 0 until n) t.insert(id)
            return t
        }

        /** The canary file (gateway data/e5-tokenizer-canary.json): its tokenizer sha256 and cases. */
        fun canary(json: String): Pair<String, List<CanaryCase>> {
            val o = JSONObject(json)
            val a = o.getJSONArray("cases")
            return o.getString("tokenizer_sha256") to (0 until a.length()).map { i ->
                val c = a.getJSONObject(i)
                val ids = c.getJSONArray("ids")
                CanaryCase(c.getString("text"), IntArray(ids.length()) { ids.getInt(it) })
            }
        }

        /** Encode every canary text and compare with the baked ids: the case count, or the failure (e5-small is refused). */
        fun selfCheck(t: E5Tokenizer, cases: List<CanaryCase>): Result<Int> {
            for ((i, c) in cases.withIndex()) {
                val got = runCatching { t.encode(c.text) }.getOrElse { return Result.failure(IllegalStateException("tokenizer self-check: canary $i: ${it.message}")) }
                if (!got.contentEquals(c.ids)) return Result.failure(IllegalStateException(
                    "tokenizer self-check failed: canary $i gave ${got.size} ids that differ from the ${c.ids.size} baked at build time; e5-small is refused until this is fixed"))
            }
            return Result.success(cases.size)
        }
    }

    private fun insert(id: Int) {
        val start = if (id == 0) 0 else ends[id - 1]
        val mask = table.size - 1
        var i = hash(arena, start, ends[id]).toInt() and mask
        while (true) {
            val slot = table[i]
            if (slot == 0 || pieceEquals(slot - 1, arena, start, ends[id])) { table[i] = id + 1; return }
            i = (i + 1) and mask
        }
    }
}
