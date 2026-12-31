package com.diegonmarcos.cloudme.health

import com.diegonmarcos.fleet.platform.FleetClock
import com.diegonmarcos.fleet.platform.fleetFormat
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * #2490 field parity of the Health code that was rewritten to run in the browser too: the org.json parser and record format it
 * replaced are kept here as they were, and both read the real declared files and the same records.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class HealthParity2490Test {
    private fun file(name: String) = HealthTestData.text("data/health/$name")

    @Test fun `the shared parser reads every field of the four declared files as the old one did`() {
        val (h, f, p, w) = listOf(HealthContent.HOME, HealthContent.FORMULAS, HealthContent.PLAN, HealthContent.WORKOUT).map(::file)
        val before = content(h, f, p, w)
        val now = HealthContent.parse(h, f, p, w)
        assertEquals(before.home, now.home)
        assertEquals(before.formulas, now.formulas)
        assertEquals(before.plan, now.plan)
        assertEquals(before.workout, now.workout)
    }

    private val full = HealthUserData(
        measurements = listOf(Measurement(1, 80.0, null, 12.5), Measurement(2, null, 182.0, null)), labs = listOf(LabResult("zinc", 90.25, 2)),
        done = setOf("2026-10-25:lunch"), shopChecked = setOf("w:rice", "w:+tea"), shopExtra = listOf("tea", "salt \"fine\""),
        workout = listOf(WorkoutEntry("2026-10-25", "pull", "row", true, 60.0), WorkoutEntry("2026-10-25", "pull", "curl", false, null)),
        activity = "light", sleepTargetH = 7.5, dossierNotes = "line1\nline2", dossierSections = emptySet(), gymBodyweight = 75.0,
        gymLogs = listOf(GymLog("2026-10-25", "back", 100.5, 5, "row", 9)),
    )

    @Test fun `a record written by either format reads the same in the other`() {
        for (d in listOf(full, HealthUserData())) {
            assertEquals("stored by the old app, read now", d, HealthUserData.fromJson(d.oldJson()))
            assertEquals("stored now, read by the old app", d, oldRead(d.toJson()))
        }
        for (bad in listOf("", "{not json", "[]", """{"labs":[{"value":1}]}""")) assertEquals(bad, oldRead(bad), HealthUserData.fromJson(bad))
    }

    @Test fun `every number pattern of the moved pages prints as String format did`() {
        val values = listOf(0.0, 0.04, 1.26, 7.5, 12.34, 63.87, 99.96, 100.0, 1234.56)
        for (v in values) {
            for (p in listOf("%.1f kg", "%+.1f", "%.2f teaspoon", "%.0f %% of resting", "  LBM %.1f")) assertEquals("$p $v", String.format(Locale.US, p, v), p.fleetFormat(v))
            assertEquals(String.format(Locale.US, "%.1f  (%s)", v, "lean"), "%.1f  (%s)".fleetFormat(v, "lean"))
        }
        assertEquals(String.format(Locale.US, "Now (%02d:%02d)", 7, 5), "Now (%02d:%02d)".fleetFormat(7, 5))
    }

    @Test fun `dates print as SimpleDateFormat printed them`() {
        val format = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        for (t in listOf(0L, 86_399_999L, 951_782_400_000L, 1_798_675_200_000L)) assertEquals(format.format(Date(t)), FleetClock.ymdHms(t) { 0L }.take(10))
    }

    // ── the code this replaced, verbatim ──
    private fun content(home: String, formulas: String, plan: String, workout: String): HealthContent =
        HealthContent(parseHome(JSONObject(home)), parseFormulas(JSONObject(formulas)), parsePlan(JSONObject(plan)), parseWorkout(JSONObject(workout)))

    private fun JSONArray?.objs(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }
    private fun JSONArray?.strs(): List<String> = if (this == null) emptyList() else (0 until length()).map { optString(it) }
    private fun JSONArray.pair(): Pair<Double, Double> = getDouble(0) to getDouble(1)
    private fun JSONArray?.pairs(): List<Pair<Double, Double>> =
        if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONArray(it)?.pair() }
    private fun JSONObject.optDoubleOrNull(k: String): Double? = if (has(k) && !isNull(k)) getDouble(k) else null

    private fun parseHome(o: JSONObject) = HomeDecl(
        o.optString("title"), o.optString("subtitle"),
        o.optJSONArray("clusters").objs().map { Cluster(it.getString("id"), it.getString("label"), it.optString("icon"), it.optJSONArray("pages").strs()) },
    )

    private fun parseFormulas(o: JSONObject): Formulas {
        val a = o.getJSONObject("anthropometrics")
        val bmr = a.getJSONObject("bmr")
        val t = o.getJSONObject("thermal")
        val h = o.getJSONObject("hemodynamics")
        return Formulas(
            bmr.getDouble("base"), bmr.getDouble("per_lbm"), a.getString("default_activity"),
            a.getJSONArray("activity").objs().map { Level(it.getString("id"), it.getString("label"), it.getDouble("multiplier")) },
            a.getJSONArray("ffmi_bands").objs().map { Band(it.getDouble("max"), it.getString("label")) },
            t.getDouble("nacl_mg_per_min"), t.getDouble("na_fraction_of_nacl"), t.getDouble("salt_g_per_teaspoon"), t.getDouble("fluid_replace_ratio"),
            t.getInt("min_minutes"), t.getInt("max_minutes"), t.getInt("step_minutes"),
            h.getJSONArray("curve").pairs(), h.getInt("min_gap_min"), h.getInt("fat_gap_min"),
            o.getJSONObject("circadian").getJSONArray("series").objs().map {
                CurveSeries(it.getString("id"), it.getString("label"), it.optString("unit"), it.getJSONArray("points").pairs())
            },
        )
    }

    private fun parseItem(o: JSONObject): PlanItem {
        val p = o.getJSONObject("pack")
        return PlanItem(
            o.getString("id"), o.getString("name"), o.getDouble("qty"), o.getString("unit"), o.optString("role", "side"),
            o.optJSONArray("tags").strs().toSet(), o.optString("category"), Pack(p.getDouble("size"), p.getString("unit"), p.getString("label")),
        )
    }

    private fun parsePlan(o: JSONObject): Plan {
        val c = o.getJSONObject("clash")
        fun src(a: JSONArray) = a.objs().map { ClashSource(it.getString("id"), it.getString("label"), it.optJSONArray("tags").strs().toSet()) }
        return Plan(
            o.getInt("days_per_week"),
            o.getJSONArray("timeline").objs().map {
                PlanEvent(
                    it.getString("id"), it.getString("time"), it.getString("kind"), it.getString("window"), it.getString("title"),
                    it.optString("body"), it.optString("rule"), it.optBoolean("fat"),
                    it.optJSONArray("items").objs().map(::parseItem), it.optJSONArray("supplements").objs().map(::parseItem),
                )
            },
            o.getJSONArray("objectives").objs().map { Objective(it.getString("id"), it.getString("title"), it.optString("body"), it.optJSONArray("applies").strs()) },
            o.getJSONArray("biomarkers").objs().map {
                Biomarker(it.getString("id"), it.getString("label"), it.optString("unit"), it.optDoubleOrNull("min"), it.optDoubleOrNull("max"), it.optString("note"))
            },
            o.getJSONArray("culinary").objs().map { Culinary(it.getString("id"), it.getString("method"), it.optString("nutrient"), it.optString("effect"), it.optString("how")) },
            ClashDecl(
                src(c.getJSONArray("proteins")), src(c.getJSONArray("cofactors")),
                c.getJSONArray("rules").objs().map {
                    ClashRule(it.getString("level"), it.getString("title"), it.optString("text"), it.optJSONArray("protein_has_any").strs().toSet(), it.optJSONArray("cofactor_has_any").strs().toSet())
                },
            ),
        )
    }

    private fun parseWorkout(o: JSONObject): List<WorkoutDay> = o.getJSONArray("days").objs().map { d ->
        WorkoutDay(d.getString("id"), d.getString("label"), d.getJSONArray("exercises").objs().map {
            Exercise(it.getString("id"), it.getString("name"), it.optString("scheme"), it.optString("note"), it.optBoolean("load"))
        })
    }

    private fun HealthUserData.oldJson(): String = JSONObject().apply {
        put("measurements", JSONArray().apply {
            measurements.forEach { put(JSONObject().put("t", it.t).putOpt("mass", it.massKg).putOpt("height", it.heightCm).putOpt("bf", it.bfPct)) }
        })
        put("labs", JSONArray().apply { labs.forEach { put(JSONObject().put("marker", it.marker).put("value", it.value).put("t", it.t)) } })
        put("done", JSONArray(done.toList()))
        put("shop_checked", JSONArray(shopChecked.toList()))
        put("shop_extra", JSONArray(shopExtra))
        put("workout", JSONArray().apply {
            workout.forEach { put(JSONObject().put("date", it.date).put("day", it.day).put("exercise", it.exercise).put("done", it.done).putOpt("load", it.loadKg)) }
        })
        putOpt("activity", activity)
        putOpt("sleep_target_h", sleepTargetH)
        put("dossier_notes", dossierNotes)
        if (dossierSections != null) put("dossier_sections", JSONArray(dossierSections.toList()))
        putOpt("gym_bodyweight", gymBodyweight)
        put("gym_logs", JSONArray().apply {
            gymLogs.forEach { put(JSONObject().put("date", it.date).put("muscle", it.muscle).put("weight", it.weight).put("reps", it.reps).put("exercise", it.exercise).put("t", it.t)) }
        })
    }.toString()

    private fun JSONObject.dbl(k: String): Double? = if (has(k) && !isNull(k)) getDouble(k) else null

    private fun oldRead(text: String?): HealthUserData {
        if (text.isNullOrBlank()) return HealthUserData()
        return runCatching {
            val o = JSONObject(text)
            HealthUserData(
                measurements = o.optJSONArray("measurements").objs().map { Measurement(it.getLong("t"), it.dbl("mass"), it.dbl("height"), it.dbl("bf")) },
                labs = o.optJSONArray("labs").objs().map { LabResult(it.getString("marker"), it.getDouble("value"), it.getLong("t")) },
                done = o.optJSONArray("done").strs().toSet(),
                shopChecked = o.optJSONArray("shop_checked").strs().toSet(),
                shopExtra = o.optJSONArray("shop_extra").strs(),
                workout = o.optJSONArray("workout").objs().map { WorkoutEntry(it.getString("date"), it.getString("day"), it.getString("exercise"), it.optBoolean("done"), it.dbl("load")) },
                activity = o.optString("activity").ifBlank { null },
                sleepTargetH = o.dbl("sleep_target_h"),
                dossierNotes = o.optString("dossier_notes"),
                dossierSections = o.optJSONArray("dossier_sections")?.strs()?.toSet(),
                gymBodyweight = o.dbl("gym_bodyweight"),
                gymLogs = o.optJSONArray("gym_logs").objs().map { GymLog(it.getString("date"), it.getString("muscle"), it.getDouble("weight"), it.getInt("reps"), it.optString("exercise"), it.optLong("t")) },
            )
        }.getOrDefault(HealthUserData())
    }
}
