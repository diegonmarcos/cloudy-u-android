package com.diegonmarcos.cloudwebserver.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.diegonmarcos.cloudwebserver.Api
import com.diegonmarcos.cloudwebserver.Decl
import com.diegonmarcos.cloudwebserver.owner.AdbOwnerSide
import com.diegonmarcos.superapp.uikit.KitDensity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * #1834 Home = a Summary (three real status lights per service and the three bulk actions) and then ONE TABLE PER SERVICE (Pages, API,
 * SSHD, ADB Shell), each carrying that service's whole control chain. The tables the previous Home drew (Status, Server, Keep-alive
 * health, Endpoints, Ports & DNS, Device, About) are folded into the service they describe; test-c3-webserver-home-dense.sh freezes their
 * field list and checks each field is still drawn here (the keep-alive health block and the Server summary row were removed by the owner,
 * the device report stays on Configs > Device). Every state shown is a real probe the server made (a TCP connect, the health route,
 * the sshd banner read-back, the ADB echo round trip), never a stored flag.
 */
object UiMode {
    /** View only / Edit: View only refuses every switch on the page (read, never change). Edit is the default so nothing that worked stops working. */
    var edit by mutableStateOf(true)
}

/** A category band: the heading every group of Home starts with. */
@Composable
fun SectionBand(id: String, title: String, note: String = "") {
    androidx.compose.foundation.layout.Column(Modifier.testTag("c3_sec_$id").padding(top = 6.dp, start = 2.dp)) {
        Text(title.uppercase(), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, letterSpacing = KitDensity.eyebrowTracking)
        if (note.isNotEmpty()) DNote(note)
    }
}

/** Everything Home reads (null = not answering / not read yet) and the three things it can do to the whole server. */
class HomeData(
    val pw: JSONObject?, val health: JSONObject?, val sv: JSONObject?, val served: JSONObject?, val sshd: JSONObject?, val about: JSONArray?,
    val roots: JSONObject?, val adb: JSONObject?, val mcp: JSONObject?, val mesh: JSONObject?, val live: AdbLive,
    val bump: () -> Unit, val open: (String, String?) -> Unit,
    /** Turn the Server OFF (asks first); the flag says the ADB server goes down with it (Stop All). */
    val askOff: (Boolean) -> Unit,
    val setPower: (String, Any?) -> Unit,
    /** #1836 post several power keys at once (a service flag with the Server, a restart). */
    val setMany: (JSONObject) -> Unit,
)

/** The mcp tools of the api-mcp sub page: every row head is one tool. */
fun mcpTools(mcp: JSONObject?): List<String> = mcp.objs("groups").flatMap { g -> g.objs("rows").map { it.str("head") } }

private fun edit(ctx: android.content.Context, go: () -> Unit) { if (UiMode.edit) go() else toast(ctx, "View only: switch Mode to Edit to change this") }

/** #1836 the status block every service table starts with (HomeModel.statusRows). */
@Composable
private fun ServiceStatusRows(rows: List<HomeModel.SRow>) { rows.forEach { DRow(it.key, it.value, up = it.up, idle = it.idle) } }

/** #2156 the Summary's service rows: [name] as the Summary names it, the page its row opens, its on/off. */
data class SumService(val name: String, val section: String, val page: String?, val tag: String)

val SUMMARY_SERVICES = listOf(
    SumService("Server", Decl.SECTION_CONFIGS, Decl.PAGE_SERVER_STATUS, "c3_sum_server"),
    SumService("Pages", Decl.SECTION_PAGES, Decl.PAGE_PAGES_STATUS, "c3_sum_pages"),
    SumService("API", Decl.SECTION_API, Decl.PAGE_API_STATUS, "c3_sum_api"),
    SumService("SSHD", Decl.SECTION_SSHD, Decl.PAGE_SSHD_STATUS, "c3_sum_sshd"),
    SumService("ADB Shell", Decl.SECTION_ADB_SHELL, Decl.PAGE_ADB_HOME, "c3_sum_adb"),
)

/**
 * #2156 Summary: ONE list of the services. Each row = the service name, a clear green / red status ("UP" only when the service is on AND its
 * real probe answered; every other state is red, grey only while the first read has not come back), the one-line state, and a big on/off
 * toggle. Tapping the row opens the service's own page (Status view: the table this Summary used to hold). Below the list: the Mode switch
 * and the three bulk actions, unchanged.
 */
