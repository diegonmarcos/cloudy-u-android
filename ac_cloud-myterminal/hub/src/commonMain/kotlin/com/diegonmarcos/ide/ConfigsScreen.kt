package com.diegonmarcos.ide

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.fleet.platform.fleetColor
import com.diegonmarcos.fleet.platform.fleetResources
import com.diegonmarcos.fleet.platform.fleetString
import com.diegonmarcos.superapp.uikit.LocalKitPalette

/** What the Configs page shows: the APK reads it from the phone, the web page from the browser's stores. */
class ConfigsState(
    val autoUpdate: String,
    val autoUpdateHours: Long,
    val autoUpdateTag: String,
    val updateRef: String,
    val statusSub: String,
    val statusColor: Color?,
    /** True once a probe said there is something to fall back from: the generated sshd steps show. */
    val showSetupSteps: Boolean,
    /** Every declared terminal, in declared order. */
    val targets: List<TerminalTarget>,
    val backend: TerminalTarget,
    val effective: TerminalTarget,
    val wakeWanted: Boolean,
    val wakeSub: String? = null,
    val engineTokenSub: String,
    val engineUpdateSub: String,
    val sshKeySub: String,
    val generalLabel: String,
    val generalSub: String,
    val aboutLabel: String,
    val aboutSub: String,
    val diagnosticsSub: String,
)

/** What a tap on the page does; the device halves live in the host. */
class ConfigsActions(
    val checkUpdates: () -> Unit,
    val selectBackend: (String) -> Unit,
    val editConnection: () -> Unit,
    val toggleWakeLock: (Boolean) -> Unit,
    val engineToken: () -> Unit,
    val engineUpdate: () -> Unit,
    val copySshKey: () -> Unit,
    val general: () -> Unit,
    val about: () -> Unit,
    val diagnostics: () -> Unit,
)

/**
 * Configs — Update + About, equal to Cloud-SuperApp. "Check for updates" runs
 * the same WorkManager flow as the periodic auto-updater and shows the fullscreen
 * UpdateOverlay (UpdateProgress-driven). "About" opens AboutActivity — the FULL
 * SuperApp About architecture (12 sections, long-press-copy, Copy All Infos).
 * Visual language from Ui (dark surface, purple accent, rounded ripple cards).
 *
 * The one page of both targets: ConfigsActivity draws it on the phone, AppRoot in the browser.
 */
@Composable
fun ConfigsScreen(s: ConfigsState, on: ConfigsActions) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(start = 20.dp, top = 12.dp, end = 20.dp, bottom = 24.dp),
    ) {
        Ui.Header(
            fleetString("configs_title"),
            fill(fleetString("cfg_autoupdate"), s.autoUpdate, s.autoUpdateHours, s.autoUpdateTag),
        )

        // ── Update ────────────────────────────────────────────────────
        Ui.AppCard("⟳", fleetString("cfg_check_updates"), s.updateRef, onTap = on.checkUpdates)

        // ── Terminal status ───────────────────────────────────────────
        Ui.Header(fleetString("cfg_terminal_status_title"), s.statusSub, s.statusColor)
        if (s.showSetupSteps) {
            Ui.Header(fleetString("cfg_terminal_setup_title"), fill(fleetString("cfg_terminal_setup_steps"), terminalSetupBlocks(s.targets)))
        }

        // ── Terminal backend switcher ─────────────────────────────────
        val backendTarget = s.backend
        Ui.AppCard(
            "⌨",
            fleetString("cfg_terminal_backend"),
            fill(fleetString("cfg_terminal_backend_sub"), backendTarget.label, backendTarget.host, backendTarget.port),
        ) {
            // Advance to the NEXT declared backend, wrapping. Cycling the
            // declared list is what keeps the choice DATA: this used to be an
            // if/else over the two IdePrefs constants, so a third entry in
            // terminal-targets.json would have been switcher-unreachable.
            val keys = s.targets.map { it.key }
            if (keys.size > 1) {
                val at = keys.indexOf(backendTarget.key)
                on.selectBackend(keys[(at + 1) % keys.size])
            }
        }

        // ── Terminal connection overrides ─────────────────────────────
        Ui.AppCard("⚙", fleetString("cfg_terminal_conn"), fill(fleetString("cfg_terminal_conn_sub"), s.effective.label), onTap = on.editConnection)

        // ── #787 wake lock while a shell is open (ON by default) ──────
        Ui.AppCard(
            "⏻",
            fleetString("cfg_wake_lock"),
            s.wakeSub ?: fleetString(if (s.wakeWanted) "cfg_wake_lock_on" else "cfg_wake_lock_off"),
        ) { on.toggleWakeLock(s.wakeWanted) }

        // ── #2363 Terminal engine: token delivery, and the engine's own update path ──
        Ui.AppCard("⚿", "Terminal engine token", s.engineTokenSub, onTap = on.engineToken)
        Ui.AppCard("⤓", "Update terminal engine", s.engineUpdateSub, onTap = on.engineUpdate)

        // ── Terminal SSH key — copy to authorized_keys ────────────────
        Ui.AppCard("🔑", fleetString("cfg_terminal_ssh_key"), s.sshKeySub, onTap = on.copySshKey)

        // ── #1352 Configs ▸ General and ▸ About: the fleet's shared pages (libs:ui-nav-bars) ──
        Ui.AppCard("⚙", s.generalLabel, s.generalSub, onTap = on.general)
        Ui.AppCard("ℹ", s.aboutLabel, s.aboutSub, onTap = on.about)

        // ── Diagnostics: the hub's runtime facts, copyable, and the log push (DiagnosticsPush) ──
        Ui.AppCard("⚕", "Diagnostics", s.diagnosticsSub, onTap = on.diagnostics)
    }
}

