package com.diegonmarcos.cloudinbox

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** The call over whatever screen is open: a dialog while it rings in, else a bar with its state and controls. */
@Composable
internal fun CallPanel(calls: Calls) {
    val scope = rememberCoroutineScope()
    val call = calls.call
    if (call != null && call.phase == CallPhase.RINGING) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text(call.phase.label) },
            text = { Text(call.name, Modifier.testTag("call_incoming")) },
            confirmButton = { TextButton({ scope.launch { calls.answer() } }, Modifier.testTag("call_answer")) { Text("Answer") } },
            dismissButton = { TextButton({ scope.launch { calls.hangup() } }, Modifier.testTag("call_decline")) { Text("Decline") } },
        )
    } else if (call != null) {
        Column(Modifier.fillMaxWidth().background(Panel).padding(horizontal = 12.dp).testTag("call_bar")) {
            Text(call.phase.label + " · " + call.name, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleSmall)
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton({ calls.mute() }, Modifier.testTag("call_mute")) { Text(if (call.muted) "Unmute" else "Mute") }
                TextButton({ calls.speaker() }, Modifier.testTag("call_speaker")) { Text(if (call.speaker) "Earpiece" else "Speaker") }
                TextButton({ scope.launch { calls.hangup() } }, Modifier.testTag("call_hangup")) { Text("Hang up") }
            }
        }
    }
    if (calls.problem.isNotEmpty()) {
        TextButton({ calls.problem = "" }, Modifier.testTag("call_problem")) { Text(calls.problem + "  ✕") }
    }
}
