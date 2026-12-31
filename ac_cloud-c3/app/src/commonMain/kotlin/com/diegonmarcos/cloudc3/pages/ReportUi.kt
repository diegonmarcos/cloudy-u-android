package com.diegonmarcos.cloudc3.pages

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Test tags of the report actions (#2155 Health, #2167 VPN and Routing): one pair of buttons per report kind. */
object ReportTags {
    fun bar(kind: String) = "${kind}_report_bar"
    fun copy(kind: String) = "${kind}_report_copy"
    fun export(kind: String) = "${kind}_report_export"
    fun note(kind: String) = "${kind}_report_note"
}

/**
 * The two actions of one report. [build] loads what the page has not loaded yet (or keeps the cached copy, marked with its as-of) and returns the
 * Markdown; [copyText] and [saveText] are the phone's clipboard and file picker. [note] is what the last action did, printed beside the buttons.
 */
class ReportController(
    private val scope: CoroutineScope,
    val kind: String,
    private val build: suspend () -> String,
    private val copyText: (String) -> Boolean,
    private val saveText: (name: String, text: String) -> Unit,
    private val clock: () -> Long = com.diegonmarcos.cloudc3.cloud.C3Clock::nowMs,
) {
    var busy by mutableStateOf(false)
        private set
    var note by mutableStateOf("")
        private set

    private fun go(what: (String) -> String) {
        if (busy) return
        busy = true
        note = "preparing the report..."
        scope.launch {
            try {
                note = what(build())
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                note = "report failed: ${e::class.simpleName}: ${e.message.orEmpty().take(160)}"
            } finally {
                busy = false
            }
        }
    }

    fun copy() = go { text -> if (copyText(text)) "report copied (${text.lines().size} lines)" else "the clipboard refused the report" }

    fun export() = go { text -> val name = ReportMd.fileName(kind, clock()); saveText(name, text); "choose where to save $name (${text.lines().size} lines)" }
}

/** The controller of one report: its [build] is read afresh on every tap, so it follows what the page reads. The phone copies to the clipboard and saves through the file picker; the web page does both in the browser. */
@Composable
expect fun rememberReport(kind: String, build: suspend () -> String): ReportController

/** The pair of buttons of a report header: "Export .md" and "Copy", and what the last action did. */
@Composable
fun ReportBar(kind: String, busy: Boolean, note: String, onCopy: () -> Unit, onExport: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().testTag(ReportTags.bar(kind))) {
        Row {
            RButton(if (busy) "Preparing..." else "Export .md", ReportTags.export(kind), enabled = !busy, onClick = onExport)
            RButton("Copy", ReportTags.copy(kind), enabled = !busy, onClick = onCopy)
        }
        if (note.isNotBlank()) RCap(note, tag = ReportTags.note(kind), pad = false)
    }
}

/** [ReportBar] of a [ReportController]. */
@Composable
fun ReportBar(report: ReportController, modifier: Modifier = Modifier) = ReportBar(report.kind, report.busy, report.note, report::copy, report::export, modifier)