/**
 * One sshd-setup block per DECLARED backend, built from
 * data/terminal-targets.json so the ports, users and install command in the
 * instructions are the same values the app dials. Nothing here names a
 * backend; a new entry in the JSON gets a block for free.
 */
@Composable
private fun terminalSetupBlocks(targets: List<TerminalTarget>): String {
    val block = fleetString("cfg_terminal_setup_env_block")
    return targets.joinToString("\n") { t ->
        fill(block, t.label.uppercase(), t.user, t.host, t.port, t.sshdInstall)
    }
}

/** The %1$s / %2$d placeholders of a res/values string, filled in the browser and on the phone alike. */
private fun fill(pattern: String, vararg args: Any): String =
    Regex("""%(\d)\$[sd]""").replace(pattern) { args[it.groupValues[1].toInt() - 1].toString() }.replace("%%", "%")

/**
 * Host / port / user override for one backend, with a live connection test.
 * [test] reports null for a connection that worked, else why it did not.
 */
@Composable
fun ConnDialog(
    effective: TerminalTarget,
    test: (TerminalTarget, (String?) -> Unit) -> Unit,
    save: (host: String, port: Int, user: String) -> Unit,
    invalid: () -> Unit,
    onClose: () -> Unit,
) {
    val p = LocalKitPalette.current
    var host by remember { mutableStateOf(effective.host) }
    var port by remember { mutableStateOf(effective.port.toString()) }
    var user by remember { mutableStateOf(effective.user) }
    var status by remember { mutableStateOf("") }
    var statusTone by remember { mutableStateOf<Color?>(null) }
    val ok = fleetColor("ide_ok")
    val bad = fleetColor("ide_bad")
    val res = fleetResources()

    AlertDialog(
        onDismissRequest = onClose,
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // Hint line
                Text("Connecting to ${effective.label} — SSH", color = p.textSecondary, fontSize = 13.sp)
                OutlinedTextField(
                    value = host, onValueChange = { host = it }, singleLine = true,
                    label = { Text(fleetString("term_conn_host")) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = port, onValueChange = { port = it }, singleLine = true,
                    label = { Text(fleetString("term_conn_port")) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = user, onValueChange = { user = it }, singleLine = true,
                    label = { Text(fleetString("term_conn_user")) },
                    modifier = Modifier.fillMaxWidth(),
                )
                // Test button + status label
                Button(
                    onClick = {
                        val h = host.trim(); val u = user.trim()
                        val pt = port.trim().toIntOrNull() ?: -1
                        if (h.isBlank() || pt <= 0 || u.isBlank()) {
                            statusTone = bad
                            status = "Fill in valid host, port and user first"
                        } else {
                            statusTone = null
                            status = res.string("term_conn_testing").orEmpty()
                            test(effective.copy(host = h, port = pt, user = u)) { err ->
                                statusTone = if (err == null) ok else bad
                                status = if (err == null) res.string("term_conn_ok").orEmpty() else "✗ $err"
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(fleetString("term_conn_test")) }
                Text(status, color = statusTone ?: p.textSecondary, fontSize = 13.sp)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val h = host.trim(); val u = user.trim()
                val pt = port.trim().toIntOrNull()
                if (h.isBlank() || pt == null || pt <= 0 || u.isBlank()) invalid() else save(h, pt, u)
            }) { Text(fleetString("term_conn_save")) }
        },
        dismissButton = { TextButton(onClick = onClose) { Text(fleetString("term_conn_cancel")) } },
    )
}
