package com.diegonmarcos.cloudc3

import com.diegonmarcos.cloudc3.pages.Analytics
import com.diegonmarcos.cloudc3.pages.AnalyticsConsole
import com.diegonmarcos.cloudc3.pages.AnalyticsConsole.Val
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #2105 the pure parts of the Analytics console: its build.json declaration is closed (every report of every source sits in a view, every
 * KPI spec names a declared tool and field), and the MERGE of the two sources (KPIs, report rows, countries, pages, daily series, sites)
 * gives the numbers a reader expects. Each property has a mutation that turns it red.
 */
class AnalyticsConsoleTest {
    private val decl = AnalyticsFixtures.decl
    private val console = AnalyticsFixtures.console

    // ── the declaration ───────────────────────────────────────────────────

    @Test fun `the console declares the three sources and the nine views in order`() {
        assertEquals(listOf("matomo", "umami", "both"), console.sources.map { it.id })
        assertEquals(listOf("matomo", "umami"), console.source("both")!!.reads)
        assertEquals("both", console.defaultSource)
        assertEquals(listOf("overview", "traffic", "content", "acquisition", "audience", "tech", "events_goals", "realtime", "sites"), console.views.map { it.id })
        assertEquals(listOf("Overview", "Traffic", "Content", "Acquisition", "Audience", "Tech", "Events & Goals", "Real-time", "Sites"), console.views.map { it.label })
        assertEquals(listOf("pageviews", "visitors", "visits", "bounce_rate", "avg_duration", "pages_per_visit"), console.kpis.map { it.id })
        assertTrue(console.autoRefreshSec in 5..300)
    }

    /** Every breakdown of every source that no view draws; every view section that is neither a panel nor a declared breakdown. */
    private fun orphans(c: AnalyticsConsole.Decl): Pair<List<String>, List<String>> {
        val drawn = c.views.flatMap { it.sections }.toSet()
        val all = decl.sources.flatMap { s -> s.breakdowns.map { it.id } }.toSet()
        return all.filter { it !in drawn }.sorted() to drawn.filter { it !in all && it !in AnalyticsConsole.PANELS }.sorted()
    }

    @Test fun `every report of every source sits in a view and every section is known`() {
        assertEquals(emptyList<String>() to emptyList<String>(), orphans(console))
        // mutation: a view loses Cities -> an orphan; a view names a report nobody declares -> unknown
        val cut = console.copy(views = console.views.map { v -> v.copy(sections = v.sections - "cities") })
        assertEquals(listOf("cities"), orphans(cut).first)
        val odd = console.copy(views = console.views.map { v -> if (v.id == "tech") v.copy(sections = v.sections + "nope") else v })
        assertEquals(listOf("nope"), orphans(odd).second)
    }

    @Test fun `every headline KPI is read from a declared tool and field of each source`() {
        decl.sources.forEach { s ->
            console.kpis.forEach { k ->
                val spec = k.from[s.id] ?: error("${k.id} has no ${s.id} spec")
                if (spec.startsWith("ratio:")) spec.removePrefix("ratio:").split('/').forEach { assertTrue("$spec", console.kpis.any { o -> o.id == it }) }
                else {
                    val (tool, key) = spec.split(':')
                    assertTrue("${s.id} ${k.id}: $spec is not a declared KPI field", s.kpis.any { it.tool == tool && it.method.isBlank() && it.fields.any { f -> f.key == key } })
                }
                val d = k.daily[s.id]
                if (d != null && !d.startsWith("ratio:") && !d.startsWith("series:")) assertTrue("${s.id} daily $d", d.substringBefore(':') in console.dailyTools[s.id].orEmpty())
            }
        }
        assertTrue(console.kpis.all { it.merge == "sum" || it.merge.startsWith("weighted:") || it.merge.startsWith("ratio:") })
    }

    // ── the merge ─────────────────────────────────────────────────────────

