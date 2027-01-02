package com.diegonmarcos.cloudme

import org.json.JSONArray
import org.json.JSONObject

/**
 * #2538 Pers > Personal Cards, as data: the block of data/ui/pers/pers-cards.json laid over the published portfolio snapshot
 * (data/web/personal-portfolio.json) and the phone's ledger counts. [PersCards.html] is the one drawing: the screen and the
 * exported file are the same pages. No Android type here, so PersCards2538Test reads every row without a device.
 */
object PersCards {

    enum class Scope(val label: String) { ALL("All"), PUBLIC("Public"), DEVICE("On device") }

    /** One table cell: [bold] before [text], [small] after it, [mock] marks a value that stands in for the phone's own. */
    data class Cell(val text: String = "", val bold: String = "", val small: String = "", val mock: Boolean = false) {
        val plain: String get() = listOf(bold, text, small).filter { it.isNotEmpty() }.joinToString(" ") + if (mock) " (mock)" else ""
    }

    /** One row: [id] is the portfolio entry it stands for, [seen] is public, web, device or new. */
    data class Row(val id: String, val cells: List<Cell>, val seen: String) {
        fun matches(query: String, scope: Scope): Boolean = inScope(seen, scope) && cells.joinToString(" ") { it.plain }.contains(query.trim(), ignoreCase = true)
    }

    data class Table(val title: String, val hue: String, val head: List<String>, val note: String, val rows: List<Row>)

    /** One Refs collection: its rows are the items of the portfolio entry [id]. */
    data class Collection(val id: String, val label: String, val count: Int, val unit: String, val seen: String, val items: List<Row>)

    data class Doc(
        val name: String, val subtitle: String, val tagline: String, val date: String, val meta: List<String>, val footer: String, val source: String,
        val facts: List<Pair<String, String>>, val prompts: List<Pair<String, String>>, val interests: List<String>,
        val tables: List<Table>, val connectTitle: String, val connect: List<Row>, val glance: List<Pair<String, String>>,
        val refsTitle: String, val refsHue: String, val refs: List<Collection>,
    )

    private val TABLES = listOf("socials", "scanners", "achieves", "trackers")

    fun inScope(seen: String, scope: Scope): Boolean = when (scope) {
        Scope.ALL -> true
        Scope.PUBLIC -> seen == "public" || seen == "web"
        Scope.DEVICE -> seen == "device"
    }

    private fun JSONArray?.objects(): List<JSONObject> = this?.let { a -> (0 until a.length()).map { a.getJSONObject(it) } }.orEmpty()
    private fun JSONArray?.strings(): List<String> = this?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()

    private fun seenOf(entry: JSONObject): String = when (entry.optString("visibility")) { "public" -> "public"; "external" -> "web"; else -> "device" }

