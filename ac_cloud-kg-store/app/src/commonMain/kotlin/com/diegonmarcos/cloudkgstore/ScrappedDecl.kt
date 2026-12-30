package com.diegonmarcos.cloudkgstore

import kotlinx.serialization.json.JsonObject

/**
 * #1640 the Headless Browsers stack the Scrapped page lists, read at runtime from the kg dataset ([KgConfig.headless], #1547): the value of
 * ac_cloud-browser/build.json::ui.domains.headless, the one declaration Cloud Browser's Domains > Headless Browsers draws (#1637).
 * No service, field or link is named here: [stack] keeps every key the declaration gives, in its order.
 */
class HeadlessService(o: JsonObject) {
    val id: String = o.optStr("id")
    val title: String = o.optStr("title")
    val tagline: String = o.optStr("tagline")
    val service: String = o.optStr("service")
    val note: String = o.optStr("note")
    /** The stack description as declared: (key, text) in declaration order. */
    val stack: List<Pair<String, String>> = o.optObj("stack")?.let { s -> s.keys.map { it to s.optStr(it) }.filter { it.second.isNotEmpty() } } ?: emptyList()
    /** The API / MCP link: label, url and detail. */
    val link: Link? = o.optObj("link")?.let { Link(it.optStr("label"), it.optStr("url"), it.optStr("detail")) }

    data class Link(val label: String, val url: String, val detail: String)

    companion object {
        fun parse(text: String): List<HeadlessService> = jsonArray(text).filterIsInstance<JsonObject>().map { HeadlessService(it) }
    }
}

/** #1640 the repository the Me tab clones at runtime, as build.json::ui.me declares it (owner, repo, ref, entry); no credential. */
data class MeRepo(val owner: String, val repo: String, val ref: String, val entry: String) {
    companion object {
        fun parse(text: String): MeRepo = jsonObject(text).let { MeRepo(it.str("owner"), it.str("repo"), it.optStr("ref", "main"), it.optStr("entry")) }
    }
}
