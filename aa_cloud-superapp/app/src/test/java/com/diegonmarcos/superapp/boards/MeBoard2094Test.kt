package com.diegonmarcos.superapp.boards

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.diegonmarcos.superapp.health.ui.MetricColor
import com.diegonmarcos.superapp.health.ui.TrackerPalette
import com.diegonmarcos.superapp.launcher.AggregatorState
import com.diegonmarcos.superapp.launcher.BoardMeTrackersBody
import com.diegonmarcos.superapp.launcher.MeBoardTags
import com.diegonmarcos.superapp.ui.KitPageHarness
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * #2094 Notify > Boards > Me redone as dashboards fed by Cloud Me's LIVE values (data.live of trackers/<id>), drawn with the libs:health components
 * Cloud Me's Health pages draw (TrackerCard, GoalRings, MiniRing, Sparkline, BarsChart, SegmentBar, MiniMap).
 *   G1 a board fed only goals (Cloud Me's declaration without data.live) shows no metric value at all, says so, and never draws a goal as a value (planted: a goal
 *      read as today, red)
 *   G2 every Health metric shows a value or an explicit 'no data since <date> (source: ...)' / 'no data yet (source: ...)'; no text is a bare unit (planted: bpm alone, red)
 *   G3 the dashboards draw: rings and one tile per metric, Nav's place and map, Money's categories and mock label, Media's newest items; headers open Cloud Me
 *   G4 design parity: the palette and metric colours are Cloud Me's (colors.xml), Cloud Me's chart file delegates to the same lib, the board draws only lib widgets
 *      (planted: a board with a Canvas of its own, red); a PNG of the board is written to build/board-shots/ for the ship workflow
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h3600dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MeBoard2094Test : KitPageHarness() {
    private val real = Boards.source
    private val opened = mutableListOf<String>()
    private val me = File("../../ac_cloud-me")

    private fun metric(id: String, label: String, unit: String, goal: Double, dec: Int, today: Double?, week: List<Double?>, last: String) =
        JSONObject().put("id", id).put("label", label).put("unit", unit).put("goal", goal).put("decimals", dec)
            .put("today", today ?: JSONObject.NULL).put("progress", if (today == null || goal <= 0) JSONObject.NULL else (today / goal).coerceIn(0.0, 1.0))
            .put("week", JSONArray(week.mapIndexed { i, v -> JSONObject().put("date", "2026-12-0${i + 1}").put("value", v ?: JSONObject.NULL) }))
            .put("last_date", last).put("stale", false).put("source", "Health Connect, read by Cloud Me")

    private fun liveHealth() = JSONObject().put("status", "live").put("as_of", "2026-12-11").put("why", "").put("metrics", JSONArray()
        .put(metric("steps", "Steps", "steps", 8000.0, 0, 6432.0, listOf(5000.0, 7000.0, 8200.0, 3000.0, 6100.0, 9000.0, 6432.0), "2026-12-11"))
        .put(metric("active", "Active minutes", "min", 30.0, 0, 41.0, listOf(10.0, 20.0, null, 35.0, 12.0, 40.0, 41.0), "2026-12-11"))
        .put(metric("calories", "Calories", "kcal", 500.0, 0, 380.0, listOf(300.0, 410.0, 520.0, 200.0, 330.0, 480.0, 380.0), "2026-12-11"))
        .put(metric("distance", "Distance", "km", 5.0, 2, 4.2, listOf(3.0, 4.0, 5.5, 2.0, 3.9, 5.1, 4.2), "2026-12-11"))
        .put(metric("heart", "Heart rate", "bpm", 0.0, 0, null, listOf(null, null, 71.0, null, null, null, null), "2026-12-03"))
        .put(metric("sleep", "Sleep", "h", 8.0, 1, 7.2, listOf(6.0, 7.0, 8.0, 5.5, 7.1, 7.9, 7.2), "2026-12-11"))
        .put(metric("weight", "Weight", "kg", 0.0, 1, null, listOf(null, null, null, null, null, null, null), ""))
        .put(metric("water", "Water", "mL", 2000.0, 0, 1500.0, listOf(1000.0, 1800.0, 2100.0, 900.0, 1600.0, 2000.0, 1500.0), "2026-12-11")))

    private fun liveNav() = JSONObject().put("status", "live").put("window_days", 3).put("source", "Cloud Nav (tracker/segments, tracker/daily)")
        .put("last_place", JSONObject().put("name", "Cafe Central").put("since", System.currentTimeMillis() - 3_600_000L).put("kind", "stop"))
        .put("moves", 5).put("stops", 4).put("sleeps", 2).put("distance_m", 18_400).put("steps", 12_345)
        .put("points", JSONArray((0 until 12).map { JSONObject().put("lat", 48.85 + it * 0.002).put("lon", 2.35 + (it % 4) * 0.003).put("kind", "stop").put("t", it.toLong()) }))
        .put("daily", JSONArray((1..7).map { JSONObject().put("date", "2026-12-0$it").put("walk_m", 3000L * it).put("run_m", 0L).put("vehicle_m", 1000L).put("sleep_h", 6.5).put("visits", 3) }))

    private fun liveMoney() = JSONObject().put("status", "mock").put("mock", true).put("currency", "EUR").put("month", "2026-10").put("month_total", 412.5).put("as_of", "2026-10-31")
        .put("days", JSONArray((1..14).map { JSONObject().put("date", "2026-10-%02d".format(it)).put("total", 10.0 + it * 3) }))
        .put("categories", JSONArray().put(JSONObject().put("category", "Groceries").put("total", 200.0)).put(JSONObject().put("category", "Leisure").put("total", 112.5)).put(JSONObject().put("category", "Transport").put("total", 100.0)))

    /** A real small JPEG as base64 (what Cloud Me's thumbnail is). */
    private fun jpegB64(): String {
        val bmp = android.graphics.Bitmap.createBitmap(16, 16, android.graphics.Bitmap.Config.ARGB_8888).also { it.eraseColor(android.graphics.Color.rgb(200, 80, 40)) }
        val out = java.io.ByteArrayOutputStream(); bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 70, out)
        return android.util.Base64.encodeToString(out.toByteArray(), android.util.Base64.NO_WRAP)
    }

    private fun liveMedia() = JSONObject().put("status", "live").put("source", "MediaStore (Cloud Gallery's media)").put("images", 5210).put("videos", 88)
        .put("days", JSONArray((1..7).map { JSONObject().put("date", "2026-12-0$it").put("count", it % 4) }))
        .put("recent", JSONArray().put(JSONObject().put("name", "IMG_0042.jpg").put("video", false).put("added", System.currentTimeMillis() / 1000 - 600).put("thumb", jpegB64()))
            .put(JSONObject().put("name", "VID_0007.mp4").put("video", true).put("added", System.currentTimeMillis() / 1000 - 7200)))

    private fun answer(id: String, data: JSONObject, mock: Boolean = false) = JSONObject().put("id", id).put("mock", mock).put("data", data)

    private fun ask(withLive: Boolean)= { pkg: String, app: String, op: String, _: Map<String, String> ->
        if (pkg != "com.diegonmarcos.cloudme" || !op.startsWith("trackers/")) Read.Unavailable(Why.NOT_INSTALLED, "$app is not installed")
        else Read.Ok(when (op.removePrefix("trackers/")) {
            "health" -> answer("health", JSONObject().put("metrics", liveHealth().getJSONArray("metrics").let { a ->
                JSONArray((0 until a.length()).map { JSONObject().put("id", a.getJSONObject(it).getString("id")).put("goal", a.getJSONObject(it).getDouble("goal")).put("unit", a.getJSONObject(it).getString("unit")) }) })
                .also { if (withLive) it.put("live", liveHealth()) })
            "nav" -> answer("nav", JSONObject().also { if (withLive) it.put("live", liveNav()) })
            "money" -> answer("money", JSONObject().put("mock", true).put("label", "Mock data").put("currency", "EUR").put("rows", JSONArray()
                .put(JSONObject().put("date", "2026-10-31").put("merchant", "Mercado Central").put("category", "Groceries").put("amount", 31.8).put("daily_total", 41.7))
                .put(JSONObject().put("date", "2026-10-31").put("merchant", "Cafe Luna").put("category", "Food").put("amount", 9.9).put("daily_total", 41.7))
                .put(JSONObject().put("date", "2026-10-30").put("merchant", "Fuel Station 24").put("category", "Transport").put("amount", 47.3).put("daily_total", 47.3))).also { if (withLive) it.put("live", liveMoney()) }, mock = true)
            else -> answer("media", JSONObject().put("target", "extapp:cloud-gallery").also { if (withLive) it.put("live", liveMedia()) })
        })
    }

    private inner class Src(val live: Boolean) : BoardsSource {
        override fun fleetMail(limit: Int): Read<List<InboxItem>> = Read.Ok(emptyList())
        override fun phoneNotifications(): Read<List<InboxItem>> = Read.Ok(emptyList())
        override fun steps(days: Int): Read<StepsBoard> = Read.Ok(StepsBoard(0, emptyList(), "", "", "", null))
        override fun places(days: Int): Read<List<PlacesDay>> = Read.Ok(emptyList())
        override fun taskProjects(): Read<List<TaskProject>> = Read.Ok(emptyList())
        override fun fleetJson(pkg: String, app: String, op: String, q: Map<String, String>) = ask(live)(pkg, app, op, q)
    }

    @After fun restore() { Boards.source = real }

    private fun render(live: Boolean) {
        Boards.source = { Src(live) }
        val st = AggregatorState(ApplicationProvider.getApplicationContext<Application>(), "me-2094", emptyList(), emptyList())
        showKit { Column(Modifier.verticalScroll(rememberScrollState())) { BoardMeTrackersBody(st) { opened += it } } }
        compose.waitUntil(5_000) { runCatching { node(MeBoardTags.table("media")) }.isSuccess }
        compose.waitForIdle()
    }

    private fun node(tag: String): SemanticsNode = compose.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode()
    private fun allTexts(): List<String> = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text), useUnmergedTree = true).fetchSemanticsNodes()
        .flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty().map { t -> t.text } }
    private fun texts(tag: String): String {
        fun all(n: SemanticsNode): List<String> = n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + n.children.flatMap(::all)
        return all(node(tag)).joinToString(" ")
    }

    /** A metric cell with neither a value nor an explicit no-data state (a bare unit such as 'bpm' under its name). */
    private fun cellViolation(parts: List<String>): Boolean {
        val body = parts.filter { it != "7 days" }.drop(1)  // the first text is the metric's name
        return body.none { it.startsWith("no data") } && body.none { p -> p.any(Char::isDigit) }
    }
    private fun partsOf(tag: String): List<String> {
        fun all(n: SemanticsNode): List<String> = n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + n.children.flatMap(::all)
        return all(node(tag))
    }

    // ── G1 ──
    @Test fun `G1 a board fed only goals shows no value and says so`() {
        val tables = MeBoard.tables(MeBoard.declared(org.robolectric.RuntimeEnvironment.getApplication()), ask(false))
        val h = tables.first { it.decl.id == "health" }
        assertNull("no dashboard from goals", h.dash)
        assertTrue(h.note.contains("no live values"))
        assertTrue(h.rows.isEmpty())
        // planted: a reader that takes the goal as today's value is caught by the metric's own rule
        val steps = MeBoard.healthDash(liveHealth()).metrics.first { it.id == "steps" }
        assertTrue(valueIsGoal(steps.copy(today = steps.goal)))
        assertTrue(!valueIsGoal(steps))
    }
    private fun valueIsGoal(m: MeBoard.HealthMetric) = m.goal > 0 && m.today == m.goal && m.week.none { it == m.goal }

    // ── G2 ──
    @Test fun `G2 every metric shows a value or an explicit no-data state`() {
        val d = MeBoard.healthDash(liveHealth())
        assertEquals(listOf("steps", "active", "calories", "distance", "heart", "sleep", "weight", "water"), d.metrics.map { it.id })
        for (m in d.metrics) assertTrue("${m.id} has a value or a no-data text", m.hasData || (m.noData.startsWith("no data") && m.noData.contains("source:")))
        assertEquals("no data since 2026-12-03 (source: Health Connect, read by Cloud Me)", d.metrics.first { it.id == "heart" }.noData)
        assertEquals("no data yet (source: Health Connect, read by Cloud Me)", d.metrics.first { it.id == "weight" }.noData)
        render(true)
        val all = allTexts()
        assertTrue(all.any { it == "no data since 2026-12-03 (source: Health Connect, read by Cloud Me)" })
        assertTrue(all.any { it == "no data yet (source: Health Connect, read by Cloud Me)" })
        for (id in d.metrics.map { it.id }) {
            assertNotNull("tile $id", runCatching { node(MeBoardTags.metric(id)) }.getOrNull())
            assertFalse("tile $id shows a value or a no-data state: ${partsOf(MeBoardTags.metric(id))}", cellViolation(partsOf(MeBoardTags.metric(id))))
        }
        // planted: a cell that is only its name and unit is red
        assertTrue(cellViolation(listOf("Heart rate", "bpm", "7 days")))
        assertTrue(cellViolation(listOf("Weight", "kg")))
        assertFalse(cellViolation(listOf("Weight", "no data yet (source: x)", "7 days")))
    }

    // ── G3 ──
    @Test fun `G3 the four dashboards draw and open Cloud Me`() {
        render(true)
        assertTrue(texts(MeBoardTags.metric("steps")).contains("6432"))
        assertNotNull(runCatching { node(MeBoardTags.rings) }.getOrNull())
        assertTrue(texts(MeBoardTags.navPlace).contains("Cafe Central"))
        assertNotNull(runCatching { node(MeBoardTags.navMap) }.getOrNull())
        assertEquals("Mock data", texts(MeBoardTags.mock("money")))
        for (c in listOf("Groceries", "Leisure", "Transport")) assertNotNull("category $c", runCatching { node(MeBoardTags.category(c)) }.getOrNull())
        assertNotNull(runCatching { node(MeBoardTags.recent("IMG_0042.jpg")) }.getOrNull())
        // #2094 the newest photo shows its own thumbnail (Cloud Me made it from MediaStore); the video that came without one keeps its text row
        assertNotNull(runCatching { node(MeBoardTags.thumb("IMG_0042.jpg")) }.getOrNull())
        assertNull(runCatching { node(MeBoardTags.thumb("VID_0007.mp4")) }.getOrNull())
        assertTrue(texts(MeBoardTags.table("media")).contains("5,210"))
        for ((id, page) in listOf("nav" to "pers/trk-nav", "health" to "pers/trk-health", "money" to "pers/trk-money", "media" to "pers/trk-media")) {
            opened.clear(); compose.onNodeWithTag(MeBoardTags.header(id), useUnmergedTree = true).performClick(); compose.waitForIdle()
            assertEquals("extapp:cloud-me#page:$page", opened.single())
        }
    }

    @Test fun `G3 Nav without Cloud Nav data says why and from which source`() {
        val tables = MeBoard.tables(MeBoard.declared(org.robolectric.RuntimeEnvironment.getApplication())) { _, _, op, _ ->
            Read.Ok(answer("nav", JSONObject().put("live", JSONObject().put("status", "no_data").put("why", "Cloud Nav did not answer (404)")))).takeIf { op == "trackers/nav" }
                ?: Read.Unavailable(Why.NOT_INSTALLED, "x") }
        val nav = tables.first { it.decl.id == "nav" }
        assertNull(nav.dash)
        assertTrue(nav.note.startsWith("no data:") && nav.note.contains("source: Cloud Nav"))
    }

    // ── G4 ──
    private fun colour(xml: String, name: String): Long = Regex("""<color name="$name">#([0-9A-Fa-f]{8})</color>""").find(xml)!!.groupValues[1].toLong(16)
    private fun designViolations(boardSrc: String, meCharts: String, colorsXml: String): List<String> {
        val bad = ArrayList<String>()
        if (Regex("""\bCanvas\(""").containsMatchIn(boardSrc)) bad += "the board draws a Canvas of its own"
        for (w in listOf("TrackerCard", "GoalRings", "MiniRing", "Sparkline", "BarsChart", "SegmentBar", "MiniMap")) if (!boardSrc.contains("$w(")) bad += "the board does not draw $w"
        if (!meCharts.contains("typealias MetricColor = com.diegonmarcos.superapp.health.ui.MetricColor")) bad += "Cloud Me's colours are not the lib's"
        for (w in listOf("GoalRings", "MiniRing", "Sparkline", "BarsChart", "SegmentBar")) if (!meCharts.contains("com.diegonmarcos.superapp.health.ui.$w(")) bad += "Cloud Me's $w does not delegate to the lib"
        val p = TrackerPalette.Me
        for ((name, c) in listOf("me_text" to p.ink, "me_text_dim" to p.dim, "me_surface_high" to p.track, "me_outline" to p.grid, "me_surface" to p.surface))
            if (colour(colorsXml, name) != c.toArgb().toLong() and 0xFFFFFFFFL) bad += "palette $name differs from Cloud Me's"
        return bad
    }

    @Test fun `G4 the board uses Cloud Me's components and palette`() {
        val board = File("src/main/java/com/diegonmarcos/superapp/launcher/BoardsReportPanels.kt").readText()
        val charts = File(me, "app/src/main/java/com/diegonmarcos/cloudme/health/HealthCharts.kt").readText()
        val colors = File(me, "app/src/main/res/values/colors.xml").readText()
        assertEquals(emptyList<String>(), designViolations(board, charts, colors))
        // planted defects
        assertTrue(designViolations(board + "\nCanvas(Modifier) {}", charts, colors).isNotEmpty())
        assertTrue(designViolations(board.replace("MiniMap(", "Map("), charts, colors).isNotEmpty())
        assertTrue(designViolations(board, charts.replace("typealias MetricColor", "object MetricColor2"), colors).isNotEmpty())
        assertTrue(designViolations(board, charts, colors.replace("FF9B93AB", "FF000000")).isNotEmpty())
        assertEquals(androidx.compose.ui.graphics.Color(0xFF2DD4BF), MetricColor.steps)
    }

    @Test fun `G4 a picture of the board is written and is not blank`() {
        render(true)
        var bmp: android.graphics.Bitmap? = null
        compose.runOnUiThread {
            val v = compose.activity.window.decorView
            bmp = android.graphics.Bitmap.createBitmap(v.width.coerceAtLeast(1), v.height.coerceAtLeast(1), android.graphics.Bitmap.Config.ARGB_8888)
            v.draw(android.graphics.Canvas(bmp!!))
        }
        val shot = bmp!!
        File("build/board-shots").apply { mkdirs() }.let { dir -> File(dir, "me-board-2094.png").outputStream().use { shot.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) } }
        val seen = HashSet<Int>()
        for (x in 0 until shot.width step 9) for (y in 0 until shot.height step 9) seen += shot.getPixel(x, y)
        assertTrue("the board picture is blank (${seen.size} colours)", seen.size > 12)
        // Cloud Me's card fill is the surface colour of colors.xml
        assertTrue("the Cloud Me card colour is drawn", seen.contains(0xFF16101F.toInt()))
    }

    // ── W: the whole screen against Cloud Me's own screens (#2094) ──
    private fun meSrc(rel: String) = File(me, rel).readText()

    /** What Cloud Me's Health > Tracked screen holds, section by section, that the board lacks. [tracked] = HealthTracked.kt, [metricsJson] = health_tracked.json, [build] = Cloud Me build.json. */
    private fun screenViolations(tracked: String, metricsJson: String, build: String, drawn: Set<String>): List<String> {
        val bad = ArrayList<String>()
        val tags = Regex("""testTag\("me:tracked:(\w+)(?::([^"$]+))?""").findAll(tracked).map { it.groupValues[1] to it.groupValues[2] }.toSet()
        if (tags.none { it.first == "rings" }) bad += "Cloud Me's Tracked screen no longer has the rings card (the comparison is stale)"
        if (tags.any { it.first == "rings" } && MeBoardTags.rings !in drawn) bad += "the board has no rings card"
        if (tags.any { it.first == "goals" } && MeBoardTags.goals !in drawn) bad += "the board has no goals (mini rings) card"
        val triples = Regex("""Triple\("(\w+)", "(\w+)", "([^"]*)"\)""").findAll(tracked.substringAfter("private val BROWSE").substringBefore("\n)")).map { Triple(it.groupValues[1], it.groupValues[2], it.groupValues[3]) }.toList()
        if (triples != MeBoard.BROWSE.map { Triple(it.page, it.color, it.what) }) bad += "Browse tiles differ: Cloud Me ${triples.map { it.first }} vs board ${MeBoard.BROWSE.map { it.page }}"
        for (b in MeBoard.BROWSE) {
            val label = Regex(""""id": "${b.page}",\s*"label": "([^"]+)"""").find(build)?.groupValues?.get(1)
            if (label != b.label) bad += "Browse label of ${b.page}: Cloud Me '$label' vs board '${b.label}'"
            if (MeBoardTags.browse(b.page) !in drawn) bad += "the board draws no Browse tile for ${b.page}"
        }
        val ids = Regex(""""id":\s*"(\w+)"""").findAll(metricsJson.substringAfter("\"metrics\"")).map { it.groupValues[1] }.toList()
        for (id in ids) if (MeBoardTags.metric(id) !in drawn) bad += "the board draws no tile for the Tracked metric $id"
        return bad
    }

    private fun drawnTags(): Set<String> {
        val ids = Regex(""""id":\s*"(\w+)"""").findAll(meSrc("data/health/health_tracked.json").substringAfter("\"metrics\"")).map { it.groupValues[1] }.toList()
        val all = listOf(MeBoardTags.rings, MeBoardTags.goals, MeBoardTags.browseLabel, MeBoardTags.statement) + MeBoard.BROWSE.map { MeBoardTags.browse(it.page) } + ids.map { MeBoardTags.metric(it) }
        return all.filter { runCatching { node(it) }.isSuccess }.toSet()
    }

    @Test fun `W1 the Health board holds every section and metric of Cloud Me's Tracked screen`() {
        render(true)
        val tracked = meSrc("app/src/main/java/com/diegonmarcos/cloudme/health/HealthTracked.kt")
        val json = meSrc("data/health/health_tracked.json"); val build = meSrc("build.json")
        val drawn = drawnTags()
        assertEquals(emptyList<String>(), screenViolations(tracked, json, build, drawn))
        // planted: a Browse tile Cloud Me gained, a section the board lost, a metric the board does not draw
        assertTrue(screenViolations(tracked.replace("Triple(\"workout\"", "Triple(\"extra\", \"steps\", \"More\"),\n    Triple(\"workout\""), json, build, drawn).isNotEmpty())
        assertTrue(screenViolations(tracked, json, build, drawn - MeBoardTags.goals).isNotEmpty())
        assertTrue(screenViolations(tracked, json, build, drawn - MeBoardTags.browse("sleep")).isNotEmpty())
        assertTrue(screenViolations(tracked, json, build, drawn - MeBoardTags.metric("water")).isNotEmpty())
        assertTrue(screenViolations(tracked, json.replace("{\"id\": \"water\"", "{\"id\": \"hydration\"}, {\"id\": \"water\""), build, drawn).isNotEmpty())
    }

    @Test fun `W2 a Browse tile opens that page in Cloud Me`() {
        render(true)
        for (b in MeBoard.BROWSE) {
            opened.clear(); compose.onNodeWithTag(MeBoardTags.browse(b.page), useUnmergedTree = true).performClick(); compose.waitForIdle()
            assertEquals("extapp:cloud-me#page:pers/${b.page}", opened.single())
        }
    }

    @Test fun `W3 Money holds Cloud Me's Analytics and Statements sections`() {
        render(true)
        // Analytics: By category and By day (the daily bars are drawn from the same published days)
        val analytics = meSrc("data/ui/pers/trackers-top/trk-money/trk-money-analytics.json")
        assertTrue(analytics.contains("\"By category\"") && analytics.contains("\"By day\""))
        assertNotNull(runCatching { node(MeBoardTags.category("Groceries")) }.getOrNull())
        // Statements: the columns of Cloud Me's table, date | merchant / category | amount | daily total, newest first
        val st = meSrc("data/ui/pers/trackers-top/trk-money/trk-money-statements.json")
        val cols = JSONArray(st).let { a -> (0 until a.length()).map { a.getJSONObject(it).optJSONArray("columns") }.first { it != null }!! }
        assertEquals(listOf("Date", "Merchant / category", "Amount", "Daily total"), (0 until cols.length()).map { cols.getString(it) })
        assertNotNull(runCatching { node(MeBoardTags.statement) }.getOrNull())
        val first = texts(MeBoardTags.statementRow(0))
        assertTrue(first, first.contains("10-31") && first.contains("Mercado Central / Groceries") && first.contains("31.80") && first.contains("41.70"))
        assertTrue(texts(MeBoardTags.statementRow(2)).contains("Fuel Station 24 / Transport"))
        // planted: a board that lost the statement rows is caught by the same lookup
        assertNull(runCatching { node(MeBoardTags.statementRow(3)) }.getOrNull())
    }

    @Test fun `W4 the statement is the latest month of the published rows, nothing summed away`() {
        val rows = JSONArray().put(JSONObject().put("date", "2026-11-30").put("merchant", "Old").put("category", "Food").put("amount", 1.0))
            .put(JSONObject().put("date", "2026-12-02").put("merchant", "A").put("category", "Food").put("amount", 2.0))
            .put(JSONObject().put("date", "2026-12-02").put("merchant", "B").put("category", "Leisure").put("amount", 3.0))
        val st = MeBoard.statement(JSONObject().put("rows", rows))
        assertEquals(listOf("A / Food", "B / Leisure"), st.map { it.merchant })
        assertEquals(listOf(5.0, 5.0), st.map { it.dayTotal })
        assertTrue(MeBoard.statement(JSONObject()).isEmpty())
    }
}
