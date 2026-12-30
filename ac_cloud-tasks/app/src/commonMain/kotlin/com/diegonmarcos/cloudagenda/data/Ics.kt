package com.diegonmarcos.cloudagenda.data

import com.diegonmarcos.cloudagenda.time.LocalDate
import com.diegonmarcos.cloudagenda.time.LocalDateTime
import com.diegonmarcos.cloudagenda.time.systemZoneId
import com.diegonmarcos.cloudagenda.time.zoneOffsetSeconds
import kotlin.time.Duration

/** A small RFC 5545 reader: every VEVENT of a file, with folded lines, escapes, TZID / UTC / floating times and VALARMs. Shared with the web. */
object Ics {
    fun parse(text: String, defaultZone: String = systemZoneId()): List<ImportedEvent> {
        val lines = unfold(text)
        val out = ArrayList<ImportedEvent>()
        var cur: MutableList<Triple<String, Map<String, String>, String>>? = null
        var alarm: MutableList<Triple<String, Map<String, String>, String>>? = null
        val alarms = ArrayList<String>()
        for (raw in lines) {
            val p = prop(raw) ?: continue
            val (name, params, value) = p
            when {
                name == "BEGIN" && value.equals("VEVENT", true) -> { cur = ArrayList(); alarms.clear() }
                name == "END" && value.equals("VEVENT", true) -> { cur?.let { event(it, alarms.toList(), defaultZone)?.let(out::add) }; cur = null }
                cur == null -> {}
                name == "BEGIN" && value.equals("VALARM", true) -> alarm = ArrayList()
                name == "END" && value.equals("VALARM", true) -> { alarm?.let { alarmText(it)?.let(alarms::add) }; alarm = null }
                alarm != null -> alarm.add(p)
                else -> cur.add(p)
            }
        }
        return out
    }

    private fun unfold(t: String): List<String> {
        val out = ArrayList<String>()
        for (l in t.replace("\r\n", "\n").replace('\r', '\n').split('\n')) {
            if ((l.startsWith(" ") || l.startsWith("\t")) && out.isNotEmpty()) out[out.lastIndex] = out.last() + l.substring(1) else out.add(l)
        }
        return out.filter { it.isNotBlank() }
    }

    private fun prop(line: String): Triple<String, Map<String, String>, String>? {
        var q = false
        var idx = -1
        for ((i, c) in line.withIndex()) { if (c == '"') q = !q else if (c == ':' && !q) { idx = i; break } }
        if (idx <= 0) return null
        val parts = line.substring(0, idx).split(';')
        val params = parts.drop(1).mapNotNull { s -> s.indexOf('=').takeIf { it > 0 }?.let { s.substring(0, it).uppercase() to s.substring(it + 1).trim('"') } }.toMap()
        return Triple(parts[0].uppercase(), params, line.substring(idx + 1))
    }

    fun unescape(s: String): String {
        val b = StringBuilder()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) { b.append(when (val n = s[i + 1]) { 'n', 'N' -> '\n'; else -> n }); i += 2 } else { b.append(c); i++ }
        }
        return b.toString()
    }

    private class Moment(val dt: LocalDateTime, val zone: String, val allDay: Boolean)

    private val DATE = Regex("""(\d{4})(\d{2})(\d{2})(?:Z|[+-]\d{4})?""")
    private val DATE_TIME = Regex("""(\d{4})(\d{2})(\d{2})T(\d{2})(\d{2})(\d{2})""")

    private fun date(v: String): LocalDate {
        val (y, m, d) = requireNotNull(DATE.matchEntire(v)) { "not a date: $v" }.destructured
        return LocalDate.of(y.toInt(), m.toInt(), d.toInt())
    }

    private fun dateTime(v: String): LocalDateTime {
        val g = requireNotNull(DATE_TIME.matchEntire(v)) { "not a date-time: $v" }.groupValues.drop(1).map { it.toInt() }
        return LocalDateTime.of(g[0], g[1], g[2], g[3], g[4], g[5])
    }

    private fun moment(value: String, params: Map<String, String>, def: String): Moment? {
        val v = value.trim()
        return runCatching {
            if (params["VALUE"].equals("DATE", true) || (v.length == 8 && !v.contains('T'))) {
                Moment(date(v).atStartOfDay(), "", true)
            } else {
                val utc = v.endsWith("Z")
                val local = dateTime(v.removeSuffix("Z"))
                val tz = params["TZID"]?.let { id -> id.takeIf { runCatching { zoneOffsetSeconds(id, 0L) }.isSuccess } }
                when {
                    utc -> Moment(local.plusSeconds(zoneOffsetSeconds(tz ?: def, local.epochSecond())), tz ?: def, false)
                    else -> Moment(local, tz ?: def, false)
                }
            }
        }.getOrNull()
    }

    private fun event(props: List<Triple<String, Map<String, String>, String>>, alarms: List<String>, def: String): ImportedEvent? {
        fun first(n: String) = props.firstOrNull { it.first == n }
        val ds = first("DTSTART") ?: return null
        val s = moment(ds.third, ds.second, def) ?: return null
        val de = first("DTEND")?.let { moment(it.third, it.second, def) }
        val dur = first("DURATION")?.third?.let { runCatching { Duration.parseIsoString(it.trim().replace("+", "")) }.getOrNull() }
        var end = when {
            de != null -> de.dt
            dur != null -> s.dt.plusSeconds(dur.inWholeSeconds)
            s.allDay -> s.dt.plusDays(1)
            else -> s.dt
        }
        if (s.allDay && end.isAfter(s.dt)) end = end.minusDays(1)   // DTEND of a date event is exclusive
        if (end.isBefore(s.dt)) end = s.dt
        fun text(n: String) = first(n)?.third?.let(::unescape).orEmpty()
        fun mail(v: String) = v.removePrefix("mailto:").removePrefix("MAILTO:")
        val org = first("ORGANIZER")?.let { it.second["CN"]?.let { cn -> "$cn <${mail(it.third)}>" } ?: mail(it.third) }.orEmpty()
        val att = props.filter { it.first == "ATTENDEE" }.map { it.second["CN"]?.let { cn -> "$cn <${mail(it.third)}>" } ?: mail(it.third) }
        return ImportedEvent(
            uid = first("UID")?.third?.trim().orEmpty(), title = text("SUMMARY"), start = s.dt, end = end, zone = s.zone, allDay = s.allDay,
            location = text("LOCATION"), description = text("DESCRIPTION"), organizer = org, attendees = att,
            rrule = first("RRULE")?.third?.trim().orEmpty(), alarms = alarms,
        )
    }

    private fun alarmText(p: List<Triple<String, Map<String, String>, String>>): String? =
        p.firstOrNull { it.first == "TRIGGER" }?.let { t ->
            val v = t.third.trim()
            if (v.startsWith("-")) "${v.removePrefix("-")} before" else if (v.startsWith("P")) "$v after" else v
        }
}