@Composable
fun SummaryTable(h: HomeData) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var probed by remember { mutableStateOf("") }
    var started by remember { mutableStateOf("") }
    var kept by remember { mutableStateOf("") }
    val pw = h.pw
    val serverOn = pw?.optBoolean("server") == true
    val adbUp = h.adb?.takeIf { it.has("server_up") && !it.isNull("server_up") }?.optBoolean("server_up")
    val pages = HomeModel.pages(pw, h.served); val api = HomeModel.api(pw, h.health); val ssh = HomeModel.sshd(h.sshd, pw)
    val sum = HomeModel.summaryRows(pw, h.health, h.served, h.sshd, h.adb, h.live)
    val state = HomeModel.summary(pw, listOf(pages, api, ssh), HomeModel.adbFault(h.adb, h.live))
    val read = pw != null
    fun toggled(name: String): Boolean = when (name) {
        "Server" -> serverOn
        "Pages" -> HomeModel.svcOn(pw, "pages") == true
        "API" -> HomeModel.svcOn(pw, "api") == true
        "SSHD" -> HomeModel.svcOn(pw, "sshd") == true
        else -> adbUp == true
    }
    fun flip(name: String, to: Boolean) = edit(ctx) {
        when (name) {
            "Server" -> if (to) h.setPower("server", true) else h.askOff(false)
            "Pages" -> h.setMany(HomeModel.svcSet("pages", to))
            "API" -> h.setMany(HomeModel.svcSet("api", to))
            "SSHD" -> h.setMany(HomeModel.svcSet("sshd", to))
            else -> if (!h.live.owner) toast(ctx, "ADB Shell: this build links no ADB channel; open its page")
                else scope.launch { started = "ADB: " + withContext(Dispatchers.IO) { runCatching { if (to) AdbOwnerSide.startServer(ctx) else AdbOwnerSide.stopServer(ctx) }.getOrElse { "failed (${it.javaClass.simpleName})" } }; h.bump() }
        }
    }
    DenseCard("Summary", "c3_status_summary", badges = { when (state) {
            SummaryState.UNKNOWN -> Badge("?"); SummaryState.STOPPED -> Badge("STOPPED"); SummaryState.ALL_DISABLED -> Badge("ALL DISABLED")
            SummaryState.STARTING -> Badge("STARTING", Tone.Down); SummaryState.ALL_UP -> Badge("ALL UP", Tone.Up); SummaryState.ATTENTION -> Badge("ATTENTION", Tone.Bad)
        } },
        trailing = { DLink("Device ›", "c3_home_goto_device") { h.open(Decl.SECTION_CONFIGS, Decl.PAGE_DEVICE) } }) {
        SUMMARY_SERVICES.forEach { svc ->
            val r = sum.firstOrNull { it.name == svc.name }
            val up = if (!read || r == null) null else r.lights.on == true && r.lights.healthy == true && !r.lights.disabled
            ServiceRow(svc.name, up, if (r == null) "" else r.msg + (if (r.cause.isEmpty()) "" else " · ${r.cause}"), toggled(svc.name), svc.tag,
                onOpen = { h.open(svc.section, svc.page) }, idle = r?.idle.orEmpty(), onToggle = { flip(svc.name, it) })
        }
        if (state == SummaryState.ATTENTION) HomeModel.attentionWhy(sum).takeIf { it.isNotEmpty() }?.let { DNote("Why ATTENTION: $it") }
        if (started.isNotEmpty()) DNote(started)
        DNote("Green = on and its real probe answered. Tap a service for its table; the toggle turns it on or off.")
        DRow("Mode", if (UiMode.edit) "Edit (switches work)" else "View only (switches locked)")
        DActs {
            DAct((if (UiMode.edit) "● " else "○ ") + "Edit", "c3_mode_edit") { UiMode.edit = true }
            DAct((if (!UiMode.edit) "● " else "○ ") + "View only", "c3_mode_view") { UiMode.edit = false }
        }
        val anyOn = serverOn || adbUp == true
        DActMsg(if (anyOn) "Stop All" else "Start All", "c3_all_startstop", HomeModel.startStopMsg(pw, h.adb) + (if (started.isEmpty()) "" else " · $started")) {
            edit(ctx) {
                if (anyOn) h.askOff(true)
                else {
                    h.setPower("server", true)
                    if (h.live.owner) scope.launch { started = "ADB: " + withContext(Dispatchers.IO) { runCatching { AdbOwnerSide.startServer(ctx) }.getOrElse { "start failed (${it.javaClass.simpleName})" } }; h.bump() }
                }
            }
        }
        // #2118 Keep Alive All governs the servers' keep-alive. It turns the ADB keep-alive OFF with them, but never ON: turning it on
        // silently armed the Wireless debugging keeper, which re-armed it on every new Wi-Fi network (Android's trust dialog). The ADB
        // keep-alive is turned on only from its own switch (ADB table).
        val allKa = pw?.optBoolean("keep_alive") == true
        DActMsg(if (allKa) "Keep Alive All: turn OFF" else "Keep Alive All: turn ON", "c3_master_keep_alive", HomeModel.keepAliveMsg(pw, h.live) + (if (kept.isEmpty()) "" else " · $kept")) {
            edit(ctx) {
                h.setPower("keep_alive", !allKa)
                if (h.live.owner) {
                    if (allKa) { runCatching { AdbOwnerSide.setKeepAlive(ctx, false) }; kept = "ADB keep-alive OFF" }
                    else kept = "ADB keep-alive unchanged (its own switch)"
                }
                h.bump()
            }
        }
        DActMsg("Probe All", "c3_all_probe", if (probed.isEmpty()) HomeModel.probeMsg(h.served, h.health, h.sshd, h.adb, h.live) else probed) {
            h.bump()
            probed = "probed ${java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date())}: " + HomeModel.probeMsg(h.served, h.health, h.sshd, h.adb, h.live)
        }
    }
}

