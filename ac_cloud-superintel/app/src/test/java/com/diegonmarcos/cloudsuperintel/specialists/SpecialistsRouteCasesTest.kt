package com.diegonmarcos.cloudsuperintel.specialists

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #2217 A3: Cloud SI's tiny specialists give the gateway's answers. `route-cases.json` is the gateway's golden file
 * (infra-ai_c3-ml-routing-api/src/crate/data, run there by c3-ml-core tests/route_cases.rs); `device-bundle.json` is what
 * the gateway serves at GET /v1/experts/device (its prompt-guard rules, the fleet secret patterns, its meta-gate
 * thresholds). test-superintel-c3ml-sync.sh keeps both byte-for-byte equal to the gateway's sources.
 */
class SpecialistsRouteCasesTest {
    private val dir = File("../test/fixtures/c3ml")
    private val cases = JSONObject(File(dir, "route-cases.json").readText())
    private val experts = LocalExperts(LocalExperts.Bundle.parse(File(dir, "device-bundle.json").readText()))

    private fun at(v: Any?, path: String): Any? {
        var cur = v
        for (part in path.split('.')) cur = when (cur) {
            is JSONObject -> if (cur.has(part)) cur.get(part) else return MISSING
            is JSONArray -> part.toIntOrNull()?.takeIf { it in 0 until cur.length() }?.let { cur.get(it) } ?: return MISSING
            else -> return MISSING
        }
        return cur
    }

    private fun same(a: Any?, b: Any?): Boolean = when {
        a is Number && b is Number -> kotlin.math.abs(a.toDouble() - b.toDouble()) < 1e-9
        a == JSONObject.NULL || b == JSONObject.NULL -> a == b
        else -> a == b
    }

    /** Every case, with its failures (empty = it holds). */
    private fun failures(ex: LocalExperts, all: JSONArray): List<String> {
        val out = ArrayList<String>()
        for (i in 0 until all.length()) {
            val c = all.getJSONObject(i)
            val id = c.getString("id")
            val want = c.optString("expect_error").takeIf { c.has("expect_error") }
            val got = runCatching { ex.run(c.getString("task"), c.optJSONObject("payload") ?: JSONObject()) }
            val err = got.exceptionOrNull()
            when {
                err != null && err !is LocalExperts.RouteError -> out += "$id: crashed: $err"
                err is LocalExperts.RouteError && want != null -> if (err.type != want) out += "$id: error ${err.type} want $want"
                err is LocalExperts.RouteError -> out += "$id: unexpected error ${err.type} ${err.message}"
                want != null -> out += "$id: wanted error $want, got ${got.getOrNull()?.first}"
                else -> {
                    val v = got.getOrThrow().first
                    val exp = c.getJSONObject("expect")
                    for (k in exp.keys()) {
                        val g = at(v, k)
                        if (g === MISSING || !same(g, exp.get(k))) out += "$id: $k = ${if (g === MISSING) "absent" else g}, want ${exp.get(k)}"
                    }
                    c.optJSONArray("expect_absent")?.let { a -> for (j in 0 until a.length()) if (v.has(a.getString(j))) out += "$id: ${a.getString(j)} must be absent" }
                }
            }
        }
        return out
    }

    @Test fun everyGatewayCaseHoldsOnThePhone() {
        val all = cases.getJSONArray("cases")
        assertTrue("the golden file keeps its cases (${all.length()})", all.length() >= 40)
        val f = failures(experts, all)
        assertTrue("route-cases failures:\n" + f.joinToString("\n"), f.isEmpty())
    }

    @Test fun everyBuiltInSpecialistHasCases() {
        val tasks = (0 until cases.getJSONArray("cases").length()).map { cases.getJSONArray("cases").getJSONObject(it).getString("task") }.toSet()
        for (t in LocalExperts.TASKS.keys) assertTrue("$t has no golden case", t in tasks)
    }

