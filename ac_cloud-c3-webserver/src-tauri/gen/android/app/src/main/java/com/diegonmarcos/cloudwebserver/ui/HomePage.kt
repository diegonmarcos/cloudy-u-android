package com.diegonmarcos.cloudwebserver.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.unit.dp
import com.diegonmarcos.superapp.uikit.KitDensity
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import com.diegonmarcos.cloudwebserver.owner.AdbOwnerSide
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.diegonmarcos.cloudwebserver.Api
import com.diegonmarcos.cloudwebserver.Decl
import org.json.JSONArray
import org.json.JSONObject

/**
 * Home (#1834, #1836, #2156): the Summary is ONE list of the services (name, a clear green/red status, a big on/off toggle; a tap opens the
 * service's own page), the Exposure Mode table, the three bulk actions, the VPN table and the Markdown export. The detailed table each
 * service used to carry here (Pages, API, SSHD, ADB Shell, Server: StatusPage.kt) now lives on that service's own page as its Status
 * view ([ServiceStatusPage]), unchanged (test-c3-webserver-service-pages-2156.sh holds every field). The device report stays on Configs > Device.
 */
@Composable
fun HomePage(open: (String, String?) -> Unit) {
    val ctx = LocalContext.current
    val h = rememberHomeScope(open)
    val data = h.data
    DensePage("c3_home") {
        DActs { DAct("Refresh", "c3_home_refresh") { h.bump() } }
        if (h.powerErr != null) DErr("power: ${h.powerErr}")
        SummaryTable(data)
        ExposureTable(h.tick, open)
        SectionBand("vpn", "VPN")
        VpnTable(data, h.vpn)
        // #1845 the whole page as Markdown, from the same models the tables draw
        DenseCard("Export", "c3_home_export") {
            DActs {
                DAct("Export all to Md", "c3_home_export_md") { shareMarkdown(ctx, HomeReport.markdown(data, h.vpn, homeStamp())) }
                DAct("Copy all", "c3_home_copy_all") { copyText(ctx, "Home", HomeReport.markdown(data, h.vpn, homeStamp())) }
            }
        }
    }
    h.OffDialog()
}

/** Everything a page of the Home family reads, loaded once per page: the live data, the VPN reading, the refresh tick and the Server-OFF question. */
class HomeScope(val data: HomeData, val vpn: VpnReading?, val tick: Int, val bump: () -> Unit, val powerErr: String?, private val confirmOff: androidx.compose.runtime.MutableState<Boolean?>, private val actions: Actions) {
    /** The "Turn the Server OFF?" question (true = Stop All, the ADB server goes down too). Draw it once per page. */
    @Composable
    fun OffDialog() {
        val ctx = LocalContext.current
        val scope = rememberCoroutineScope()
        val ask = confirmOff.value ?: return
        AlertDialog(
            onDismissRequest = { confirmOff.value = null },
            title = { Text("Turn the Server OFF?") },
            text = { Text("Served pages, sshd, DNS and sites stop. This admin page stays up, so you can turn it back ON here.") },
            confirmButton = { TextButton({
                confirmOff.value = null
                actions.post(Api.POWER, JSONObject().put("server", false)) { "Applied" }
                if (ask) scope.launch { withContext(Dispatchers.IO) { runCatching { AdbOwnerSide.stopServer(ctx) } }; bump() }
            }) { Text("Turn OFF") } },
            dismissButton = { TextButton({ confirmOff.value = null }) { Text("Cancel") } },
        )
    }
}

