package com.diegonmarcos.superapp.notificationcenter

import com.diegonmarcos.superapp.boards.HealthAgg
import com.diegonmarcos.superapp.boards.HealthBoard
import com.diegonmarcos.superapp.boards.Read
import com.diegonmarcos.superapp.boards.Why
import com.diegonmarcos.superapp.health.HealthBoardReader
import org.json.JSONObject

/**
 * The MyHealth card's face, as pure text. It is built from the SAME read the Boards > MyHealth page uses
 * (`readHealthBoard` = HealthBoardReader + HealthAgg), so the two can not disagree. A missing grant or a failed read
 * says why; it never reads as 0 and it never stays "reading" - a read that does not answer in time is [State.TIMEOUT].
 */
object HealthBadgeModel {
    enum class State { DATA, NO_PERMISSION, ERROR, TIMEOUT }

    /** [title] is the headline (km with the step count), [text] the second line, [lines] the long-press detail. */
    data class Face(val state: State, val title: String, val text: String, val lines: List<String>, val grant: Boolean,
                    /** #2126 kilometres walked today (the value [title] prints), for the card's walked-vs-goal bar; null = unknown. */
                    val km: Double? = null,
                    /** #2142 what Body Battery was computed from (sleep, naps, steps, wake time, carry-over, why anything is unknown); null = not read. */
                    val bb: BodyBatteryModel.Input? = null) {
        fun toJson(): String = JSONObject().put("state", state.name).put("title", title).put("text", text)
            .put("lines", org.json.JSONArray(lines)).put("grant", grant).apply { if (km != null) put("km", km); if (bb != null) put("bb", bb.toJson()) }.toString()
    }

    fun faceFromJson(s: String?): Face? = runCatching {
        val o = JSONObject(s ?: return null)
        Face(State.valueOf(o.getString("state")), o.getString("title"), o.getString("text"),
            o.getJSONArray("lines").let { a -> (0 until a.length()).map { a.getString(it) } }, o.getBoolean("grant"),
            if (o.has("km")) o.getDouble("km") else null, BodyBatteryModel.inputFromJson(o.optJSONObject("bb")))
    }.getOrNull()

    /**
     * #2126 / #2129 the walked-vs-goal bar of the MyHealth card, ALWAYS present: today's km against the daily goal; while the km is
     * unknown (no read yet, no grant, an error, no distance recorded) the empty track with captions that say so, so the card
     * keeps its graphic and never shows 0 as a measurement.
     */
    fun graphic(f: Face?, goalKm: Double): CardGraphic.Bar {
        val km = f?.km?.takeIf { f.state == State.DATA }
        if (km != null) return CardGraphic.walk(km, goalKm)
        val why = when (f?.state) {
            null -> "reading\u2026"
            State.NO_PERMISSION -> "needs Health Connect access"
            State.ERROR -> "read failed"
            State.TIMEOUT -> "read timed out"
            State.DATA -> "no distance recorded"
        }
        return CardGraphic.unknown("-- km walked ($why)", "goal ${CardGraphic.trimKm(goalKm)} km", "walk")
    }

    /**
     * #2142 the second graphic of the card: Body Battery, from the sleep, naps and steps the face read, at [nowMs] (the waking-hours baseline
     * is prorated to it). ALWAYS present: while sleep or steps are unknown it is the empty track saying which, and why.
     */
    fun bodyBattery(f: Face?, p: BodyBatteryModel.Params, nowMs: Long): CardGraphic.Bar {
        val i = f?.bb
        if (i != null) return BodyBatteryModel.graphic(BodyBatteryModel.compute(i, nowMs, p))
        if (f == null) return BodyBatteryModel.graphic(null)
        val why = when (f.state) {
            State.NO_PERMISSION -> "needs Health Connect access"
            State.ERROR -> "read failed"
            State.TIMEOUT -> "read timed out"
            State.DATA -> "not read"
        }
        return CardGraphic.unknown("Body Battery: sleep and steps unknown ($why)", "from sleep + steps", BodyBatteryModel.TAG)
    }

    /** The lines Body Battery adds to the expanded card (empty until a read answered with data). */
    fun bodyBatteryLines(f: Face?, p: BodyBatteryModel.Params, nowMs: Long): List<String> =
        f?.bb?.let { BodyBatteryModel.lines(BodyBatteryModel.compute(it, nowMs, p), p) } ?: emptyList()

    const val TITLE = "MyHealth"
    const val TIMEOUT_S = 20

