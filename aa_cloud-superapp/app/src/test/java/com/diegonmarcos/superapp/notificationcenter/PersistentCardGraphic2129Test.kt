package com.diegonmarcos.superapp.notificationcenter

import com.diegonmarcos.superapp.battery.BatteryExtras
import com.diegonmarcos.superapp.battery.BatteryMath
import com.diegonmarcos.superapp.battery.BatteryMath.STATUS_CHARGING
import com.diegonmarcos.superapp.battery.BatteryMath.STATUS_DISCHARGING
import com.diegonmarcos.superapp.battery.BatteryMath.STATUS_FULL
import com.diegonmarcos.superapp.battery.BatteryReading
import com.diegonmarcos.superapp.battery.BatterySample
import com.diegonmarcos.superapp.battery.BatteryTruth
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #2129 the guard that every persistent card declares AND renders a graphic (the owner's phone showed Battery, AI and MyHealth
 * without one although #2126 specified them), plus the field parity of the cards touched.
 *
 *   G1 build.json::ui.notification_center declares a graphic for every persistent system_notification producer, or names it
 *      in card_graphics_exempt with a reason; nothing is silently missing and nothing declared is not a producer
 *   G2 each declared card's owner file attaches the graphic with CardGraphicNotif.attach and calls the declared source
 *   G3 the pure builders are never null and survive the codec: Battery (on battery, charging, full, no level, learning), MyHealth
 *      (data, no km, no grant, error, timeout, none yet), AI (week, month budget, nothing read), Mesh, Data, Weather
 *   G4 the AI card's fetch is mesh first with NO bearer (see AiUsageClientTest), the budget option is declared with its default
 *   P  field parity: the on-battery Battery graphic and the MyHealth DATA graphic are exactly what #2126 shipped
 *
 * Mutation (background-cards-mutation.yml legs card-graphic-*): removing one card's attach call, or its declaration, turns G1/G2 red.
 */
class PersistentCardGraphic2129Test {
    private val dir = "src/main/java/com/diegonmarcos/superapp"
    private fun code(path: String) = File(path).readLines().filterNot { val t = it.trim(); t.startsWith("*") || t.startsWith("//") || t.startsWith("/*") }.joinToString("\n")
    private val nc: JSONObject = JSONObject(File("../build.json").readText()).getJSONObject("ui").getJSONObject("notification_center")

    // ── G1 ────────────────────────────────────────────────────────────────

    @Test fun `G1 every persistent system notification card declares a graphic or is exempt with a reason`() {
        val producers = nc.getJSONArray("producers")
        val persistent = (0 until producers.length()).map { producers.getJSONObject(it) }
            .filter { it.optBoolean("persistent") && it.optString("surface").startsWith("system_notification") }.map { it.getString("id") }
        val declared = nc.getJSONObject("card_graphics"); val exempt = nc.getJSONObject("card_graphics_exempt")
        for (id in persistent) assertTrue("$id is persistent but declares no graphic and is not exempt", declared.has(id) || exempt.has(id))
        for (id in persistent) assertTrue("$id is both declared and exempt", !(declared.has(id) && exempt.has(id)))
        for (id in declared.keys().asSequence()) assertTrue("$id declares a graphic but is not a persistent producer", id in persistent)
        for (id in exempt.keys().asSequence()) { assertTrue("$id exempt but not a producer", id in persistent); assertTrue("$id exempt without a reason", exempt.getString(id).isNotBlank()) }
        // the seven cards of the owner's list: Mesh, Store, Data, Battery, Weather, MyHealth, AI
        assertEquals(setOf("network_mesh", "network_data", "battery_status", "myhealth", "weather_today", "ai_usage"), declared.keys().asSequence().toSet())
        assertTrue(nc.getJSONObject("card_graphics_background").has("cloud-store"))
    }

    // ── G2 ────────────────────────────────────────────────────────────────

    @Test fun `G2 every declared card's owner attaches the graphic it declares`() {
        val all = JSONObject().also { o ->
            for (k in listOf("card_graphics", "card_graphics_background")) nc.getJSONObject(k).let { j -> j.keys().forEach { id -> o.put(id, j.getJSONObject(id)) } }
        }
        for (id in all.keys().asSequence()) {
            val d = all.getJSONObject(id)
            val src = code("$dir/${d.getString("owner")}")
            assertTrue("$id: ${d.getString("owner")} does not call the declared source ${d.getString("source")}", src.contains(d.getString("source") + "("))
            assertTrue("$id: ${d.getString("owner")} never attaches the graphic (CardGraphicNotif.attach)", src.contains("CardGraphicNotif.attach("))
        }
        // #2142 / #2143 the extra graphics of a card (`also`) are built by the same owner
        for (id in listOf("myhealth", "weather_today")) {
            val d = nc.getJSONObject("card_graphics").getJSONObject(id); val src = code("$dir/${d.getString("owner")}"); val also = d.getJSONArray("also")
            assertTrue("$id declares no extra graphic", also.length() >= 1)
            for (k in 0 until also.length()) assertTrue("$id: ${d.getString("owner")} does not call ${also.getJSONObject(k).getString("source")}", src.contains(also.getJSONObject(k).getString("source") + "("))
        }
        // the builders the attach calls pass: the Battery and AI services pass the model's graphic, never a hard null
        assertTrue(code("$dir/notificationcenter/BatteryBadgeService.kt").contains("BatteryBadgeModel.graphic(report)"))
        assertTrue(code("$dir/notificationcenter/AiBadgeService.kt").contains("graphicCached(app, note)"))
        assertTrue(code("$dir/notificationcenter/HealthBadgeService.kt").contains("HealthBadgeModel.graphic(f, goalKm())"))
        assertTrue("the Store card's graphic is posted by the hub", code("$dir/App.kt").contains("CardGraphicNotif.attach("))
    }

