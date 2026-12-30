package com.diegonmarcos.cloudc3.cloud
/* #2358 the Android Actions tab of [ContainerSheet]: the fleet bearer, the ops calls, their read-back and the stop confirmation, moved unchanged. */

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.cloudc3.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The outcome line under the actions: [ok] true = confirmed, false = failed, null = in flight. */
private data class Status(val text: String, val ok: Boolean?)

// ── Actions ──────────────────────────────────────────────────────────

@Composable
actual fun platformContainerActions(
    name: String, vm: String, service: String,
    pub: Services.PublicService?, priv: Services.PrivateService?, openUrl: String,
    onOpenUrl: (String) -> Unit, onDismiss: () -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<Status?>(null) }
    var stopping by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }
    var logs by remember { mutableStateOf<String?>(null) }
    val bearer = remember { com.diegonmarcos.cloudc3.cloud.C3Bearer.token(ctx) }

    /** Stop takes a running service away from whoever uses it, so it asks first. */
    fun confirmStop(what: String, go: () -> Unit) { stopping = what to go }

    ContainerSheet.Block("Container") {
        if (vm.isBlank()) {
            ContainerSheet.Note("No VM recorded for $name, so there is no /vms/{vm}/containers/ " +
                "path to call. Add it to data/services_*.json and the buttons appear.")
        } else {
            for ((verb, act) in listOf("Start" to "start", "Stop" to FleetDown.STOP,
                                       "Restart" to "restart", "Update" to "update")) {
                ContainerSheet.ActionRow(verb, "$act container") {
                    if (act == FleetDown.STOP) confirmStop(name) { containerAction(ctx, scope, { status = it }, vm, name, act, bearer) }
                    else containerAction(ctx, scope, { status = it }, vm, name, act, bearer)
                }
            }
            ContainerSheet.ActionRow(stringResource(R.string.sheet_logs), stringResource(R.string.sheet_logs_detail)) {
                status = Status(ctx.getString(R.string.sheet_logs_loading, name), null)
                scope.launch {
                    val r = withContext(Dispatchers.IO) { FleetDownLoad.logs(vm, name, bearer) }
                    when (r) {
                        is OpsOutcome.Failed -> status = Status("✗ ${r.kind}\n${r.message}", false)
                        is OpsOutcome.Ok -> {
                            status = null
                            logs = r.body.ifBlank { ctx.getString(R.string.sheet_logs_empty) }
                        }
                    }
                }
            }
        }
    }

    ContainerSheet.Block("App") {
        val url = pub?.publicUrl?.takeIf { it.isNotBlank() }?.let {
            if (it.startsWith("http")) it else "https://$it"
        } ?: openUrl
        if (url.isNotBlank()) {
            ContainerSheet.ActionRow("Open", url.removePrefix("https://")) {
                // Same target the C3 tile itself dispatches when the sheet is
                // bypassed, so it must open the same way: through the activity,
                // in the app's browser. Two paths to one service URL that
                // disagreed about where it opens is the bug this removes.
                onOpenUrl(url)
                onDismiss()
            }
        }
        (pub?.privateDns ?: priv?.privateDns)?.takeIf { it.isNotBlank() }?.let { dns ->
            ContainerSheet.ActionRow("Copy private DNS", dns) {
                val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText(name, dns))
                status = Status("Copied $dns", null)
            }
        }
        if (vm.isNotBlank()) {
            for ((verb, act) in listOf("Start service" to "start", "Stop service" to FleetDown.STOP)) {
                ContainerSheet.ActionRow(verb, "$act $service") {
                    val go = { dispatch(scope, { status = it }) { OpsClient.service(vm, service, act, bearer) } }
                    if (act == FleetDown.STOP) confirmStop(service, go) else go()
                }
            }
        }
    }

    status?.let { s ->
        val colour = Color(StatusLightAndroid.colour(ctx, StatusLight.of(s.ok)))
        SelectionContainer {
            Text(s.text, color = colour, fontSize = 12.sp,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)
                    .testTag("c3:sheet:status"))
        }
    }
    if (bearer.isBlank() && vm.isNotBlank()) {
        ContainerSheet.Note(
            "The four container actions and the two service actions need an Authelia bearer — " +
                "they sit behind forward_auth. This device has none stored. Import one via " +
                "Configs → Profile → Config import, or paste it in the Dagu login; both write the " +
                "same token. Open and Copy work without it.",
        )
    }

    stopping?.let { (what, go) ->
        AlertDialog(
            onDismissRequest = { stopping = null },
            title = { Text(stringResource(R.string.sheet_stop_confirm_title, what)) },
            text = { Text(stringResource(R.string.sheet_stop_confirm_body)) },
            confirmButton = {
                TextButton(onClick = { stopping = null; go() }, modifier = Modifier.testTag("c3:sheet:stop-yes")) {
                    Text(stringResource(R.string.sheet_stop_confirm_yes))
                }
            },
            dismissButton = {
                TextButton(onClick = { stopping = null }) { Text(stringResource(android.R.string.cancel)) }
            },
        )
    }
    logs?.let { body ->
        AlertDialog(
            onDismissRequest = { logs = null },
            title = { Text(stringResource(R.string.sheet_logs_title, name, vm)) },
            text = {
                SelectionContainer {
                    Text(body, fontFamily = FontFamily.Monospace, fontSize = 11.sp,
                        modifier = Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()))
                }
            },
            confirmButton = { TextButton(onClick = { logs = null }) { Text(stringResource(android.R.string.ok)) } },
        )
    }
}

/**
 * A container action's REAL outcome. [FleetDown.act] makes the call and then reads the
 * container's state back from the API, so the line printed is what the box IS after the
 * tap — never the 2xx alone — and it is green only when that read-back shows what the
 * action promised.
 */
private fun containerAction(
    ctx: Context, scope: CoroutineScope, report: (Status) -> Unit,
    vm: String, name: String, act: String, bearer: String,
) {
    report(Status(ctx.getString(R.string.sheet_working, act, name), null))
    scope.launch {
        val r = withContext(Dispatchers.IO) {
            FleetDown.act(act, { OpsClient.container(vm, name, act, bearer) },
                          { FleetDownLoad.state(vm, name, bearer) })
        }
        val call = when (val c = r.call) {
            is OpsOutcome.Ok -> c.message.lineSequence().first()
            is OpsOutcome.Failed -> "✗ ${c.kind}\n${c.message}"
        }
        val verdict = ctx.getString(
            if (r.confirmed) R.string.sheet_readback_confirmed else R.string.sheet_readback_unconfirmed,
            containerStateText(ctx, r.after))
        report(Status("$call\n$verdict", r.confirmed))
    }
}

/** One [FleetDown.State] as a caption — shared by the Home down list and the read-back. */
fun containerStateText(ctx: Context, s: FleetDown.State): String = when (s) {
    is FleetDown.State.Docker -> s.word
    FleetDown.State.Missing -> ctx.getString(R.string.down_state_missing)
    is FleetDown.State.Unread -> ctx.getString(R.string.down_state_unread, s.why)
}

private fun dispatch(scope: CoroutineScope, report: (Status) -> Unit, call: () -> OpsOutcome) {
    report(Status("… working", null))
    scope.launch {
        val r = withContext(Dispatchers.IO) { call() }
        report(when (r) {
            is OpsOutcome.Ok -> Status(r.message, true)
            is OpsOutcome.Failed -> Status("✗ ${r.kind}\n${r.message}", false)
        })
    }
}