/** #2156 the reads every page of the Home family needs (Summary, each service's Status view): the server's own routes, the ADB owner's live reads, the VPN engine. */
@Composable
fun rememberHomeScope(open: (String, String?) -> Unit): HomeScope {
    val ctx = LocalContext.current
    val (tick, bump) = rememberTick()
    val power = rememberObj(Api.POWER, tick)
    val serving = rememberObj(Api.SERVING, tick)
    // #1834 health is asked of the diagnostics port (the `diag` row of serving), where the route lives, re-read on every refresh
    var health by remember { mutableStateOf<Load<JSONObject>>(Load.Loading) }
    val servingObj = (serving as? Load.Ok)?.value
    LaunchedEffect(tick, servingObj) {
        if (servingObj == null) return@LaunchedEffect
        health = when (val r = Api.getDiag(Api.HEALTH, servingObj)) {
            is Api.Reply.Ok -> (r.value as? JSONObject)?.let { Load.Ok(it) } ?: Load.Err("health: not an object")
            is Api.Reply.Err -> Load.Err(r.reason)
        }
    }
    val served = rememberObj(Api.SERVED, tick)
    val sshd = rememberObj(Api.SSHD, tick)
    val about = rememberArr(Api.ABOUT, tick)
    val roots = rememberObj(Api.ROOTS, tick)
    val adb = rememberObj(Api.ADB_SHELL, tick)
    val mcp = rememberObj("/__app__/api/sub/api-mcp", tick)
    val mesh = rememberObj("/__app__/api/sub/api-mesh", tick)
    // the ADB owner's real reads (the keep-alive switch, an echo round trip), off the main thread, re-read on every refresh
    var live by remember { mutableStateOf(AdbLive(false, null, null)) }
    LaunchedEffect(tick) { live = withContext(Dispatchers.IO) { runCatching { AdbOwnerSide.readLive(ctx) }.getOrDefault(live) } }
    // #1845 the VPN table: read live from the engine (INetBackend) off the main thread on every refresh, never a proxy
    var vpn by remember { mutableStateOf<VpnReading?>(null) }
    val vpnDecl = (power as? Load.Ok)?.value?.optJSONObject("vpn")
    LaunchedEffect(tick, vpnDecl) { if (vpnDecl != null) vpn = withContext(Dispatchers.IO) { runCatching { VpnReader.read(ctx, vpnDecl) }.getOrDefault(vpn) } }
    val actions = rememberActions(bump)
    val confirmOff = remember { mutableStateOf<Boolean?>(null) }   // non-null = the Server OFF question is open (true = Stop All, ADB goes down too)
    val data = HomeData(
        (power as? Load.Ok)?.value, (health as? Load.Ok)?.value, (serving as? Load.Ok)?.value, (served as? Load.Ok)?.value, (sshd as? Load.Ok)?.value,
        (about as? Load.Ok)?.value, (roots as? Load.Ok)?.value, (adb as? Load.Ok)?.value, (mcp as? Load.Ok)?.value, (mesh as? Load.Ok)?.value, live, bump, open,
        { all -> confirmOff.value = all },
        { key, value -> actions.post(Api.POWER, JSONObject().put(key, value ?: JSONObject.NULL)) { "Applied" } },
        { body -> actions.post(Api.POWER, body) { "Applied" } },
    )
    return HomeScope(data, vpn, tick, bump, (power as? Load.Err)?.reason, confirmOff, actions)
}

/** renderPower: Server, Keep alive and the SSH door switches with the live state (POST /__app__/api/power). */
@Composable
fun PowerCard(st: JSONObject, bump: () -> Unit) {
    val actions = rememberActions(bump)
    var confirmOff by remember { mutableStateOf(false) }
    val ssh = st.optJSONObject("ssh_door")
    fun set(key: String, value: Any?) = actions.post(Api.POWER, JSONObject().put(key, value ?: JSONObject.NULL)) { "Applied" }
    DenseCard("Server", "c3_power") {
        SwitchRow("Server", st.optBoolean("server"), "OFF stops the served pages, DNS, the mesh listener, sshd and every site; this admin page stays up so you can switch it back ON", "c3_power_server") { to ->
            if (!to) { confirmOff = true } else { set("server", true) }
        }
        SwitchRow("Keep alive", st.optBoolean("keep_alive"), "ON keeps the server up with a notification and starts it at boot; OFF stops it when the app closes", "c3_power_keep_alive") { set("keep_alive", it) }
        SwitchRow("SSH door :${ssh.str("port")}", ssh?.optBoolean("wanted") == true, "ON asks Cloud Terminal Nix-on-Droid to start its sshd; follows Keep alive until set here. It is stopped again only if this app started it", "c3_power_ssh_door") { set("ssh_door", it) }
        DRow("State", if (st.optBoolean("running")) "running" else "stopped")
        DRow("Ports", st.optJSONArray("ports").objs().joinToString(", ") { "${it.str("proto")} ${it.str("port")}" }.ifEmpty { "none" })
        val follows = ssh == null || !ssh.has("explicit") || ssh.isNull("explicit")
        DRow("SSH door", "tcp ${ssh.str("port")} ${ssh.str("state")} · ${if (follows) "follows Keep alive" else "own switch"} · via ${ssh.str("via")}")
        if (!follows) DActs { DAct("Follow Keep alive", "c3_power_ssh_follow") { set("ssh_door", null) } }
        DRow("Active sites", st.str("sites"))
    }
    if (confirmOff) AlertDialog(
        onDismissRequest = { confirmOff = false },
        title = { Text("Turn the Server OFF?") },
        text = { Text("Served pages, sshd, DNS and sites stop. This admin page stays up, so you can turn it back ON here.") },
        confirmButton = { TextButton({ confirmOff = false; set("server", false) }) { Text("Turn OFF") } },
        dismissButton = { TextButton({ confirmOff = false }) { Text("Cancel") } },
    )
}

