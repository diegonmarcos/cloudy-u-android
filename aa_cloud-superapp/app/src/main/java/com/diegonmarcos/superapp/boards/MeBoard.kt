package com.diegonmarcos.superapp.boards

import android.util.Base64
import com.diegonmarcos.superapp.BuildConfig
import org.json.JSONArray
import org.json.JSONObject

/**
 * #2090 (owner order 2026-12-11) Notify > Boards > Me: exactly FOUR dense dashboard tables, in the declared order (build.json::
 * ui.me_board, baked into [BuildConfig.UI_ME_BOARD_B64]): Nav, Health, Money, Media. Each is fed from Cloud Me > Pers > Trackers
 * (#2089): Cloud Me publishes every Trackers dataset on its fleet IPC door as `trackers/<id>` = {id, title, page, mock, data}. The
 * SuperApp reads and draws it; it stores nothing.
 *  - nav: the published descriptor names Cloud Nav's ops; the table follows the first one (tracker/timeline) for the live rows.
 *  - health: the published Tracked metrics, one row each (label, goal and unit).
 *  - money: the published rows: the latest month's total, its categories, the latest day. The mock label shows while `mock`.
 *  - media: a published Cloud Gallery `summary` (key: value rows) if there is one, else ONE link row to Cloud Gallery.
 * Each table's header opens its Trackers page: extapp:cloud-me#page:<page>.
 *
 * Pure apart from [declared]: [tables] builds the tables from what the door answered (MeBoard2090Test).
 */
object MeBoard {
    data class Source(val app: String, val pkg: String, val opPrefix: String)
    data class Decl(val id: String, val label: String, val dataset: String, val page: String, val mockLabel: String, val fallback: String) {
        /** The header's link: the table's Trackers page in Cloud Me. */
        val link: String get() = "extapp:cloud-me#page:$page"
    }
    data class Board(val source: Source, val tables: List<Decl>)

    /** One row: [target] non-blank = a tap opens it. */
    data class Row(val label: String, val value: String, val target: String = "")
    /** One table: [mock] = the published dataset says mock (the header shows [Decl.mockLabel]); [note] = why there are no data rows. */
    data class Table(val decl: Decl, val rows: List<Row>, val mock: Boolean = false, val note: String = "")

    fun parse(json: String): Board = runCatching {
        val o = JSONObject(json)
        val s = o.getJSONObject("source")
        val a = o.optJSONArray("tables") ?: JSONArray()
        Board(Source(s.optString("app"), s.getString("package"), s.optString("op_prefix")),
            (0 until a.length()).map { i -> a.getJSONObject(i).let { t ->
                Decl(t.getString("id"), t.getString("label"), t.getString("dataset"), t.getString("page"), t.optString("mock_label"), t.optString("fallback"))
            } })
    }.getOrDefault(Board(Source("", "", ""), emptyList()))

    fun declared(): Board = parse(String(Base64.decode(BuildConfig.UI_ME_BOARD_B64, Base64.NO_WRAP)))

    /**
     * The tables, one per declared table in the declared order. [ask] asks a fleet app's door: (package, app, op, query) -> the
     * reply. Cloud Me is asked for `<op_prefix><dataset>`; Nav's published descriptor is followed to Cloud Nav.
     */
    fun tables(board: Board, ask: (String, String, String, Map<String, String>) -> Read<JSONObject>): List<Table> = board.tables.map { d ->
        when (val r = ask(board.source.pkg, board.source.app, board.source.opPrefix + d.dataset, emptyMap())) {
            is Read.Unavailable -> fallbackOr(d, Table(d, emptyList(), note = r.detail))
            is Read.Ok -> {
                val data = r.value.optJSONObject("data") ?: JSONObject()
                val mock = r.value.optBoolean("mock", false) || data.optBoolean("mock", false)
                val label = data.optString("label").takeIf { mock && it.isNotBlank() }
                val decl = if (label != null) d.copy(mockLabel = label) else d
                when (d.dataset) {
                    "nav" -> navTable(decl, data, ask)
                    "health" -> Table(decl, health(data))
                    "money" -> Table(decl, money(data), mock = mock)
                    "media" -> media(decl, data)
                    else -> Table(decl, emptyList(), note = "no rows for ${d.dataset}")
                }.let { if (mock && !it.mock) it.copy(mock = true) else it }
            }
        }
    }

