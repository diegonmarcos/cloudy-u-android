package com.diegonmarcos.cloudme.health

import com.diegonmarcos.fleet.platform.FleetDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.temporal.IsoFields

/** #2490 the Health Plan pages moved to commonMain: what they replaced with shared code gives the same answers as the code it replaced. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class HealthPlan2490Test {
    @Test fun `the plan pages' metric colours are libs health's`() {
        listOf("steps", "active", "calories", "heart", "sleep", "weight").forEach {
            assertEquals(it, com.diegonmarcos.superapp.health.ui.MetricColor.of(it), PlanColor.of(it))
        }
    }

    @Test fun `the ISO week is java time's on every day of thirty years`() {
        var d = LocalDate.of(2010, 1, 1)
        while (d.year < 2040) {
            val java = d.get(IsoFields.WEEK_BASED_YEAR) to d.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR)
            assertEquals(d.toString(), java, isoWeek(FleetDate.parse(d.toString())))
            d = d.plusDays(1)
        }
    }

    @Test fun `every field of the record is written under the key the phone already stored`() {
        val d = HealthUserData(
            measurements = listOf(Measurement(1, 80.5, 182.0, 12.0)), labs = listOf(LabResult("zinc", 90.0, 2)), done = setOf("a"),
            shopChecked = setOf("b"), shopExtra = listOf("c"), workout = listOf(WorkoutEntry("2026-10-25", "pull", "row", true, 60.0)),
            activity = "light", sleepTargetH = 7.5, dossierNotes = "n", dossierSections = setOf("labs"), gymBodyweight = 75.0,
            gymLogs = listOf(GymLog("2026-10-25", "back", 100.0, 5, "row", 9)),
        )
        val o = org.json.JSONObject(d.toJson())
        assertEquals(
            setOf("measurements", "labs", "done", "shop_checked", "shop_extra", "workout", "activity", "sleep_target_h", "dossier_notes", "dossier_sections", "gym_bodyweight", "gym_logs"),
            o.keys().asSequence().toSet(),
        )
        assertEquals(setOf("t", "mass", "height", "bf"), o.getJSONArray("measurements").getJSONObject(0).keys().asSequence().toSet())
        assertEquals(setOf("date", "day", "exercise", "done", "load"), o.getJSONArray("workout").getJSONObject(0).keys().asSequence().toSet())
        assertEquals(d, HealthUserData.fromJson(d.toJson()))
    }

    @Test fun `a browser that only used Gym keeps its bodyweight and sets`() {
        val old = """[{"date":"2026-10-25","muscle":"back","weight":100.0,"reps":5,"exercise":"row","t":9}]"""
        val d = webHealthUser(null, "75.5", old)
        assertEquals(75.5, d.gymBodyweight!!, 0.0)
        assertEquals(listOf(GymLog("2026-10-25", "back", 100.0, 5, "row", 9)), d.gymLogs)
        assertNull(webHealthUser(null, null, null).gymBodyweight)
        assertEquals("the newer record wins", "x", webHealthUser(HealthUserData(dossierNotes = "x").toJson(), "75.5", old).dossierNotes)
    }
}
