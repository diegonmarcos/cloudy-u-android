package com.diegonmarcos.superapp.apps

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import android.widget.Toast
import com.diegonmarcos.superapp.core.StoreNotifyGate
import com.diegonmarcos.superapp.devtools.FleetIpc
import com.diegonmarcos.superapp.extinstall.ComposeAsk
import com.diegonmarcos.superapp.updater.EmulatorHold
import com.diegonmarcos.superapp.updater.VersionPreflight
import kotlin.concurrent.thread

/**
 * #2309 The SuperApp's version preflight: installed against published per constellation app, with one tap to Cloud Store (the one
 * installer of the fleet, #1675; the SuperApp installs nothing itself). #2430 On launch it is silent: at most once per [EVERY_MS]
 * in one process it checks and, when something is stale, asks Cloud Store to run its own gated update pass. No dialog, no toast,
 * no worker, no notification. Only [show] (the manual check) draws.
 */
object VersionsDialog {
    private const val TAG = "Versions"
    private const val EVERY_MS = 6L * 60 * 60 * 1000
    @Volatile internal var checkedAt = 0L

    // seams: the tests drive the network, the IPC, the emulator hold and the thread
    internal var held: () -> Boolean = { EmulatorHold.held() || Build.FINGERPRINT == "robolectric" }
    internal var check: (Context) -> List<VersionPreflight.Row> = VersionPreflight::check
    internal var kick: (Context) -> Unit = { FleetIpc.call(it, StoreNotifyGate.STORE_PKG, "store/kick") }
    internal var spawn: (() -> Unit) -> Unit = { block -> thread(name = "version-preflight") { block() } }

    fun onLaunch(activity: Activity) {
        if (held()) return
        if (System.currentTimeMillis() - checkedAt < EVERY_MS) return
        run(activity, report = false)
    }

    fun show(activity: Activity) {
        Toast.makeText(activity, "Checking published versions…", Toast.LENGTH_SHORT).show()
        run(activity, report = true)
    }

    private fun run(activity: Activity, report: Boolean) {
        val app = activity.applicationContext
        spawn {
            val result = runCatching { check(app) }
            val rows = result.getOrNull()
            val stale = rows?.count { it.verdict == VersionPreflight.Verdict.STALE } ?: 0
            // only a completed check counts against the throttle: an offline launch asks again next time
            if (rows != null) checkedAt = System.currentTimeMillis()
            if (stale > 0 && CloudStoreHandoff.ownsInstalls(app)) {
                runCatching { kick(app) }
                    .onFailure { Log.w(TAG, "Cloud Store not asked: ${it.message}") }
            }
            if (!report) return@spawn
            activity.runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                val text = rows?.joinToString("\n") { it.line }
                    ?: "Published versions could not be read: ${result.exceptionOrNull()?.message}"
                ComposeAsk.show(activity, if (rows == null) "Versions" else "$stale stale of ${rows.size} installed", text, listOf(
                    ComposeAsk.Choice("Close") {},
                    ComposeAsk.Choice("Update in Cloud Store") { openStore(activity) },
                ))
            }
        }
    }

    private fun openStore(activity: Activity) {
        runCatching {
            activity.startActivity(Intent("${StoreNotifyGate.STORE_PKG}.OPEN").setPackage(StoreNotifyGate.STORE_PKG).putExtra("tab", "cloud"))
        }.onFailure { Toast.makeText(activity, "Cloud Store is not installed", Toast.LENGTH_LONG).show() }
    }
}
