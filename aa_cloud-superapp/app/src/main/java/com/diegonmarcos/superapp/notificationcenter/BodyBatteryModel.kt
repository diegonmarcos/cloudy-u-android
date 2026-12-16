package com.diegonmarcos.superapp.notificationcenter

import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

/**
 * #2142 Body Battery: an ESTIMATED daily energy balance of the MyHealth card from sleep duration and steps only (no heart-rate
 * variability is available), the second graphic of the card. Pure (no Android) so the owner's point model is unit tested.
 *
 *  Charged (sleep, relative to an 8 h baseline, capped at 100): 8 h or more +80, 7 h +65, 6 h +50, 5 h or less +35, linear between the
 *  anchors; daytime naps +5 per 30 min. Used: 1 point per 175 steps, plus a baseline waking drain of 15 per day prorated over the
 *  waking hours so far. Net = charged - used (7 h sleep, 8,000 steps, baseline: +65 - 45 - 15 = +5).
 *  Level now = min(100, carry-over + charged) - used so far, kept 0..100.
 *
 * Every constant is a [Params] field with the default declared in build.json (ui.notification_center producer `myhealth`,
 * customization keys [KEYS]); BodyBatteryModelTest holds the two in step. Sleep that is not known is never invented: the
 * card shows the used side only and says why.
 */
object BodyBatteryModel {

    /** The model's constants. Defaults are the owner's; ranges (in build.json options) are the owner's: 8 h +75..85, 5 h +30..40, 150..200 steps per point, baseline 15..20. */
    data class Params(
        val charge8h: Double = 80.0,
        val charge7h: Double = 65.0,
        val charge6h: Double = 50.0,
        val charge5h: Double = 35.0,
        val napPer30Min: Double = 5.0,
        val stepsPerPoint: Double = 175.0,
        val baseline: Double = 15.0,
        val wakingHours: Double = 16.0,
        val defaultWakeHour: Double = 6.0,
        val carryDays: Double = 2.0,
        val maxLevel: Double = 100.0,
    )

    /** build.json customization key of each [Params] field. */
    val KEYS: Map<String, String> = linkedMapOf(
        "bb_charge_8h" to "charge8h", "bb_charge_7h" to "charge7h", "bb_charge_6h" to "charge6h", "bb_charge_5h" to "charge5h",
        "bb_nap_per_30min" to "napPer30Min", "bb_steps_per_point" to "stepsPerPoint", "bb_baseline" to "baseline",
        "bb_waking_hours" to "wakingHours", "bb_default_wake_hour" to "defaultWakeHour", "bb_carry_days" to "carryDays", "bb_max_level" to "maxLevel")

    /** Params from a lookup of the customization text by key ([KEYS]); an unset, unreadable or negative value is the default. */
    fun params(text: (String) -> String?): Params {
        val d = Params()
        fun v(key: String, def: Double): Double = runCatching { text(key) }.getOrNull()?.trim()?.toDoubleOrNull()?.takeIf { it >= 0 && it.isFinite() } ?: def
        return Params(v("bb_charge_8h", d.charge8h), v("bb_charge_7h", d.charge7h), v("bb_charge_6h", d.charge6h), v("bb_charge_5h", d.charge5h),
            v("bb_nap_per_30min", d.napPer30Min), v("bb_steps_per_point", d.stepsPerPoint).takeIf { it > 0 } ?: d.stepsPerPoint, v("bb_baseline", d.baseline),
            v("bb_waking_hours", d.wakingHours).takeIf { it > 0 } ?: d.wakingHours, v("bb_default_wake_hour", d.defaultWakeHour), v("bb_carry_days", d.carryDays),
            v("bb_max_level", d.maxLevel).takeIf { it > 0 } ?: d.maxLevel)
    }

    /** One sleep session as read from Health Connect: [asleepMin] minutes asleep, between [startMs] and [endMs] (epoch ms). */
    data class Span(val startMs: Long, val endMs: Long, val asleepMin: Long)

    /** The sleep of one local day: the longest session that ENDED that day is the night, every other session ending that day is a nap. */
    data class Slept(val nightMin: Long?, val napMin: Long, val wakeMs: Long?)

    fun split(spans: List<Span>, day: LocalDate, zone: ZoneId): Slept {
        val ofDay = spans.filter { Instant.ofEpochMilli(it.endMs).atZone(zone).toLocalDate() == day && it.asleepMin > 0 }
        val main = ofDay.maxByOrNull { it.asleepMin } ?: return Slept(null, 0, null)
        return Slept(main.asleepMin, ofDay.filter { it !== main }.sumOf { it.asleepMin }, main.endMs)
    }

