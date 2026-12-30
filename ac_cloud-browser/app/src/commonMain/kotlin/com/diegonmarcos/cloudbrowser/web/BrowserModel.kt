package com.diegonmarcos.cloudbrowser.web

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.diegonmarcos.cloudbrowser.sites.list
import com.diegonmarcos.cloudbrowser.sites.obj
import com.diegonmarcos.cloudbrowser.sites.objects
import com.diegonmarcos.cloudbrowser.sites.text
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.FleetClock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** A search engine of ui.browser.search_engines: [template] carries {q}. */
data class Engine(val id: String, val label: String, val template: String)

/** A named link. [group] is the folder it is listed under. */
data class Link(val title: String, val url: String, val group: String = "")

/** An open tab: [back] and [forward] are the addresses the shell itself opened in it (a page's own links stay inside its frame). */
data class Tab(val url: String, val back: List<String> = emptyList(), val forward: List<String> = emptyList(), val private: Boolean = false, val reloads: Int = 0)

data class Visit(val url: String, val atMs: Long)

/** The declarations the page was built with: build.json::ui.browser (the same block the APK bakes). */
class BrowserDecl(val browser: JsonObject, val sites: JsonObject, frameRefusers: String) {
    val engines: List<Engine> = browser["search_engines"].objects().map { Engine(it["id"].text(), it["label"].text(), it["template"].text()) }
    val defaultEngine: String = browser["default_engine"].text()
    val defaultTabUrl: String = browser["default_tab_url"].text()
    val favouritesBar: List<JsonObject> = browser["favourites_bar"].objects()
    val favourites: List<Link> = browser["favourites"].obj()["items"].objects().map { Link(it["title"].text(), it["url"].text(), it["group"].text()) }
    val settings: List<JsonObject> = browser["settings"].objects()
    val permissions: List<JsonObject> = browser["site_permissions"].objects()
    private val refusers: List<String> = frameRefusers.split(',').map { it.trim() }.filter { it.isNotEmpty() }

    /** True for a site declared to refuse being shown inside another page (X-Frame-Options / CSP frame-ancestors). */
    fun refusesFrames(url: String): Boolean = hostOf(url).let { h -> refusers.any { h == it || h.endsWith(".$it") } }
}

fun hostOf(url: String): String = url.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore('#').substringAfterLast('@').substringBefore(':').lowercase()

private val SAFE = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_.~"

fun encodeQuery(q: String): String = q.encodeToByteArray().joinToString("") { b ->
    val c = b.toInt().toChar()
    if (c in SAFE) c.toString() else "%" + (b.toInt() and 0xff).toString(16).uppercase().padStart(2, '0')
}

/** What the address bar was given: a web address as it is, a bare host as https, anything else to the engine. Only http(s) is ever opened. */
fun resolveInput(input: String, engine: Engine?): String? {
    val t = input.trim()
    if (t.isEmpty()) return null
    if (t.startsWith("http://", true) || t.startsWith("https://", true)) return t
    if (' ' !in t && '.' in t && ':' !in t.substringBefore('/')) return "https://$t"
    return engine?.template?.replace("{q}", encodeQuery(t))
}

/** Tabs, history and bookmarks, kept in the platform's key/value store (a browser: localStorage). Private tabs are never written. */
class BrowserState(private val platform: AppPlatform, val decl: BrowserDecl) {
    private val kv = platform.kv("browser")
    val tabs = mutableStateListOf<Tab>()
    var current by mutableStateOf(0)
        private set
    val history = mutableStateListOf<Visit>()
    val bookmarks = mutableStateListOf<Link>()
    var engineId by mutableStateOf(kv.getString("search_engine_id") ?: decl.defaultEngine)
        private set
    var homepage by mutableStateOf(kv.getString("homepage").orEmpty())
        private set

    val engine: Engine? get() = decl.engines.firstOrNull { it.id == engineId } ?: decl.engines.firstOrNull()
    val tab: Tab? get() = tabs.getOrNull(current)

    init {
        stored("tabs").forEach { val u = it.obj()["url"].text(); if (u.isNotEmpty()) tabs += Tab(u) }
        stored("history").forEach { val o = it.obj(); history += Visit(o["url"].text(), o["at"].text().toLongOrNull() ?: 0L) }
        stored("bookmarks").forEach { val o = it.obj(); bookmarks += Link(o["title"].text(), o["url"].text(), o["group"].text()) }
        if (tabs.isEmpty()) tabs += Tab(home())
        current = (kv.getString("current")?.toIntOrNull() ?: 0).coerceIn(0, tabs.lastIndex)
    }

    private fun stored(key: String): List<JsonElement> = kv.getString(key)?.let { runCatching { Json.parseToJsonElement(it).list() }.getOrNull() }.orEmpty()

    fun home(): String = homepage.ifBlank { decl.defaultTabUrl }

    private fun save() {
        val kept = tabs.filter { !it.private }
        kv.putString("tabs", JsonArray(kept.map { JsonObject(mapOf("url" to JsonPrimitive(it.url))) }).toString())
        kv.putString("current", kept.indexOf(tab).coerceAtLeast(0).toString())
        kv.putString("history", JsonArray(history.map { JsonObject(mapOf("url" to JsonPrimitive(it.url), "at" to JsonPrimitive(it.atMs.toString()))) }).toString())
        kv.putString("bookmarks", JsonArray(bookmarks.map { JsonObject(mapOf("title" to JsonPrimitive(it.title), "url" to JsonPrimitive(it.url), "group" to JsonPrimitive(it.group))) }).toString())
    }

    private fun visit(url: String) {
        history.add(0, Visit(url, FleetClock.nowMs()))
        while (history.size > 500) history.removeAt(history.lastIndex)
    }

    /** Opens [url] in the showing tab. */
    fun open(url: String) {
        val t = tab ?: return newTab(url)
        if (t.url != url) tabs[current] = t.copy(url = url, back = t.back + t.url, forward = emptyList())
        if (!t.private) visit(url)
        save()
    }

    fun newTab(url: String = home(), private: Boolean = false) {
        tabs += Tab(url, private = private)
        current = tabs.lastIndex
        if (!private) visit(url)
        save()
    }

    fun select(i: Int) { current = i.coerceIn(0, tabs.lastIndex); save() }

    fun close(i: Int) {
        if (i !in tabs.indices) return
        tabs.removeAt(i)
        if (tabs.isEmpty()) tabs += Tab(home())
        current = (if (i < current) current - 1 else current).coerceIn(0, tabs.lastIndex)
        save()
    }

    fun back() { val t = tab ?: return; val to = t.back.lastOrNull() ?: return; tabs[current] = t.copy(url = to, back = t.back.dropLast(1), forward = t.forward + t.url); save() }

    fun forward() { val t = tab ?: return; val to = t.forward.lastOrNull() ?: return; tabs[current] = t.copy(url = to, back = t.back + t.url, forward = t.forward.dropLast(1)); save() }

    fun reload() { val t = tab ?: return; tabs[current] = t.copy(reloads = t.reloads + 1) }

    fun toggleBookmark(url: String) {
        val i = bookmarks.indexOfFirst { it.url == url }
        if (i >= 0) bookmarks.removeAt(i) else bookmarks += Link(hostOf(url), url)
        save()
    }

    fun chooseEngine(id: String) { engineId = id; kv.putString("search_engine_id", id) }
    fun chooseHomepage(url: String) { homepage = url.trim(); kv.putString("homepage", homepage) }
    fun clearHistory() { history.clear(); save() }
    fun closeAll() { tabs.clear(); tabs += Tab(home()); current = 0; save() }
}
