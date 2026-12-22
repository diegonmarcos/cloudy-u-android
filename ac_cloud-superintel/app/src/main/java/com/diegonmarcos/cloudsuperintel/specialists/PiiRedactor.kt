package com.diegonmarcos.cloudsuperintel.specialists

import org.json.JSONObject
import java.util.regex.Pattern

/**
 * Java regex with the Rust `regex` crate's defaults, so a pattern written for the gateway means the same here: `\d`, `\w`,
 * `\s` and `\b` are Unicode (UNICODE_CHARACTER_CLASS, which also makes `(?i)` Unicode-aware) and only `\n` ends a line
 * for `.`, `^` and `$` (UNIX_LINES).
 */
internal object RustRegex {
    fun compile(p: String): Regex = Pattern.compile(p, Pattern.UNICODE_CHARACTER_CLASS or Pattern.UNIX_LINES).toRegex()
}

/**
 * #2217 A3 `nlp/pii-redact` on the phone: the gateway's c3-ml-core pii.rs, detector for detector and in the same priority
 * order (a span an earlier detector took is never re-matched):
 *   1. URLs whose query carries a token, key, secret, signature, password or code (whole URL)
 *   2. the fleet secret patterns (`_shared/jev-gate/jev-gate.json::redact`, delivered with the device bundle), one-way
 *   3. `known_entities` (exact strings, NAME), 4. e-mail, 5. IBAN (mod 97), 6. cards (Luhn, 13 to 19 digits),
 *   7. Spanish DNI / NIE (check letter), 8. German tax id (ISO 7064 MOD 11,10), 9. IPv4 / IPv6, 10. phones.
 * Offsets in [Found] are UTF-8 byte offsets, as the gateway reports them.
 */
class PiiRedactor(secretPatterns: List<Pair<String, String>>) {
    /** One secret rule: the pattern and its Python-style substitution (`\1` is group 1). */
    private val secrets: List<Pair<Regex, String>> = secretPatterns.map { (re, sub) -> RustRegex.compile(re) to sub }

    private val url = RustRegex.compile("""https?://[^\s<>"'\)\]]+""")
    private val urlSecretKey = RustRegex.compile("""(?i)[?&#;](access_token|token|key|api_key|apikey|secret|sig|signature|password|passwd|pwd|auth|code|session|sid|jwt)=""")
    private val email = RustRegex.compile("""[A-Za-z0-9._%+\-]+@[A-Za-z0-9\-]+(?:\.[A-Za-z0-9\-]+)*\.[A-Za-z]{2,}""")
    private val iban = RustRegex.compile("""\b[A-Z]{2}\d{2}(?: ?[A-Z0-9]{4}){2,7}(?: ?[A-Z0-9]{1,4})?\b""")
    private val card = RustRegex.compile("""\b\d(?:[ \-]?\d){12,18}\b""")
    private val dni = RustRegex.compile("""\b\d{8}[ \-]?[A-Za-z]\b""")
    private val nie = RustRegex.compile("""\b[XYZxyz][ \-]?\d{7}[ \-]?[A-Za-z]\b""")
    private val deTax = RustRegex.compile("""\b[1-9](?: ?\d){10}\b""")
    private val ipv4 = RustRegex.compile("""\b\d{1,3}\.\d{1,3}\.\d{1,3}\.\d{1,3}\b""")
    private val ipv6 = RustRegex.compile("""(?i)(?:[0-9a-f]{0,4}:){2,7}[0-9a-f]{0,4}(?:%[0-9a-z]+)?""")
    private val phoneE164 = RustRegex.compile("""\+\d{1,3}(?:[ .\-]?\(?\d{1,4}\)?){2,6}""")
    private val phoneNational = RustRegex.compile("""\b(?:0\d{2,4}[ /\-]?\d{3,8}(?:[ \-]?\d{2,4})?|[6789]\d{2}(?:[ .\-]?\d{2,3}){3}|[6789]\d{8}|2\d{8})\b""")
    private val phoneBr = RustRegex.compile("""\(\d{2}\) ?9?\d{4}\-?\d{4}""")
    val placeholder = RustRegex.compile("""\[[A-Z]+(?:_[A-Z]+)*_\d+\]""")

    /** A span: char offsets into the text, its kind, and the fixed replacement of a secret. */
    data class Span(val start: Int, val end: Int, val kind: String, val replacement: String?)

    data class Found(val kind: String, val start: Int, val end: Int, val placeholder: String)