    /**
     * What one card refresh read: today's sleep and steps, the carry-over, and WHY anything is unknown. [wakeMs] is when waking hours began
     * (the main sleep's end, else [Params.defaultWakeHour] local); [carry] the level the previous days drained to (0 when unknown).
     */
    data class Input(val sleepMin: Long?, val napMin: Long, val steps: Long?, val wakeMs: Long, val wakeFromSleep: Boolean, val carry: Double,
                     val sleepWhy: String = "", val stepsWhy: String = "") {
        fun toJson(): JSONObject = JSONObject().put("napMin", napMin).put("wakeMs", wakeMs).put("wakeFromSleep", wakeFromSleep).put("carry", carry)
            .put("sleepWhy", sleepWhy).put("stepsWhy", stepsWhy).apply { if (sleepMin != null) put("sleepMin", sleepMin); if (steps != null) put("steps", steps) }
    }

    fun inputFromJson(o: JSONObject?): Input? = runCatching {
        o ?: return null
        Input(if (o.has("sleepMin")) o.getLong("sleepMin") else null, o.getLong("napMin"), if (o.has("steps")) o.getLong("steps") else null,
            o.getLong("wakeMs"), o.getBoolean("wakeFromSleep"), o.getDouble("carry"), o.optString("sleepWhy"), o.optString("stepsWhy"))
    }.getOrNull()

    /** Points charged by [hours] of sleep: linear between the 5, 6, 7 and 8 h anchors, flat outside them. */
    fun sleepCharge(hours: Double, p: Params = Params()): Double = when {
        hours <= 5.0 -> p.charge5h
        hours >= 8.0 -> p.charge8h
        hours <= 6.0 -> p.charge5h + (p.charge6h - p.charge5h) * (hours - 5.0)
        hours <= 7.0 -> p.charge6h + (p.charge7h - p.charge6h) * (hours - 6.0)
        else -> p.charge7h + (p.charge8h - p.charge7h) * (hours - 7.0)
    }

    /** Points for [napMin] minutes of daytime rest ([Params.napPer30Min] per 30 min). */
    fun napPoints(napMin: Long, p: Params = Params()): Int = Math.floor(napMin.coerceAtLeast(0) / 30.0 * p.napPer30Min).toInt()

    /** Points charged by a night and naps, capped at [Params.maxLevel]; whole points. */
    fun charged(sleepMin: Long, napMin: Long, p: Params = Params()): Int =
        Math.min(p.maxLevel, Math.floor(sleepCharge(sleepMin / 60.0, p)) + napPoints(napMin, p)).toInt()

    /** Points used by [steps]: one per [Params.stepsPerPoint] (whole points; 8,000 steps = 45). */
    fun stepPoints(steps: Long, p: Params = Params()): Int = Math.floor(steps.coerceAtLeast(0) / p.stepsPerPoint).toInt()

    /** Share 0..1 of the waking day gone at [nowMs] since [wakeMs]. */
    fun wakingFrac(wakeMs: Long, nowMs: Long, p: Params = Params()): Double = ((nowMs - wakeMs) / (p.wakingHours * 3_600_000.0)).coerceIn(0.0, 1.0)

    /** The baseline drain so far: [Params.baseline] prorated over the waking hours gone. */
    fun baselinePoints(frac: Double, p: Params = Params()): Int = Math.round(p.baseline * frac).toInt()

    /**
     * One day's figures. [charged], [stepPts], [used], [net], [start], [now] are null where an input is unknown (never 0): without sleep there is
     * no charged, no net and no level, and the used side stands alone; without steps there is no used and no level.
     */
    data class Result(val sleepMin: Long?, val napMin: Long, val steps: Long?, val charged: Int?, val stepPts: Int?, val baselinePts: Int,
                      val used: Int?, val net: Int?, val start: Int?, val now: Int?, val frac: Double, val carry: Int, val sleepWhy: String, val stepsWhy: String)

    fun compute(i: Input, nowMs: Long, p: Params = Params()): Result {
        val charged = i.sleepMin?.let { charged(it, i.napMin, p) }
        val stepPts = i.steps?.let { stepPoints(it, p) }
        val frac = wakingFrac(i.wakeMs, nowMs, p)
        val base = baselinePoints(frac, p)
        val used = stepPts?.let { it + base }
        val carry = Math.round(i.carry.coerceIn(0.0, p.maxLevel)).toInt()
        val start = charged?.let { Math.min(p.maxLevel.toInt(), carry + it) }
        return Result(i.sleepMin, i.napMin, i.steps, charged, stepPts, base, used, if (charged != null && used != null) charged - used else null, start,
            if (start != null && used != null) (start - used).coerceIn(0, p.maxLevel.toInt()) else null, frac, carry, i.sleepWhy, i.stepsWhy)
    }

