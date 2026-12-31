package com.diegonmarcos.cloudc3

import com.diegonmarcos.cloudc3.pages.Analytics
import com.diegonmarcos.cloudc3.pages.AnalyticsMcp
import com.diegonmarcos.cloudc3.pages.RoutesTableModel
import java.io.File
import kotlinx.coroutines.runBlocking
import com.diegonmarcos.cloudc3.cloud.C3Date as LocalDate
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

    /** cloud-services-mcp analytics-reports.ts UMAMI_METRIC_TYPES (the infra.umami.metrics enum, cloudy-u-containers ef41a12). */
    private val UMAMI_TYPES = setOf("url", "referrer", "browser", "os", "device", "country", "event", "path", "fullPath", "entry", "exit", "title", "query",
        "domain", "hostname", "tag", "channel", "utmSource", "utmMedium", "utmCampaign", "utmContent", "utmTerm", "screen", "language", "region", "city")
    /** cloud-services-mcp analytics-reports.ts MATOMO_REPORT_METHODS (the infra.matomo.report allowlist). */
    private val MATOMO_METHODS = setOf("VisitsSummary.get", "VisitFrequency.get", "Actions.get", "Actions.getPageUrls", "Actions.getPageTitles",
        "Actions.getEntryPageUrls", "Actions.getEntryPageTitles", "Actions.getExitPageUrls", "Actions.getExitPageTitles", "Actions.getOutlinks",
        "Actions.getDownloads", "Actions.getSiteSearchKeywords", "Referrers.get", "Referrers.getReferrerType", "Referrers.getAll", "Referrers.getWebsites",
        "Referrers.getSearchEngines", "Referrers.getKeywords", "Referrers.getCampaigns", "Referrers.getSocials", "UserCountry.getContinent",
        "UserCountry.getCountry", "UserCountry.getRegion", "UserCountry.getCity", "UserLanguage.getLanguage", "DevicesDetection.getType",
        "DevicesDetection.getBrand", "DevicesDetection.getModel", "DevicesDetection.getOsFamilies", "DevicesDetection.getOsVersions",
        "DevicesDetection.getBrowsers", "DevicesDetection.getBrowserVersions", "DevicesDetection.getBrowserEngines", "Resolution.getResolution",
        "Resolution.getConfiguration", "Goals.get", "Goals.getGoals", "Events.getCategory", "Events.getAction", "Events.getName",
        "VisitTime.getVisitInformationPerLocalTime", "VisitTime.getVisitInformationPerServerTime", "VisitTime.getByDayOfWeek",
        "VisitorInterest.getNumberOfVisitsPerVisitDuration", "VisitorInterest.getNumberOfVisitsPerPage", "VisitorInterest.getNumberOfVisitsByVisitCount",
        "VisitorInterest.getNumberOfVisitsByDaysSinceLast")
    /** The cloud-services-mcp tools of Matomo and Umami (matomo.ts, umami.ts). */
    private val TOOLS = setOf("infra.matomo.visits", "infra.matomo.sites", "infra.matomo.actions", "infra.matomo.referrers", "infra.matomo.live",
        "infra.matomo.report", "infra.matomo.goals", "infra.matomo.live_counters", "infra.umami.websites", "infra.umami.website_stats",
        "infra.umami.pageviews", "infra.umami.metrics", "infra.umami.active", "infra.umami.events", "infra.umami.goals", "infra.umami.event_data")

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
        // mutation: drop Umami's cities breakdown -> red
        val cut = decl.source("umami")!!.let { it.copy(breakdowns = it.breakdowns.filter { n -> n.id != "cities" }) }
        assertFalse(covered(cut) == WANTED)
        // #2047 nothing is left "not served": every report is read from the reporting API
        decl.sources.forEach { assertEquals("${it.id} still declares not served reports", emptyList<String>(), it.notServed.map { n -> n.id }) }
    }

    @Test
    fun `every declared breakdown is one the code extracts and every Umami type is one the declared tool serves`() {
        val visit = j("""{"referrerType":"campaign","referrerName":"spring","referrerTypeName":"Campaigns","country":"Spain","city":"Madrid","deviceType":"Smartphone",
            "browserName":"Chrome Mobile","operatingSystemName":"Android","lastActionTimestamp":1000,
            "actionDetails":[{"type":"action","url":"https://a/x","pageTitle":"X"},{"type":"event","eventCategory":"c","eventAction":"a","eventName":"n"},
            {"type":"goal","goalName":"Signup"},{"type":"action","url":"https://a/y","pageTitle":"Y"}]}""").jsonObject
        // the Live fallback: every Matomo breakdown that declares a Live field extracts it
        decl.source("matomo")!!.breakdowns.filter { it.of.isNotBlank() }.forEach { b -> assertTrue("${b.of} extracts nothing", Analytics.valuesOf(visit, b.of).any { it != "(none)" }) }
        assertTrue("an unknown breakdown must extract nothing (mutation)", Analytics.valuesOf(visit, "nope").isEmpty())
        assertEquals(listOf("https://a/x"), Analytics.valuesOf(visit, "entry"))
        assertEquals(listOf("https://a/y"), Analytics.valuesOf(visit, "exit"))
        assertEquals(listOf("Madrid, Spain"), Analytics.valuesOf(visit, "city"))
        assertEquals(listOf("c / a / n"), Analytics.valuesOf(visit, "event"))
        assertEquals(listOf("Signup"), Analytics.valuesOf(visit, "goal"))
        decl.source("umami")!!.breakdowns.filter { it.tool.isBlank() }.forEach { assertTrue("${it.of} is not a type the declared tool serves", it.of in UMAMI_TYPES) }
        decl.source("umami")!!.breakdowns.filter { it.tool.isNotBlank() }.forEach { assertTrue("${it.tool} is not a declared tool", it.tool in TOOLS) }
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
        assertEquals("1m 35s", Analytics.amount(95.0, "seconds"))
        assertEquals("not served", Analytics.amount(null, ""))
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
        assertTrue("no route is a stated reason", (runBlocking { m.call("infra.matomo.sites", JsonObject(emptyMap())) } as Analytics.Answer.Fail).why.contains("no route"))
    }

    @Test
    fun `no token or secret is written in the app or the declaration`() {
        val src = File(appDir(), "app/src/main/java/com/diegonmarcos/cloudc3/pages/Analytics.kt").src().readText() +
            File(appDir(), "app/src/main/java/com/diegonmarcos/cloudc3/pages/AnalyticsScreens.kt").src().readText() + opsMaps["analytics"].toString()
        listOf(Regex("token_auth=[A-Za-z0-9]"), Regex("Bearer [A-Za-z0-9]{12,}"), Regex("[0-9a-f]{32}")).forEach { assertFalse("$it found", it.containsMatchIn(src)) }
        assertFalse("no host literal: the route is data/routes.json", src.contains("10.0.0.") || src.contains(".mesh.diegonmarcos.com:"))
    }

    @Test
    fun `Matomo breakdowns and KPIs read the reporting API with methods the tool allows`() {
        val m = decl.source("matomo")!!
        assertEquals("infra.matomo.report", m.reportTool)
        assertEquals("infra.matomo.live_counters", m.countersTool)
        assertTrue(m.reportTool in TOOLS && m.countersTool in TOOLS && m.rowsTool in TOOLS)
        m.breakdowns.forEach { b ->
            assertTrue("${b.id} reads neither a report nor a tool", b.report.isNotBlank() || b.tool.isNotBlank())
            if (b.report.isNotBlank()) assertTrue("${b.report} is not in the tool's allowlist", b.report in MATOMO_METHODS)
            if (b.tool.isNotBlank()) assertTrue(b.tool in TOOLS)
            assertTrue("${b.id} has no metric", b.metric.isNotBlank())
        }
        val wanted = mapOf("pages" to "Actions.getPageUrls", "entry" to "Actions.getEntryPageUrls", "exit" to "Actions.getExitPageUrls", "referrers" to "Referrers.getAll",
            "campaigns" to "Referrers.getCampaigns", "countries" to "UserCountry.getCountry", "cities" to "UserCountry.getCity", "devices" to "DevicesDetection.getType",
            "browsers" to "DevicesDetection.getBrowsers", "events" to "Events.getCategory", "local_time" to "VisitTime.getVisitInformationPerLocalTime")
        wanted.forEach { (id, method) -> assertEquals(id, method, m.breakdowns.first { it.id == id }.report) }
        assertEquals("infra.matomo.goals", m.breakdowns.first { it.id == "goals" }.tool)
        m.kpis.filter { it.method.isNotBlank() }.forEach { assertTrue(it.method in MATOMO_METHODS); assertEquals(m.reportTool, it.tool) }
        assertEquals(listOf("Goals.get", "VisitFrequency.get"), m.kpis.map { it.method }.filter { it.isNotBlank() }.sorted())
        m.kpis.forEach { assertTrue("${it.tool} is not a tool", it.tool in TOOLS) }
        decl.source("umami")!!.kpis.forEach { assertTrue(it.tool in TOOLS) }
    }

    @Test
    fun `report rows become ranked items, in the answer's order when declared, and goal and event-data rows are read`() {
        val pages = j("""[{"label":"/blog","url":"https://a/blog","nb_hits":7,"nb_visits":5},{"label":"/cv","url":"https://a/cv","nb_hits":3},{"label":"/x","nb_hits":10}]""")
        val items = Analytics.reportItems(pages, "url", "nb_hits", 100)
        assertEquals(listOf("/x", "https://a/blog", "https://a/cv"), items.map { it.name })
        assertEquals(listOf(10L, 7L, 3L), items.map { it.count })
        assertEquals(50.0, items[0].share, 0.001)
        assertEquals("mutation: the metric decides the count", listOf(5L, 0L, 0L), Analytics.reportItems(pages, "url", "nb_visits", 100, keepOrder = true).map { it.count })
        val hours = j("""[{"label":"0h","nb_visits":1},{"label":"1h","nb_visits":9}]""")
        assertEquals(listOf("0h", "1h"), Analytics.reportItems(hours, "", "nb_visits", 100, keepOrder = true).map { it.name })
        assertEquals("mutation: ranking reorders", listOf("1h", "0h"), Analytics.reportItems(hours, "", "nb_visits", 100).map { it.name })
        assertEquals(1, Analytics.reportItems(pages, "url", "nb_hits", 1).size)
        assertEquals("an object of lists (several dates) is folded", listOf(4L), Analytics.reportItems(j("""{"2026-12-01":[{"label":"a","nb_visits":1}],"2026-12-02":[{"label":"a","nb_visits":3}]}"""), "", "nb_visits", 10).map { it.count })
        assertEquals(listOf("Signup"), Analytics.reportItems(j("""[{"idgoal":"1","name":"Signup","nb_conversions":4}]"""), "name", "nb_conversions", 10).map { it.name })
        assertEquals(listOf("buy / sku"), Analytics.reportItems(j("""[{"eventName":"buy","propertyName":"sku","total":3}]"""), "eventName+propertyName", "total", 10).map { it.name })
        assertTrue(Analytics.reportItems(j("""{"result":"error"}"""), "", "nb_visits", 10).isEmpty())
        assertEquals("12 visits, 30 actions, 9 visitors, 1 converted visits", Analytics.counters(j("""[{"visits":12,"actions":30,"visitors":9,"visitsConverted":1}]""")))
        assertNull(Analytics.counters(j("""[{}]""")))
    }

    @Test
    fun `the period selector gives calendar windows, their previous period and Matomo's period arguments`() {
        val d = LocalDate.of(2026, 12, 4)  // a Friday
        val w = Analytics.window("last7", d)!!
        assertEquals(listOf("range", "day", "week", "month", "year"), decl.periods.map { it.id })
        decl.periods.forEach { assertNotNull("declared period ${it.id} has no window", Analytics.periodWindow(it.id, w)) }
        assertNull(Analytics.periodWindow("decade", w))
        assertEquals(w, Analytics.periodWindow("range", w))
        assertEquals(Analytics.Window(d, d, "day"), Analytics.periodWindow("day", w))
        assertEquals(Analytics.Window(LocalDate.of(2026, 11, 30), LocalDate.of(2026, 12, 6), "week"), Analytics.periodWindow("week", w))
        val month = Analytics.periodWindow("month", w)!!
        assertEquals(Analytics.Window(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31), "month"), month)
        assertEquals("the previous month is the whole of November", Analytics.Window(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30), "month"), month.previous())
        assertEquals(Analytics.Window(LocalDate.of(2025, 1, 1), LocalDate.of(2025, 12, 31), "year"), Analytics.periodWindow("year", w)!!.previous())
        assertEquals(Analytics.Window(LocalDate.of(2026, 11, 23), LocalDate.of(2026, 11, 29), "week"), Analytics.periodWindow("week", w)!!.previous())
        val zone: (Long) -> Long = { 0L }
        val a = Analytics.args("matomo", "infra.matomo.report", "3", month, zone, mapOf("method" to "Actions.getEntryPageUrls", "filter_limit" to "100", "flat" to "true"))
        assertEquals("month", a["period"].toString().trim('"')); assertEquals("2026-12-01", a["date"].toString().trim('"'))
        assertEquals("100", a["filter_limit"].toString()); assertEquals("true", a["flat"].toString()); assertEquals("\"Actions.getEntryPageUrls\"", a["method"].toString())
        val r = Analytics.args("matomo", "infra.matomo.visits", "3", w, zone)
        assertEquals("range", r["period"].toString().trim('"')); assertEquals("2026-11-28,2026-12-04", r["date"].toString().trim('"'))
        val u = Analytics.args("umami", "infra.umami.metrics", "u", month, zone, mapOf("type" to "entry", "limit" to "100"))
        assertEquals("1796083200000", u["start_at"].toString().trim('"')); assertEquals("100", u["limit"].toString())
    }
}