    // ── G3 ────────────────────────────────────────────────────────────────

    private val now = 1_700_000_000_000L
    private val hour = 3_600_000L
    private fun reading(level: Int, status: Int, plugged: Int, raw: Int? = -312_000, sys: Long = -1) = BatteryReading(
        nowMs = now, levelPct = level, status = status, plugged = plugged, health = 2, tempDc = 312,
        voltageMv = 4050, rawCurrentNow = raw, counterUah = 3_100_000L, systemCycles = 212, systemChargeRemainingMs = sys)
    private fun report(r: BatteryReading, samples: List<BatterySample> = listOf(
        BatterySample(now - 3 * hour, 40, STATUS_CHARGING, 2), BatterySample(now - 2 * hour, 100, STATUS_DISCHARGING, 0))): com.diegonmarcos.superapp.battery.BatteryReport {
        val all = samples + BatteryTruth.sampleOf(r, BatteryMath.CurrentScale.UNKNOWN)
        val ma = BatteryMath.signedMa(r.rawCurrentNow, r.status, r.plugged)
        return BatteryTruth.compute(r, all, ma?.let { BatteryMath.Ema(it.toDouble(), now) }, BatteryExtras(ratedMah = 4000, cycleEstimate = null))
    }
    private fun roundTrips(g: CardGraphic.G) { assertEquals(g, CardGraphic.decode(CardGraphic.encode(g))) }

    @Test fun `G3 Battery always has a bar in every state, and the charging bar is level against left to full`() {
        val onBattery = BatteryBadgeModel.graphic(report(reading(80, STATUS_DISCHARGING, 0)))
        assertTrue(onBattery.left, onBattery.left.startsWith("On battery")); assertTrue(onBattery.right, onBattery.right.contains("left"))
        val charging = BatteryBadgeModel.graphic(report(reading(62, STATUS_CHARGING, 2, raw = 1_800_000, sys = 45 * 60_000L)))
        assertEquals("Charge 62%", charging.left); assertEquals(0.62f, charging.segments.single().frac, 0.001f)
        assertEquals("38% to full · ~0:45 (est)", charging.right)
        val full = BatteryBadgeModel.graphic(report(reading(100, STATUS_FULL, 2)))
        assertEquals("Full 100%", full.left); assertEquals("Fully charged", full.right)
        assertEquals(1f, full.segments.single().frac, 0f); assertEquals(CardGraphic.GREEN, full.segments.single().color)
        val estimating = BatteryBadgeModel.graphic(report(reading(50, STATUS_CHARGING, 2, raw = null)))
        assertEquals("50% to full · estimating…", estimating.right)
        val none = BatteryBadgeModel.graphic(report(reading(-1, STATUS_DISCHARGING, 0)))
        assertEquals("Level unknown", none.left); assertTrue(none.segments.isEmpty())
        val learning = BatteryBadgeModel.graphic(report(reading(99, STATUS_DISCHARGING, 0, raw = null), listOf(BatterySample(now - 180_000, 100, STATUS_DISCHARGING, 0))))
        assertNotNull(learning)
        listOf(onBattery, charging, full, estimating, none, learning).forEach(::roundTrips)
    }

    @Test fun `G3 MyHealth always has a bar and never reads an unknown km as 0`() {
        val data = HealthBadgeModel.Face(HealthBadgeModel.State.DATA, "1.2km (1,500 steps)", "Resting HR -- · Sleep --", emptyList(), false, 1.2)
        assertEquals(CardGraphic.walk(1.2, 3.0), HealthBadgeModel.graphic(data, 3.0))
        val noKm = data.copy(km = null)
        val g = HealthBadgeModel.graphic(noKm, 3.0)
        assertTrue(g.left, g.left.startsWith("-- km walked")); assertEquals("goal 3 km", g.right); assertTrue(g.segments.isEmpty())
        for (s in HealthBadgeModel.State.values()) roundTrips(HealthBadgeModel.graphic(data.copy(state = s, km = null), 3.0))
        roundTrips(HealthBadgeModel.graphic(null, 5.0)); assertTrue(HealthBadgeModel.graphic(null, 3.0).left.contains("reading"))
    }

