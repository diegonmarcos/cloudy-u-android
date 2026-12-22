package com.diegonmarcos.cloudsuperintel.specialists

import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.util.Base64

/**
 * #2217 A3 `nlp/prompt-guard` on the phone: the gateway's c3-ml-core guard.rs over the SAME declared rule list
 * (`data/prompt-guard.json`, delivered with the device bundle). Score = 1 - prod(1 - weight) over the matched rules,
 * plus the structural detectors (zero-width characters, a base64 run that decodes to a rule hit, role markers).
 * Advisory: nothing is refused on it.
 */
class PromptGuard private constructor(
    private val version: Int,
    private val rules: List<Triple<String, Double, Regex>>,
    private val suspicious: Double,
    private val likely: Double,
    private val zeroWidth: Pair<Double, Int>,
    private val encoded: Pair<Double, Int>,
    private val roleMarkers: Pair<Double, Int>,
) {
    data class Verdict(val score: Double, val verdict: String, val flags: List<String>, val rulesVersion: Int)

    companion object {
        private val B64 = RustRegex.compile("[A-Za-z0-9+/]{40,}={0,2}")
        private val ROLE_MARKER = RustRegex.compile("(?im)^\\s*(system|assistant|user|developer)\\s*:")

        /** The declaration; a weight outside (0, 1) or a rule that does not compile is an error, as on the gateway. */
        fun fromJson(s: String): PromptGuard {
            val d = JSONObject(s)
            val rs = d.getJSONArray("rules")
            val rules = (0 until rs.length()).map { i ->
                val r = rs.getJSONObject(i)
                val id = r.getString("id")
                val w = r.getDouble("weight")
                require(w > 0.0 && w < 1.0) { "rule $id: weight must be in (0, 1)" }
                Triple(id, w, RustRegex.compile("(?i)" + r.getString("re")))
            }
            val t = d.getJSONObject("thresholds")
            val st = d.getJSONObject("structural")
            fun wc(k: String, n: String) = st.getJSONObject(k).let { it.getDouble("weight") to it.getInt(n) }
            return PromptGuard(
                d.getInt("version"), rules, t.getDouble("suspicious"), t.getDouble("likely_injection"),
                wc("zero_width", "min_count"), wc("encoded_payload", "min_len"), wc("role_markers", "min_count"),
            )
        }

        private fun strictUtf8(b: ByteArray): String? = runCatching {
            Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(b)).toString()
        }.getOrNull()

        /** base64 STANDARD with padding indifferent and trailing bits allowed (the gateway's LENIENT engine). */
        internal fun lenientB64(s: String): ByteArray? {
            val body = s.trimEnd('=')
            if (body.length % 4 == 1) return null
            return runCatching { Base64.getDecoder().decode(body) }.getOrNull()
        }
    }

    private fun ruleHits(text: String): List<Pair<String, Double>> = rules.filter { it.third.containsMatchIn(text) }.map { it.first to it.second }

    fun score(text: String): Verdict {
        val hits = ruleHits(text).toMutableList()
        val zw = text.codePoints().filter { it == 0x200B || it == 0x200C || it == 0x200D || it == 0x2060 || it == 0xFEFF }.count()
        if (zw >= zeroWidth.second) hits += "zero_width" to zeroWidth.first
        for (m in B64.findAll(text)) {
            if (m.value.length < encoded.second) continue
            val decoded = lenientB64(m.value)?.let { strictUtf8(it) } ?: continue
            if (ruleHits(decoded).isNotEmpty()) { hits += "encoded_payload" to encoded.first; break }
        }
        if (ROLE_MARKER.findAll(text).count() >= roleMarkers.second) hits += "role_markers" to roleMarkers.first
        val keep = hits.fold(1.0) { acc, h -> acc * (1.0 - h.second) }
        val score = Math.round((1.0 - keep) * 1e4) / 1e4
        val verdict = if (score >= likely) "likely_injection" else if (score >= suspicious) "suspicious" else "ok"
        return Verdict(score, verdict, hits.map { it.first }, version)
    }
}

/** #2217 A3 `tabular/meta-gate` on the phone: c3-ml-core metagate.rs with the gateway's declared thresholds. */
object MetaGate {
    data class Thresholds(val minConfidence: Double, val minMargin: Double, val maxPiiForEscalation: Int, val requireReliableLanguage: Boolean) {
        companion object {
            fun fromJson(o: JSONObject) = Thresholds(
                o.getDouble("min_confidence"), o.getDouble("min_margin"), o.getInt("max_pii_for_escalation"), o.optBoolean("require_reliable_language", false),
            )
        }
    }

    data class Features(val confidence: Double, val margin: Double?, val piiCount: Int, val textLen: Int, val langReliable: Boolean?)
    data class Decision(val escalate: Boolean, val reasons: List<String>, val mode: String)

    private fun f3(x: Double) = String.format(java.util.Locale.ROOT, "%.3f", x)

    fun decide(t: Thresholds, f: Features): Decision {
        val reasons = ArrayList<String>()
        if (f.confidence < t.minConfidence) reasons += "confidence ${f3(f.confidence)} under ${f3(t.minConfidence)}"
        f.margin?.let { if (it < t.minMargin) reasons += "margin ${f3(it)} under ${f3(t.minMargin)}" }
        if (t.requireReliableLanguage && f.langReliable == false) reasons += "language detection not reliable"
        var escalate = reasons.isNotEmpty()
        if (escalate && f.piiCount > t.maxPiiForEscalation) {
            reasons += "pii_count ${f.piiCount} over ${t.maxPiiForEscalation}: kept local"
            escalate = false
        }
        return Decision(escalate, reasons, "thresholds")
    }
}