    @Test fun everyFleetSecretPatternCompilesHere() {
        val ps = LocalExperts.Bundle.parse(File(dir, "device-bundle.json").readText()).redact.getJSONArray("patterns")
        assertTrue("the fleet list has its patterns", ps.length() >= 10)
        PiiRedactor.fromRedactJson(LocalExperts.Bundle.parse(File(dir, "device-bundle.json").readText()).redact)
    }

    @Test fun validatorsMatchTheGateway() {
        assertTrue(PiiRedactor.ibanOk("ES91 2100 0418 4502 0005 1332"))
        assertTrue(PiiRedactor.ibanOk("DE89370400440532013000"))
        assertTrue(!PiiRedactor.ibanOk("DE89370400440532013001"))
        assertTrue(PiiRedactor.luhnOk("4111111111111111".map { it - '0' }))
        assertTrue(!PiiRedactor.luhnOk("4111111111111112".map { it - '0' }))
        assertTrue(PiiRedactor.dniOk("12345678Z") && !PiiRedactor.dniOk("12345678A"))
        assertTrue(PiiRedactor.nieOk("X1234567L") && !PiiRedactor.nieOk("X1234567A"))
        assertTrue(PiiRedactor.deTaxOk("86095742719".map { it - '0' }) && !PiiRedactor.deTaxOk("86095742718".map { it - '0' }))
        assertTrue(PiiRedactor.ipv4Ok("81.44.12.200") && !PiiRedactor.ipv4Ok("81.044.12.200") && !PiiRedactor.ipv4Ok("256.1.1.1"))
        assertTrue(PiiRedactor.ipv6Ok("2001:db8::1") && PiiRedactor.ipv6Ok("::") && !PiiRedactor.ipv6Ok("12:30:45") && !PiiRedactor.ipv6Ok("1::2::3"))
    }

    @Test fun offsetsAreUtf8BytesAsOnTheGateway() {
        val (v, _) = experts.run("nlp/pii-redact", JSONObject().put("text", "móvil 612345678."))
        val e = v.getJSONArray("entities").getJSONObject(0)
        assertEquals(7, e.getInt("start"))   // "móvil " is 7 bytes in UTF-8
        assertEquals(16, e.getInt("end"))
    }

    @Test fun languageScoresAreWhatlangs() {
        val d = LangDetect.detect("Ihre Bestellung wurde versandt und wird morgen Nachmittag zugestellt.")!!
        assertEquals("deu", d.lang); assertEquals("Latin", d.script)
        assertEquals("ukr", LangDetect.detect("Та нічого, все нормально. А в тебе як?")!!.lang)   // whatlang's own test
        assertEquals("spa", LangDetect.detect("Además de todo lo anteriormente dicho, también encontramos...")!!.lang)   // whatlang's own test
        assertEquals("tgl", LangDetect.detect("I am begging pardon")!!.lang)   // whatlang's own test (no filter list)
        assertEquals("jpn", LangDetect.detect("こんにちは、元気ですか")!!.lang)
        assertEquals(null, LangDetect.detect("1234 !!"))
        WhatlangData.PROFILES.values.flatten().forEach { (code, s) -> assertEquals(code, WhatlangData.PROFILE_SIZES.getValue(code), LangDetect.trigrams(s).size) }
    }

    /** The golden check is not vacuous: a planted wrong expectation and a planted detector loss are both caught. */
    @Test fun plantedDefectsAreCaught() {
        val all = JSONArray(cases.getJSONArray("cases").toString())
        all.getJSONObject(0).getJSONObject("expect").put("lang", "fra")
        assertTrue(failures(experts, all).any { it.startsWith("lang-en: lang") })
        val bundle = JSONObject(File(dir, "device-bundle.json").readText())
        bundle.getJSONObject("redact").put("patterns", JSONArray())
        val blind = LocalExperts(LocalExperts.Bundle.parse(bundle.toString()))
        assertTrue(failures(blind, cases.getJSONArray("cases")).any { it.startsWith("pii-secret-openrouter:") })
    }

    private companion object { val MISSING = Any() }
}