    companion object {
        /** The jev-gate `redact` block ({patterns: [{re, sub}]}). */
        fun fromRedactJson(redact: JSONObject): PiiRedactor {
            val ps = redact.optJSONArray("patterns")
            return PiiRedactor((0 until (ps?.length() ?: 0)).map { ps!!.getJSONObject(it).let { p -> p.getString("re") to p.getString("sub") } })
        }

        fun luhnOk(d: List<Int>): Boolean {
            var sum = 0
            d.reversed().forEachIndexed { i, x ->
                var v = x
                if (i % 2 == 1) { v *= 2; if (v > 9) v -= 9 }
                sum += v
            }
            return sum % 10 == 0
        }

        fun ibanOk(s: String): Boolean {
            val c = s.filterNot { it.isWhitespace() }
            if (c.length < 15 || c.length > 34) return false
            val r = c.substring(4) + c.substring(0, 4)
            var rem = 0L
            for (ch in r) {
                val v = when (ch) {
                    in '0'..'9' -> (ch - '0').toLong()
                    in 'A'..'Z' -> (ch - 'A' + 10).toLong()
                    else -> return false
                }
                rem = if (v >= 10) (rem * 100 + v) % 97 else (rem * 10 + v) % 97
            }
            return rem == 1L
        }

        private const val DNI_LETTERS = "TRWAGMYFPDXBNJZSQVHLCKE"

        fun dniOk(s: String): Boolean {
            val digits = s.filter { it in '0'..'9' }
            val letter = s.reversed().firstOrNull { it in 'a'..'z' || it in 'A'..'Z' }?.uppercaseChar() ?: return false
            if (digits.length != 8) return false
            val n = digits.toLongOrNull() ?: return false
            return DNI_LETTERS[(n % 23).toInt()] == letter
        }

        fun nieOk(s: String): Boolean {
            val up = s.filter { it in '0'..'9' || it in 'a'..'z' || it in 'A'..'Z' }.uppercase(java.util.Locale.ROOT)
            if (up.length != 9) return false
            val lead = when (up[0]) { 'X' -> '0'; 'Y' -> '1'; 'Z' -> '2'; else -> return false }
            return dniOk(lead + up.substring(1))
        }

        /** Steuerliche Identifikationsnummer: ISO 7064 MOD 11,10 over the first ten digits, plus the digit-frequency rule. */
        fun deTaxOk(d: List<Int>): Boolean {
            if (d.size != 11 || d[0] == 0) return false
            var product = 10
            for (x in d.subList(0, 10)) {
                var sum = (x + product) % 10
                if (sum == 0) sum = 10
                product = (sum * 2) % 11
            }
            var check = 11 - product
            if (check == 10) check = 0
            val freq = IntArray(10)
            for (x in d.subList(0, 10)) freq[x]++
            return check == d[10] && freq.count { it >= 2 } == 1 && freq.max() <= 3
        }

        /** Rust's Ipv4Addr::from_str: four decimal octets 0..255, no leading zero, no sign. */
        fun ipv4Ok(s: String): Boolean {
            val p = s.split('.')
            if (p.size != 4) return false
            return p.all { o -> o.isNotEmpty() && o.length <= 3 && o.all { it in '0'..'9' } && !(o.length > 1 && o[0] == '0') && o.toInt() <= 255 }
        }

        /** Rust's Ipv6Addr::from_str for the colon-hex forms the detector can match: 8 groups, or fewer with one `::`. */
        fun ipv6Ok(s: String): Boolean {
            if (s.isEmpty()) return false
            fun groups(part: String): List<String>? = if (part.isEmpty()) emptyList() else part.split(':').takeIf { gs -> gs.all { g -> g.length in 1..4 && g.all { it.isDigit() && it < '\u0080' || it in 'a'..'f' || it in 'A'..'F' } } }
            val dbl = s.indexOf("::")
            if (dbl < 0) return groups(s)?.size == 8
            if (s.indexOf("::", dbl + 1) >= 0) return false
            val head = groups(s.substring(0, dbl)) ?: return false
            val tail = groups(s.substring(dbl + 2)) ?: return false
            return head.size + tail.size <= 7
        }

        private fun isAsciiDigit(c: Int) = c in '0'.code..'9'.code

        /** True when a digit sits right before `s` or right after `e`, across at most one separator character. */
        internal fun insideDigitRun(text: String, s: Int, e: Int): Boolean {
            val before = text.substring(0, s).codePoints().toArray().reversed().take(2)
            val after = text.substring(e).codePoints().toArray().take(2)
            fun near(v: List<Int>): Boolean = when {
                v.isNotEmpty() && isAsciiDigit(v[0]) -> true
                v.size >= 2 && v[0] in intArrayOf(' '.code, '-'.code, '.'.code, '/'.code) && isAsciiDigit(v[1]) -> true
                else -> false
            }
            return near(before) || near(after)
        }

        /** Expand a Python-style substitution (`\1`), as the gateway's convert_sub + Captures::expand do: a missing group is "". */
        internal fun expand(sub: String, m: MatchResult): String {
            val out = StringBuilder()
            var i = 0
            while (i < sub.length) {
                val c = sub[i]
                if (c == '\\' && i + 1 < sub.length && sub[i + 1] in '0'..'9') {
                    val g = sub[i + 1] - '0'
                    out.append(if (g < m.groups.size) m.groups[g]?.value.orEmpty() else "")
                    i += 2
                    continue
                }
                out.append(c); i++
            }
            return out.toString()
        }

        /** The UTF-8 byte offset of char offset [i] in [text]. */
        internal fun byteOffset(text: String, i: Int): Int = text.substring(0, i).toByteArray(Charsets.UTF_8).size
    }

