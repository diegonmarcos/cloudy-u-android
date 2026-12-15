package com.diegonmarcos.cloudc3.pages

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull

/**
 * #2119 Obsv > Health > Probes (Ping URL | Ping IP | Probe service | Probe API) and Checks, the pure half (no Android; ProbesModelTest
 * runs it as it is): the declared modes (build.json ui.sections[ops] pages[ops_health] pages[...] `probe` / `source`), the request the
 * phone sends to c3-infra-api POST /tests/probe/run, its answer, the targets of GET /tests/probe/targets and the check table of
 * GET /tests/checks (the data of the Tests suites).
 */
object Probes {
    const val URL = "url"; const val IP = "ip"; const val SERVICE = "service"; const val API = "api"
    val MODES = listOf(URL, IP, SERVICE, API)
    val METHODS = listOf("GET", "HEAD", "POST", "PUT", "DELETE", "OPTIONS")
    const val TARGETS_PATH = "/tests/probe/targets"

    /** Every field of an answer, in the order the result lists them (the parity test proves each one is drawn). */
    val RESULT_FIELDS = listOf("state", "reason", "http", "latency_ms", "tls_days", "checked_at", "checks")

    data class Check(val name: String, val ok: Boolean?, val value: String)
    data class Result(val kind: String, val target: String, val state: String, val reason: String?, val http: Long?, val latencyMs: Long?, val tlsDays: Long?, val checkedAt: Long?, val checks: List<Check>)
    data class UrlTarget(val id: String, val label: String, val url: String)
    data class IpTarget(val id: String, val label: String, val ip: String, val port: Int)
    data class ServiceTarget(val id: String, val label: String, val section: String, val kind: String, val probes: Long)
    data class Targets(val urls: List<UrlTarget>, val ips: List<IpTarget>, val services: List<ServiceTarget>)

    private val json = Json { ignoreUnknownKeys = true }
    private fun JsonObject.s(k: String): String = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull.orEmpty()
    private fun JsonObject.sn(k: String): String? = s(k).takeIf { it.isNotEmpty() }
    private fun JsonObject.l(k: String): Long? = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.let { it.longOrNull ?: it.contentOrNull?.toDoubleOrNull()?.toLong() }
    private fun JsonObject.a(k: String): List<JsonElement> = (this[k] as? JsonArray).orEmpty()

    /** The mode a declared page runs: `probe` of the page (ops_health_probe_url -> url), validated against [MODES]. */
    fun modeOf(declared: String?): String = declared?.takeIf { it in MODES } ?: URL

    private fun esc(v: String) = buildString { v.forEach { c -> when (c) { '"' -> append("\\\""); '\\' -> append("\\\\"); '\n' -> append("\\n"); '\r' -> append("\\r"); '\t' -> append("\\t"); else -> if (c < ' ') append(String.format("\\u%04x", c.code)) else append(c) } } }

