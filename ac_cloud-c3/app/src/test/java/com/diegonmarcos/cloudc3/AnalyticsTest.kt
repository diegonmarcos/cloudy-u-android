package com.diegonmarcos.cloudc3

import com.diegonmarcos.cloudc3.pages.Analytics
import com.diegonmarcos.cloudc3.pages.AnalyticsMcp
import com.diegonmarcos.cloudc3.pages.RoutesTableModel
import java.io.File
import java.time.LocalDate
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #2047 Obsv > Analytics: the declaration (data/ops_maps.json `analytics`) covers every report the ticket names for both sources (served,
 * or not served with a reason), the route comes from data/routes.json mesh first, the extraction reads the real answer shapes of Matomo and
 * Umami, a failed call becomes a reason, and no token is in the app. Each property is proven red by a mutation.
 */
class AnalyticsTest {

    private fun appDir(): File {
        var dir = File("").absoluteFile
        while (dir.parentFile != null && !File(dir, "build.json").isFile) dir = dir.parentFile
        return dir
    }
    private val opsMaps by lazy { Json.parseToJsonElement(File(appDir(), "data/ops_maps.json").readText()).jsonObject }
    private val decl by lazy { Analytics.parse(opsMaps) }
    private val routes by lazy { RoutesTableModel.parse(Json.parseToJsonElement(File(appDir(), "data/routes.json").readText())) }
    private fun j(s: String) = Json.parseToJsonElement(s)

    /** The reports the ticket names, as (id, how a source covers it): a KPI field key or label word, a breakdown `of`, or a not_served id. */
    private val WANTED = listOf("visits", "visitors", "pageviews", "bounce", "time", "pages", "entry", "exit", "referrers", "campaigns", "countries", "cities", "devices", "browsers", "os", "events", "goals", "realtime")

    private fun covered(s: Analytics.Source): List<String> {
        val words = s.kpis.flatMap { k -> k.fields.flatMap { listOf(it.key.lowercase(), it.label.lowercase()) } }.joinToString(" ")
        val ids = s.breakdowns.map { it.id } + s.notServed.filter { it.why.isNotBlank() }.map { it.id }
        return WANTED.filter { w ->
            when (w) {
                "visits" -> "visits" in words
                "visitors" -> "unique visitors" in words
                "pageviews" -> "page views" in words
                "bounce" -> "bounce rate" in words
                "time" -> "time on site" in words
                "realtime" -> s.rowsTool.isNotBlank() || s.activeTool.isNotBlank()
                else -> w in ids
            }
        }
    }

    @Test
    fun `every report of the ticket is served or stated as not served, for Matomo and for Umami`() {
        assertEquals(listOf("matomo", "umami"), decl.sources.map { it.id })
        decl.sources.forEach { s -> assertEquals("${s.id} misses a report", WANTED, covered(s)) }
        // mutation: drop Umami's cities reason -> red
        val cut = decl.source("umami")!!.let { it.copy(notServed = it.notServed.filter { n -> n.id != "cities" }) }
        assertFalse(covered(cut) == WANTED)
    }

    @Test
    fun `every declared breakdown is one the code extracts and every Umami type is one the declared tool serves`() {
        val visit = j("""{"referrerType":"campaign","referrerName":"spring","referrerTypeName":"Campaigns","country":"Spain","city":"Madrid","deviceType":"Smartphone",
            "browserName":"Chrome Mobile","operatingSystemName":"Android","lastActionTimestamp":1000,
            "actionDetails":[{"type":"action","url":"https://a/x","pageTitle":"X"},{"type":"event","eventCategory":"c","eventAction":"a","eventName":"n"},
            {"type":"goal","goalName":"Signup"},{"type":"action","url":"https://a/y","pageTitle":"Y"}]}""").jsonObject
        decl.source("matomo")!!.breakdowns.forEach { b -> assertTrue("${b.of} extracts nothing", Analytics.valuesOf(visit, b.of).any { it != "(none)" }) }
        assertTrue("an unknown breakdown must extract nothing (mutation)", Analytics.valuesOf(visit, "nope").isEmpty())
        assertEquals(listOf("https://a/x"), Analytics.valuesOf(visit, "entry"))
        assertEquals(listOf("https://a/y"), Analytics.valuesOf(visit, "exit"))
        assertEquals(listOf("Madrid, Spain"), Analytics.valuesOf(visit, "city"))
        assertEquals(listOf("c / a / n"), Analytics.valuesOf(visit, "event"))
        assertEquals(listOf("Signup"), Analytics.valuesOf(visit, "goal"))
        val umamiTypes = setOf("url", "referrer", "browser", "os", "device", "country", "event")  // cloud-services-mcp infra.umami.metrics enum
        decl.source("umami")!!.breakdowns.forEach { assertTrue("${it.of} is not a type the declared tool serves", it.of in umamiTypes) }
    }

