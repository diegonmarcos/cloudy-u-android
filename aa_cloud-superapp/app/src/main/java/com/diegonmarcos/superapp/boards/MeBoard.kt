package com.diegonmarcos.superapp.boards

import org.json.JSONArray
import org.json.JSONObject

/**
 * #2090 (owner order 2026-12-11) Notify > Boards > Me: exactly FOUR dense dashboard tables, in the declared order (build.json::
 * ui.me_board, served as the dataset me-board): Nav, Health, Money, Media. Each is fed from Cloud Me > Pers > Trackers
 * (#2089): Cloud Me publishes every Trackers dataset on its fleet IPC door as `trackers/<id>` = {id, title, page, mock, data}. The
 * SuperApp reads and draws it; it stores nothing.
 *  - nav: the published descriptor names Cloud Nav's ops; the table follows the first one (tracker/timeline) for the live rows.
 *  - health (#2094): Cloud Me's live values per metric (today, 7 days, goal, progress), drawn as rings, tiles and sparklines; never goals as values.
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

    /** #2094 One Browse tile of Cloud Me's Health > Tracked screen (HealthTracked.kt BROWSE): the tracker page, its colour key, its label and what it holds; a tap opens that page in Cloud Me. */
    data class Browse(val page: String, val color: String, val label: String, val what: String) {
        val target: String get() = "extapp:cloud-me#page:pers/$page"
    }
    /** The Browse tiles exactly as Cloud Me's Tracked screen lists them (pinned by MeBoard2094Test W1 against HealthTracked.kt and build.json). */
    val BROWSE: List<Browse> = listOf(
        Browse("activities", "steps", "Activities", "Steps, active minutes, distance, calories, sessions"),
        Browse("hr", "heart", "HR & HRV", "Resting HR, HRV and heart-rate zones"),
        Browse("sleep", "sleep", "Sleep", "Hours, stages per night, sleep debt"),
        Browse("bodycomp", "weight", "Body comp", "Weight, body fat, LBM and FFMI"),
        Browse("workout", "active", "Workout plan", "Your plan, weekly goal and history"),
    )

    /** One row: [target] non-blank = a tap opens it. */
    data class Row(val label: String, val value: String, val target: String = "")
    /** One table: [mock] = the published dataset says mock (the header shows [Decl.mockLabel]); [note] = why there are no data rows; [dash] = the dashboard (#2094) drawn from Cloud Me's live values. */
    data class Table(val decl: Decl, val rows: List<Row>, val mock: Boolean = false, val note: String = "", val dash: Dash? = null)

    /**
     * #2094 What a table draws. Every number here is a value Cloud Me read (data.live); a goal is only ever [HealthMetric.goal], the far end of a
     * ring, never a value. A metric without a value says so ([HealthMetric.noData]) with its source.
     */
    sealed interface Dash
    data class HealthMetric(val id: String, val label: String, val unit: String, val goal: Double, val decimals: Int, val today: Double?, val week: List<Double?>,
                            val weekDates: List<String>, val progress: Float?, val lastDate: String, val stale: Boolean, val source: String) {
        val hasData: Boolean get() = today != null
        val anyData: Boolean get() = today != null || week.any { it != null }
        /** The honest empty state: never a bare unit or a goal. */
        val noData: String get() = when {
            today == null && lastDate.isNotBlank() -> "no data since $lastDate"
            else -> "no data yet"
        } + " (source: ${source.ifBlank { "Health Connect, read by Cloud Me" }})"
        fun fmt(v: Double): String = "%.${decimals}f".format(java.util.Locale.US, v)
    }
    data class HealthDash(val status: String, val asOf: String, val why: String, val metrics: List<HealthMetric>) : Dash
    data class NavDash(val place: String, val sinceMs: Long, val moves: Int, val stops: Int, val sleeps: Int, val distanceM: Long, val steps: Long, val windowDays: Int,
                       val points: List<Pair<Double, Double>>, val dailyDates: List<String>, val dailyKm: List<Double?>, val sleepH: List<Double?>, val source: String) : Dash
    data class MoneyDash(val currency: String, val month: String, val monthTotal: Double, val days: List<Pair<String, Double>>, val categories: List<Pair<String, Double>>, val asOf: String,
                         val statement: List<StatementRow> = emptyList()) : Dash
    /** #2094 One line of Cloud Me's Money > Statements table (date, merchant / category, amount, the day's total), newest first. */
    data class StatementRow(val date: String, val merchant: String, val amount: Double, val dayTotal: Double)
    data class MediaDash(val images: Int, val videos: Int, val days: List<Pair<String, Int>>, val recent: List<RecentMedia>, val source: String) : Dash
    /** One newest item: [thumb] is the base64 JPEG Cloud Me made from MediaStore (blank = none, the row then shows its kind as text). */
    data class RecentMedia(val name: String, val video: Boolean, val added: Long, val thumb: String = "")

    fun parse(json: String): Board = runCatching {
        val o = JSONObject(json)
        val s = o.getJSONObject("source")
        val a = o.optJSONArray("tables") ?: JSONArray()
        Board(Source(s.optString("app"), s.getString("package"), s.optString("op_prefix")),
            (0 until a.length()).map { i -> a.getJSONObject(i).let { t ->
                Decl(t.getString("id"), t.getString("label"), t.getString("dataset"), t.getString("page"), t.optString("mock_label"), t.optString("fallback"))
            } })
    }.getOrDefault(Board(Source("", "", ""), emptyList()))

    /**
     * #1477 (runtime-data guard D3) the declaration is the shared tier-3 dataset me-board (data/fleet, generated from
     * build.json::ui.me_board by aa_cloud-superapp/data/gen-ui-datasets.py), served by Cloud Store; until it is served, the
     * byte-identical cold-start seed. No longer a BuildConfig field.
     */
    const val DATASET = "me-board"
    const val SEED = "seed/me-board.json"
    fun declared(ctx: android.content.Context): Board {
        val app = ctx.applicationContext
        return runCatching { com.diegonmarcos.superapp.fleetdata.FleetData.get(app, DATASET) { parse(it) } }.getOrNull()?.takeIf { it.tables.isNotEmpty() }
            ?: parse(runCatching { app.assets.open(SEED).bufferedReader().use { it.readText() } }.getOrDefault("{}"))
    }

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
                val live = data.optJSONObject("live")
                when (d.dataset) {
                    "nav" -> navTable(decl, data, live, ask)
                    "health" -> healthTable(decl, data, live)
                    "money" -> moneyTable(decl, data, live, mock)
                    "media" -> mediaTable(decl, data, live)
                    else -> Table(decl, emptyList(), note = "no rows for ${d.dataset}")
                }.let { if (mock && !it.mock) it.copy(mock = true) else it }
            }
        }
    }

    /** Media without a published summary (or Cloud Me not answering): one link row to Cloud Gallery. */
    private fun fallbackOr(d: Decl, t: Table): Table = if (d.fallback.isNotBlank()) Table(d, listOf(Row("Cloud Gallery", "Open", d.fallback))) else t

    private fun navTable(d: Decl, data: JSONObject, live: JSONObject?, ask: (String, String, String, Map<String, String>) -> Read<JSONObject>): Table {
        if (live != null) return navLive(d, live)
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
            Row("Last place", segs.lastOrNull { it.place.isNotBlank() }?.place ?: "no place recorded in this window"),
        )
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


    // ── #2094 the live dashboards: Cloud Me's data.live ──
    private fun arr(a: JSONArray?): List<JSONObject> = if (a == null) emptyList() else (0 until a.length()).map { a.getJSONObject(it) }
    private fun dbl(o: JSONObject, k: String): Double? = if (!o.has(k) || o.isNull(k)) null else o.optDouble(k).takeIf { !it.isNaN() }

    /** Health: no `live` = an older Cloud Me that publishes goals only; the board draws nothing from goals and says so. */
    private fun healthTable(d: Decl, data: JSONObject, live: JSONObject?): Table {
        if (live == null) return Table(d, emptyList(), note = "Cloud Me published the Tracked goals but no live values: update Cloud Me (source: Health Connect, read by Cloud Me)")
        return Table(d, emptyList(), note = live.optString("why"), dash = healthDash(live))
    }

    fun healthDash(live: JSONObject): HealthDash = HealthDash(live.optString("status"), live.optString("as_of"), live.optString("why"), arr(live.optJSONArray("metrics")).map { m ->
        val w = arr(m.optJSONArray("week"))
        HealthMetric(m.optString("id"), m.optString("label").ifBlank { m.optString("id") }, m.optString("unit"), m.optDouble("goal", 0.0), m.optInt("decimals"),
            dbl(m, "today"), w.map { dbl(it, "value") }, w.map { it.optString("date") }, dbl(m, "progress")?.toFloat(), m.optString("last_date"), m.optBoolean("stale"), m.optString("source"))
    })

    private fun navLive(d: Decl, live: JSONObject): Table {
        if (live.optString("status") != "live") return Table(d, emptyList(), note = "no data: ${live.optString("why").ifBlank { "Cloud Nav published nothing" }} (source: Cloud Nav, via Cloud Me)")
        val p = live.optJSONObject("last_place")
        val daily = arr(live.optJSONArray("daily"))
        return Table(d, emptyList(), dash = NavDash(p?.optString("name").orEmpty(), p?.optLong("since") ?: 0L, live.optInt("moves"), live.optInt("stops"), live.optInt("sleeps"),
            live.optLong("distance_m"), live.optLong("steps"), live.optInt("window_days"),
            arr(live.optJSONArray("points")).map { it.getDouble("lat") to it.getDouble("lon") },
            daily.map { it.optString("date") }, daily.map { (it.optLong("walk_m") + it.optLong("run_m") + it.optLong("vehicle_m")) / 1000.0 }, daily.map { dbl(it, "sleep_h") },
            live.optString("source")))
    }

    /** Money: Cloud Me's `live` when it has one, else the same split computed from the published rows (an older Cloud Me). */
    private fun moneyTable(d: Decl, data: JSONObject, live: JSONObject?, mock: Boolean): Table {
        val l = live?.takeIf { it.has("days") }
        val dash = if (l != null) MoneyDash(l.optString("currency"), l.optString("month"), l.optDouble("month_total"),
            arr(l.optJSONArray("days")).map { it.optString("date") to it.optDouble("total") }, arr(l.optJSONArray("categories")).map { it.optString("category") to it.optDouble("total") }, l.optString("as_of"), statement(data))
        else moneyFromRows(data)
        return if (dash == null) Table(d, emptyList(), mock = mock, note = "no data: the Money dataset has no rows (source: Cloud Me > Pers > Trackers > Money)")
        else Table(d, emptyList(), mock = mock, dash = dash)
    }

    /** The latest month of the published rows as Cloud Me's Statements page lists them: date, `merchant / category`, amount and the day's total, newest first. */
    fun statement(data: JSONObject): List<StatementRow> {
        val rows = arr(data.optJSONArray("rows")).filter { it.optString("date").length >= 10 }
        if (rows.isEmpty()) return emptyList()
        val month = rows.maxOf { it.getString("date").take(7) }
        val byDay = rows.groupBy { it.getString("date") }.mapValues { (_, v) -> v.sumOf { it.optDouble("amount", 0.0) } }
        return rows.filter { it.getString("date").startsWith(month) }.sortedByDescending { it.getString("date") }.map { r ->
            StatementRow(r.getString("date"), listOf(r.optString("merchant"), r.optString("category")).filter { it.isNotBlank() }.joinToString(" / "),
                r.optDouble("amount", 0.0), r.optDouble("daily_total", byDay.getValue(r.getString("date"))))
        }
    }

    fun moneyFromRows(data: JSONObject): MoneyDash? {
        val rows = arr(data.optJSONArray("rows")).filter { it.optString("date").length >= 10 }
        if (rows.isEmpty()) return null
        val byDay = rows.groupBy { it.getString("date") }.mapValues { (_, v) -> v.sumOf { it.optDouble("amount", 0.0) } }.toSortedMap().entries.toList().takeLast(14)
        val month = rows.maxOf { it.getString("date").take(7) }
        val inMonth = rows.filter { it.getString("date").startsWith(month) }
        return MoneyDash(data.optString("currency"), month, inMonth.sumOf { it.optDouble("amount", 0.0) }, byDay.map { it.key to it.value },
            inMonth.groupBy { it.optString("category").ifBlank { "Other" } }.mapValues { (_, v) -> v.sumOf { it.optDouble("amount", 0.0) } }.entries.sortedByDescending { it.value }.map { it.key to it.value }, byDay.last().key, statement(data))
    }

    private fun mediaTable(d: Decl, data: JSONObject, live: JSONObject?): Table {
        if (live != null && live.optString("status") == "live") return Table(d, emptyList(), dash = MediaDash(live.optInt("images"), live.optInt("videos"),
            arr(live.optJSONArray("days")).map { it.optString("date") to it.optInt("count") },
            arr(live.optJSONArray("recent")).map { RecentMedia(it.optString("name"), it.optBoolean("video"), it.optLong("added"), it.optString("thumb")) }, live.optString("source")))
        if (live != null) return Table(d, listOf(Row("Cloud Gallery", "Open", data.optString("target").ifBlank { d.fallback })),
            note = "no data: ${live.optString("why").ifBlank { "the phone's MediaStore holds no photos or videos" }} (source: MediaStore, read by Cloud Me)")
        return media(d, data)
    }

}
