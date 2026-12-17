package com.diegonmarcos.cloudc3.pages

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * The ONE Markdown report helper of Cloud C3 (#2155 Health, #2167 VPN and Routing): a small builder every report goes through, so the three reports
 * share one layout (title, as-of, verdict, then one section per page), one escaping rule, one "Not read" word, one file name rule and one last lock
 * that masks anything shaped like key material. Pure Kotlin: the JVM suite checks it. The reports read exactly what the pages read; this file holds no data.
 */
object ReportMd {
    /** What a source that gave no answer says. It is never printed as up or down, and never as a zero. */
    const val NOT_READ = "Not read"
    const val MIME = "text/markdown"

    /** health-report-20261217-1405.md: the kind, then the local time to the minute. */
    fun fileName(kind: String, nowMs: Long, zone: TimeZone = TimeZone.getDefault()): String =
        "$kind-report-" + SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).apply { timeZone = zone }.format(Date(nowMs)) + ".md"

    /** 2026-12-17 14:05:09 (local time), or "never" for 0. */
    fun stamp(ms: Long, zone: TimeZone = TimeZone.getDefault()): String =
        if (ms <= 0L) "never" else SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply { timeZone = zone }.format(Date(ms))

    /** A value on one line: line breaks become single spaces, the ends are trimmed; blank is "-". */
    fun one(s: String?): String = s.orEmpty().replace(Regex("\\s*[\\r\\n]+\\s*"), " ").trim().ifBlank { "-" }

    /** A table cell: one line and the pipes and backslashes escaped so the cell stays in its column. */
    fun cell(s: String?): String = one(s).replace("\\", "\\\\").replace("|", "\\|")

    private val KEY_SHAPE = Regex("[A-Za-z0-9+/]{43}=")
    private val SECRET_KV = Regex("(?i)((?:private|preshared|pre-shared)[ _-]?key|psk|token|password|secret)(\\s*[=:]\\s*)\\S+")

    /**
     * The last lock: a full WireGuard key (43 characters of base64 and an "=") and a `private key = ...` / `token: ...` form are masked, whatever the
     * report was built from. The fingerprints the fleet shows (5 characters, an ellipsis, 3 or 4 characters and "=") are shorter and pass.
     */
    fun scrub(text: String): String = KEY_SHAPE.replace(SECRET_KV.replace(text) { "${it.groupValues[1]}${it.groupValues[2]}[redacted]" }, "[redacted]")

    /** One report: add sections and lines, then [render]. */
    class Doc(private val title: String) {
        private val sb = StringBuilder()
        private val head = StringBuilder()

        /** The header lines under the title: as-of, verdict, and whatever else names the report. */
        fun meta(key: String, value: String): Doc { head.append("- **").append(key).append(":** ").append(one(value)).append('\n'); return this }

        fun h2(text: String): Doc { sb.append("\n## ").append(one(text)).append("\n\n"); return this }
        fun h3(text: String): Doc { sb.append("\n### ").append(one(text)).append("\n\n"); return this }
        fun h4(text: String): Doc { sb.append("\n#### ").append(one(text)).append("\n\n"); return this }
        fun para(text: String): Doc { sb.append(one(text)).append("\n\n"); return this }

        /** "- text", nested [depth] levels. */
        fun bullet(text: String, depth: Int = 0): Doc { sb.append("  ".repeat(depth)).append("- ").append(one(text)).append('\n'); return this }

        /** "- **key:** value" (nested [depth] levels): the form of every field of a row, a sheet or a header. */
        fun fact(key: String, value: String?, depth: Int = 0): Doc { sb.append("  ".repeat(depth)).append("- **").append(one(key)).append(":** ").append(one(value)).append('\n'); return this }

        /** A blank line after a run of bullets. */
        fun gap(): Doc { sb.append('\n'); return this }

        /** A GitHub table; every cell on one line. */
        fun table(headers: List<String>, rows: List<List<String>>): Doc {
            sb.append("| ").append(headers.joinToString(" | ") { cell(it) }).append(" |\n")
            sb.append("| ").append(headers.joinToString(" | ") { "---" }).append(" |\n")
            rows.forEach { r -> sb.append("| ").append(headers.indices.joinToString(" | ") { cell(r.getOrNull(it)) }).append(" |\n") }
            sb.append('\n')
            return this
        }

        /** A fenced block, verbatim (the fence is longer than any run of backticks inside it). */
        fun code(text: String): Doc {
            val longest = Regex("`+").findAll(text).maxOfOrNull { it.value.length } ?: 0
            val fence = "`".repeat(maxOf(3, longest + 1))
            sb.append(fence).append('\n').append(text.trimEnd()).append('\n').append(fence).append("\n\n")
            return this
        }

        fun render(): String = scrub("# ${one(title)}\n\n$head$sb".trimEnd()) + "\n"
    }
}