/** Pages: the Server switch (start/stop everything it serves), keep alive, the probe, the roots' chips, the served list, the ports and URLs. */
@Composable
fun PagesTable(h: HomeData) {
    val pw = h.pw
    val served = h.served
    val rows = served.objs("rows")
    val rs = h.roots?.optJSONArray("roots").objs()
    // #2272 an aggregate that falls short only because of closed apps is not a fault
    val closed = if (rs.any { !it.optBoolean("app_on") } && rs.filter { it.optBoolean("app_on") }.all { it.optBoolean("page_on") }) "APP CLOSED" else ""
    val on = pw?.optBoolean("server") == true
    val running = pw?.optBoolean("running") == true
    val state = if (pw == null) "-" else if (on && !HomeModel.svcFlag(pw, "pages")) "Server ON, Pages service OFF (stopped; API and sshd keep running)" else if (on) (if (running) "Server ON, serving" else "Server ON, starting") else "Server OFF: pages, sshd, DNS and sites stopped; this admin page stays up"
    DenseCard("Pages · ${rows.size} served", "c3_home_pages", badges = { val p = HomeModel.svcOn(pw, "pages") == true; Badge(if (p) "ON" else "OFF", if (p) Tone.Up else Tone.Down) }, trailing = { DLink("Pages ›", "c3_home_goto_pages") { h.open(Decl.SECTION_PAGES, Decl.PAGE_ALL) } }) {
        if (pw != null) {
            SwitchRow("Pages service", HomeModel.svcOn(pw, "pages") == true, "OFF stops only the served pages (the drive's files, the diagnostics page, the sites); the API, sshd and the Server keep running. ON starts the Server too when it is down", "c3_pages_enabled") { to -> h.setMany(HomeModel.svcSet("pages", to)) }
            SwitchRow("Keep alive", pw.optBoolean("keep_alive"), "ON keeps the server up with a notification and starts it at boot; OFF stops it when the app closes", "c3_power_keep_alive") { h.setPower("keep_alive", it) }
        }
        DActs { DAct("Probe", "c3_pages_probe") { h.bump() } }
        ServiceStatusRows(HomeModel.statusRows(if (pw == null) null else HomeModel.svcFlag(pw, "pages"), if (pw == null) null else on, HomeModel.pages(pw, served),
            rows.joinToString(", ") { ":" + it.str("port") }, "${rows.count { it.optBoolean("serving") }} of ${rows.size} serving (connect probe per port)"))
        DRow("Depends on", "Server ON (switch above) · the served roots' apps · storage access (Configs > Perms)", tag = "c3_pages_depends") { h.open(Decl.SECTION_CONFIGS, Decl.PAGE_PERMS) }
        DRow("State", state, up = on && running)
        DRow("Keep alive", if (pw == null) "-" else "${if (pw.optBoolean("keep_alive")) "ON" else "OFF"} · ${pw.str("sites")} active sites")
        DRow("Ports", pw?.optJSONArray("ports").objs().joinToString(", ") { "${it.str("proto")} ${it.str("port")}" }.ifEmpty { "none" })
        DRow("Active sites", pw.str("sites"))
        DRow("Page status", "${rs.count { it.optBoolean("page_on") }} of ${rs.size} roots: app on AND page served", up = rs.isNotEmpty() && rs.all { it.optBoolean("page_on") }, idle = closed)
        DRow("App status", "${rs.count { it.optBoolean("app_on") }} of ${rs.size} apps answering", up = rs.isNotEmpty() && rs.all { it.optBoolean("app_on") }, idle = closed)
        DRow("Serving status", "${rs.count { it.optBoolean("serving") }} of ${rs.count { it.has("serving") && !it.isNull("serving") }} ports accepting a connection")
        rs.forEach { r -> DRow(r.str("label"), (if (r.optBoolean("page_on")) "page served" else r.str("status")) + " · app " + (if (r.optBoolean("app_on")) "on" else "off") + " · " + (if (r.has("port") && !r.isNull("port")) ":" + r.str("port") else "no port"), up = r.optBoolean("page_on"), idle = if (r.optBoolean("app_on")) "" else "APP CLOSED") }
        DRow("Served list", "${rows.size} declared pages", tag = "c3_status_goto_pages") { h.open(Decl.SECTION_PAGES, Decl.PAGE_ALL) }
        val w = listOf<Int?>(null, 46, 74, 70)
        DCols(listOf("name", "port", "role", "state"), w, head = true)
        rows.forEach { r ->
            val up = r.optBoolean("serving")
            DCols(listOf(r.str("name") + if (r.has("app")) " · app ${r.str("app")}" else "", ":${r.str("port")}", r.str("role"), if (up) "serving" else if (r.optBoolean("paused")) "stopped" else "not serving"), w, up = up, idle = r.optString("idle"))
        }
        DRow("Undeclared ports", (served?.optJSONObject("undeclared")?.optJSONArray("items")?.length() ?: 0).toString())
        DNote("PAGES")
        rows.forEach { r -> DRow(r.str("name"), "http://127.0.0.1:${r.str("port")}/ · ${r.str("role")}", up = r.optBoolean("serving"), mono = true, idle = r.optString("idle")) }
        h.sv.objs("endpoints").forEach { e ->
            val up = if (e.has("up") && !e.isNull("up")) e.optBoolean("up") else null
            DRow(e.str("name"), "127.0.0.1:${e.str("port")} · ${e.str("role")}${when (up) { true -> " · answering now"; false -> " · not answering"; null -> "" }}", up = up == true, mono = true, idle = if (e.optString("role") == "external") "APP CLOSED" else "")
        }
    }
}

