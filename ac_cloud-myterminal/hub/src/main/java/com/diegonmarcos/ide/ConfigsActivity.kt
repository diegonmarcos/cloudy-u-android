package com.diegonmarcos.ide

import com.diegonmarcos.superapp.fleetconfigs.FleetConfigsEntries
import com.diegonmarcos.superapp.fleetconfigs.FleetConfigsPage
import com.diegonmarcos.superapp.fleetconfigs.fleetConfigsEntryLabel
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import com.diegonmarcos.ide.update.UpdateProgress
import com.diegonmarcos.ide.update.Updater

/**
 * #2484 the old Configs screen's address: Configs is Settings > Apps Configs inside [MainActivity], so this only lands there.
 */
class ConfigsActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        startActivity(
            android.content.Intent(this, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_SECTION, HUB_CONFIGS)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP),
        )
        finish()
    }
}

/**
 * Configs on the phone: the page is [ConfigsScreen] (src/commonMain, shared with the web build);
 * this Activity half reads the device's state for it and performs its taps.
 */
abstract class ConfigsHostActivity : AppCompatActivity() {

    private var overlayShown = false

    /** The terminal-status line under its header, and the colour it earned once probed. */
    private var statusSub by mutableStateOf("")
    private var statusColor by mutableStateOf<Color?>(null)

    /** The fallback sshd instructions: off until a probe says there is something to fall back from. */
    private var setupSteps by mutableStateOf(false)

    /** #2363 engine token + engine state: fingerprint and sentences only. */
    private var engineSub by mutableStateOf("")

    /** The backend whose connection override is being edited (null = dialog closed). */
    private var editingConn by mutableStateOf<String?>(null)

    /** Bumped after a choice is saved: the page reads the stored values again (the terminal keeps its session). */
    private var revision by mutableIntStateOf(0)

    private fun refresh() {
        revision++
    }

    private fun loadConfigs() {
        // ── Terminal status, probed on open ───────────────────────────────
        // Zero setup is the normal case: the selected terminal is probed through its
        // session service (TerminalSessions.probe), and turns green on its own. The
        // manual sshd steps below are added ONLY when that probe failed, under the
        // precise reason (TerminalRoute.explain) — never as the first thing a new phone
        // shows.
        val currentBackend = TerminalSessions.activeBackend(this)
        val probeTarget = TerminalTargets.effectiveTarget(this, currentBackend)
        statusSub = getString(R.string.cfg_terminal_status_checking, probeTarget.label)
        statusColor = null
        setupSteps = false
        Thread {
            val p = TerminalSessions.probe(this, SshBackend(this), probeTarget)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                statusSub = when {
                    p.native -> getString(R.string.cfg_terminal_status_native, probeTarget.label)
                    p.usable -> getString(R.string.cfg_terminal_status_ssh, probeTarget.label)
                    else -> getString(R.string.cfg_terminal_status_failed, p.message)
                }
                statusColor = Color(getColor(if (p.usable) R.color.ide_ok else R.color.ide_bad))
                // The fallback instructions, GENERATED from data/terminal-targets.json
                // (ConfigsScreen) — and only when there is something to fall back from.
                if (!p.native) setupSteps = true
            }
        }.also { it.isDaemon = true }.start()

