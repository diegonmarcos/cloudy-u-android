package com.diegonmarcos.cloudsuperintel.specialists

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream

/**
 * #2217 A3 reads e5-small's tokenizer.json (17 MB) without building it as objects: one pass over the UTF-8 bytes streams
 * model.vocab straight into [E5Tokenizer]'s flat arrays (a piece's bytes, its end, its score) and takes the charsmap
 * string aside; the rest (a few kB once those two are blanked) is read with org.json and checked to be exactly the
 * pipeline E5Tokenizer ports. Any other pipeline is refused, never approximated.
 */
internal object TokenizerJson {
    class Read(
        val arena: ByteArray,
        val ends: IntArray,
        val scores: DoubleArray,
        val unkId: Int?,
        val byteFallback: Boolean,
        val charsmap: String,
        val added: List<Pair<String, Int>>,
        val bos: Int,
        val eos: Int,
    )

    private class Scanner(val b: ByteArray) {
        var i = 0
        val skeleton = ByteArrayOutputStream(64 * 1024)
        val arena = ByteArrayOutputStream(8 * 1024 * 1024)
        var ends = IntArray(1 shl 18)
        var scores = DoubleArray(1 shl 18)
        var n = 0
        var charsmap: String? = null

        fun ws() {
            while (i < b.size && (b[i] == SP || b[i] == NL || b[i] == CR || b[i] == TAB)) i++
        }

        fun fail(what: String): Nothing = throw IllegalArgumentException("tokenizer.json: $what at byte $i")

        fun expect(c: Char) {
            ws()
            if (i >= b.size || b[i] != c.code.toByte()) fail("expected '$c'")
            i++
        }

        /** A JSON string starting at [i] ('"'), decoded to UTF-8 bytes. */
        fun stringBytes(): ByteArray {
            if (b[i] != '"'.code.toByte()) fail("expected a string")
            i++
            val out = ByteArrayOutputStream()
            while (true) {
                if (i >= b.size) fail("unterminated string")
                val c = b[i].toInt() and 0xFF
                when (c) {
                    '"'.code -> { i++; return out.toByteArray() }
                    '\\'.code -> {
                        val e = b[i + 1].toInt().toChar()
                        i += 2
                        when (e) {
                            '"' -> out.write('"'.code)
                            '\\' -> out.write('\\'.code)
                            '/' -> out.write('/'.code)
                            'b' -> out.write(8)
                            'f' -> out.write(12)
                            'n' -> out.write(10)
                            'r' -> out.write(13)
                            't' -> out.write(9)
                            'u' -> {
                                var cp = hex4()
                                if (cp in 0xD800..0xDBFF && i + 1 < b.size && b[i] == '\\'.code.toByte() && b[i + 1] == 'u'.code.toByte()) {
                                    i += 2
                                    val lo = hex4()
                                    if (lo !in 0xDC00..0xDFFF) fail("bad surrogate pair")
                                    cp = 0x10000 + ((cp - 0xD800) shl 10) + (lo - 0xDC00)
                                }
                                out.write(String(Character.toChars(cp)).toByteArray(Charsets.UTF_8))
                            }
                            else -> fail("bad escape")
                        }
                    }
                    else -> { out.write(c); i++ }
                }
            }
        }

        fun hex4(): Int {
            val v = String(b, i, 4, Charsets.US_ASCII).toInt(16)
            i += 4
            return v
        }

        fun number(): Double {
            val s = i
            while (i < b.size && b[i].toInt().toChar().let { it == '-' || it == '+' || it == '.' || it == 'e' || it == 'E' || it in '0'..'9' }) i++
            return String(b, s, i - s, Charsets.US_ASCII).toDouble()
        }

        /** Copy one value at [i] to the skeleton, intercepting model.vocab and the Precompiled charsmap. */
        fun value(path: List<String>) {
            ws()
            when (b[i].toInt().toChar()) {
                '{' -> {
                    i++
                    skeleton.write('{'.code)
                    ws()
                    var first = true
                    while (b[i] != '}'.code.toByte()) {
                        if (!first) { expect(','); skeleton.write(','.code) }
                        first = false
                        ws()
                        val k = String(stringBytes(), Charsets.UTF_8)
                        skeleton.write(JSONObject.quote(k).toByteArray(Charsets.UTF_8))
                        expect(':')
                        skeleton.write(':'.code)
                        ws()
                        val p = path + k
                        when {
                            p == VOCAB_PATH -> { vocab(); skeleton.write("[]".toByteArray()) }
                            k == "precompiled_charsmap" && path.size == 3 && path[0] == "normalizer" -> {
                                charsmap = String(stringBytes(), Charsets.UTF_8)
                                skeleton.write("\"\"".toByteArray())
                            }
                            else -> value(p)
                        }
                        ws()
                    }
                    i++
                    skeleton.write('}'.code)
                }
                '[' -> {
                    i++
                    skeleton.write('['.code)
                    ws()
                    var idx = 0
                    while (b[i] != ']'.code.toByte()) {
                        if (idx > 0) { expect(','); skeleton.write(','.code) }
                        value(path + idx.toString())
                        idx++
                        ws()
                    }
                    i++
                    skeleton.write(']'.code)
                }
                '"' -> {
                    val s = i
                    stringBytes()
                    skeleton.write(b, s, i - s)
                }
                else -> {
                    val s = i
                    while (i < b.size && b[i] != ','.code.toByte() && b[i] != '}'.code.toByte() && b[i] != ']'.code.toByte() && b[i] > SP) i++
                    skeleton.write(b, s, i - s)
                }
            }
        }

