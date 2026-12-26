@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package com.diegonmarcos.cloudsearch.core

import org.json.JSONObject

// #2353 the browser halves of PlatformJvm.kt and Engine.kt's Cache; wasm-logic holds the pure ones to the JVM's answers. The browser's Http is the
// web host's to hand in (SearchEngine takes the interface).

private fun jsEncode(s: String): String = js("encodeURIComponent(s).replace(/[!'()~]/g, function (c) { return '%' + c.charCodeAt(0).toString(16).toUpperCase(); })")

internal fun urlEncode(s: String): String = jsEncode(s)

private fun jsFixed(v: Double, n: Int): String = js("v.toFixed(n)")

internal fun fixedDecimals(v: Double, n: Int): String = jsFixed(v, n)

private fun jsIsoDay(s: String): Double = js("(function () { var t = Date.parse(s + 'T00:00:00Z'); return !isNaN(t) && new Date(t).toISOString().slice(0, 10) === s ? t : NaN; })()")

/** Midnight UTC of a `yyyy-MM-dd` prefix, or null. */
internal fun isoDayMillis(s: String?): Long? {
    val day = s?.take(10) ?: return null
    if (!Regex("""\d{4}-\d{2}-\d{2}""").matches(day)) return null
    return jsIsoDay(day).takeIf { !it.isNaN() }?.toLong()
}

// The browser's XML reader. A feed is remote input: one that declares a DTD is refused, as the JVM's parser refuses it.
private external interface XmlElement : JsAny {
    val textContent: String?
    fun getAttribute(name: String): String?
    fun getElementsByTagName(tag: String): XmlList
}

private external interface XmlList : JsAny {
    val length: Int
    fun item(index: Int): XmlElement?
}

private fun jsParseXml(xml: String): XmlElement =
    js("(function () { var d = new DOMParser().parseFromString(xml, 'application/xml'); if (d.getElementsByTagName('parsererror').length) throw new Error('not XML'); return d.documentElement; })()")

private fun elements(xml: String, tag: String): List<XmlElement> {
    require(!xml.contains("<!DOCTYPE")) { "a feed with a DOCTYPE is refused" }
    val found = jsParseXml(xml).getElementsByTagName(tag)
    return (0 until found.length).mapNotNull { found.item(it) }
}

private fun XmlElement.child(tag: String): String? = getElementsByTagName(tag).item(0)?.textContent?.trim()?.takeIf { it.isNotEmpty() }

private fun jsDate(text: String): Double = js("Date.parse(text)")

private fun dateMillis(text: String): Long? = jsDate(text).takeIf { !it.isNaN() }?.toLong()

internal fun rssItems(xml: String, feed: String): List<FeedItem> = elements(xml, "item").map { e ->
    FeedItem(e.child("title") ?: "", Parsers.strip(e.child("description") ?: ""), e.child("link"), e.child("pubDate")?.let(::dateMillis), feed)
}

internal fun atomEntries(xml: String, feed: String): List<FeedItem> = elements(xml, "entry").map { e ->
    val links = e.getElementsByTagName("link")
    val href = (0 until links.length).mapNotNull { links.item(it) }
        .firstOrNull { it.getAttribute("rel").let { r -> r.isNullOrEmpty() || r == "alternate" } }?.getAttribute("href")?.takeIf { it.isNotEmpty() }
    FeedItem(
        e.child("title") ?: "", Parsers.strip(e.child("media:description") ?: e.child("summary") ?: ""), href,
        (e.child("published") ?: e.child("updated"))?.let(::dateMillis), feed,
    )
}

private fun jsStoreGet(k: String): String? = js("globalThis.localStorage ? localStorage.getItem(k) : null")

private fun jsStorePut(k: String, v: String): Boolean =
    js("(function () { if (!globalThis.localStorage) return false; try { localStorage.setItem(k, v); return true; } catch (e) { return false; } })()")

/** Raw responses in the browser's storage, keyed by what was asked; what the storage refuses (quota, none) stays for this page's life. */
class Cache(private val name: String) {
    data class Entry(val body: String, val at: Long)

    private val memory = HashMap<String, Entry>()

    fun put(key: String, body: String, at: Long) {
        if (!jsStorePut("$name|$key", JSONObject().put("at", at).put("body", body).toString())) memory[key] = Entry(body, at)
    }

    fun get(key: String): Entry? = memory[key] ?: jsStoreGet("$name|$key")?.let { text ->
        runCatching { JSONObject(text).let { Entry(it.getString("body"), it.getLong("at")) } }.getOrNull()
    }
}
