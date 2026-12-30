package com.diegonmarcos.cloudc3.cloud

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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.FleetRequest
import com.diegonmarcos.fleet.platform.FleetRoute
import com.diegonmarcos.fleet.platform.LocalAppPlatform
import com.diegonmarcos.fleet.platform.fleetString
import com.diegonmarcos.superapp.uikit.LocalKitPalette
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

private val WORDS = listOf(
    "down_state_missing", "down_state_unread", "sheet_working", "sheet_readback_confirmed", "sheet_readback_unconfirmed", "sheet_stop_confirm_title",
    "sheet_stop_confirm_body", "sheet_stop_confirm_yes", "sheet_logs", "sheet_logs_detail", "sheet_logs_loading", "sheet_logs_title", "sheet_logs_empty",
)

/** The APK's res/values strings of this tab, read while composing so the taps and coroutines can use them; %n$ places are filled by [text]. */
private class Words(private val map: Map<String, String>) {
    fun text(name: String, vararg args: String): String =
        args.foldIndexed(map.getValue(name)) { i, s, a -> s.replace("%${i + 1}\$s", a).replace("%${i + 1}\$d", a) }

    fun state(s: FleetDown.State): String = when (s) {
        is FleetDown.State.Docker -> s.word
        FleetDown.State.Missing -> text("down_state_missing")
        is FleetDown.State.Unread -> text("down_state_unread", s.why)
    }
}

/**
 * The ops routes of the container sheet from a browser: the declared https legs of c3-infra-api ([FleetRoute]), with the web session where the
 * browser has one. As the APK's OpsClient: a POST moves to the next leg only when a leg could not be reached, so an action is never run twice.
 */
private class WebOps(private val platform: AppPlatform) {
    private val route = FleetRoute(C3Data.document(C3Doc.C3_OPS_MESH_URLS).split(','), C3Data.document(C3Doc.C3_OPS_BASE_URL))

    private suspend fun call(method: String, path: String, what: String): OpsOutcome {
        val why = mutableListOf<String>()
        for (base in route.legs()) {
            val r = platform.http.send(FleetRequest(base + path, method = method, accept = "application/json"))
            if (r.ok) return OpsOutcome.Ok("HTTP ${r.code} $what", r.body, "public")
            if (r.code >= 0) return OpsOutcome.Failed(kind(r.code), "HTTP ${r.code} for $what\n${r.body.take(200)}")
            why += base.substringAfter("://").substringBefore('/') + ": " + r.body.ifEmpty { "unreachable" }
        }
        if (why.isEmpty()) return OpsOutcome.Failed(OpsKind.NOT_CONFIGURED, "No ops endpoint in this build.")
        return OpsOutcome.Failed(OpsKind.NETWORK, why.joinToString("; ") + "\nThe browser could not make the call: the web session may be missing.")
    }

    private fun kind(code: Int) = when (code) {
        401 -> OpsKind.UNAUTHORIZED
        403 -> OpsKind.FORBIDDEN
        404 -> OpsKind.NOT_FOUND
        else -> OpsKind.SERVER
    }

    suspend fun post(path: String, what: String) = call("POST", path, what)

    suspend fun state(vm: String, name: String) = FleetDown.stateFrom(call("GET", "/vms/$vm/containers/$name/inspect", "inspect $name"))

    /** The container's recent log, ANSI colour codes stripped, as FleetDownLoad.logs reads it. */
    suspend fun logs(vm: String, name: String): OpsOutcome = when (val r = call("GET", "/files/logs/$vm/$name?lines=200", "logs $name")) {
        is OpsOutcome.Failed -> r
        is OpsOutcome.Ok -> {
            val content = runCatching { (Json.parseToJsonElement(r.body).jsonObject["content"] as? JsonPrimitive)?.content }.getOrNull()
            OpsOutcome.Ok(r.message, (content ?: r.body).replace(Regex("\u001B\\[[0-9;]*m"), ""))
        }
    }
}