    private fun permName(p: String) = when (p) {
        HealthBoardReader.STEPS -> "steps"; HealthBoardReader.DISTANCE -> "distance"
        HealthBoardReader.RESTING_HR -> "resting heart rate"; else -> "sleep"
    }

    /** [read] null = the read did not answer within [TIMEOUT_S] seconds. */
    fun face(read: Read<HealthBoard>?, p: BodyBatteryModel.Params = BodyBatteryModel.Params(), today: java.time.LocalDate = java.time.LocalDate.now(),
             zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): Face = when (read) {
        null -> Face(State.TIMEOUT, TITLE, "Health Connect did not answer in $TIMEOUT_S s",
            listOf("The read timed out. It is retried on the next refresh; open Health Connect to check it is running."), false)
        is Read.Unavailable -> Face(if (read.why == Why.NO_PERMISSION) State.NO_PERMISSION else State.ERROR, TITLE,
            read.detail, emptyList(), read.why == Why.NO_PERMISSION)
        is Read.Ok -> ok(read.value, p, today, zone)
    }

    private fun ok(b: HealthBoard, p: BodyBatteryModel.Params, today: java.time.LocalDate, zone: java.time.ZoneId): Face {
        val missing = b.missing.map(::permName)
        if (b.status == HealthBoardReader.Status.NEEDS_PERMISSION)
            return Face(State.NO_PERMISSION, TITLE, "Needs read access in Health Connect: " + missing.joinToString(", "),
                emptyList(), true)
        val t = b.steps.today
        val rhr = HealthAgg.bpmText(b.rhr.today).let { if (it == "--") it else "$it bpm" }
        val sleep = HealthAgg.hm(b.sleep.lastNight?.asleepMin?.toDouble())
        val detail = buildList {
            if (missing.isNotEmpty()) add("Not allowed: " + missing.joinToString(", "))
            b.error?.let { add("Partial read: $it") }
        }
        return Face(State.DATA, HealthAgg.kmStepsText(t.km, t.steps, t.estimated), "Resting HR $rhr · Sleep $sleep",
            detail, missing.isNotEmpty(), t.km, bodyBatteryInput(b, p, today, zone))
    }

    /**
     * #2142 the inputs of Body Battery from the SAME Health Connect read: today's main sleep (the longest SleepSessionRecord ending today) and
     * naps (the other sessions ending today), today's steps, the wake time, and the carry-over (the level the previous [BodyBatteryModel.Params.carryDays]
     * days drained to). Unknown stays unknown, with the reason (grant state first).
     */
    fun bodyBatteryInput(b: HealthBoard, p: BodyBatteryModel.Params, today: java.time.LocalDate, zone: java.time.ZoneId): BodyBatteryModel.Input {
        val spans = b.sleepSpans.map { BodyBatteryModel.Span(it.start.toEpochMilli(), it.end.toEpochMilli(), it.asleepMin) }
        val slept = BodyBatteryModel.split(spans, today, zone)
        val steps = b.steps.today.steps
        val sleepWhy = when {
            slept.nightMin != null -> ""
            HealthBoardReader.SLEEP in b.missing -> "Health Connect sleep access not granted"
            else -> "no sleep session recorded today"
        }
        val stepsWhy = when { steps != null -> ""; HealthBoardReader.STEPS in b.missing -> "steps access not granted"; else -> "no steps recorded today" }
        val wake = slept.wakeMs ?: today.atTime(p.defaultWakeHour.toInt().coerceIn(0, 23), 0).atZone(zone).toInstant().toEpochMilli()
        val stepsByDay = b.steps.week.associate { it.date to it.steps }
        val prev = (p.carryDays.toInt().coerceIn(0, 6) downTo 1).map { n ->
            val d = today.minusDays(n.toLong()); val s = BodyBatteryModel.split(spans, d, zone)
            Triple(s.nightMin, s.napMin, stepsByDay[d])
        }
        return BodyBatteryModel.Input(slept.nightMin, slept.napMin, steps, wake, slept.wakeMs != null, BodyBatteryModel.carryInto(prev, p), sleepWhy, stepsWhy)
    }

    /** "updated 4m ago" for a cached face. */
    fun updated(ageMs: Long): String {
        val m = ageMs / 60_000L
        return "updated " + when { m < 1 -> "just now"; m < 60 -> "${m}m ago"; m < 1_440 -> "${m / 60}h ago"; else -> "${m / 1_440}d ago" }
    }
}
