package com.diegonmarcos.cloudc3.pages

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState

/** #2490 the browser's report actions: the clipboard, and a download named like the phone's file. */
@Composable
actual fun rememberReport(kind: String, build: suspend () -> String): ReportController {
    val scope = rememberCoroutineScope()
    val io = platformRoutesTableIo()
    val latest = rememberUpdatedState(build)
    return remember(kind) {
        ReportController(scope, kind, { latest.value() }, { io.copy(it, "Report copied"); true }, { name, text -> download(name, ReportMd.MIME, text) })
    }
}
