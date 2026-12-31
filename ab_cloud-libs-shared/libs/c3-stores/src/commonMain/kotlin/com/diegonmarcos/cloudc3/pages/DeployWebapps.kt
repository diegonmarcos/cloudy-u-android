package com.diegonmarcos.cloudc3.pages

import com.diegonmarcos.cloudc3.pages.DeploysModel.Cell
import com.diegonmarcos.cloudc3.pages.DeploysModel.Item
import com.diegonmarcos.cloudc3.pages.DeploysModel.Page
import com.diegonmarcos.cloudc3.pages.StoresBoard.Fact
import com.diegonmarcos.cloudc3.pages.StoresBoard.Tone
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * #2464 Stores > Deploys > Webapps-Wasm and Webapps-JS: the webapps of data/webapps_declared.json as the SAME rows as the containers
 * ([DeploysModel.Item], the same columns), Declared from the declaration and Deployed from one HTTP check per page. A value a web
 * page cannot have says "n/a" with the reason.
 */
object DeployWebapps {
    enum class Shelf(val id: String, val title: String) { WASM("wasm", "Webapps-Wasm"), JS("js", "Webapps-JS") }

    data class App(
        val name: String, val repo: String, val path: String, val project: String, val cats: List<String>, val framework: String,
        val urls: List<String>, val declared: Boolean, val kind: String, val target: String, val reason: String, val sha: String, val date: String,
    )

    data class Doc(val wasm: List<App>, val js: List<App>, /** Where they are served, as the declaration names it. */ val host: String = "") { fun of(s: Shelf) = if (s == Shelf.WASM) wasm else js }

    /** One HTTP check: [code] null = it could not be made, [why] says why. */
    data class Probe(val code: Int?, val why: String = "")

    const val SERVED = "HTTP 200"
    const val PUBLISHED_NOT_DECLARED = "DRIFT: published, not declared"
    const val NOT_SERVED = "DRIFT: declared, URL not served"