/** API: start/stop (the Server), keep alive, the health probe, version, uptime, the MCP catalogue, the mesh, DNS and the topology. */
@Composable
fun ApiTable(h: HomeData) {
    val ctx = LocalContext.current
    val pw = h.pw
    val health = h.health
    val ok = health?.optBoolean("ok") == true
    val apiOn = HomeModel.svcOn(pw, "api") == true
    DenseCard("API", "c3_status_api", badges = { Badge(if (health == null) "NO ANSWER" else if (ok) "HEALTH OK" else "NOT OK", if (ok) Tone.Up else Tone.Down) }, trailing = { DLink("API ›", "c3_status_goto_api") { h.open(Decl.SECTION_API, Decl.PAGE_TOPOLOGY) } }) {
        DActs {
            DAct(if (apiOn) "Stop" else "Start", "c3_api_toggle") { edit(ctx) { h.setMany(HomeModel.svcSet("api", !apiOn)) } }
            DAct("Probe health", "c3_api_probe") { h.bump() }
            DAct((if (pw?.optBoolean("keep_alive") == true) "Keep alive: turn OFF" else "Keep alive: turn ON"), "c3_api_keep_alive") { edit(ctx) { h.setPower("keep_alive", pw?.optBoolean("keep_alive") != true) } }
        }
        ServiceStatusRows(HomeModel.statusRows(if (pw == null) null else HomeModel.svcFlag(pw, "api"), if (pw == null) null else pw.optBoolean("server"), HomeModel.api(pw, health),
            HomeModel.portsOf(pw, "diagnostics", "mesh", "dns"), if (health == null) "no answer from :8003" else if (ok) "health ok" else "health not ok"))
        DRow("Depends on", "Server ON (the API stops with it) · the loopback port :8003")
        DRow("Health", if (health != null) (if (ok) "ok" else "not ok") else "not answering (Server OFF stops :8003)", up = ok)
        DRow("Version", if (h.sv != null) "${h.sv.str("app")} ${h.sv.str("version_name")}" else "-")
        DRow("Uptime", if (health != null && health.has("uptime_s")) "${fmtUp(health.longOrNull("uptime_s"))} (pid ${health.str("pid")})" else "-")
        DRow("MCP tools", mcpTools(h.mcp).size.toString() + " listed (generated catalogue)")
        DNote("MCP")
        DRow("Endpoint", Api.base() + "/__app__/api/sub/api-mcp", mono = true)
        h.mcp.objs("groups").forEach { g -> DRow(g.str("title"), g.objs("rows").joinToString(", ") { it.str("head") }.ifEmpty { "-" }) }
        h.mesh.objs("groups").firstOrNull()?.objs("rows")?.forEach { DRow("Mesh", it.str("head"), mono = true) }
        val dns = h.sv?.optJSONObject("dns")
        if (dns != null) DRow("DNS", "udp ${dns.str("host")}:${dns.str("port")} · ${dns.str("answer")}", mono = true)
        DRow("Topology", "Open the API topology (MCP → API → IPC)", tag = "c3_home_goto_api") { h.open(Decl.SECTION_API, Decl.PAGE_TOPOLOGY) }
    }
}

