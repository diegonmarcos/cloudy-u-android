package com.diegonmarcos.cloudwebserver.ui

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.diegonmarcos.cloudwebserver.Api
import com.diegonmarcos.cloudwebserver.Decl
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * #2156 each service's own pages, declared in build.json::ui and drawn by the shared nav (no tab row of its own): Status = the table the
 * Summary held for that service, unchanged (StatusPage.kt PagesTable / ApiTable / SshdTable / AdbTable / ServerTable, the SAME composables,
 * so every field is the same; test-c3-webserver-service-pages-2156.sh holds it), and Exposure = how that service is reachable now with its mode changer.
 */
enum class Svc(val id: String, val label: String) {
    SERVER("server", "Server"), PAGES("pages", "Pages"), API("api", "API"), SSHD("sshd", "SSHd"), ADB("adb_shell", "ADB Shell");
}

/** The page id -> (service, view) of every page this file draws; null = not one of them. */
fun servicePage(page: String?): Pair<Svc, Boolean>? = when (page) {
    Decl.PAGE_SERVER_STATUS -> Svc.SERVER to false; Decl.PAGE_SERVER_EXPOSURE -> Svc.SERVER to true
    Decl.PAGE_PAGES_STATUS -> Svc.PAGES to false; Decl.PAGE_PAGES_EXPOSURE -> Svc.PAGES to true
    Decl.PAGE_API_STATUS -> Svc.API to false; Decl.PAGE_API_EXPOSURE -> Svc.API to true
    Decl.PAGE_SSHD_STATUS -> Svc.SSHD to false; Decl.PAGE_SSHD_EXPOSURE -> Svc.SSHD to true
    Decl.PAGE_ADB_HOME -> Svc.ADB to false; Decl.PAGE_ADB_EXPOSURE -> Svc.ADB to true
    else -> null
}

/** The body of a service page: its Status table or its Exposure view. */
@Composable
fun ServicePageBody(svc: Svc, exposure: Boolean, open: (String, String?) -> Unit) {
    if (exposure) ExposurePage(svc, open) else ServiceStatusPage(svc, open)
}

/** The Status view of a service: its table from the old Summary page, with the same data and controls. */
@Composable
fun ServiceStatusPage(svc: Svc, open: (String, String?) -> Unit) {
    val h = rememberHomeScope(open)
    DensePage("c3_svc_status_${svc.id}") {
        DActs { DAct("Refresh", "c3_svc_refresh_${svc.id}") { h.bump() } }
        if (h.powerErr != null) DErr("power: ${h.powerErr}")
        when (svc) {
            Svc.SERVER -> ServerTable(h.data)
            Svc.PAGES -> PagesTable(h.data)
            Svc.API -> ApiTable(h.data)
            Svc.SSHD -> SshdTable(h.data)
            Svc.ADB -> AdbTable(h.data, h.tick)
        }
    }
    h.OffDialog()
}

/** The Exposure view of one service: the real mode, the listeners, the asked mode, and the changer. */
@Composable
fun ExposurePage(svc: Svc, open: (String, String?) -> Unit) {
    val (tick, bump) = rememberTick()
    DensePage("c3_svc_exposure_${svc.id}") {
        DActs { DAct("Re-read", "c3_exp_refresh_${svc.id}") { bump() } }
        ExposureCards(tick, bump, svc.id)
    }
}

/** The Summary's Exposure Mode table: one row per service (real mode, auth) with a Change action. */
@Composable
fun ExposureTable(tick: Int, open: (String, String?) -> Unit) {
    val (t2, bump) = rememberTick()
    val load = rememberObj(Api.EXPOSURE, tick + t2 * 1000)
    DenseCard("Exposure Mode", "c3_exposure_table", trailing = { DLink("Re-read", "c3_exp_reread") { bump() } }) {
        DLoaded(load, "exposure") { d ->
            ExposureModel.services(d).forEach { s ->
                DRow(s.label, ExposureModel.line(s), up = ExposureModel.safe(s), tag = "c3_exp_row_${s.id}") {
                    open(ExposureModel.sectionOf(s.id), ExposureModel.pageOf(s.id))
                }
            }
            DNote("Read from the real listeners (a connect and an unauthenticated request per address of the phone), never from the setting. Tap a row to change its mode.")
        }
    }
}

