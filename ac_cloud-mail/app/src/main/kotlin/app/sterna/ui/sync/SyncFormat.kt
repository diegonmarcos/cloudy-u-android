package app.sterna.ui.sync

import app.sterna.core.data.mail.OpenTraceLine
import app.sterna.core.data.mail.SyncMonitorState

/** #2077 the words of the Sync page and of the list's status strip, from the monitor's state (pure: a JVM test reads them). */
internal object SyncFormat {
    fun bytes(n: Long): String = when {
        n < 1024 -> "$n B"
        n < 1024L * 1024 -> String.format(java.util.Locale.ROOT, "%.1f KB", n / 1024.0)
        n < 1024L * 1024 * 1024 -> String.format(java.util.Locale.ROOT, "%.1f MB", n / 1048576.0)
        else -> String.format(java.util.Locale.ROOT, "%.2f GB", n / 1073741824.0)
    }

    fun ago(thenMs: Long?, nowMs: Long): String {
        if (thenMs == null) return "never"
        val s = ((nowMs - thenMs) / 1000).coerceAtLeast(0)
        return when {
            s < 2 -> "just now"
            s < 60 -> "${s}s ago"
            s < 3600 -> "${s / 60} min ago"
            else -> "${s / 3600} h ago"
        }
    }

    /** The compact strip: offline state, last check, queue depth, current progress. */
    fun strip(s: SyncMonitorState, nowMs: Long): String = buildList {
        if (!s.online) add("Offline")
        if (s.paused) add("Paused")
        add("checked ${ago(s.lastCheckMs, nowMs)}")
        add("queue ${s.queueDepth}")
        s.current?.let { c ->
            add(if (c.totalBytes > 0) "${c.label} ${(100 * c.doneBytes / c.totalBytes).coerceIn(0, 100)}%" else c.label)
        }
    }.joinToString(" · ")

    /** #2078 one open on the Sync page: the message, the total to first paint, and a mark when it went over the budget. */
    fun openTraceLabel(t: OpenTraceLine): String =
        t.id.takeLast(10) + "  " + (t.totalMs?.let { "$it ms" } ?: "no paint yet") + if (t.overBudget) "  OVER 1000" else ""

    /** #2078 each step in ms, the source and the locks held at the tap. */
    fun openTraceSteps(t: OpenTraceLine): String =
        (t.steps.map { (k, v) -> "$k $v" } + listOf("src ${t.source ?: "-"}", "locks ${t.locks.ifEmpty { "none" }}")).joinToString(" · ")
}