    /** Every detection in [text], non-overlapping, sorted by start. */
    fun detect(text: String, known: List<String>): List<Span> {
        val taken = ArrayList<IntRange>()
        val out = ArrayList<Span>()
        fun push(s: Int, e: Int, k: String, rep: String? = null) {
            if (s < e && taken.all { e <= it.first || s >= it.last + 1 }) { taken += s until e; out += Span(s, e, k, rep) }
        }
        for (m in url.findAll(text)) if (urlSecretKey.containsMatchIn(m.value)) push(m.range.first, m.range.last + 1, "URL")
        for ((re, sub) in secrets) for (m in re.findAll(text)) push(m.range.first, m.range.last + 1, "SECRET", expand(sub, m))
        val knownSorted = known.filter { it.codePointCount(0, it.length) >= 2 }.sortedByDescending { it.toByteArray(Charsets.UTF_8).size }
        for (k in knownSorted) {
            var from = 0
            while (true) {
                val i = text.indexOf(k, from)
                if (i < 0) break
                push(i, i + k.length, "NAME")
                from = i + k.length
            }
        }
        for (m in email.findAll(text)) push(m.range.first, m.range.last + 1, "EMAIL")
        for (m in iban.findAll(text)) if (ibanOk(m.value)) push(m.range.first, m.range.last + 1, "IBAN")
        for (m in card.findAll(text)) {
            val d = m.value.filter { it in '0'..'9' }.map { it - '0' }
            if (d.size in 13..19 && luhnOk(d)) push(m.range.first, m.range.last + 1, "CARD")
        }
        for (m in dni.findAll(text)) if (dniOk(m.value)) push(m.range.first, m.range.last + 1, "NATIONAL_ID")
        for (m in nie.findAll(text)) if (nieOk(m.value)) push(m.range.first, m.range.last + 1, "NATIONAL_ID")
        for (m in deTax.findAll(text)) {
            val d = m.value.filter { it in '0'..'9' }.map { it - '0' }
            if (d.size == 11 && deTaxOk(d)) push(m.range.first, m.range.last + 1, "TAX_ID")
        }
        for (m in ipv4.findAll(text)) if (ipv4Ok(m.value)) push(m.range.first, m.range.last + 1, "IP")
        for (m in ipv6.findAll(text)) {
            val core = m.value.substringBefore('%')
            if (core.count { it == ':' } >= 2 && core.any { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' } && ipv6Ok(core)) push(m.range.first, m.range.last + 1, "IP")
        }
        for ((re, national) in listOf(phoneBr to false, phoneE164 to false, phoneNational to true)) {
            for (m in re.findAll(text)) {
                val digits = m.value.count { it in '0'..'9' }
                if (national && insideDigitRun(text, m.range.first, m.range.last + 1)) continue
                if (digits in 9..15) push(m.range.first, m.range.last + 1, "PHONE")
            }
        }
        return out.sortedBy { it.start }
    }

    /** One request's redaction state: the same original always maps to the same placeholder. */
    class Session {
        private val forward = HashMap<String, String>()
        private val reverse = LinkedHashMap<String, String>()
        private val counters = HashMap<String, Int>()
        var count = 0
            private set
        val found = ArrayList<Found>()

        fun redact(r: PiiRedactor, text: String, known: List<String>): String {
            val spans = r.detect(text, known)
            if (spans.isEmpty()) return text
            val out = StringBuilder(text.length)
            var at = 0
            for (sp in spans) {
                out.append(text, at, sp.start)
                val original = text.substring(sp.start, sp.end)
                val ph = sp.replacement ?: forward[original] ?: run {
                    val n = (counters[sp.kind] ?: 0) + 1
                    counters[sp.kind] = n
                    "[${sp.kind}_$n]".also { forward[original] = it; reverse[it] = original }
                }
                found += Found(sp.kind, byteOffset(text, sp.start), byteOffset(text, sp.end), ph)
                count++
                out.append(ph)
                at = sp.end
            }
            out.append(text, at, text.length)
            return out.toString()
        }

        /** Put the originals back (reversible only; secrets were never stored). */
        fun restore(r: PiiRedactor, text: String): String =
            if (reverse.isEmpty()) text else r.placeholder.replace(text) { reverse[it.value] ?: it.value }

        fun map(): Map<String, String> = reverse
    }
}