    @Test
    fun `the route is read from routes_json, mesh first then the public route with the bearer`() {
        val eps = Analytics.endpoints(decl, routes)
        assertEquals(listOf("mesh", "public"), eps.map { it.via })
        assertEquals(listOf(false, true), eps.map { it.bearer })
        assertTrue(eps[0].url.startsWith("http://") && eps[0].url.contains(".mesh.") && eps[0].url.endsWith("/mcp"))
        assertTrue(eps[1].url.startsWith("https://") && eps[1].url.endsWith("/mcp"))
        assertTrue("mutation: an undeclared container has no route", Analytics.endpoints(decl.copy(routeContainer = "no-such"), routes).isEmpty())
    }

    @Test
    fun `date windows and their previous period`() {
        val d = LocalDate.of(2026, 12, 4)
        assertEquals(Analytics.Window(LocalDate.of(2026, 11, 28), d), Analytics.window("last7", d))
        assertEquals(Analytics.Window(LocalDate.of(2026, 11, 21), LocalDate.of(2026, 11, 27)), Analytics.window("last7", d)!!.previous())
        assertEquals(Analytics.Window(LocalDate.of(2026, 12, 1), d), Analytics.window("month", d))
        assertEquals(Analytics.Window(LocalDate.of(2026, 1, 1), d), Analytics.window("year", d))
        assertEquals("2026-12-03,2026-12-03", Analytics.window("yesterday", d)!!.matomoDate())
        assertNull("an inverted custom range is refused", Analytics.window("custom", d, d, d.minusDays(1)))
        assertNull(Analytics.window("nope", d))
        decl.ranges.forEach { assertNotNull("declared range ${it.id} has no window", Analytics.window(it.id, d, d.minusDays(3), d)) }
    }

    @Test
    fun `KPIs read Matomo and both Umami answer shapes, derive rates and compare`() {
        val visits = decl.source("matomo")!!.kpis.first()
        val rows = Analytics.kpiRows(visits, j("""{"nb_visits":120,"nb_uniq_visitors":80,"bounce_rate":"45%","avg_time_on_site":95}"""), j("""[{"nb_visits":100}]"""))
        val v = rows.first { it.label == "Visits" }
        assertEquals(120.0, v.value!!, 0.0); assertEquals(100.0, v.previous!!, 0.0); assertEquals(20.0, v.deltaPct!!, 0.001)
        assertEquals(45.0, rows.first { it.label == "Bounce rate" }.value!!, 0.0)
        assertNull("a field the answer lacks is not served, never zero", rows.first { it.label == "Users" }.value)
        val sum = decl.source("umami")!!.kpis.first()
        listOf("""{"pageviews":{"value":50,"prev":40},"visitors":{"value":20},"visits":{"value":25},"bounces":{"value":5},"totaltime":{"value":500}}""",
            """{"pageviews":50,"visitors":20,"visits":25,"bounces":5,"totaltime":500}""").forEach { shape ->
            val r = Analytics.kpiRows(sum, j(shape), null)
            assertEquals(20.0, r.first { it.label == "Bounce rate" }.value!!, 0.001)
            assertEquals(20.0, r.first { it.label == "Avg time on site" }.value!!, 0.001)
            assertEquals(2.0, r.first { it.label == "Page views per visit" }.value!!, 0.001)
        }
        assertEquals("1m 35s", Analytics.format(95.0, "seconds"))
        assertEquals("not served", Analytics.format(null, ""))
    }