    fun parse(text: String): Doc {
        val root = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return Doc(emptyList(), emptyList())
        fun list(key: String, js: Boolean) = (root[key] as? JsonArray).orEmpty().mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            fun s(k: String) = (o[k] as? JsonPrimitive)?.contentOrNull.orEmpty()
            val urls = (o["urls"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
            App(s("name"), s("repo"), s("path"), s("project"), listOf(s("cat1"), s("cat2"), s("cat3")), s("framework"), urls,
                js || s("declared") == "true", s("kind"), s("target"), s("reason"), s("sha"), s("date"))
        }
        return Doc(list("wasm", false), list("js", true), (root["host"] as? JsonPrimitive)?.contentOrNull.orEmpty())
    }

    /** The first route of every app: what Check now asks. */
    fun probeUrls(apps: List<App>): List<String> = apps.mapNotNull { it.urls.firstOrNull() }.distinct()

    fun items(page: Page, shelf: Shelf, doc: Doc, probes: Map<String, Probe>): List<Item> = DeploysModel.complete(page, doc.of(shelf).map { a ->
        val host = doc.host
        val url = a.urls.firstOrNull()
        val probe = url?.let { probes[it] }
        val served = probe?.code == 200
        val built = a.sha.isNotBlank()
        val expected = shelf == Shelf.JS || a.declared
        val live = when {
            url == null -> Cell("not published")
            probe == null -> Cell(DeploysModel.na2("not checked yet"))
            probe.code == null -> Cell(DeploysModel.na2(probe.why))
            else -> Cell("HTTP ${probe.code}", if (served) Tone.OK else Tone.BAD)
        }
        val drift = when {
            !expected && built -> Cell(PUBLISHED_NOT_DECLARED, Tone.BAD)
            expected && probe?.code != null && !served -> Cell(NOT_SERVED, Tone.BAD)
            expected && served -> Cell(DeploysModel.MATCHES, Tone.OK)
            !expected -> Cell(DeploysModel.MATCHES)
            else -> Cell(DeploysModel.na2("not checked yet"))
        }
        val flags = mutableSetOf("static")
        if (drift.text.startsWith("DRIFT")) flags += "drift"
        if (served) flags += "running"
        if (!expected) flags += "nobuild"
        val published = if (built) listOf(a.date.take(10), a.sha.take(7)).filter { it.isNotBlank() }.joinToString(" \u00B7 ") else DeploysModel.na2("no published build on record")
        val cells = linkedMapOf(
            "class" to Cell(if (expected) "STATIC" else "NONE"), "host" to Cell(host), "kind" to Cell(shelf.title),
            "dstate" to Cell(if (shelf == Shelf.JS) "published page" else if (a.declared) "wasm build" else "no wasm build" + if (a.kind == "container") " (web: ${a.target})" else ""),
            "live" to live, "drift" to drift,
            "framework" to Cell(a.framework.ifBlank { DeploysModel.na2("no framework declared") }),
            "repo" to Cell(a.repo + if (a.path.isBlank()) "" else " / ${a.path}"),
            "mesh" to Cell(DeploysModel.na2("static, not on the mesh")), "public" to Cell(url?.let { it.substringBefore('/') + ":443" } ?: DeploysModel.na2("no route")),
            "ram" to Cell(DeploysModel.na2("static, no process")), "cpulim" to Cell(DeploysModel.na2("static, no process")), "cpu" to Cell(DeploysModel.na2("static, no process")),
            "data" to Cell(DeploysModel.na2("no volume")), "image" to Cell(DeploysModel.na2("asset size not declared")), "disk" to Cell(DeploysModel.na2("asset size not declared")),
            "idle" to Cell(DeploysModel.na2("static")), "deploy" to Cell(published),
        )
        if (page == Page.DECLARED) {
            cells["deployed"] = when {
                url == null -> { if (expected) flags += "not_deployed"; Cell(DeploysModel.NOT_DEPLOYED, if (expected) Tone.WARN else Tone.NONE) }
                served -> Cell("deployed", Tone.OK)
                probe?.code != null -> { flags += "not_deployed"; Cell(DeploysModel.NOT_DEPLOYED, Tone.WARN) }
                else -> Cell(live.text)
            }
        } else {
            cells["state"] = live
            cells["up"] = Cell(DeploysModel.na2("static, no uptime"))
            cells["uptodate"] = Cell(DeploysModel.na2("the page serves no version"))
        }
        val path = listOf(a.project) + a.cats
        val name = a.name
        val facts = listOfNotNull(
            Fact("Repo", a.repo), Fact("Path", a.path.ifBlank { "-" }), Fact("Framework", cells.getValue("framework").text),
            Fact("Declaration", if (shelf == Shelf.JS) "front-html repos-pages.json" else a.reason.ifBlank { "web.kind ${a.kind.ifBlank { "-" }}" }),
            Fact("Published build", published),
        ) + a.urls.map { Fact("Route", it) }
        val tone = if (drift.tone == Tone.BAD) Tone.BAD else if (served) Tone.OK else Tone.NONE
        val key = "web:${shelf.id}:${a.repo}:$name"
        val sourceUrl = "https://github.com/${StoresBoard.OWNER}/${a.repo}" + if (a.path.isBlank() || a.path == ".") "" else "/tree/main/${a.path}"
        Item(
            key, name, DeploysModel.Kind.WEB, host, if (expected) "STATIC" else "NONE", path.map { it.ifBlank { DeploysModel.UNASSIGNED } }, cells, flags, tone,
            StoresBoard.Row(key, host, drift.text, tone, name, a.reason, "", facts = facts, url = sourceUrl),
            (listOf(name, host) + path + cells.values.map { it.text } + a.urls).joinToString(" ").lowercase(),
            urls = a.urls, repo = a.repo,
        )
    })

    fun chips(page: Page): List<Pair<String, String>> = if (page == Page.DECLARED)
        listOf("" to "All", "static" to "Static", "not_deployed" to "Not deployed", "nobuild" to "No build", "drift" to "Drift")
    else listOf("" to "All", "running" to "Served", "drift" to "Drift", "nobuild" to "No build")

    fun summary(page: Page, items: List<Item>): List<Pair<String, String>> = if (page == Page.DECLARED) listOf(
        "Declared" to items.count { "nobuild" !in it.flags }.toString(), "Repos" to items.map { it.repo }.distinct().size.toString(),
        "URLs" to items.sumOf { it.urls.size }.toString(), "Not deployed" to items.count { "not_deployed" in it.flags }.toString(),
    ) else listOf(
        SERVED to items.count { "running" in it.flags }.toString(), "Drift" to items.count { "drift" in it.flags }.toString(),
        "Not declared" to items.count { it.text("drift") == PUBLISHED_NOT_DECLARED }.toString(), "Pages" to items.size.toString(),
    )
}
