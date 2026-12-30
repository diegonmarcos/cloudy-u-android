package com.diegonmarcos.cloudkgstore

import kotlinx.serialization.json.JsonObject

/** One page of the kg dataset's pages: its [kind] picks the reader, the rest is what that reader is told. */
class KgPage(val id: String, o: JsonObject) {
    /** The fleet service a page rerank asks (embeddings-api) and the model it names. */
    data class Rerank(val service: String, val path: String, val model: String)

    val kind: String = o.str("kind")
    val services: List<String> = o.strings("services")
    val verticals: List<String> = o.strings("verticals")
    val methods: List<String> = o.strings("methods")
    val service: String = o.optStr("service")
    val probePath: String = o.optStr("probe_path")
    val gatewayRoute: String = o.optStr("gateway_route")
    /** The honest sentence for "nothing is declared here" (an app with no MCP endpoint yet). */
    val missing: String = o.optStr("missing")
    val rerank: Rerank? = o.optObj("rerank")?.let { Rerank(it.str("service"), it.str("path"), it.str("model")) }
}

/** The runtime dataset kg (data/fleet/app/<package>/kg.json), read through libs:fleet-data-client. Nothing here names a page, a service or a vertical: they are all in the JSON. */
class KgConfig(
    val timeoutMs: Int, val mcpPath: String, val responseChars: Int, val pages: Map<String, KgPage>, val ask: Ask,
    /** #1640 the Headless Browsers stack the Scrapped page lists (kg.json::scrapped.headless); empty when the dataset names none. */
    val headless: List<HeadlessService> = emptyList(),
) {
    data class Ask(val page: String, val system: String, val suggestions: List<String>, val mcps: List<String>)

    fun page(id: String): KgPage? = pages[id]

    companion object {
        /** #1547 the runtime dataset (Cloud Store, repo data/fleet/app/com.diegonmarcos.cloudkgstore/kg.json); no asset. */
        const val DATASET = "kg"

        /** What the app shows while Cloud Store has not served [DATASET] yet: no page, no suggestion. Never cached as the real config. */
        val EMPTY = KgConfig(8000, "/mcp", 2000, emptyMap(), Ask("", "", emptyList(), emptyList()))

        const val KIND_BINARY = "binary"
        const val KIND_DEBUG = "debug"
        const val KIND_MCP = "mcp"
        const val KIND_CONSOLE = "console"
        const val KIND_CODE = "code"
        const val KIND_CGC = "cgc"
        const val KIND_SEMANTIC = "semantic"
        const val KIND_GRAPH = "graph"
        const val KIND_PHONE_APPS = "phone_apps"
        const val KIND_NEWS = "news"
        const val KIND_VERTICALS = "verticals"
        val KINDS = setOf(KIND_BINARY, KIND_DEBUG, KIND_MCP, KIND_CONSOLE, KIND_CODE, KIND_CGC, KIND_SEMANTIC, KIND_GRAPH, KIND_PHONE_APPS, KIND_NEWS, KIND_VERTICALS)

        fun parse(text: String): KgConfig {
            val o = jsonObject(text)
            val pages = o.obj("pages").filterKeys { !it.startsWith("_") }.mapValues { KgPage(it.key, it.value as JsonObject) }
            val a = o.obj("ask")
            val ask = Ask(a.str("page"), a.str("system"), a.arr("suggestions").strings(), a.strings("mcps"))
            // An unreadable scrapped block is "nothing declared" for that page, never a refused dataset.
            val headless = runCatching { o.optObj("scrapped")?.optArr("headless")?.let { HeadlessService.parse(it.toString()) } }.getOrNull() ?: emptyList()
            val cfg = KgConfig(o.int("timeout_ms"), o.str("mcp_path"), o.int("response_chars"), pages, ask, headless)
            require(pages.values.all { it.kind in KINDS }) { "kg.json::pages names a kind that is none of $KINDS" }
            require(cfg.mcpPath.startsWith("/")) { "kg.json::mcp_path must start with /" }
            return cfg
        }
    }
}