/** SSHD: each door with its verdict and Start / Stop / Restart / Re-check, the SSH door switch and follow, keep alive, addresses. */
@Composable
fun SshdTable(h: HomeData) {
    val ctx = LocalContext.current
    val actions = rememberActions(h.bump)
    val d = h.sshd
    val pw = h.pw
    val ssh = pw?.optJSONObject("ssh_door")
    DenseCard("SSHD", "c3_home_sshd", badges = { Badge("keep alive ${if (d?.optBoolean("keep_alive") == true) "ON" else "OFF"}") }, trailing = { DLink("SSHd ›", "c3_home_goto_sshd") { h.open(Decl.SECTION_SSHD, null) } }) {
        if (pw != null) {
            SwitchRow("SSHD service", HomeModel.svcOn(pw, "sshd") == true, "OFF closes only the hosted sshd; Pages, the API and the Server keep running. ON starts the Server too when it is down", "c3_sshd_enabled") { to -> h.setMany(HomeModel.svcSet("sshd", to)) }
            SwitchRow("Keep alive", pw.optBoolean("keep_alive"), "ON keeps the server up with a notification and starts it at boot; the doors follow it until set below", "c3_sshd_keep_alive") { h.setPower("keep_alive", it) }
            SwitchRow("SSH door :${ssh.str("port")}", ssh?.optBoolean("wanted") == true, "ON asks Cloud Terminal Nix-on-Droid to start its sshd; follows Keep alive until set here. It is stopped again only if this app started it", "c3_power_ssh_door") { h.setPower("ssh_door", it) }
            val follows = ssh == null || !ssh.has("explicit") || ssh.isNull("explicit")
            DRow("SSH door", "tcp ${ssh.str("port")} ${ssh.str("state")} · ${if (follows) "follows Keep alive" else "own switch"} · via ${ssh.str("via")}")
            if (!follows) DActs { DAct("Follow Keep alive", "c3_power_ssh_follow") { h.setPower("ssh_door", null) } }
        }
        val doorsAll = d.objs("doors")
        ServiceStatusRows(HomeModel.statusRows(if (pw == null) null else HomeModel.svcFlag(pw, "sshd"), if (pw == null) null else pw.optBoolean("server"), HomeModel.sshd(d, pw),
            doorsAll.filter { it.has("port") && !it.isNull("port") }.joinToString(", ") { "tcp " + it.str("port") }, "${doorsAll.count { sshState(it) == SshState.GREEN }} of ${doorsAll.size} doors up (bind state)"))
        DRow("Depends on", "Server ON · Keep alive (the doors follow it) · Cloud Terminal Nix-on-Droid sshd for its door")
        d.objs("doors").forEach { x ->
            val id = x.optString("id")
            val idle = if (sshOff(x)) "SWITCHED OFF" else ""
            val own = x.optJSONObject("control")?.let { it.has("explicit") && !it.isNull("explicit") } == true
            DRow(x.str("title"), "${if (x.has("port") && !x.isNull("port")) "tcp ${x.str("port")}" else "no port"} · ${x.str("state")} · ${sshWord(x)} · mesh ${sshMesh(x)} · ${if (own) "own switch" else "follows keep alive"}", up = sshState(x) == SshState.GREEN, idle = idle)
            val c = x.optJSONObject("control") ?: JSONObject()
            fun op(o: String) = edit(ctx) { if (!c.optBoolean("available")) toast(ctx, c.optString("note")) else actions.post(Api.SSHD, JSONObject().put("door", id).put("op", o)) { "Asked" } }
            DActs {
                DAct("Start", "c3_home_door_start_$id") { op("start") }
                DAct("Stop", "c3_home_door_stop_$id") { op("stop") }
                DAct("Restart", "c3_home_door_restart_$id") { op("restart") }
                DAct("Re-check", "c3_home_door_recheck_$id") { h.bump() }
            }
            DRow("ssh command", sshCommand(x), mono = true, tag = "c3_home_door_ssh_$id")
        }
        DNote("SSHD")
        d.objs("doors").forEach { x -> DRow(x.str("title"), if (x.has("port") && !x.isNull("port")) "tcp 127.0.0.1:${x.str("port")} · ${x.str("state")}" else "no port", up = sshState(x) == SshState.GREEN, mono = true, idle = if (sshOff(x)) "SWITCHED OFF" else "") }
        DNote("DEVICE")
        val network = h.about.objs().flatMap { it.objs("sections") }.filter { it.optString("title") == "Network" }.flatMap { it.optJSONArray("rows").pairs() }
        if (network.isEmpty()) DRow("IPs", "-")
        network.forEach { (k, v) -> DRow(k, v, mono = true) }
    }
}