    @Test fun `KPIs merge - counts add, rates average by visits, pages per visit divides the merged totals`() {
        val m = mapOf("pageviews" to Val(300.0, 200.0), "visitors" to Val(80.0, 70.0), "visits" to Val(100.0, 50.0), "bounce_rate" to Val(40.0, 50.0),
            "avg_duration" to Val(120.0, 60.0), "pages_per_visit" to Val(3.0, 4.0))
        val u = mapOf("pageviews" to Val(100.0, null), "visitors" to Val(20.0, 10.0), "visits" to Val(300.0, 50.0), "bounce_rate" to Val(60.0, 30.0),
            "avg_duration" to Val(40.0, 100.0), "pages_per_visit" to Val(0.33, 1.0))
        val x = AnalyticsConsole.mergeKpis(console, listOf(m, u))
        assertEquals(400.0, x["pageviews"]!!.now!!, 1e-9); assertEquals(200.0, x["pageviews"]!!.prev!!, 1e-9)  // a missing side is not a zero
        assertEquals(100.0, x["visitors"]!!.now!!, 1e-9)
        assertEquals(400.0, x["visits"]!!.now!!, 1e-9)
        assertEquals((40.0 * 100 + 60.0 * 300) / 400, x["bounce_rate"]!!.now!!, 1e-9)   // 55, not the plain mean 50
        assertEquals((50.0 * 50 + 30.0 * 50) / 100, x["bounce_rate"]!!.prev!!, 1e-9)
        assertEquals((120.0 * 100 + 40.0 * 300) / 400, x["avg_duration"]!!.now!!, 1e-9)
        assertEquals(1.0, x["pages_per_visit"]!!.now!!, 1e-9)                              // 400 / 400, not the mean of 3 and 0.33
        assertEquals(400.0 / 300.0 * 100 - 100, Val(400.0, 300.0).deltaPct!!, 1e-9); assertNull(Val(1.0, 0.0).deltaPct)
        // one source is passed through untouched
        assertEquals(m, AnalyticsConsole.mergeKpis(console, listOf(m)))
    }

    @Test fun `report rows merge by name, pages by path, countries by ISO code, shares recomputed`() {
        val a = listOf(Analytics.Item("https://diegonmarcos.com/blog/", 6, 60.0), Analytics.Item("/", 4, 40.0))
        val b = listOf(Analytics.Item("/blog", 3, 75.0), Analytics.Item("/pricing", 1, 25.0))
        val pages = AnalyticsConsole.mergeItems("pages", listOf(a, b))
        assertEquals(listOf("https://diegonmarcos.com/blog/" to 9L, "/" to 4L, "/pricing" to 1L), pages.map { it.name to it.count })
        assertEquals(100.0, pages.sumOf { it.share }, 1e-9)
        assertEquals(9.0 / 14 * 100, pages.first().share, 1e-9)
        val c = AnalyticsConsole.mergeItems("countries", listOf(listOf(Analytics.Item("Germany", 5, 0.0)), listOf(Analytics.Item("DE", 2, 0.0), Analytics.Item("ES", 1, 0.0))))
        assertEquals(listOf("Germany" to 7L, "ES" to 1L), c.map { it.name to it.count })
        // mutation guard: other reports merge case-insensitively only, never by a page rule
        assertEquals(2, AnalyticsConsole.mergeItems("browsers", listOf(listOf(Analytics.Item("Chrome/", 1, 0.0)), listOf(Analytics.Item("chrome", 1, 0.0)))).size)
        assertEquals(1, AnalyticsConsole.mergeItems("browsers", listOf(listOf(Analytics.Item("Chrome", 1, 0.0)), listOf(Analytics.Item("chrome ", 1, 0.0)))).size)
    }

    @Test fun `countries - codes, names and flags`() {
        assertEquals("DE", AnalyticsConsole.countryCode("Germany")); assertEquals("DE", AnalyticsConsole.countryCode("de")); assertNull(AnalyticsConsole.countryCode("Atlantis"))
        assertEquals("Germany", AnalyticsConsole.countryName("DE")); assertEquals("Atlantis", AnalyticsConsole.countryName("Atlantis"))
        assertEquals("🇩🇪", AnalyticsConsole.flag("Germany")); assertEquals("", AnalyticsConsole.flag("(none)"))
    }