        engineSub = EngineDelivery.state
        engine { EngineDelivery.deliver(it) + "\n" + EngineDelivery.check(it) }
    }

    @Composable
    protected fun ConfigsPage() {
        LaunchedEffect(revision) { loadConfigs() }
        val currentBackend = revision.let { TerminalSessions.activeBackend(this) }
        ConfigsScreen(
            ConfigsState(
                autoUpdate = if (BuildConfig.AUTO_UPDATE_ENABLED) "on" else "off",
                autoUpdateHours = BuildConfig.AUTO_UPDATE_INTERVAL_HOURS,
                autoUpdateTag = BuildConfig.AUTO_UPDATE_TAG,
                updateRef = "${BuildConfig.GHCR_NAMESPACE}/${BuildConfig.GHCR_IMAGE}:${BuildConfig.AUTO_UPDATE_TAG}",
                statusSub = statusSub,
                statusColor = statusColor,
                showSetupSteps = setupSteps,
                targets = TerminalTargets.all(),
                backend = TerminalTargets.forBackend(currentBackend),
                effective = TerminalTargets.effectiveTarget(this, currentBackend),
                wakeWanted = IdePrefs.wakeLockWanted(this),
                engineTokenSub = engineSub,
                engineUpdateSub = "Termux: termux/install.sh, then restart it with the token",
                sshKeySub = getString(R.string.cfg_terminal_ssh_key_sub),
                generalLabel = fleetConfigsEntryLabel(FleetConfigsPage.General),
                generalSub = "Perms, update, battery, storage, notifications, language",
                aboutLabel = fleetConfigsEntryLabel(FleetConfigsPage.About),
                aboutSub = "v${BuildConfig.VERSION_NAME} · ${BuildConfig.GIT_SHORT_SHA}",
                diagnosticsSub = "Runtime facts, logs and the diagnostics push",
            ),
            ConfigsActions(
                checkUpdates = { startUpdateCheck() },
                selectBackend = { IdePrefs.setTerminalBackend(applicationContext, it); refresh() },
                editConnection = { editingConn = currentBackend },
                toggleWakeLock = { toggleWakeLock(it) },
                engineToken = { engine { EngineDelivery.deliver(it) + "\n" + EngineDelivery.check(it) } },
                engineUpdate = { engine { EngineDelivery.update(it) } },
                copySshKey = { copySshKey() },
                general = { FleetConfigsEntries.open(this, FleetConfigsPage.General) },
                about = { FleetConfigsEntries.open(this, FleetConfigsPage.About) },
                diagnostics = { startActivity(android.content.Intent(this, AboutActivity::class.java)) },
            ),
        )
        editingConn?.let { Conn(it) { editingConn = null } }
    }

    private fun engine(work: (Context) -> String) {
        engineSub = "working…"
        Thread {
            val line = work(applicationContext)
            runOnUiThread { if (!isFinishing && !isDestroyed) engineSub = line }
        }.also { it.isDaemon = true }.start()
    }

    /** #787 flip the wake-lock choice and re-sync the lock. */
    private fun toggleWakeLock(wakeWanted: Boolean) {
        IdePrefs.setWakeLockWanted(this, !wakeWanted)
        TerminalWakeLock.sync(this)
        refresh()
    }

    private fun copySshKey() {
        val pubKey = SshBackend(this).publicKeyOpenSsh()
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("cloud-myterminal-terminal pubkey", pubKey))
        Toast.makeText(this, getString(R.string.cfg_terminal_ssh_key_copied), Toast.LENGTH_LONG).show()
    }

    private fun startUpdateCheck() {
        if (!overlayShown) {
            overlayShown = true
            UpdateProgress.update(UpdateProgress.State.CheckingManifest)
            UpdateOverlay.newInstance().show(supportFragmentManager, UpdateOverlay.TAG)
        }
        Updater.checkNow(this)
    }

    override fun onResume() {
        super.onResume()
        // Reset the gate when the overlay is gone so a second tap re-opens it.
        if (supportFragmentManager.findFragmentByTag(UpdateOverlay.TAG) == null) overlayShown = false
    }

    /** Host / port / user override for [backend], with a live connection test. */
    @Composable
    private fun Conn(backend: String, onClose: () -> Unit) {
        val effective = remember(backend) { TerminalTargets.effectiveTarget(this, backend) }
        val ssh = remember { SshBackend(this) }
        ConnDialog(
            effective,
            test = { probe, done ->
                Thread {
                    val err = ssh.testConnection(probe)
                    runOnUiThread { done(err) }
                }.also { it.isDaemon = true }.start()
            },
            save = { h, pt, u ->
                IdePrefs.setTerminalConn(this, backend, h, pt, u)
                Toast.makeText(this, getString(R.string.term_conn_saved), Toast.LENGTH_SHORT).show()
                onClose()
                refresh()
            },
            invalid = { Toast.makeText(this, "Invalid host, port or user — not saved", Toast.LENGTH_LONG).show() },
            onClose = onClose,
        )
    }
}