    /** Media without a published summary (or Cloud Me not answering): one link row to Cloud Gallery. */
    private fun fallbackOr(d: Decl, t: Table): Table = if (d.fallback.isNotBlank()) Table(d, listOf(Row("Cloud Gallery", "Open", d.fallback))) else t

    private fun navTable(d: Decl, data: JSONObject, ask: (String, String, String, Map<String, String>) -> Read<JSONObject>): Table {
        val src = data.optJSONObject("source") ?: return Table(d, emptyList(), note = "Cloud Me published no Nav source")
        val op = src.optJSONArray("ops")?.optJSONObject(0) ?: return Table(d, emptyList(), note = "Cloud Me published no Nav op")
        val q = op.optJSONObject("query")?.let { o -> o.keys().asSequence().associateWith { o.optString(it) } }.orEmpty()
        val app = src.optString("app").ifBlank { "Cloud Nav" }.let { if (it == "cloud-nav") "Cloud Nav" else it }
        return when (val r = ask(src.optString("package"), app, op.optString("op"), q)) {
            is Read.Unavailable -> Table(d, emptyList(), note = r.detail)
            is Read.Ok -> Table(d, nav(runCatching { BoardsWire.timeline(r.value.toString()) }.getOrNull()))
        }
    }

    /** Cloud Nav's timeline as dense rows: the window, moves / stops / sleeps, steps, distance, the newest place. */
    fun nav(b: TimelineBoard?): List<Row> {
        if (b == null) return listOf(Row("Timeline", "unreadable"))
        val segs = b.segments
        val n = { k: String -> segs.count { it.kind == k } }
        return listOf(
            Row("Window", "last ${b.hours} h"),
            Row("Moves · stops · sleeps", "${n("move")} · ${n("stop")} · ${n("sleep")}"),
            Row("Steps", "%,d".format(segs.sumOf { it.steps })),
            Row("Distance", "%.1f km".format(segs.sumOf { it.distanceM } / 1000.0)),
            Row("Last place", segs.lastOrNull { it.place.isNotBlank() }?.place ?: "-"),
        )
    }

    /** The published Tracked metrics: one row per metric, its goal and unit. */
    fun health(data: JSONObject): List<Row> {
        val a = data.optJSONArray("metrics") ?: return emptyList()
        return (0 until a.length()).map { i -> a.getJSONObject(i) }.map { m ->
            val unit = m.optString("unit"); val goal = m.optDouble("goal", 0.0)
            Row(m.optString("label").ifBlank { m.optString("id") },
                if (goal > 0) "goal ${fmt(goal)} $unit".trim() else unit.ifBlank { "-" })
        }
    }

    /** The published expenditure rows: the latest month's total, its categories (largest first), then the latest day's total. */
    fun money(data: JSONObject): List<Row> {
        val a = data.optJSONArray("rows") ?: return emptyList()
        val cur = data.optString("currency")
        val rows = (0 until a.length()).map { a.getJSONObject(it) }.filter { it.optString("date").length >= 10 }
        if (rows.isEmpty()) return emptyList()
        val month = rows.maxOf { it.getString("date").take(7) }
        val inMonth = rows.filter { it.getString("date").startsWith(month) }
        val lastDay = rows.maxOf { it.getString("date") }
        val money = { v: Double -> "%.2f %s".format(v, cur).trim() }
        return listOf(Row("Month $month", money(inMonth.sumOf { it.optDouble("amount", 0.0) }))) +
            inMonth.groupBy { it.optString("category").ifBlank { "Other" } }.mapValues { (_, v) -> v.sumOf { it.optDouble("amount", 0.0) } }
                .entries.sortedByDescending { it.value }.map { Row(it.key, money(it.value)) } +
            Row("Day $lastDay", money(rows.filter { it.getString("date") == lastDay }.sumOf { it.optDouble("amount", 0.0) }))
    }

    /** Media: a published Cloud Gallery `summary` as key: value rows, else ONE link row to Cloud Gallery. */
    fun media(d: Decl, data: JSONObject): Table {
        val s = data.optJSONObject("summary")
        val target = data.optString("target").ifBlank { d.fallback }
        if (s == null || s.length() == 0) return Table(d, listOf(Row("Cloud Gallery", "Open", target)))
        return Table(d, s.keys().asSequence().map { k -> Row(k, s.opt(k)?.toString().orEmpty()) }.toList())
    }

    private fun fmt(v: Double): String = if (v == Math.floor(v)) v.toLong().toString() else v.toString()
}