    @Test fun `daily series - Matomo per-day answers and Umami buckets merge by day`() {
        val visits = Json.parseToJsonElement("""{"2026-12-07":{"nb_visits":10,"nb_uniq_visitors":8,"bounce_rate":"50%","avg_time_on_site":100},"2026-12-08":[{"nb_visits":20,"nb_uniq_visitors":15,"bounce_rate":"25%","avg_time_on_site":60}]}""")
        val actions = Json.parseToJsonElement("""{"2026-12-07":{"nb_pageviews":30},"2026-12-08":{"nb_pageviews":50}}""")
        val m = AnalyticsConsole.matomoDaily(console, mapOf("infra.matomo.visits" to visits, "infra.matomo.actions" to actions))
        assertEquals(listOf("2026-12-07", "2026-12-08"), m.map { it.bucket })
        assertEquals(30.0, m[0].values["pageviews"]!!, 1e-9); assertEquals(8.0, m[0].values["visitors"]!!, 1e-9); assertEquals(50.0, m[0].values["bounce_rate"]!!, 1e-9)
        assertEquals(2.5, m[1].values["pages_per_visit"]!!, 1e-9)
        val u = AnalyticsConsole.umamiDaily(console, listOf(Triple("2026-12-07 00:00:00", 5L, 2L), Triple("2026-12-09 00:00:00", 7L, 3L)))
        assertEquals(listOf("2026-12-07", "2026-12-09"), u.map { it.bucket })
        val x = AnalyticsConsole.mergeDaily(console, listOf(m, u))
        assertEquals(listOf("2026-12-07", "2026-12-08", "2026-12-09"), x.map { it.bucket })
        assertEquals(35.0, x[0].values["pageviews"]!!, 1e-9); assertEquals(10.0, x[0].values["visitors"]!!, 1e-9)
        assertEquals(7.0, x[2].values["pageviews"]!!, 1e-9)
        // hourly Umami folds into days when merged with Matomo's days
        val h = AnalyticsConsole.umamiDaily(console, listOf(Triple("2026-12-07 01:00:00", 1L, 1L), Triple("2026-12-07 05:00:00", 2L, 1L)), days = false)
        assertEquals(listOf("2026-12-07 01", "2026-12-07 05"), h.map { it.bucket })
        assertEquals(33.0, AnalyticsConsole.mergeDaily(console, listOf(m, h)).first().values["pageviews"]!!, 1e-9)
    }

    @Test fun `real-time - visits per minute and Matomo counters`() {
        val v = Json.parseToJsonElement("""[{"lastActionTimestamp":1000},{"lastActionTimestamp":970},{"lastActionTimestamp":400},{"lastActionTimestamp":"999"}]""").jsonArray.map { it.jsonObject }
        val b = AnalyticsConsole.minuteBuckets(v, 1000, 10)
        assertEquals(10, b.size); assertEquals(3.0, b.last(), 1e-9); assertEquals(0.0, b.sum() - 3.0, 1e-9)  // 600 s ago is outside 10 min
        assertEquals(mapOf("visits" to 5.0, "visitors" to 4.0), AnalyticsConsole.counters(Json.parseToJsonElement("""[{"visits":5,"visitors":"4"}]""")))
    }

    @Test fun `sites - one choice per host, carrying each source's id`() {
        val c = AnalyticsConsole.siteChoices(mapOf(
            "matomo" to listOf(Analytics.Site("1", "Main", "https://www.diegonmarcos.com/"), Analytics.Site("2", "Me", "https://me.diegonmarcos.com")),
            "umami" to listOf(Analytics.Site("u1", "diegonmarcos.com", "diegonmarcos.com"))))
        assertEquals(listOf("diegonmarcos.com", "me.diegonmarcos.com"), c.map { it.key })
        assertEquals(mapOf("matomo" to "1", "umami" to "u1"), c.first().ids)
        assertFalse("umami" in c[1].ids)
    }

    @Test fun `a source's headline KPIs are read from its report by field key`() {
        val r = AnalyticsFixtures.report("umami")
        val k = AnalyticsConsole.kpis(console, "umami", r)
        val stats = decl.source("umami")!!.kpis.first()
        val i = stats.fields.indexOfFirst { it.key == "pageviews" }
        assertEquals(r.kpis.first().second.first!![i].value, k["pageviews"]!!.now)
        assertTrue(console.kpis.all { k[it.id]!!.now != null })
        // a failed source reads nothing, never zeros
        assertTrue(AnalyticsConsole.kpis(console, "umami", AnalyticsFixtures.report("umami", why = "upstream HTTP 401: HTTP 401")).values.all { it.now == null })
    }
}