/** A switch as one table row: state dot, label, ON/OFF, the compact toggle at the right; the explanation is the caption below. */
@Composable
fun SwitchRow(label: String, on: Boolean, note: String, tag: String, disabledWhy: String = "", onSet: (Boolean) -> Unit) {
    Column {
        Row(Modifier.fillMaxWidth().padding(horizontal = KitDensity.rowPadH, vertical = Dense.ROW_V), verticalAlignment = Alignment.CenterVertically) {
            // #2118 a child switch under an OFF parent is greyed: it shows its position, says why, and does not act.
            Box(Modifier.weight(1f).alpha(if (disabledWhy.isEmpty()) 1f else 0.45f)) { DRow2(label, (if (on) "ON" else "OFF") + (if (disabledWhy.isEmpty()) "" else " · $disabledWhy"), on && disabledWhy.isEmpty()) }
            val ctx = LocalContext.current
            DAct(if (on) "Turn OFF" else "Turn ON", tag) {
                if (disabledWhy.isNotEmpty()) toast(ctx, disabledWhy)
                else if (UiMode.edit) onSet(!on) else toast(ctx, "View only: switch Mode to Edit to change this")
            }
        }
        DNote(note)
    }
}

/** DRow without its own outer padding (it sits inside another padded row). */
@Composable
private fun DRow2(k: String, v: String, up: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.width(Dense.KEY_COL), verticalAlignment = Alignment.CenterVertically) {
            DDot(up); Spacer(Modifier.width(4.dp))
            Text(k, style = MaterialTheme.typography.bodySmall.copy(fontSize = KitDensity.caption), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
        }
        Text(v, style = MaterialTheme.typography.bodySmall.copy(fontSize = KitDensity.body), color = MaterialTheme.colorScheme.onSurface)
    }
}

/** renderAbout: each macro group's sections. */
@Composable
fun AboutGroups(groups: JSONArray) {
    groups.objs().forEach { g ->
        DNote(g.str("macro").uppercase())
        g.objs("sections").forEach { s -> DenseCard(s.str("title")) { s.optJSONArray("rows").pairs().forEach { (k, v) -> DRow(k, v) } } }
    }
}

/** aboutText: the copy-all format of the web shell. */
fun aboutText(groups: JSONArray): String = groups.objs().joinToString("\n\n") { g ->
    "== ${g.optString("macro")} ==\n" + g.objs("sections").joinToString("\n\n") { s ->
        "# ${s.optString("title")}\n" + s.optJSONArray("rows").pairs().joinToString("\n") { "${it.first}: ${it.second}" }
    }
} + "\n"

private fun homeStamp() = "exported " + java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US).format(java.util.Date())

/** #1845 Export to Md: the text is written to the app's cache and handed to the share sheet as a .md file (FileProvider, read grant only). */
fun shareMarkdown(ctx: android.content.Context, text: String, name: String = "cloud-c3-webserver-home-" + java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.US).format(java.util.Date()) + ".md") {
    runCatching {
        val f = java.io.File(ctx.cacheDir, name).also { it.writeText(text) }
        val uri = androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", f)
        val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/markdown").putExtra(android.content.Intent.EXTRA_STREAM, uri)
            .putExtra(android.content.Intent.EXTRA_SUBJECT, name).addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        ctx.startActivity(android.content.Intent.createChooser(send, "Export to Md").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
    }.onFailure { toast(ctx, "Export failed: ${it.message}") }
}
