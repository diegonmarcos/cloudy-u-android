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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The comparison over whatever screen is open: a dialog for the emoji and the request, else a bar while the other side is awaited. */
@Composable
internal fun VerifyPanel(model: Inbox) {
    val scope = rememberCoroutineScope()
    val v = model.verification ?: return
    if (!v.over) {
        LaunchedEffect(v.flow) {
            while (true) {
                delay(1_500)
                model.verificationStep()
            }
        }
    }
    if (v.phase == VerifyPhase.ASKED || v.phase == VerifyPhase.COMPARE) {
        val asked = v.phase == VerifyPhase.ASKED
        AlertDialog(
            onDismissRequest = {},
            title = { Text(if (asked) v.user + " " + v.phase.label else v.phase.label) },
            text = {
                Column(Modifier.testTag("verify_dialog")) {
                    v.emoji.forEach { Text(SAS_EMOJI[it], style = MaterialTheme.typography.titleMedium) }
                }
            },
            confirmButton = {
                TextButton({ scope.launch { model.answerVerification(true) } }, Modifier.testTag("verify_yes")) {
                    Text(if (asked) "Accept" else "They match")
                }
            },
            dismissButton = {
                TextButton({ scope.launch { model.answerVerification(false) } }, Modifier.testTag("verify_no")) {
                    Text(if (asked) "Decline" else "They differ")
                }
            },
        )
    } else {
        Row(Modifier.fillMaxWidth().background(Panel).padding(horizontal = 12.dp).testTag("verify_bar")) {
            Text(v.phase.label, Modifier.weight(1f).padding(vertical = 12.dp), style = MaterialTheme.typography.bodySmall)
            TextButton({ scope.launch { if (v.over) model.dismissVerification() else model.answerVerification(false) } }) {
                Text(if (v.over) "Close" else "Cancel")
            }
        }
    }
}

/** Whether the other person of a direct room is verified, and the way to compare when not. */
@Composable
internal fun VerifyPerson(model: Inbox, c: Conversation) {
    val scope = rememberCoroutineScope()
    var verified by remember(c.id) { mutableStateOf(false) }
    LaunchedEffect(c.id, model.verification?.phase) { verified = model.verified(c) }
    if (verified) {
        Text("Verified", Modifier.padding(horizontal = 8.dp).testTag("verified"), color = Accent, style = MaterialTheme.typography.labelSmall)
    } else {
        TextButton({ scope.launch { model.verifyPerson(c) } }, Modifier.testTag("verify_person")) { Text("Verify") }
    }
}
