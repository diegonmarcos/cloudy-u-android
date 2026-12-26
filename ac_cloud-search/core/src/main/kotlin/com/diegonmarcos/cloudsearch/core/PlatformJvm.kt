package com.diegonmarcos.cloudsearch.core

import com.diegonmarcos.cloudsearch.core.agents.BudgetLedger
import java.io.ByteArrayInputStream
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

// #2353 the JVM halves of what src/commonMain asks of its platform; the browser's are src/wasmJsMain/PlatformWasm.kt.

internal fun fixedDecimals(v: Double, n: Int): String = String.format(Locale.ROOT, "%.${n}f", v)

/** Midnight UTC of a `yyyy-MM-dd` prefix, or null. */
internal fun isoDayMillis(s: String?): Long? =
    runCatching { LocalDate.parse(s!!.take(10)).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli() }.getOrNull()

internal fun rssItems(xml: String, feed: String): List<FeedItem> {
    val doc = secureXml().newDocumentBuilder().parse(ByteArrayInputStream(xml.toByteArray(Charsets.UTF_8)))
    val items = doc.getElementsByTagName("item")
    return (0 until items.length).map { i ->
        val e = items.item(i) as org.w3c.dom.Element
        fun child(tag: String): String? = e.getElementsByTagName(tag).item(0)?.textContent?.trim()?.takeIf { it.isNotEmpty() }
        FeedItem(
            title = child("title") ?: "",
            text = Parsers.strip(child("description") ?: ""),
            url = child("link"),
            date = child("pubDate")?.let { d -> runCatching { ZonedDateTime.parse(d, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() }.getOrNull() },
            feed = feed,
        )
    }
}

internal fun atomEntries(xml: String, feed: String): List<FeedItem> {
    val doc = secureXml().newDocumentBuilder().parse(ByteArrayInputStream(xml.toByteArray(Charsets.UTF_8)))
    val entries = doc.getElementsByTagName("entry")
    return (0 until entries.length).map { i ->
        val e = entries.item(i) as org.w3c.dom.Element
        fun child(tag: String): String? = e.getElementsByTagName(tag).item(0)?.textContent?.trim()?.takeIf { it.isNotEmpty() }
        val links = e.getElementsByTagName("link")
        val href = (0 until links.length).map { links.item(it) as org.w3c.dom.Element }
            .firstOrNull { it.getAttribute("rel").let { r -> r.isEmpty() || r == "alternate" } }?.getAttribute("href")?.takeIf { it.isNotEmpty() }
        FeedItem(
            title = child("title") ?: "",
            text = Parsers.strip(child("media:description") ?: child("summary") ?: ""),
            url = href,
            date = (child("published") ?: child("updated"))?.let { d -> runCatching { ZonedDateTime.parse(d).toInstant().toEpochMilli() }.getOrNull() },
            feed = feed,
        )
    }
}

/** A feed is remote input: no DTDs, no external entities. */
private fun secureXml(): DocumentBuilderFactory = DocumentBuilderFactory.newInstance().apply {
    isNamespaceAware = false
    runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
    isExpandEntityReferences = false
}

private fun epochDay(ms: Long, zone: ZoneId): Long = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate().toEpochDay()

fun Chat.bucket(updated: Long, now: Long, zone: ZoneId): Chat.Bucket = bucketOfDays(epochDay(updated, zone), epochDay(now, zone))

/** Sessions grouped Today / Previous 7 Days / Older by [zone]'s calendar days. */
fun Chat.group(sessions: List<Chat.Session>, now: Long, zone: ZoneId): List<Pair<Chat.Bucket, List<Chat.Session>>> =
    groupByDay(sessions, epochDay(now, zone)) { epochDay(it, zone) }

/** The calendar day [nowMs] falls on in [zone], as `2026-10-08` (what the day's spend is filed under). */
fun BudgetLedger.Companion.dayKey(nowMs: Long, zone: ZoneId): String = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate().toString()