    @Test fun `G3 AI always has a bar - the weekly quota, else the month against the budget, else the real error`() {
        val claude = AiUsageModel.Claude(now / 1000, null, AiUsageModel.Win(58.0, now / 1000 + 4 * 86_400L), null)
        val week = AiBadgeGraphic.graphic(AiUsageModel.Snapshot(now / 1000, claude, null), now, "", 20.0)
        assertEquals("Week 58% used", week.left); assertTrue(week.right, week.right.startsWith("42% left · resets in 4d")); assertEquals(0.58f, week.segments.single().frac, 0.001f)
        val or = AiUsageModel.OpenRouter(true, 10.0, null, null, AiUsageModel.Spend(4.2, 1), null, false)
        val month = AiBadgeGraphic.graphic(AiUsageModel.Snapshot(now / 1000, null, or), now, "", 20.0)
        assertEquals("\$4.20 used this month", month.left); assertEquals("\$15.80 left of \$20", month.right)
        assertEquals(0.21f, month.segments.single().frac, 0.001f)
        val over = AiBadgeGraphic.graphic(AiUsageModel.Snapshot(now / 1000, null, or.copy(month = AiUsageModel.Spend(25.0, 1))), now, "", 20.0)
        assertEquals(CardGraphic.RED, over.segments.single().color)
        val failed = AiBadgeGraphic.graphic(null, now, "mesh c3-infra-api.mesh.diegonmarcos.com:8081: HTTP 401; no fleet bearer on this device", 20.0)
        assertTrue(failed.segments.isEmpty()); assertEquals("No usage data yet", failed.left); assertTrue(failed.right.contains("HTTP 401"))
        listOf(week, month, over, failed).forEach(::roundTrips)
        assertEquals(20.0, CardGraphic.budgetUsd(null), 0.0); assertEquals(20.0, CardGraphic.budgetUsd("-3"), 0.0); assertEquals(50.0, CardGraphic.budgetUsd("50"), 0.0)
    }

    @Test fun `G3 the other persistent cards build their graphic from their own figures`() {
        roundTrips(CardGraphic.dataAllowance(16L * 1024 * 1024 * 1024 + 100_000_000, 30.0))
        assertEquals("On mesh", CardGraphic.mesh(true, listOf(true, false), "On mesh", "1 of 2 peers answering").left)
        roundTrips(CardGraphic.forecast((0 until 5).map { CardGraphic.Day("D$it", 10.0 + it, 3.0) }))
        assertNotNull(CardGraphic.storeDownload("12 MB of 40 MB (12582912/41943040 B)"))
    }

    // ── G4 / P ────────────────────────────────────────────────────────────

    @Test fun `G4 the AI budget option and the mesh origins are declared with their defaults`() {
        val ai = nc.getJSONArray("producers").let { a -> (0 until a.length()).map { a.getJSONObject(it) }.first { it.getString("id") == "ai_usage" } }
        val opt = ai.getJSONArray("customization").let { a -> (0 until a.length()).map { a.getJSONObject(it) }.first { it.getString("key") == "budget_usd" } }
        assertEquals(CardGraphic.DEFAULT_BUDGET_USD, opt.getString("default").toDouble(), 0.0)
        val ops = JSONObject(File("../build.json").readText()).getJSONObject("ui").getJSONObject("c3_ops")
        val mesh = ops.getJSONArray("mesh_bases")
        assertEquals("the mesh name first", "http://c3-infra-api.mesh.diegonmarcos.com:8081", mesh.getString(0))
        assertEquals("wg-public (10.1.0.x) before wg0 (10.0.0.x): the old profile only reaches the first", "http://10.1.0.4:8081", mesh.getString(1))
        assertEquals("http://10.0.0.6:8081", mesh.getString(2))
        val nsc = File("src/main/res/xml/network_security_config.xml").readText()
        assertTrue("cleartext to the wg-public address", nsc.contains("<domain>10.1.0.4</domain>"))
    }

    @Test fun `P field parity - the on-battery bar and the MyHealth data bar are what 2126 shipped`() {
        val r = report(reading(80, STATUS_DISCHARGING, 0))
        val since = r.since!!; val left = r.toEmptyAtAvgMs ?: r.toEmptyMs
        val avg = r.sinceAvgW?.let { " at avg " + String.format(java.util.Locale.US, "%.1f W", Math.abs(it)) }.orEmpty()
        assertEquals(CardGraphic.batteryTime(since.onBatteryMs, left, "On battery ${com.diegonmarcos.superapp.battery.BatteryRows.fmtHm(since.onBatteryMs)}",
            if (left != null) "~${com.diegonmarcos.superapp.battery.BatteryRows.fmtHm(left)} left$avg" else "time left: learning…"), BatteryBadgeModel.graphic(r))
        // no card field was dropped: the Battery text is exactly the model's (title, collapsed, expanded)
        val c = BatteryBadgeModel.card(r)
        assertTrue(c.title.startsWith("Battery 80%")); assertTrue(c.expanded.contains("Estimates (est) are projections"))
    }
}
