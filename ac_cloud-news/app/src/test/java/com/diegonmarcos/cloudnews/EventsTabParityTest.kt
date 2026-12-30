package com.diegonmarcos.cloudnews

import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

private val zone = TimeZone.UTC
private fun at(y: Int, m: Int, d: Int, h: Int = 0, min: Int = 0) = LocalDateTime(y, m, d, h, min).toInstant(zone).toEpochMilliseconds()
private fun end(y: Int, m: Int, d: Int) = at(y, m, d, 23, 59) + 59_999
private fun fixture(name: String) = File("../tests/fixtures/$name").readText()
private val config = EventsConfig(File("../data/event-finder.json").readText())

private class FakeHost(
    private val keys: Boolean = true,
    private val decl: String = direct,
    private val reply: (String, String) -> String = { id, _ -> answer(id == "ticketmaster", fixture("ticketmaster.json")) },
) : EventsHost {
    val asked = mutableListOf<String>()
    override suspend fun call(method: String, vararg args: String): String =
        if (method == "events") """[{"id":"h1","title":"Public holiday","start":${at(2026, 11, 5)},"end":${at(2026, 11, 5, 23)},"allDay":true,"color":"#f00"}]""" else "[]"
    override fun openExternal(url: String) = Unit
    override fun now(): Long = at(2026, 11, 4, 10)
    override suspend fun image(url: String, minSide: Int): ImageBitmap? = null
    override fun savedChanged() = Unit
    override fun eventConfig(): String = ""
    override fun sourceDecl(): String = decl
    override suspend fun eventFetch(ticketer: String, request: String, force: Boolean): String {
        asked.add("$ticketer $request")
        return reply(ticketer, request)
    }
    override suspend fun apifyRun(source: String, actor: String, input: String, cacheHours: Double, force: Boolean) = """{"ok":false,"code":"no-token"}"""
    override fun hasEventKey(id: String) = keys
    override suspend fun stored(key: String): String? = null
    override suspend fun store(key: String, value: String) = Unit
}

/** The declaration with every Events source asked directly (the page's finder without an Apify route). */
private val direct = config.ticketers.joinToString(",", """{"sources":[""", "]}") { """{"id":"${it.id}","area":"events","method":"direct"}""" }

/** As events-core.test.js tells them apart: by the address (a scraper's User-Agent names robots.txt too). */
private fun asksRobots(request: String) = "robots" in kotlinx.serialization.json.Json.parseToJsonElement(request).asObject()["url"].str()

private fun answer(ok: Boolean, body: String, age: Int = 0) =
    buildJsonObject { put("ok", ok); put("status", if (ok) 200 else 500); put("body", body); put("age_ms", age); if (!ok) put("error", "down") }.toString()

/** #2490 the Events tab in Compose keeps every field, action and word of the page's Events tab. */
class EventsTabParityTest {
    private val page = File("src/main/assets/events-ui.js").readText()
    private val screen = File("src/commonMain/kotlin/com/diegonmarcos/cloudnews/EventsScreen.kt").readText()

    @Test fun `every word of the page's tab is in the shared text`() {
        listOf(
            EventsText.TITLE, EventsText.SOURCES, EventsText.LOADING, EventsText.EVENTS, EventsText.CACHED, EventsText.REFRESH, EventsText.EMPTY,
            EventsText.WIDEN, EventsText.PICK_DAY, EventsText.NO_DAY, EventsText.CAUGHT_UP, EventsText.BEEN_THROUGH, EventsText.SAVED_ARE,
            EventsText.SWIPE, EventsText.SAVE, EventsText.SAVED, EventsText.SKIP, EventsText.SEARCH, EventsText.CLOSE, EventsText.NO_CITY,
        ).forEach { assertTrue("events-ui.js has no \"$it\"", page.contains(it)) }
    }