/** The full card of one service (or of every service when [only] is null): details and the mode changer with the confirmation step. */
@Composable
private fun ExposureCards(tick: Int, bump: () -> Unit, only: String?) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var said by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf<Pair<String, String>?>(null) }   // (service, mode) waiting for the explicit "no auth" confirmation
    val load = rememberObj(Api.EXPOSURE, tick)
    fun apply(service: String, mode: String, sure: Boolean) {
        busy = true; said = "Applying $mode to $service (rebinding, then re-reading the real listeners)..."
        scope.launch {
            val body = JSONObject().put("service", service).put("mode", mode).also { if (sure) it.put("confirm", ExposureModel.CONFIRM) }
            said = when (val r = Api.post(Api.EXPOSURE, body)) {
                is Api.Reply.Ok -> (r.value as? JSONObject)?.let { ExposureModel.result(it) } ?: "Applied"
                is Api.Reply.Err -> "Refused: ${r.reason}"
            }
            busy = false; bump()
        }
    }
    DLoaded(load, "exposure") { d ->
        ExposureModel.services(d).filter { only == null || it.id == only }.forEach { s ->
            DenseCard(s.label + " · exposure", "c3_exp_${s.id}", badges = { Badge(s.modeLabel, if (ExposureModel.safe(s)) Tone.Up else Tone.Bad) }) {
                DRow("Exposed as", s.modeLabel, up = ExposureModel.safe(s), tag = "c3_exp_real_${s.id}")
                DRow("Auth", when (s.auth) { true -> "required (bearer / key)"; false -> if (s.scope == "local") "none (this device only)" else "NONE"; null -> "not readable (service stopped or not listening)" }, up = s.auth != false || s.scope == "local")
                DRow("Asked for", s.configuredLabel + if (s.matches) "" else "  (the real listeners differ)", up = s.matches)
                if (s.reason.isNotEmpty()) DNote(s.reason)
                s.listeners.forEach { l -> DRow(l.scope, "${l.addr}:${l.port} · " + if (l.up) "answering" else "bound, not answering", up = l.up, mono = true) }
                if (s.tools != null) DRow("Mesh tools", "${s.tools} (mesh MCP: logs, ipc, endpoints and the peers.* phone tools; no token on the mesh)")
                DNote(s.note)
                if (s.changeable) {
                    DNote("Mode changer (applies, rebinds and re-reads):")
                    s.allowed.forEach { m ->
                        val sel = s.configured == m.id
                        DRow((if (sel) "● " else "○ ") + m.label, if (m.needsConfirm) "needs an explicit confirmation" else "", tag = "c3_exp_set_${s.id}_${m.id}") {
                            if (busy) return@DRow
                            if (m.needsConfirm) confirm = s.id to m.id else apply(s.id, m.id, false)
                        }
                    }
                } else DNote("Not changeable here.")
            }
        }
        if (said.isNotEmpty()) DNote(said)
    }
    confirm?.let { (service, mode) ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text("Expose $service on the web with NO auth?") },
            text = { Text("Anyone who can reach this phone's non-mesh addresses (Wi-Fi, mobile) will be able to use $service without any token or key. This is never the default. Continue only if you mean it.") },
            confirmButton = { TextButton({ confirm = null; apply(service, mode, true) }) { Text("Expose without auth") } },
            dismissButton = { TextButton({ confirm = null }) { Text("Cancel") } },
        )
    }
}

/** Pure reading of `/__app__/api/exposure` (a JVM test holds it). */
object ExposureModel {
    const val CONFIRM = "web-without-auth"
    data class Mode(val id: String, val label: String, val needsConfirm: Boolean)
    data class Listener(val scope: String, val addr: String, val port: Int, val up: Boolean)
    data class Service(
        val id: String, val label: String, val note: String, val mode: String?, val modeLabel: String, val scope: String?, val auth: Boolean?, val configured: String,
        val configuredLabel: String, val matches: Boolean, val reason: String, val changeable: Boolean, val allowed: List<Mode>, val listeners: List<Listener>, val tools: Int?,
    )

    fun services(d: JSONObject): List<Service> = d.objs("services").map { s ->
        Service(
            s.optString("id"), s.optString("label"), s.optString("note"), s.optString("mode").takeIf { s.has("mode") && !s.isNull("mode") }, s.optString("mode_label"),
            s.optString("scope").takeIf { s.has("scope") && !s.isNull("scope") }, if (s.has("auth") && !s.isNull("auth")) s.optBoolean("auth") else null,
            s.optString("configured"), s.optString("configured_label"), s.optBoolean("matches"), s.optString("reason"), s.optBoolean("changeable"),
            s.objs("allowed").map { Mode(it.optString("id"), it.optString("label"), it.optBoolean("needs_confirm")) },
            s.objs("listeners").map { Listener(it.optString("scope"), it.optString("addr"), it.optInt("port"), it.optBoolean("up")) },
            if (s.has("tools") && !s.isNull("tools")) s.optInt("tools") else null,
        )
    }

    /** Green for a mode that keeps a gate (local, any auth mode, the mesh default); red for "not listening" and for web without auth. */
    fun safe(s: Service): Boolean = s.mode != null && s.mode != "web_open"

    fun line(s: Service): String = s.modeLabel + if (s.matches) "" else " (asked: ${s.configuredLabel})"

    fun sectionOf(id: String): String = when (id) {
        "server" -> Decl.SECTION_CONFIGS; "pages" -> Decl.SECTION_PAGES; "api" -> Decl.SECTION_API; "sshd" -> Decl.SECTION_SSHD; else -> Decl.SECTION_ADB_SHELL
    }
    fun pageOf(id: String): String = when (id) {
        "server" -> Decl.PAGE_SERVER_EXPOSURE; "pages" -> Decl.PAGE_PAGES_EXPOSURE; "api" -> Decl.PAGE_API_EXPOSURE; "sshd" -> Decl.PAGE_SSHD_EXPOSURE; else -> Decl.PAGE_ADB_EXPOSURE
    }

    /** The sentence after a change: what was asked and the REAL mode read back. */
    fun result(o: JSONObject): String =
        (if (o.optBoolean("applied")) "Applied: " else "Asked for ${o.optString("requested")} but the real listeners are: ") + o.optString("mode_label") +
            (o.optString("reason").takeIf { it.isNotEmpty() && !o.optBoolean("applied") }?.let { " ($it)" } ?: "")
}