    @Test
    fun `a failed upstream, a Matomo refusal and non JSON are reasons, never empty data`() {
        assertTrue(Analytics.toolText("""{"error":"ECONNREFUSED","status":null}""", "mesh") is Analytics.Answer.Fail)
        assertTrue((Analytics.toolText("""{"error":"Unauthorized","status":401}""", "mesh") as Analytics.Answer.Fail).why.contains("401"))
        assertTrue((Analytics.toolText("""{"result":"error","message":"token_auth is not valid"}""", "mesh") as Analytics.Answer.Fail).why.contains("refused"))
        assertTrue(Analytics.toolText("<html>", "mesh") is Analytics.Answer.Fail)
        assertTrue("a bare word is not an answer", Analytics.toolText("Unauthorized", "public") is Analytics.Answer.Fail)
        assertTrue(Analytics.toolText("""[{"idsite":"1","name":"web"}]""", "public") is Analytics.Answer.Ok)
    }

    @Test
    fun `sites, breakdown ranking, Umami series and active visitors`() {
        assertEquals(listOf("1", "2"), Analytics.sites(decl.source("matomo")!!.sites, j("""[{"idsite":"1","name":"a"},{"idsite":2,"name":"b"}]""")).map { it.id })
        assertEquals(listOf("u1"), Analytics.sites(decl.source("umami")!!.sites, j("""{"data":[{"id":"u1","name":"site","domain":"x"}],"count":1}""")).map { it.id })
        val items = Analytics.umamiItems(j("""[{"x":"/a","y":3},{"x":"/b","y":1}]"""), 25)
        assertEquals(listOf("/a", "/b"), items.map { it.name }); assertEquals(75.0, items[0].share, 0.001)
        assertEquals(listOf(Triple("2026-12-01", 4L, 2L)), Analytics.series(j("""{"pageviews":[{"x":"2026-12-01","y":4}],"sessions":[{"x":"2026-12-01","y":2}]}""")))
        assertEquals(3L, Analytics.active(j("""{"x":3}""")))
        assertEquals(3L, Analytics.active(j("""{"visitors":3}""")))
        val vs = listOf(j("""{"lastActionTimestamp":1000}""").jsonObject, j("""{"lastActionTimestamp":100}""").jsonObject)
        assertEquals(1, Analytics.realtime(vs, 2000, 30).size)
        assertEquals("mutation: a wider window takes both", 2, Analytics.realtime(vs, 2000, 60).size)
    }

    @Test
    fun `the MCP reply is read as JSON or as an SSE stream`() {
        val m = AnalyticsMcp(emptyList(), "")
        assertNotNull(m.message("""{"jsonrpc":"2.0","id":1,"result":{}}"""))
        val sse = "event: message\ndata: {\"jsonrpc\":\"2.0\",\"id\":2,\"result\":{\"content\":[{\"type\":\"text\",\"text\":\"[]\"}]}}\n\n"
        assertTrue(m.message(sse)!!.containsKey("result"))
        assertNull(m.message("nothing"))
        assertTrue("no route is a stated reason", (m.call("infra.matomo.sites", JsonObject(emptyMap())) as Analytics.Answer.Fail).why.contains("no route"))
    }

    @Test
    fun `no token or secret is written in the app or the declaration`() {
        val src = File(appDir(), "app/src/main/java/com/diegonmarcos/cloudc3/pages/Analytics.kt").readText() +
            File(appDir(), "app/src/main/java/com/diegonmarcos/cloudc3/pages/AnalyticsScreens.kt").readText() + opsMaps["analytics"].toString()
        listOf(Regex("token_auth=[A-Za-z0-9]"), Regex("Bearer [A-Za-z0-9]{12,}"), Regex("[0-9a-f]{32}")).forEach { assertFalse("$it found", it.containsMatchIn(src)) }
        assertFalse("no host literal: the route is data/routes.json", src.contains("10.0.0.") || src.contains(".mesh.diegonmarcos.com:"))
    }
}