    @Test fun `every control and field of the page's tab has its place in the screen`() {
        val controls = mapOf(
            "ef-city-btn" to "state.picking = true", "ef-views" to "cfg.views", "ef-cats" to "cfg.categories", "ef-when" to "cfg.whens",
            "ef-src" to "cfg.ticketers", "ef-from" to "DateField(look, prefs.from)", "ef-to" to "DateField(look, prefs.to)", "ef-status" to "Status(",
            "ef-refresh" to "EventsText.REFRESH", "ef-prev" to "SavedText.PREVIOUS", "ef-next" to "SavedText.NEXT", "ef-daylist" to "dayEvents",
            "ef-card" to "Card(look", "ef-save" to "decide(true)", "ef-skip" to "decide(false)", "ef-city-q" to "EventsText.SEARCH",
            "ef-city-x" to "EventsText.CLOSE", "ef-city-list" to "searchCities", "ef-body" to "LazyColumn", "ef-root" to "fun EventsScreen",
            "ef-overlay" to "CityPicker(", "ef-stamp-save" to "EventsText.SAVE", "ef-stamp-skip" to "EventsText.SKIP",
        )
        val ids = Regex("""['"](?:#)?(ef-[a-z-]+)['"]|id="(ef-[a-z-]+)"""").findAll(page)
            .map { it.groupValues[1].ifEmpty { it.groupValues[2] } }.toSet()
        val styles = setOf("ef-configs-mount")
        assertEquals(emptySet<String>(), ids - controls.keys - styles - ids.filter { id -> !page.contains("id=\"$id\"") && !page.contains("\$('$id')") })
        controls.values.forEach { assertTrue("the screen draws no $it", screen.contains(it)) }
        listOf(
            "e.title", "e.start", "placeAndPrice(e)", "e.image", "e.color", "e.url", "e.source", "e.category", "openExternal(e.url)", "saveEvent",
            "counts[c.id]", "c.countryName", "city.country", "EventsKeys.SKIPPED", "detectHorizontalDragGestures",
        ).forEach { assertTrue(it, screen.contains(it)) }
    }

    @Test fun `ranges match the page`() {
        val defaults = config.defaults
        fun range(rule: String, now: Long, from: String = "", to: String = "") = whenRange(rule, now, defaults, from, to, zone)
        val wednesday = at(2026, 11, 4, 10)
        assertEquals(Range(at(2026, 11, 4), end(2026, 11, 4)), range("today", wednesday))
        assertEquals(Range(at(2026, 11, 4), end(2026, 11, 8)), range("week", wednesday))
        assertEquals(end(2026, 11, 8), range("week", at(2026, 11, 8, 9)).to)
        assertEquals(Range(at(2026, 11, 6, 17), end(2026, 11, 8)), range("weekend", wednesday))
        assertEquals(at(2026, 11, 7), range("weekend", at(2026, 11, 7, 12)).from)
        assertEquals(at(2026, 11, 8), range("weekend", at(2026, 11, 8, 12)).from)
        assertEquals(Range(at(2026, 11, 4), end(2026, 11, 30)), range("month", wednesday))
        assertEquals(Range(at(2026, 12, 20), end(2027, 1, 3)), range("custom", wednesday, "2027-01-03", "2026-12-20"))
        assertEquals(end(2026, 12, 20), range("custom", wednesday, "2026-12-20").to)
        assertEquals(at(2026, 11, 4), range("custom", wednesday, "nope").from)
    }

    @Test fun `city search, categories, filters and counts match the page`() {
        fun names(q: String) = searchCities(config.cities, q).map { it.name }
        assertEquals("Berlin", names("ber").first())
        assertEquals("Sao Paulo", names("SAO PAULO").first())
        assertEquals("Dusseldorf", names("Düsseldorf").first())
        assertTrue("Munich" in names("germany"))
        assertEquals(emptyList<String>(), names("zzzz"))
        fun kind(title: String, hint: String = "", genre: String = "") = classify(FoundEvent("i", "s", title, 0, hint = hint, genre = genre), config.categories)
        assertEquals("sports", kind("Anything", hint = "sports"))
        assertEquals("raves", kind("Techno Rave at the Warehouse"))
        assertEquals("art", kind("Picasso Exhibition"))
        assertEquals("food", kind("Wine tasting night"))
        assertEquals("other", kind("x", hint = "bogus"))
        val events = listOf(
            FoundEvent("a", "ra", "Klub", at(2026, 11, 6, 23), category = "raves"),
            FoundEvent("b", "ticketmaster", "Match", at(2026, 11, 7, 15), category = "sports"),
            FoundEvent("c", "ticketmaster", "Concert", at(2026, 11, 5, 20), category = "music"),
            FoundEvent("d", "ics", "Moon", at(2026, 12, 1, 3), category = "other"),
        )
        fun ids(category: String = "all", sources: Map<String, Boolean> = emptyMap(), range: Range? = null, skipped: Set<String> = emptySet()) =
            applyFilters(events, category, sources, range, skipped).map { it.id }
        assertEquals(listOf("c", "a", "b", "d"), ids())
        assertEquals(listOf("a"), ids("raves"))
        assertEquals(listOf("a", "d"), ids(sources = mapOf("ticketmaster" to false)))
        assertEquals(listOf("c", "a", "b"), ids(range = Range(at(2026, 11, 4), end(2026, 11, 8))))
        assertEquals(listOf("c", "b", "d"), ids(skipped = setOf("a")))
        assertEquals(4, countByCategory(events)["all"])
        assertEquals(1, countByCategory(events)["raves"])
    }

    @Test fun `requests are the page's`() {
        val range = Range(at(2026, 11, 4), end(2026, 11, 8))
        fun request(id: String, city: String) = buildRequest(config, config.ticketers.first { it.id == id }, config.city(city), range, zone)
        val tm = request("ticketmaster", "berlin")
        assertTrue(tm.url, tm.url.startsWith("https://app.ticketmaster.com/discovery/v2/events.json?"))
        listOf("apikey={key}", "latlong=52.52%2C13.405", "radius=25", "startDateTime=2026-11-04T00%3A00%3A00Z").forEach { assertTrue(tm.url, it in tm.url) }
        assertTrue("classificationName" !in tm.url)
        assertTrue(request("skiddle", "berlin").skip != null)
        assertTrue(request("skiddle", "london").skip == null)
        assertTrue(request("ra", "lisbon").skip != null)
        assertTrue("\\\"eq\\\":34" in request("ra", "berlin").json)
        assertEquals("https://www.eventbrite.com/d/united-states--new-york/events/", request("eventbrite", "new-york").url)
        assertEquals("https://dice.fm/browse/london", request("dice", "london").url)
        assertEquals("https://www.eventim.de/city/berlin/", request("eventim", "berlin").url)
        assertTrue(request("eventim", "paris").skip != null)
    }

    @Test fun `robots rules match the page`() {
        val txt = fixture("robots.txt")
        assertTrue(!robotsAllows(txt, "/private/x"))
        assertTrue(!robotsAllows(txt, "/d/london/events"))
        assertTrue(robotsAllows(txt, "/d/germany--berlin/events/"))
        assertTrue(!robotsAllows(txt, "/anything", "badbot"))
        assertTrue(!robotsAllows("User-agent: *\nDisallow: /*.json$", "/a.json"))
        assertTrue(robotsAllows("User-agent: *\nDisallow: /*.json$", "/a.json5"))
    }

    @Test fun `every parser fills the fields the page fills`() {
        val tm = parseTicketer("ticketmaster", fixture("ticketmaster.json"), "ticketmaster", zone)
        assertEquals(
            listOf("ticketmaster:Z1", "Hertha BSC vs Union Berlin", "Olympiastadion", "Berlin", "EUR 25", "sports", "https://img/a_16_9.jpg"),
            tm[0].run { listOf(id, title, venue, city, price, hint, image) },
        )
        assertTrue(tm[1].allDay)
        val sk = parseTicketer("skiddle", fixture("skiddle.json"), "skiddle", zone)
        assertEquals(listOf("raves", "https://s/l.jpg", "Depot"), sk[0].run { listOf(hint, image, venue) })
        assertEquals(listOf(at(2026, 11, 6, 22), at(2026, 11, 7, 5)), sk[0].run { listOf(start, end) })
        assertTrue(sk[1].allDay)
        val ra = parseTicketer("ra", fixture("ra.json"), "ra", zone)
        assertEquals(listOf("Klubnacht", "Berghain", "https://ra.co/events/900", "raves", "A, B"), ra[0].run { listOf(title, venue, url, hint, genre) })
        val ld = parseTicketer("jsonld", fixture("jsonld.html"), "dice", zone)
        assertEquals(listOf("Jazz at Cafe", "Street Food Market", "Hamlet"), ld.map { it.title })
        assertEquals(listOf("dice", "music", "EUR 15", "Cafe", "Berlin", "https://x.test/1.jpg"), ld[0].run { listOf(source, hint, price, venue, city, image) })
        assertEquals(at(2026, 11, 6, 19), ld[0].start)
        assertTrue(ld[1].allDay)
    }

    @Test fun `choices are read back as the page wrote them`() {
        val defaults = eventsPrefs(config, null)
        assertEquals("berlin", defaults.city)
        assertEquals(true, defaults.sources["ticketmaster"])
        assertEquals(false, defaults.sources["ra"])
        val mine = defaults.copy(city = "lisbon", category = "art", whenId = "custom", view = "cards", from = "2026-12-01", to = "2026-12-05")
        assertEquals(mine, eventsPrefs(config, mine.toJson()))
        assertEquals("berlin", eventsPrefs(config, """{"city":"atlantis"}""").city)
        assertEquals("berlin", eventsPrefs(config, "{not json").city)
        assertEquals(setOf("a"), skippedOf(skippedJson(setOf("a"))))
        assertEquals(emptySet<String>(), skippedOf("zz"))
    }

    @Test fun `a search merges the sources and reports each one`() = runBlocking {
        val host = FakeHost()
        val found = runFinder(host, config, eventsPrefs(config, null), false, zone)
        assertEquals("ok", found.status.getValue("ticketmaster").state)
        assertEquals(2, found.status.getValue("ticketmaster").count)
        assertEquals("skipped", found.status.getValue("skiddle").state)
        assertEquals(1, found.status.getValue("ics").count)
        assertEquals("#f00", found.events.first { it.source == "ics" }.color)
        assertTrue(found.events.all { it.city.isNotEmpty() })
        assertEquals(1, host.asked.size)
        val noKey = FakeHost(keys = false)
        assertEquals("needs-key", runFinder(noKey, config, eventsPrefs(config, null), false, zone).status.getValue("ticketmaster").state)
        assertEquals(0, noKey.asked.size)
    }

    @Test fun `robots block a scraper, and a bad answer is an error row`() = runBlocking {
        fun only(id: String) = eventsPrefs(config, null).let { p -> p.copy(city = "london", sources = p.sources.mapValues { it.key == id }) }
        val blocked = FakeHost { _, request -> answer(true, if (asksRobots(request)) "User-agent: *\nDisallow: /browse" else fixture("jsonld.html")) }
        assertEquals("blocked", runFinder(blocked, config, only("dice"), false, zone).status.getValue("dice").state)
        val open = FakeHost { _, request -> answer(true, if (asksRobots(request)) "" else fixture("jsonld.html")) }
        assertEquals(3, runFinder(open, config, only("dice"), false, zone).status.getValue("dice").count)
        val broken = FakeHost { _, _ -> answer(true, "not json") }
        assertEquals("error", runFinder(broken, config, only("ticketmaster"), false, zone).status.getValue("ticketmaster").state)
        val cached = FakeHost { _, _ -> answer(true, fixture("ticketmaster.json"), 5000) }
        assertEquals(SourceStatus("cached", 2, ageMs = 5000), runFinder(cached, config, only("ticketmaster"), false, zone).status["ticketmaster"])
    }

    @Test fun `the declared Apify route asks for the token, and a switched-off source is skipped`() = runBlocking {
        val declared = File("../data/source-decl.json").readText()
        val found = runFinder(FakeHost(decl = declared), config, eventsPrefs(config, null), false, zone)
        assertEquals(SourceStatus("needs-key", message = EventsText.NEEDS_TOKEN), found.status["ticketmaster"])
        assertEquals(Route(skip = "disabled"), routeOf(declared, "ra", """{"enabled":{"ra":false}}"""))
        assertEquals("me/mine", routeOf(declared, "ra", """{"actors":{"ra":"me/mine"}}""").actor)
        assertEquals(Route(skip = "not declared"), routeOf(declared, "nobody", null))
        val items = kotlinx.serialization.json.Json.parseToJsonElement("""[{"name":"N","startDate":"2026-11-06","venue":{"name":"V"},"url":"u"}]""")
        val rows = parseApifyItems((items as kotlinx.serialization.json.JsonArray), "dice", zone)
        assertEquals(listOf("dice:u", "N", "V"), rows[0].run { listOf(id, title, venue) })
        assertTrue(rows[0].allDay)
    }

    @Test fun `saving keeps the fields the engine stores`() {
        val e = FoundEvent("ra:1", "ra", "Night", 1000, venue = "Berghain", city = "Berlin", color = "#D81B60")
        val saved = savedShape(e, config)
        listOf("\"id\":\"ra:1\"", "\"calendarLabel\":\"Resident Advisor\"", "\"location\":\"Berghain, Berlin\"", "\"end\":3601000").forEach { assertTrue(saved, it in saved) }
        assertEquals(LocalDate(2026, 11, 4), dayOf(at(2026, 11, 4, 10), zone))
        assertEquals("a%20b%26", encodePart("a b&"))
    }
}