    /** The request body of one probe; a blank target or a bad port/status/method is refused before it leaves the phone (returns null with the reason). */
    fun requestJson(mode: String, target: String, port: String = "", method: String = "GET", expectStatus: String = "", jsonPath: String = "", jsonEquals: String = ""): Pair<String?, String?> {
        val t = target.trim()
        if (mode !in MODES) return null to "mode"
        if (t.isEmpty()) return null to "target"
        val parts = mutableListOf("\"kind\":\"$mode\"", "\"target\":\"${esc(t)}\"")
        if (mode == IP) {
            val p = port.trim().ifEmpty { "22" }.toIntOrNull()
            if (p == null || p !in 1..65535) return null to "port"
            parts += "\"port\":$p"
        }
        if (mode == API) {
            val m = method.uppercase()
            if (m !in METHODS) return null to "method"
            parts += "\"method\":\"$m\""
            val st = expectStatus.trim()
            if (st.isNotEmpty()) { val n = st.toIntOrNull(); if (n == null || n !in 100..599) return null to "status"; parts += "\"expect_status\":$n" }
            if (jsonPath.isNotBlank()) {
                val eq = jsonEquals.trim()
                // the expected value is JSON when it parses (true, 3, "x"), else the plain text
                val v = if (eq.isEmpty()) null else if (Regex("""true|false|null|-?\d+(\.\d+)?""").matches(eq)) eq else "\"${esc(eq.removeSurrounding("\""))}\""
                parts += "\"expect_json\":{\"path\":\"${esc(jsonPath.trim())}\"${if (v != null) ",\"equals\":$v" else ""}}"
            }
        }
        return "{${parts.joinToString(",")}}" to null
    }

    fun parseResult(body: String): Result {
        val o = json.parseToJsonElement(body) as JsonObject
        return Result(o.s("kind"), o.s("target"), o.sn("state") ?: "unknown", o.sn("reason"), o.l("http"), o.l("latency_ms"), o.l("tls_days"), o.l("checked_at"),
            o.a("checks").mapNotNull { it as? JsonObject }.map { Check(it.s("name"), (it["ok"] as? JsonPrimitive)?.booleanOrNull, it.s("value")) })
    }

    fun parseTargets(body: String): Targets {
        val o = json.parseToJsonElement(body) as JsonObject
        return Targets(
            o.a("urls").mapNotNull { it as? JsonObject }.map { UrlTarget(it.s("id"), it.s("label"), it.s("url")) },
            o.a("ips").mapNotNull { it as? JsonObject }.map { IpTarget(it.s("id"), it.s("label"), it.s("ip"), (it.l("port") ?: 22).toInt()) },
            o.a("services").mapNotNull { it as? JsonObject }.map { ServiceTarget(it.s("id"), it.s("label"), it.s("section"), it.s("kind"), it.l("probes") ?: 0) },
        )
    }

    /** The suggestions of a mode (what the picker lists): label to the value that goes into the target field. */
    fun suggestions(mode: String, t: Targets): List<Pair<String, String>> = when (mode) {
        URL, API -> t.urls.map { "${it.label} · ${it.url}" to it.url }
        IP -> t.ips.map { "${it.label} · ${it.ip}:${it.port}" to it.ip }
        else -> t.services.map { "${it.label} (${it.section}, ${it.probes} probes)" to it.id }
    }

    fun statusCode(state: String): Double = when (state) { "down" -> 0.0; "unknown" -> 1.0; else -> 2.0 }
}

/** The Checks page: GET /tests/checks (every check of the Tests suites as one table). */
object Checks {
    const val PATH = "/tests/checks"
    val ROW_FIELDS = listOf("suite", "name", "target", "passed", "time_ms", "details", "error")
    data class Row(val id: String, val suite: String, val name: String, val target: String, val passed: Boolean, val timeMs: Long, val details: String, val error: String?)
    data class Snapshot(val ranAt: Long?, val suites: List<String>, val selected: List<String>, val total: Long, val passed: Long, val failed: Long, val timeMs: Long, val rows: List<Row>)

    private val json = Json { ignoreUnknownKeys = true }
    private fun JsonObject.s(k: String): String = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull.orEmpty()
    private fun JsonObject.l(k: String): Long? = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.let { it.longOrNull ?: it.contentOrNull?.toDoubleOrNull()?.toLong() }
    private fun JsonObject.a(k: String): List<JsonElement> = (this[k] as? JsonArray).orEmpty()

    fun path(suite: String?): String = if (suite.isNullOrEmpty() || suite == "all") PATH else "$PATH?suite=$suite"

    fun parse(body: String): Snapshot {
        val o = json.parseToJsonElement(body) as JsonObject
        val rows = o.a("checks").mapNotNull { it as? JsonObject }.map {
            Row(it.s("id"), it.s("suite"), it.s("name"), it.s("target"), (it["passed"] as? JsonPrimitive)?.booleanOrNull ?: false, it.l("time_ms") ?: 0, it.s("details"), it.s("error").ifEmpty { null })
        }
        fun strs(k: String) = o.a(k).mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
        return Snapshot(o.l("ran_at"), strs("suites"), strs("selected"), o.l("total") ?: rows.size.toLong(), o.l("passed") ?: rows.count { it.passed }.toLong(),
            o.l("failed") ?: rows.count { !it.passed }.toLong(), o.l("time_ms") ?: 0, rows)
    }

    /** Failed first, then by suite, as the table's default order. */
    fun order(rows: List<Row>): List<Row> = rows.sortedWith(compareBy<Row> { it.passed }.thenBy { it.suite })
    fun bySuite(rows: List<Row>): List<Triple<String, Int, Int>> = rows.groupBy { it.suite }.map { (s, r) -> Triple(s, r.count { it.passed }, r.count { !it.passed }) }
}
