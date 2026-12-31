package com.diegonmarcos.cloudme

import android.app.Application
import com.diegonmarcos.fleet.platform.FleetClock
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Calendar
import java.util.TimeZone

/**
 * #2490 field parity of the Tasks arithmetic rewritten to run in the browser too: the org.json rows and the java.util.Calendar days it
 * replaced are kept here as they were, and both read the same engine rows in zones with and without daylight saving.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class TasksParity2490Test {
    private val zone = TimeZone.getDefault()
    private val offset = FleetClock.offsetMs

    @After fun restore() {
        TimeZone.setDefault(zone)
        FleetClock.offsetMs = offset
    }

    private fun each(run: () -> Unit) {
        for (id in listOf("UTC", "Europe/Madrid", "America/New_York", "Asia/Kolkata")) {
            val z = TimeZone.getTimeZone(id)
            TimeZone.setDefault(z)
            FleetClock.offsetMs = { z.getOffset(it).toLong() }
            run()
        }
    }

    private val events = JSONArray()
        .put(JSONObject().put("title", "Standup").put("start", 1_774_746_000_000L).put("allDay", false).put("location", "Room 1"))
        .put(JSONObject().put("title", "").put("start", 1_792_882_800_000L).put("allDay", true))
    private val todos = JSONArray()
        .put(JSONObject().put("summary", "File taxes").put("due", "1774746000000").put("projectId", "Buro").put("description", "first\nsecond").put("percentComplete", 40).put("status", "NEEDS-ACTION"))
        .put(JSONObject().put("summary", "").put("due", "").put("projectId", "").put("status", "IN-PROCESS"))
        .put(JSONObject().put("summary", "Done").put("due", "").put("status", "COMPLETED"))
        .put(JSONObject().put("summary", "Dropped").put("due", "").put("status", "CANCELLED"))

    @Test fun `every field of an engine row is read as before`() {
        assertEquals(oldItems(events, todos), TasksModel.items(events, todos))
    }

    @Test fun `days, day steps, month steps and month cells are the calendar's`() = each {
        // every seven hours across two years: each daylight-saving change and month end is stepped over
        var t = 1_767_225_600_000L
        while (t < 1_830_297_600_000L) {
            assertEquals("start of day of $t", startOfDay(t), TasksModel.startOfDay(t))
            for (n in listOf(-1, 1, 31)) assertEquals("$n days from $t", addDays(t, n), TasksModel.addDays(t, n))
            for (n in listOf(-1, 1)) assertEquals("$n months from $t", addMonths(t, n), TasksModel.addMonths(t, n))
            t += 7 * 3_600_000L * 5
        }
        val items = TasksModel.items(events, todos)
        for (m in 0..23) {
            val month = addMonths(1_767_225_600_000L, m)
            assertEquals("cells of month $m", month(items, month), TasksModel.month(items, month))
        }
    }

    // ── the code this replaced, verbatim ──
    private fun oldItems(events: JSONArray, todos: JSONArray): List<TaskItem> {
        val ev = (0 until events.length()).mapNotNull { events.optJSONObject(it) }.map {
            TaskItem(it.optString("title").ifBlank { "(untitled)" }, it.optLong("start"), it.optBoolean("allDay"), false,
                TasksModel.NO_SUBJECT, it.optString("location"), -1)
        }
        val open = (0 until todos.length()).mapNotNull { todos.optJSONObject(it) }
            .filter { it.optString("status") != "COMPLETED" && it.optString("status") != "CANCELLED" }
            .map { t ->
                TaskItem(t.optString("summary").ifBlank { "(untitled)" }, t.optString("due").toLongOrNull() ?: 0L, true, true,
                    t.optString("projectId").ifBlank { TasksModel.NO_SUBJECT }, t.optString("description").lineSequence().firstOrNull().orEmpty(),
                    t.optInt("percentComplete", -1))
            }
        return (ev + open).sortedWith(compareBy({ it.whenMs == 0L }, { it.whenMs }, { it.title }))
    }

    private fun startOfDay(ms: Long): Long = Calendar.getInstance().apply {
        timeInMillis = ms; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    private fun addDays(ms: Long, days: Int): Long = Calendar.getInstance().apply { timeInMillis = ms; add(Calendar.DAY_OF_YEAR, days) }.timeInMillis

    private fun addMonths(ms: Long, n: Int): Long = Calendar.getInstance().apply { timeInMillis = ms; set(Calendar.DAY_OF_MONTH, 1); add(Calendar.MONTH, n) }.timeInMillis

    private fun month(items: List<TaskItem>, month: Long): List<Pair<Long?, Boolean>> {
        val first = Calendar.getInstance().apply { timeInMillis = month; set(Calendar.DAY_OF_MONTH, 1) }
        val lead = (first.get(Calendar.DAY_OF_WEEK) - Calendar.MONDAY + 7) % 7
        val days = first.getActualMaximum(Calendar.DAY_OF_MONTH)
        val busy = items.filter { !(it.isTask && it.whenMs == 0L) }.map { startOfDay(it.whenMs) }.toSet()
        val cells = MutableList<Pair<Long?, Boolean>>(lead) { null to false }
        for (d in 0 until days) {
            val start = startOfDay(addDays(startOfDay(first.timeInMillis), d))
            cells += start to (start in busy)
        }
        return cells
    }
}
