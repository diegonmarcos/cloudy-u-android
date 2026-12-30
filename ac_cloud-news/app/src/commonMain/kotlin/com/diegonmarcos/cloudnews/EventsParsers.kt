package com.diegonmarcos.cloudnews

import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** #2490 the ticketers' answers, parsed as events-core.js parses them. */

private fun json(body: String) = Json.parseToJsonElement(body)

/** The first of a value that may be one thing or a list of them. */
private fun JsonElement?.one(): JsonElement? = if (this is JsonArray) firstOrNull() else this

private fun priceText(min: String, currency: String): String =
    if (min.isEmpty() || min.toDoubleOrNull() == 0.0) "" else (if (currency.isEmpty()) "" else "$currency ") + min.removeSuffix(".0")

private fun ticketmasterHint(segment: String, genre: String): String {
    val s = fold(segment)
    val g = fold(genre)
    return when {
        s == "sports" -> "sports"
        s == "music" -> if (Regex("dance|electronic|techno|house").containsMatchIn(g)) "raves" else "music"
        s.startsWith("arts") -> if (Regex("fine art|museum|photograph").containsMatchIn(g)) "art" else "theatre"
        else -> ""
    }
}

private fun bestImage(images: List<JsonElement>): String = images.map { it.asObject() }.filter { it["url"].str().isNotEmpty() }
    .maxByOrNull { (if (it["ratio"].str() == "16_9") 1e6 else 0.0) + it["width"].num() }?.get("url").str()

private fun parseTicketmaster(body: String, zone: TimeZone): List<FoundEvent> =
    json(body).asObject()["_embedded"].asObject()["events"].arr().map { it.asObject() }.mapNotNull { e ->
        val st = e["dates"].asObject()["start"].asObject()
        val local = st["localDate"].str()
        val start = parseTime(st["dateTime"].str(), zone)
            ?: runCatching { LocalDateTime.parse(local + "T" + st["localTime"].str().ifEmpty { "00:00:00" }).toInstant(zone).toEpochMilliseconds() }.getOrNull()
            ?: return@mapNotNull null
        val cl = e["classifications"].arr().firstOrNull().asObject()
        val v = e["_embedded"].asObject()["venues"].arr().firstOrNull().asObject()
        val pr = e["priceRanges"].arr().firstOrNull().asObject()
        val genre = cl["genre"].asObject()["name"].str()
        FoundEvent(
            "ticketmaster:" + e["id"].str(), "ticketmaster", e["name"].str(), start, allDay = st["noSpecificTime"].flag(), venue = v["name"].str(),
            city = v["city"].asObject()["name"].str(), image = bestImage(e["images"].arr()), url = e["url"].str(), price = priceText(pr["min"].str(), pr["currency"].str()),
            hint = ticketmasterHint(cl["segment"].asObject()["name"].str(), genre), genre = genre,
        )
    }

private val SKIDDLE = mapOf("LIVE" to "music", "FEST" to "music", "CLUB" to "raves", "COMEDY" to "theatre", "THEATRE" to "theatre", "ARTS" to "art", "SPORT" to "sports", "BARS" to "food")

private fun parseSkiddle(body: String, zone: TimeZone): List<FoundEvent> = json(body).asObject()["results"].arr().map { it.asObject() }.mapNotNull { e ->
    val timed = 'T' in e["startdate"].str()
    val raw = e.first("startdate", "date").str()
    val start = parseTime(raw, zone) ?: return@mapNotNull null
    val v = e["venue"].asObject()
    FoundEvent(
        "skiddle:" + e["id"].str(), "skiddle", e["eventname"].str(), start, parseTime(e["enddate"].str(), zone) ?: 0, !timed, v["name"].str(), v["town"].str(),
        e.first("largeimageurl", "imageurl").str(), e["link"].str(), e["entryprice"].str(), SKIDDLE[e["EventCode"].str()].orEmpty(),
    )
}

private fun parseResidentAdvisor(body: String, zone: TimeZone): List<FoundEvent> =
    json(body).asObject()["data"].asObject()["eventListings"].asObject()["data"].arr().map { it.asObject() }.mapNotNull { row ->
        val e = row["event"].asObject()
        val start = parseTime(e.first("startTime", "date")?.str() ?: row["listingDate"].str(), zone) ?: return@mapNotNull null
        val v = e["venue"].asObject()
        val path = e["contentUrl"].str()
        FoundEvent(
            "ra:" + (e.first("id") ?: row["id"]).str(), "ra", e["title"].str(), start, parseTime(e["endTime"].str(), zone) ?: 0, false, v["name"].str(),
            v["area"].asObject()["name"].str(), e["flyerFront"].str(), if (path.isEmpty()) "" else "https://ra.co$path", hint = "raves",
            genre = e["artists"].arr().joinToString(", ") { it.asObject()["name"].str() },
        )
    }

private val LD_HINT = mapOf(
    "MusicEvent" to "music", "TheaterEvent" to "theatre", "DanceEvent" to "theatre", "ComedyEvent" to "theatre", "SportsEvent" to "sports",
    "VisualArtsEvent" to "art", "ExhibitionEvent" to "art", "FoodEvent" to "food",
)