    /** [records] answers (done, to do) of a ledger tab on this phone; (0, 0) keeps the declared mock. */
    fun doc(decl: JSONObject, snapshot: JSONObject, date: String, records: (String) -> Pair<Int, Int> = { 0 to 0 }): Doc {
        val entries = snapshot.getJSONArray("entries").objects().associateBy { it.getString("id") }
        val feeds = snapshot.optJSONArray("feeds").objects().associateBy { it.optString("href") }
        val profile = snapshot.getJSONObject("profile")
        fun entry(id: String) = entries[id] ?: JSONObject()

        val socials = decl.getJSONObject("socials").getJSONArray("rows").objects().map { r ->
            val id = r.getString("id"); val e = entry(id); val feed = feeds[e.optString("href")]
            val handle = feed?.optString("handle").orEmpty()
            val fact = e.optJSONObject("fact")
            Row(id, listOf(
                Cell(r.optString("name").ifEmpty { feed?.optString("label") ?: e.optString("label") }, small = r.optString("small")),
                Cell(r.optString("handle").ifEmpty { if (handle.isEmpty() || handle.contains('/')) handle else "@$handle" }),
                when {
                    feed != null -> Cell(feed.optString("unit"), bold = feed.optString("count"))
                    fact != null -> Cell(fact.optString("unit"), bold = fact.optString("count"))
                    else -> Cell()
                },
            ), "public")
        }
        val scanners = decl.getJSONObject("scanners").getJSONArray("rows").objects().map { r ->
            Row(r.getString("id"), listOf(Cell(r.getString("name")), Cell(r.getString("reads")), Cell(r.getString("source"))), r.getString("seen"))
        }
        fun ledgers(key: String) = decl.getJSONObject(key).getJSONArray("rows").objects().map { r ->
            val id = r.getString("id"); val e = entry(id); val fact = e.optJSONObject("fact")
            val (done, todo) = if (r.has("real")) records(id) else 0 to 0
            val record = when {
                done + todo > 0 -> Cell(r.getString("real").replace("{done}", "$done").replace("{todo}", "$todo").replace("{total}", "${done + todo}"))
                r.has("mock") -> Cell(r.getString("mock"), mock = true)
                else -> Cell(fact?.optString("unit").orEmpty(), bold = fact?.optString("text").orEmpty())
            }
            Row(id, listOf(Cell(e.optString("label")), Cell(e.optString("note").ifEmpty { e.optString("line") }), record), "device")
        }
        val rows = mapOf("socials" to socials, "scanners" to scanners, "achieves" to ledgers("achieves"), "trackers" to ledgers("trackers"))
        val tables = TABLES.map { k ->
            val t = decl.getJSONObject(k)
            Table(t.getString("title"), t.getString("hue"), t.getJSONArray("head").strings(), t.optString("note"), rows.getValue(k))
        }

        val refsDecl = decl.getJSONObject("refs")
        val refs = refsDecl.getJSONArray("rows").strings().map { id ->
            val e = entry(id); val fact = e.optJSONObject("fact") ?: JSONObject()
            val seen = seenOf(e)
            val items = e.optJSONArray("collection").objects().map { x ->
                val by = listOf(x.optString("by"), x.optString("year")).filter { it.isNotEmpty() }
                Row(id, listOf(Cell(x.getString("title"), small = if (x.optString("by").isNotEmpty()) by.joinToString(" ") else x.optString("count"))), seen)
            }
            Collection(id, e.optString("label"), fact.optInt("count"), fact.optString("unit"), seen, items)
        }

        val connectDecl = decl.getJSONObject("connect")
        val connect = connectDecl.getJSONArray("rows").strings().map { id -> entry(id).let { Row(id, listOf(Cell(it.optString("label")), Cell(it.optString("line"))), seenOf(it)) } }

        fun pairs(key: String, k: String, v: String) = profile.optJSONArray(key).objects().map { it.getString(k) to it.getString(v) }
        val glance = listOf(
            "Social pages" to "${socials.size}",
            "Posts · pins · lists" to "${feeds.values.sumOf { it.optInt("count") }}",
            "Cities" to entry("geo").optJSONObject("fact")?.optString("text").orEmpty(),
            "Refs kept" to "${refs.sumOf { it.count }}",
        )
        return Doc(
            decl.getString("name"), decl.getString("subtitle"), profile.getString("tagline"), date, decl.getJSONArray("meta").strings(),
            decl.getString("footer"), decl.getString("source"), pairs("facts", "label", "value"), pairs("prompts", "q", "a"),
            profile.optJSONArray("chips").strings(), tables, connectDecl.getString("title"), connect, glance,
            refsDecl.getString("title"), refsDecl.getString("hue"), refs,
        )
    }

    /** The rows the toolbar leaves: tables, Connect and Refs items; the profile column is always whole. */
    fun filtered(d: Doc, query: String, scope: Scope): Doc = d.copy(
        tables = d.tables.map { t -> t.copy(rows = t.rows.filter { it.matches(query, scope) }) },
        connect = d.connect.filter { it.matches(query, scope) },
        refs = d.refs.map { c -> c.copy(items = c.items.filter { it.matches(query, scope) }) },
    )

    private fun lines(d: Doc): List<List<String>> {
        val tables = d.tables.flatMap { t -> t.rows.map { r -> listOf(t.title) + r.cells.map { it.plain } + r.seen } }
        val refs = d.refs.flatMap { c -> c.items.map { r -> listOf(d.refsTitle, c.label, r.cells[0].text, r.cells[0].small, r.seen) } }
        val connect = d.connect.map { r -> listOf(d.connectTitle, r.cells[0].plain, r.cells[1].plain, "", r.seen) }
        return listOf(listOf("Section", "Item", "Detail", "Value", "Seen")) + tables + refs + connect
    }

    fun csv(d: Doc): String = lines(d).joinToString("") { l ->
        l.joinToString(",") { v -> if (v.any { it == ',' || it == '"' || it == '\n' }) "\"" + v.replace("\"", "\"\"") + "\"" else v } + "\r\n"
    }

    /** What Copy puts on the clipboard: the same rows, tab separated. */
    fun text(d: Doc): String = lines(d).joinToString("\n") { it.joinToString("\t") }

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#x27;")

    private fun cellHtml(c: Cell): String =
        (if (c.bold.isNotEmpty()) "<b>${esc(c.bold)}</b>" + (if (c.text.isNotEmpty()) " " else "") else "") + esc(c.text) +
            (if (c.small.isNotEmpty()) " <small>${esc(c.small)}</small>" else "") + (if (c.mock) "<sup>mock</sup>" else "")

    private fun tag(seen: String): String {
        val cls = when (seen) { "public" -> "pub"; "web" -> "web"; "device" -> "dev"; else -> "new" }
        return "<i class=\"t $cls\">${esc(seen)}</i>"
    }

    private fun section(title: String, count: String, hue: String, body: String, note: String = "") =
        "<div class=\"sec\"><h3 style=\"--h:$hue\">${esc(title)}<span>${esc(count)}</span></h3>${if (note.isEmpty()) "" else "<p class=note>${esc(note)}</p>"}$body</div>"

