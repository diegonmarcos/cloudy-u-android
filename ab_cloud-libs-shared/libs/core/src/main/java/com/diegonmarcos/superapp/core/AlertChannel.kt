package com.diegonmarcos.superapp.core

import android.content.Context

/**
 * #2119 THE way a fleet app's own alert reaches ITS alert channel (Cloud C3 > Obsv > Alerts > Channels Apps): an ERROR or WARN
 * [FleetAlerts.raise] (sync failures, service errors) and every crash ([Telemetry.installCrashHandler]) go to c3-infra-api's
 * `/apk/<app>/logs` (kind "alert" / "crash"), which posts them to the app's unguessable ntfy topic. Here, before anything leaves
 * the phone: [AlertChannelCore.redact] removes secrets and personal data, [AlertChannelCore.Gate] de-duplicates (same title once
 * per window, numbers folded) and rate-limits, and an alert that cannot be sent waits in the [TelemetryQueue] (offline queue).
 */
object AlertChannel {
    private const val PREFS = "alert_channel_gate"

    /** Post an app alert to this app's channel; never throws, never blocks. Returns false when the gate held it back. */
    @JvmStatic
    fun post(ctx: Context, title: String, message: String?, severity: String): Boolean {
        val app = ctx.applicationContext
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val state = AlertChannelCore.Gate.load(prefs.getString("state", "").orEmpty())
        val d = AlertChannelCore.Gate.decide(state, title, System.currentTimeMillis())
        prefs.edit().putString("state", AlertChannelCore.Gate.save(state)).apply()
        if (!d.post) return false
        val body = AlertChannelCore.redact(message.orEmpty()) + if (d.repeats > 0) "\n\n(${d.repeats} similar alert(s) held back on the phone)" else ""
        Telemetry.post(app, "alert", AlertChannelCore.redact(title).take(160), body, mapOf("severity" to severity))
        return true
    }
}

/** The pure half (no Android): redaction and the gate, run as they are by the JVM suite (AlertChannelTest). */
object AlertChannelCore {
    const val MAX_CHARS = 4000
    private val RULES: List<Pair<Regex, String>> = listOf(
        Regex("""-----BEGIN [A-Z ]*PRIVATE KEY-----[\s\S]*?-----END [A-Z ]*PRIVATE KEY-----""") to "<private-key>",
        Regex("""(?i)\b(authorization|proxy-authorization|cookie|set-cookie)\s*[:=]\s*[^\r\n]+""") to "$1: <redacted>",
        Regex("""(?i)\b(bearer|basic|token)\s+[A-Za-z0-9._~+/=-]{8,}""") to "$1 <redacted>",
        Regex("""\beyJ[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,}\b""") to "<jwt>",
        Regex("""\b(gh[pousr]_[A-Za-z0-9]{20,}|github_pat_[A-Za-z0-9_]{20,}|sk-[A-Za-z0-9_-]{16,}|tk_[A-Za-z0-9]{16,}|AKIA[0-9A-Z]{16}|AIza[0-9A-Za-z_-]{30,})\b""") to "<secret>",
        Regex("""(?i)\b([A-Za-z0-9_]*(?:pass(?:word|wd)?|secret|token|api[_-]?key|apikey|session|cred(?:ential)?s?|private[_-]?key|presharedkey)[A-Za-z0-9_]*)(["']?\s*[:=]\s*["']?)[^\s"'&,;}]+""") to "$1$2<redacted>",
        Regex("""(?i)([?&](?:access_token|token|key|sig|signature|password|code|auth|session)=)[^&\s"']+""") to "$1<redacted>",
        Regex("""\b[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}\b""") to "<email>",
        Regex("""\b(?!10\.)(?!127\.)(?!192\.168\.)(?!172\.(?:1[6-9]|2\d|3[01])\.)(?:\d{1,3}\.){3}\d{1,3}\b""") to "<ip>",
        Regex("""(?i)\b[0-9a-f]{2}(?::[0-9a-f]{2}){5}\b""") to "<mac>",
        Regex("""\b[A-Fa-f0-9]{40,}\b""") to "<hex>",
        Regex("""(/(?:home|Users|storage/emulated/\d+)/)[^/\s]+""") to "$1<user>",
        Regex("""(content://[^\s/]+/)\S+""") to "$1<uri>",
    )
    private val PHONE = Regex("""(?<![\w.:])\+?\d[\d\s().-]{8,}\d(?![\w.:])""")

    /** Secrets and personal data out, control characters out, capped; idempotent. Stack frames, versions and times stay. */
    @JvmStatic
    fun redact(text: String, max: Int = MAX_CHARS): String {
        var s = text
        for ((re, to) in RULES) s = re.replace(s, to)
        s = PHONE.replace(s) { m -> if (m.value.count(Char::isDigit) >= 9) "<phone>" else m.value }
        s = s.replace(Regex("[\\x00-\\x08\\x0b\\x0c\\x0e-\\x1f\\x7f]"), " ")
        return if (s.length > max) s.take(max - 15) + "\n...(truncated)" else s
    }

    /** De-duplication (same title once per [WINDOW_MS], digits folded) and a per-hour rate; state is a plain line list. */
    object Gate {
        const val WINDOW_MS = 3_600_000L
        const val PER_HOUR = 10
        data class Decision(val post: Boolean, val repeats: Int)
        class State(val last: MutableMap<String, Pair<Long, Int>> = mutableMapOf(), val times: MutableList<Long> = mutableListOf())

        fun fingerprint(title: String) = title.lowercase().replace(Regex("\\d+"), "#").replace(Regex("\\s+"), " ").trim()

        fun decide(st: State, title: String, now: Long): Decision {
            val fp = fingerprint(title)
            st.times.removeAll { now - it >= 3_600_000L }
            st.last.entries.removeAll { now - it.value.first >= WINDOW_MS && it.value.second == 0 }
            val prev = st.last[fp]
            if (prev != null && now - prev.first < WINDOW_MS) { st.last[fp] = prev.first to prev.second + 1; return Decision(false, prev.second + 1) }
            if (st.times.size >= PER_HOUR) { st.last[fp] = (prev?.first ?: 0L) to (prev?.second ?: 0) + 1; return Decision(false, (prev?.second ?: 0) + 1) }
            st.times.add(now)
            st.last[fp] = now to 0
            return Decision(true, prev?.second ?: 0)
        }

        fun save(st: State): String = (st.times.map { "t\t$it" } + st.last.map { "f\t${it.value.first}\t${it.value.second}\t${it.key}" }).joinToString("\n")
        fun load(s: String): State = State().also { st ->
            for (l in s.lines()) {
                val p = l.split('\t')
                when {
                    p.size == 2 && p[0] == "t" -> p[1].toLongOrNull()?.let { st.times.add(it) }
                    p.size == 4 && p[0] == "f" -> { val a = p[1].toLongOrNull(); val b = p[2].toIntOrNull(); if (a != null && b != null) st.last[p[3]] = a to b }
                }
            }
        }
    }
}