private fun types(o: JsonObject): List<String> = when (val t = o["@type"]) {
    is JsonArray -> t.map { it.str() }
    else -> listOf(t.str())
}

private fun ldWalk(node: JsonElement?, out: MutableList<JsonObject>) {
    when (node) {
        is JsonArray -> node.forEach { ldWalk(it, out) }
        is JsonObject -> {
            if (types(node).any { it.endsWith("Event") || it == "Festival" }) out.add(node)
            listOf("@graph", "itemListElement", "item", "mainEntity", "subEvent").forEach { ldWalk(node[it], out) }
        }
        else -> Unit
    }
}

private fun ldImage(x: JsonElement?): String = when (val one = x.one()) {
    is JsonObject -> one["url"].str()
    else -> one.str()
}

private val LD_SCRIPT = Regex("""<script[^>]*type=["']application/ld\+json["'][^>]*>([\s\S]*?)</script>""", RegexOption.IGNORE_CASE)

private fun parseJsonLd(html: String, source: String, zone: TimeZone): List<FoundEvent> {
    val nodes = mutableListOf<JsonObject>()
    // one bad block must not drop the page
    LD_SCRIPT.findAll(html).forEach { m -> runCatching { ldWalk(json(m.groupValues[1]), nodes) } }
    return nodes.mapNotNull { e ->
        val raw = e["startDate"].str()
        val name = e["name"].str()
        if (name.isEmpty()) return@mapNotNull null
        val dateOnly = parseDateKey(raw) != null
        val start = parseTime(raw, zone) ?: return@mapNotNull null
        val loc = e["location"].one().asObject()
        val address = loc["address"]
        val offer = e["offers"].one().asObject()
        val url = e.first("url")?.str() ?: offer["url"].str()
        val endRaw = e["endDate"].str()
        FoundEvent(
            "$source:" + (e.first("@id")?.str() ?: url.ifEmpty { slugify(name) + "-" + start }), source, name, start,
            if (parseDateKey(endRaw) != null) 0 else parseTime(endRaw, zone) ?: 0, dateOnly, loc["name"].str(),
            if (address is JsonObject) address["addressLocality"].str() else address.str(), ldImage(e["image"]), url,
            priceText(offer.first("price", "lowPrice").str(), offer["priceCurrency"].str()), types(e).mapNotNull { LD_HINT[it] }.lastOrNull().orEmpty(),
        )
    }
}

/** The ICS engine's rows (call "events"). */
fun parseEngineRows(rows: String): List<FoundEvent> = bridgeAnswer(rows).arr().map { it.asObject() }.mapNotNull { e ->
    val start = (e.first("start", "startUtcMillis")).num().toLong()
    if (start == 0L) return@mapNotNull null
    FoundEvent(
        "ics:" + e["id"].str(), "ics", e["title"].str(), start, e.first("end", "endUtcMillis").num().toLong(), e["allDay"].flag(), e["location"].str(),
        genre = e["calendarLabel"].str(), color = e["color"].str(),
    )
}

private fun nameOf(x: JsonElement?): String = when (val one = x.one()) {
    is JsonObject -> one.first("name", "title").str()
    else -> one.str()
}

/** The dataset items of any Apify actor: the first present of each common field name wins. */
fun parseApifyItems(items: List<JsonElement>, source: String, zone: TimeZone): List<FoundEvent> = items.filterIsInstance<JsonObject>().mapNotNull { e ->
    val title = e.first("name", "title", "eventName", "event_name").str()
    val first = e.first("startDate", "start_date", "startsAt", "start", "dateStart", "date", "dateTime", "datetime") as? JsonPrimitive
    if (title.isEmpty() || first == null) return@mapNotNull null
    val dateOnly = parseDateKey(first.content) != null
    val start = (if (first.isString) parseTime(first.content, zone) else first.content.toLongOrNull()) ?: return@mapNotNull null
    val endRaw = e.first("endDate", "end_date", "endsAt", "end", "dateEnd").str()
    val url = e.first("url", "link", "eventUrl", "event_url", "ticketUrl").str()
    FoundEvent(
        "$source:" + (e.first("id", "@id", "eventId")?.str() ?: url.ifEmpty { slugify(title) + "-" + start }), source, title, start,
        if (parseDateKey(endRaw) != null) 0 else parseTime(endRaw, zone) ?: 0, dateOnly, nameOf(e.first("venue", "venueName", "location", "place")),
        nameOf(e.first("city", "addressLocality")), ldImage(e.first("image", "imageUrl", "image_url", "thumbnail", "flyer")), url,
        e.first("price", "priceRange", "minPrice").str(), genre = e.first("category", "genre", "type").str(),
    )
}

fun parseTicketer(parser: String, body: String, source: String, zone: TimeZone): List<FoundEvent> = when (parser) {
    "ticketmaster" -> parseTicketmaster(body, zone)
    "skiddle" -> parseSkiddle(body, zone)
    "ra" -> parseResidentAdvisor(body, zone)
    "jsonld" -> parseJsonLd(body, source, zone)
    else -> error("no parser $parser")
}