        /** model.vocab: [[piece, score], ...] into the arena, ends and scores. */
        fun vocab() {
            expect('[')
            ws()
            while (b[i] != ']'.code.toByte()) {
                if (n > 0) expect(',')
                expect('[')
                ws()
                val piece = stringBytes()
                expect(',')
                ws()
                val score = number()
                expect(']')
                if (n == ends.size) { ends = ends.copyOf(n * 2); scores = scores.copyOf(n * 2) }
                arena.write(piece)
                ends[n] = arena.size()
                scores[n] = score
                n++
                ws()
            }
            i++
        }
    }

    private const val SP = ' '.code.toByte()
    private const val NL = '\n'.code.toByte()
    private const val CR = '\r'.code.toByte()
    private const val TAB = '\t'.code.toByte()
    private val VOCAB_PATH = listOf("model", "vocab")

    fun read(json: ByteArray): Read {
        val s = Scanner(json)
        s.value(emptyList())
        val o = JSONObject(String(s.skeleton.toByteArray(), Charsets.UTF_8))
        val model = o.getJSONObject("model")
        require(model.getString("type") == "Unigram") { "model type ${model.getString("type")} is not Unigram" }
        val norm = o.getJSONObject("normalizer")
        val seq = norm.optJSONArray("normalizers")
        require(norm.getString("type") == "Sequence" && seq != null && seq.length() == 2 &&
            seq.getJSONObject(0).getString("type") == "Precompiled" && s.charsmap != null &&
            seq.getJSONObject(1).let { r -> r.length() == 3 && r.optString("type") == "Replace" && r.optString("content") == " " &&
                r.optJSONObject("pattern")?.let { it.length() == 1 && it.optString("Regex") == " {2,}" } == true }) {
            "normalizer is not Sequence[Precompiled, Replace(' {2,}' -> ' ')]"
        }
        val pre = o.getJSONObject("pre_tokenizer")
        require(pre.getString("type") == "Metaspace" && pre.getString("replacement") == "\u2581" &&
            (pre.optBoolean("add_prefix_space", false) || pre.optString("prepend_scheme") == "always") && pre.optBoolean("split", true)) {
            "pre_tokenizer is not Metaspace(U+2581, prepend always, split)"
        }
        val post = o.getJSONObject("post_processor")
        val single = post.getJSONArray("single")
        val shape = (0 until single.length()).map { single.getJSONObject(it) }
        require(post.getString("type") == "TemplateProcessing" && shape.size == 3 &&
            shape[0].optJSONObject("SpecialToken")?.optString("id") == "<s>" &&
            shape[1].optJSONObject("Sequence")?.optString("id") == "A" &&
            shape[2].optJSONObject("SpecialToken")?.optString("id") == "</s>") { "post_processor is not <s> A </s>" }
        val sp = post.getJSONObject("special_tokens")
        fun specialId(k: String): Int {
            val ids: JSONArray = sp.getJSONObject(k).getJSONArray("ids")
            require(ids.length() == 1) { "special token $k has ${ids.length()} ids" }
            return ids.getInt(0)
        }
        require(o.isNull("truncation") && o.isNull("padding")) { "tokenizer.json declares truncation or padding" }
        val at = o.getJSONArray("added_tokens")
        val added = (0 until at.length()).map { at.getJSONObject(it) }.map { a ->
            require(a.getBoolean("special") && !a.getBoolean("normalized") && !a.getBoolean("lstrip") && !a.getBoolean("rstrip") && !a.getBoolean("single_word")) {
                "added token ${a.getString("content")} is not a plain special token"
            }
            a.getString("content") to a.getInt("id")
        }
        return Read(s.arena.toByteArray(), s.ends.copyOf(s.n), s.scores.copyOf(s.n), if (model.isNull("unk_id")) null else model.getInt("unk_id"),
            model.optBoolean("byte_fallback", false), s.charsmap!!, added, specialId("<s>"), specialId("</s>"))
    }
}