    private fun table(t: Table) = "<table class=\"\"><thead><tr>" + t.head.joinToString("") { "<th>${esc(it)}</th>" } + "</tr></thead><tbody>" +
        t.rows.joinToString("") { r -> "<tr>" + (r.cells.map(::cellHtml) + tag(r.seen)).joinToString("") { "<td>$it</td>" } + "</tr>" } + "</tbody></table>"

    private fun dl(pairs: List<Pair<String, String>>, cls: String = "") =
        "<dl$cls>" + pairs.joinToString("") { (k, v) -> "<dt>${esc(k)}</dt><dd>${esc(v)}</dd>" } + "</dl>"

    /** The two A4 pages of [d]; a section with no row left is not drawn. */
    fun pages(d: Doc): List<String> {
        val side = "<div class=\"ph\">${esc(d.name.take(1))}</div>\n<h5>Profile</h5>${dl(d.facts)}\n<h5>In my words</h5>${dl(d.prompts)}\n" +
            "<h5>Interests</h5><div class=\"chips\">${d.interests.joinToString("") { "<i>${esc(it)}</i>" }}</div>\n" +
            (if (d.connect.isEmpty()) "" else "<h5>${esc(d.connectTitle)}</h5>${dl(d.connect.map { it.cells[0].plain to it.cells[1].plain })}\n") +
            "<h5>At a glance</h5>${dl(d.glance, " class=\"kpi\"")}"
        val meta = d.meta.joinToString("<br>") { esc(it) }
        val main = d.tables.filter { it.rows.isNotEmpty() }.joinToString("\n") { section(it.title, "${it.rows.size}", it.hue, table(it), it.note) }
        val one = "<div class=\"page\"><header><div><h1>${esc(d.name)}</h1><h2>${esc(d.subtitle)}</h2><p>${esc(d.tagline)}</p></div><div class=\"meta\">$meta<br><b>${esc(d.date)}</b></div></header>\n" +
            "<div class=\"cols\"><aside>$side</aside><main>\n$main\n</main></div><footer><span>${esc(d.footer)}</span><span>1 / 2</span></footer></div>"
        val shown = d.refs.filter { it.items.isNotEmpty() }
        val refs = if (shown.isEmpty()) "" else section(d.refsTitle, "${shown.sumOf { it.count }} items in ${shown.size} collections", d.refsHue,
            "<div class=\"refs\">" + shown.joinToString("") { c ->
                "<div class=\"ref\"><h4>${esc(c.label)} <span>${c.count} ${esc(c.unit)}</span></h4><ol>${c.items.joinToString("") { "<li>${cellHtml(it.cells[0])}</li>" }}</ol></div>"
            } + "</div>")
        val two = "<div class=\"page\"><header class=\"small\"><div><h1>${esc(d.name)}</h1><h2>${esc(d.subtitle)} · continued</h2></div><div class=\"meta\">$meta</div></header>\n" +
            "$refs\n<footer><span>${esc(d.source)}</span><span>2 / 2</span></footer></div>"
        return listOf(one, two)
    }

    private const val HEAD = "<!doctype html><meta charset=\"utf-8\">"
    private const val PRINT = "@page{size:A4;margin:0}body{margin:0;background:#07030d} .page{margin:0 auto 16px}"

    /** The standalone file "HTML A4" saves. [css] is data/web/pers-cards.css. */
    fun html(d: Doc, css: String): String = HEAD + "<style>" + PRINT + css.trimEnd('\n') + "</style>" + pages(d).joinToString("")

    /** The same pages on the phone: a viewport one A4 wide (so the screen width fits it, pinch zooms) and a label above each. */
    fun screenHtml(d: Doc, css: String): String = HEAD + "<meta name=\"viewport\" content=\"width=818\"><style>" + PRINT +
        ".lbl{margin:4px 12px 6px;font:20px system-ui;color:#a79dbf}" + css.trimEnd('\n') + "</style>" +
        pages(d).mapIndexed { i, p -> "<div class=\"lbl\">A4 · page ${i + 1} of 2${if (i == 0) " · pinch to zoom" else ""}</div>$p" }.joinToString("")
}

/** #2538 the Personal hub's tiles: one per declared category, its count and pages read from the section's rows. */
object PersHub {
    data class Tile(val group: String, val label: String, val line: String, val hue: String, val pages: List<Pair<String, String>>) {
        val count: Int get() = pages.size
    }

    fun tiles(categories: JSONArray, groups: List<Pair<String, String>>, pagesOf: (group: String) -> List<Pair<String, String>>): List<Tile> {
        val labels = groups.toMap()
        return (0 until categories.length()).map { categories.getJSONObject(it) }.map { c ->
            val id = c.getString("group")
            Tile(id, labels[id].orEmpty(), c.getString("line"), c.getString("hue"), pagesOf(id))
        }
    }
}