/** ADB Shell: the owner's status table (lib reads) with its keep-alive switch, Start / Stop server, Probe, the loopback server and endpoint. */
@Composable
fun AdbTable(h: HomeData, tick: Int) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var said by remember { mutableStateOf("") }
    val adb = h.adb
    val port = adb?.takeIf { it.has("server_port") && !it.isNull("server_port") }?.str("server_port")
    val up = adb?.takeIf { it.has("server_up") && !it.isNull("server_up") }?.optBoolean("server_up")
    // #2272 while ADB is off by design none of this table's lights is a fault; every row and probe stays
    androidx.compose.runtime.CompositionLocalProvider(LocalIdle provides HomeModel.adb(adb, h.live).idle) { AdbOwnerSide.HomeStatus(tick, h.open) {
        if (h.live.owner) {
            // #2118 the toggle shows its position; greyed with the reason while Server (its parent) is off; caption = keeper running + last re-arm.
            SwitchRow("Keep wireless debugging alive", h.live.switchOn ?: (h.live.keepAlive == true), "ON lets the app bring the ADB server up by itself (app start, boot, a command that finds it down) and keeps Wireless debugging on; OFF never starts it, never turns Wireless debugging on and never asks for pairing by itself. Tapping Start still may. " +
                HomeModel.adbKeepAliveNote(h.live) { java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US).format(java.util.Date(it)) },
                "c3_adb_keep_alive", disabledWhy = if (h.live.parentOn == false) "Server is off" else "") { to ->
                runCatching { AdbOwnerSide.setKeepAlive(ctx, to) }; h.bump()
            }
            DActs {
                DAct(if (up == true) "Stop server" else "Start server", "c3_adb_toggle") {
                    edit(ctx) { scope.launch { said = withContext(Dispatchers.IO) { runCatching { if (up == true) AdbOwnerSide.stopServer(ctx) else AdbOwnerSide.startServer(ctx) }.getOrElse { "failed (${it.javaClass.simpleName})" } }; h.bump() } }
                }
                DAct("Probe", "c3_adb_probe") { h.bump() }
            }
            if (said.isNotEmpty()) DNote(said)
        }
        ServiceStatusRows(HomeModel.statusRows(null, up, HomeModel.adb(adb, h.live), if (port == null) "" else "tcp $port", h.live.roundTrip?.let { if (it) "echo round trip ok" else "no echo" } ?: when (up) { true -> "port answers"; false -> "no answer"; null -> "not probed" }))
        DRow("Depends on", "Wireless debugging ON · paired once · the embedded adb session that launches the server (rows above, each opens its page)")
        DNote("ADB SHELL")
        DRow("Loopback server", if (port == null) "not declared" else "127.0.0.1:$port · " + if (up == true) "answering now" else "not answering", up = up == true, mono = true)
        DRow("Opens", adb?.let { "${it.str("package")} · ${it.str("extra")}=${it.str("value")}" } ?: "-", mono = true)
        DRow("Server", if (port == null) "-" else "127.0.0.1:$port", up = up == true, mono = true)
    } }
}