/** #2358 #2490 the browser Actions tab: the APK's rows, calls, read-back and stop confirmation; a refused call says why. */
@Composable
actual fun platformContainerActions(
    name: String, vm: String, service: String,
    pub: Services.PublicService?, priv: Services.PrivateService?, openUrl: String,
    onOpenUrl: (String) -> Unit, onDismiss: () -> Unit,
) {
    val platform = LocalAppPlatform.current
    val ops = remember(platform) { WebOps(platform) }
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf("") }
    var good by remember { mutableStateOf<Boolean?>(null) }
    var stopping by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }
    var logs by remember { mutableStateOf<String?>(null) }
    val p = LocalKitPalette.current
    val words = Words(WORDS.associateWith { fleetString(it) })

    fun say(line: String, ok: Boolean?) {
        status = line
        good = ok
    }

    fun outcome(o: OpsOutcome) = when (o) {
        is OpsOutcome.Ok -> o.message.lineSequence().first()
        is OpsOutcome.Failed -> "\u2717 ${o.kind}\n${o.message}"
    }

    fun containerAction(act: String) {
        say(words.text("sheet_working", act, name), null)
        scope.launch {
            val call = ops.post("/vms/$vm/containers/$name/$act", "container $name: $act")
            val after = ops.state(vm, name)
            val r = FleetDown.act(act, { call }, { after })
            say(outcome(r.call) + "\n" + words.text(if (r.confirmed) "sheet_readback_confirmed" else "sheet_readback_unconfirmed", words.state(r.after)), r.confirmed)
        }
    }

    ContainerSheet.Block("Container") {
        if (vm.isBlank()) {
            ContainerSheet.Note("No VM recorded for $name, so there is no /vms/{vm}/containers/ path to call. Add it to data/services_*.json and the buttons appear.")
        } else {
            for ((verb, act) in listOf("Start" to "start", "Stop" to FleetDown.STOP, "Restart" to "restart", "Update" to "update")) {
                ContainerSheet.ActionRow(verb, "$act container") {
                    if (act == FleetDown.STOP) stopping = name to { containerAction(act) } else containerAction(act)
                }
            }
            ContainerSheet.ActionRow(words.text("sheet_logs"), words.text("sheet_logs_detail")) {
                say(words.text("sheet_logs_loading", name), null)
                scope.launch {
                    when (val r = ops.logs(vm, name)) {
                        is OpsOutcome.Failed -> say(outcome(r), false)
                        is OpsOutcome.Ok -> {
                            status = ""
                            logs = r.body.ifBlank { words.text("sheet_logs_empty") }
                        }
                    }
                }
            }
        }
    }
    ContainerSheet.Block("App") {
        val url = pub?.publicUrl?.takeIf { it.isNotBlank() }?.let { if (it.startsWith("http")) it else "https://$it" } ?: openUrl
        if (url.isNotBlank()) {
            ContainerSheet.ActionRow("Open", url.removePrefix("https://")) {
                onOpenUrl(url)
                onDismiss()
            }
        }
        (pub?.privateDns ?: priv?.privateDns)?.takeIf { it.isNotBlank() }?.let { dns ->
            ContainerSheet.ActionRow("Copy private DNS", dns) {
                platform.actions.copy(name, dns)
                say("Copied $dns", null)
            }
        }
        if (vm.isNotBlank()) {
            for ((verb, act) in listOf("Start service" to "start", "Stop service" to FleetDown.STOP)) {
                ContainerSheet.ActionRow(verb, "$act $service") {
                    val go: () -> Unit = {
                        say("\u2026 working", null)
                        scope.launch {
                            val r = ops.post("/vms/$vm/services/$service/$act", "service $service: $act")
                            say(outcome(r), r is OpsOutcome.Ok)
                        }
                    }
                    if (act == FleetDown.STOP) stopping = service to go else go()
                }
            }
        }
    }

    if (status.isNotBlank()) {
        SelectionContainer {
            Text(status, color = when (good) { true -> p.ok; false -> p.bad; null -> p.textSecondary }, fontSize = 12.sp,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp).testTag("c3:sheet:status"))
        }
    }

    stopping?.let { (what, go) ->
        AlertDialog(
            onDismissRequest = { stopping = null },
            title = { Text(words.text("sheet_stop_confirm_title", what)) },
            text = { Text(words.text("sheet_stop_confirm_body")) },
            confirmButton = {
                TextButton(onClick = { stopping = null; go() }, modifier = Modifier.testTag("c3:sheet:stop-yes")) { Text(words.text("sheet_stop_confirm_yes")) }
            },
            dismissButton = { TextButton(onClick = { stopping = null }) { Text("Cancel") } },
        )
    }
    logs?.let { body ->
        AlertDialog(
            onDismissRequest = { logs = null },
            title = { Text(words.text("sheet_logs_title", name, vm)) },
            text = {
                SelectionContainer {
                    Text(body, fontFamily = FontFamily.Monospace, fontSize = 11.sp, modifier = Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()))
                }
            },
            confirmButton = { TextButton(onClick = { logs = null }) { Text("OK") } },
        )
    }
}
