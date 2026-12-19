package com.diegonmarcos.cloudc3.pages

import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.diegonmarcos.superapp.fleetlogcat.FleetLogcatScreen
import com.diegonmarcos.superapp.fleetlogcat.InProcessLogcatReader
import com.diegonmarcos.superapp.uikit.KitComposeFragment
import com.diegonmarcos.superapp.uikit.KitPalette

/**
 * Obsv > Logs > Logcat Fleet (#2209, moved from the Cloud SuperApp's Setup): the fleet-wide logcat of libs:fleetconfigs-logcat. Which apps' logs, one app or combined,
 * Copy / Export / Share. This app's own lines are always readable; every other app's need READ_LOGS, granted once from a shell (`adb shell pm grant
 * com.diegonmarcos.cloudc3 android.permission.READ_LOGS`), after which they read in-process with nothing running. Nothing execs logcat on open.
 */
class LogcatFleetFragment : KitComposeFragment() {
    override fun palette(): KitPalette = c3KitPalette(requireContext())

    private var pending: String = ""

    /** Save-as through the system picker: no FileProvider to declare and no storage permission to request. */
    private val saveAs = registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) {
            val ctx = requireContext()
            val ok = runCatching { ctx.contentResolver.openOutputStream(uri)?.use { it.write(pending.toByteArray()) } }.isSuccess
            Toast.makeText(ctx, if (ok) "Exported ${pending.length} chars" else "Export failed", Toast.LENGTH_SHORT).show()
        }
    }

    @Composable
    override fun Content() {
        val reader = remember { InProcessLogcatReader() }
        FleetLogcatScreen(reader, isSystemInDarkTheme(), onExport = { text, name -> pending = text; saveAs.launch(name) })
    }

    companion object { fun newInstance() = LogcatFleetFragment() }
}