    /** The level the day ENDS at (full baseline), 0 when its sleep is unknown; the next day's carry-over. */
    fun endLevel(sleepMin: Long?, napMin: Long, steps: Long?, carryIn: Double, p: Params = Params()): Double {
        val charged = sleepMin?.let { charged(it, napMin, p) } ?: 0
        val start = Math.min(p.maxLevel, carryIn + charged)
        val used = (steps?.let { stepPoints(it, p) } ?: 0L) + p.baseline
        return (start - used).coerceAtLeast(0.0)
    }

    /** Carry-over into the last day of [days] (oldest first, each night, naps, steps): the chain of [endLevel]s from 0. */
    fun carryInto(days: List<Triple<Long?, Long, Long?>>, p: Params = Params()): Double =
        days.fold(0.0) { c, d -> endLevel(d.first, d.second, d.third, c, p) }

    // ── text ────────────────────────────────────────────────────────────

    fun signed(n: Int): String = if (n >= 0) "+$n" else "-${-n}"
    fun hours(min: Long): String = String.format(Locale.US, "%.1f h", min / 60.0)
    private fun steps(n: Long) = String.format(Locale.US, "%,d", n)

    const val LIMITATION = "Estimate from sleep + steps only; misses mental stress, illness, alcohol."

    fun color(level: Int): Int = when { level >= 60 -> CardGraphic.GREEN; level >= 30 -> CardGraphic.AMBER; else -> CardGraphic.RED }

    /** The second graphic of the MyHealth card, never null: the battery bar when the level is known, else the empty track naming what is unknown. */
    fun graphic(r: Result?): CardGraphic.Bar {
        if (r == null) return CardGraphic.unknown("Body Battery: reading…", "from sleep + steps", TAG)
        val now = r.now
        if (now != null && r.net != null)
            return CardGraphic.Bar(listOf(CardGraphic.Seg(now / 100f, color(now))), "Body Battery $now now",
                "net ${signed(r.net)} · ${hours(r.sleepMin ?: 0L)} sleep · ${steps(r.steps ?: 0L)} steps", TAG)
        if (r.charged == null) // sleep unknown: the used side only, never an invented sleep
            return CardGraphic.unknown("Body Battery: sleep unknown (${r.sleepWhy.ifBlank { "not read" }})",
                if (r.used != null) "used ${signed(-r.used)} · ${steps(r.steps ?: 0L)} steps" else "steps unknown (${r.stepsWhy.ifBlank { "not read" }})", TAG)
        return CardGraphic.unknown("Body Battery: steps unknown (${r.stepsWhy.ifBlank { "not read" }})",
            "charged ${signed(r.charged)} · ${hours(r.sleepMin ?: 0L)} sleep", TAG)
    }

    const val TAG = "body_battery"

    /** The lines the expanded card adds under the MyHealth fields: the level, charged, used, net, the inputs and the one-line limitation. */
    fun lines(r: Result?, p: Params = Params()): List<String> {
        if (r == null) return emptyList()
        val out = ArrayList<String>()
        val pct = Math.round(r.frac * 100)
        r.now?.let { out.add("Body Battery $it/100 now (start of day ${r.start}: carry-over ${r.carry} + charged ${signed(r.charged ?: 0)})") }
        out += if (r.charged != null) "Charged ${signed(r.charged)}: sleep ${hours(r.sleepMin ?: 0L)}" + (if (r.napMin > 0) ", naps ${r.napMin} min (${signed(napPoints(r.napMin, p))})" else ", no naps")
        else "Charged unknown: sleep unknown (${r.sleepWhy.ifBlank { "not read" }}); only the used side is shown, sleep is never guessed"
        out += if (r.used != null) "Used ${signed(-r.used)}: ${steps(r.steps ?: 0L)} steps ${signed(-(r.stepPts ?: 0))} (1 per ${trim(p.stepsPerPoint)}) + baseline ${signed(-r.baselinePts)} (${trim(p.baseline)}/day, $pct% of ${trim(p.wakingHours)} waking hours gone)"
        else "Used unknown: steps unknown (${r.stepsWhy.ifBlank { "not read" }}); baseline so far ${signed(-r.baselinePts)}"
        r.net?.let { out.add("Net ${signed(it)} so far") }
        out += LIMITATION
        return out
    }

    private fun trim(v: Double): String = if (v == Math.floor(v)) v.toLong().toString() else String.format(Locale.US, "%.1f", v)
}