/** #1836 Server: the process itself (the master switch of the services above): start / stop / restart, pid, uptime, the ports it has bound, keep-alive. */
@Composable
fun ServerTable(h: HomeData) {
    val ctx = LocalContext.current
    val pw = h.pw
    val on = pw?.optBoolean("server") == true
    val running = pw?.optBoolean("running") == true
    val l = HomeModel.server(pw)
    DenseCard("Server", "c3_home_server", badges = { Badge(if (pw == null) "?" else if (!on) "OFF" else if (running) "RUNNING" else "STARTING", if (on && running) Tone.Up else Tone.Down) },
        trailing = { DLink("Server ›", "c3_home_goto_server") { h.open(Decl.SECTION_CONFIGS, Decl.PAGE_SERVER) } }) {
        if (pw != null) {
            SwitchRow("Server", on, "OFF stops the served pages, DNS, the mesh listener, sshd and every site; this admin page stays up so you can switch it back ON", "c3_power_server") { to -> if (!to) h.askOff(false) else h.setPower("server", true) }
            SwitchRow("Keep alive", pw.optBoolean("keep_alive"), "ON keeps the server up with a notification and starts it at boot; OFF stops it when the app closes", "c3_server_keep_alive") { h.setPower("keep_alive", it) }
        }
        DActs {
            DAct("Start", "c3_server_start") { edit(ctx) { h.setPower("server", true) } }
            DAct("Stop", "c3_server_stop") { edit(ctx) { h.askOff(false) } }
            DAct("Restart", "c3_server_restart") { edit(ctx) { if (on) h.setMany(JSONObject().put("restart", true)) else h.setPower("server", true) } }
            DAct("Probe", "c3_server_probe") { h.bump() }
        }
        DRow("Depends on", "Nothing: it is the master of Pages, API and SSHD; Keep alive keeps it up in the background")
        DRow("Service status", if (pw == null) "unknown (status not read)" else if (!on) "OFF (the admin page :8002 stays up)" else if (running) "ON, running" else "ON, starting", up = l.on)
        DRow("PID", if (pw != null && pw.has("pid")) pw.str("pid") else "-")
        DRow("Uptime", if (pw != null && pw.has("uptime_s")) fmtUp(pw.longOrNull("uptime_s")) else "-")
        DRow("Ports bound", HomeModel.portsOf(pw, "admin", "diagnostics", "dns", "mesh", "site", "ssh").ifEmpty { "none" }, up = l.healthy)
        DRow("Keep-alive", HomeModel.onOff(l.keepAlive).uppercase(), up = l.keepAlive)
        DRow("Services enabled", HomeModel.servicesMsg(pw))
        DRow("Active sites", pw.str("sites"))
    }
}

/** #1845 VPN: the full mesh status of the phone, read live from the engine (VpnReader: INetBackend), one block per mesh after the tunnel's own. */
@Composable
fun VpnTable(h: HomeData, vpn: VpnReading?) {
    val (badge, up) = VpnModel.verdict(vpn)
    DenseCard("VPN", "c3_home_vpn", badges = { Badge(badge, if (up == true) Tone.Up else Tone.Down) }) {
        DActs { DAct("Probe", "c3_vpn_probe") { h.bump() } }
        DNote("read live from the VPN engine (INetBackend), the same source as Cloud SuperApp > VPN > Status; probes run from this phone through the tunnel")
        VpnModel.tunnelRows(vpn).forEach { DRow(it.key, it.value, up = it.up, idle = it.idle) }
        vpn?.meshes.orEmpty().forEach { m ->
            DNote(m.decl.label.uppercase() + " · " + m.decl.cidr)
            VpnModel.meshRows(m).forEach { DRow(it.key, it.value, up = it.up) }
        }
    }
}
