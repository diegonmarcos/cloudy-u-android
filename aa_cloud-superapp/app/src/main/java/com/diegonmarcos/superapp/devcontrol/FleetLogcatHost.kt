package com.diegonmarcos.superapp.devcontrol

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.diegonmarcos.superapp.BuildConfig
import com.diegonmarcos.superapp.fleetlogcat.FleetLogcatReader
import com.diegonmarcos.superapp.fleetlogcat.FleetLogcatScreen
import com.diegonmarcos.superapp.settings.ConfigHeader
import com.diegonmarcos.superapp.ui.LauncherPalette
import com.diegonmarcos.superapp.uikit.KitComposeFragment
import com.diegonmarcos.superapp.uikit.LocalKitPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Configs > Setup > Dev > Logcat Fleet (build.json config page `logcat-fleet`), #2209 P2: the fleet-wide logcat is libs:fleetconfigs-logcat's
 * [FleetLogcatScreen] (which apps, one or combined, Load, Copy | Export | Share | Post); this host adds what only the SuperApp owns:
 *  - the READER: [AboutLogcat] (READ_LOGS in-process once granted, else the Shizuku / paired-adb shell channel `logcat --uid`);
 *  - the grant door: the Perms page (`page:config/perms`);
 *  - Post c3-api through [com.diegonmarcos.superapp.core.LogUpload]; Export through the save-as picker of [LogcatSink].
 * The same screen is Cloud C3 > Obsv > Logs > Logcat Fleet (`extapp:cloud-c3#page:ops/obs_logcat`, linked from the Dev group of Setup).
 */
class FleetLogcatHostFragment : KitComposeFragment() {
    override fun palette() = LauncherPalette.kit(requireContext())

    private val log = LogcatSink(this)

    @Composable
    override fun Content() {
        val ctx = LocalContext.current
        val dark = LocalKitPalette.current.surface.luminance() < 0.5f
        Column(Modifier.fillMaxSize().padding(12.dp)) {
            ConfigHeader("Logcat Fleet")
            FleetLogcatScreen(
                reader = SuperAppLogcatReader,
                dark = dark,
                modifier = Modifier.weight(1f),
                onGrant = { openPerms(ctx) },
                onPost = { body -> post(body) },
                onExport = log::export,
            )
        }
    }

    companion object {
        fun newInstance() = FleetLogcatHostFragment()

        /** The grant lives on the Perms page (one place): this only takes the user there. */
        internal fun openPerms(ctx: Context) {
            var c: Context? = ctx
            while (c is android.content.ContextWrapper && c !is android.app.Activity) c = c.baseContext
            (c as? com.diegonmarcos.superapp.launcher.TileGridFragment.TileClickListener)?.onTileClicked("page:config/perms")
        }

        /** Post c3-api: the status line the screen prints. */
        internal suspend fun post(body: String): String = withContext(Dispatchers.IO) {
            when (val r = com.diegonmarcos.superapp.core.LogUpload.post(BuildConfig.LOG_INGEST_URL, "cloud-superapp", body)) {
                is com.diegonmarcos.superapp.core.LogUpload.Result.Ok -> "Sent \u2192 ${r.file}"
                is com.diegonmarcos.superapp.core.LogUpload.Result.Failed -> "Send failed: ${r.reason}"
            }
        }
    }
}

/** The SuperApp's reader for the shared screen: READ_LOGS in-process when held, else the shell channel (what the old copy did). Scopes -1 / -2 are [AboutLogcat]'s. */
internal object SuperAppLogcatReader : FleetLogcatReader {
    override fun holdsReadLogs(ctx: Context): Boolean = AboutLogcat.holdsReadLogs(ctx)

    override fun read(ctx: Context, scopeUid: Int, errorsOnly: Boolean): String = AboutLogcat.read(ctx, scopeUid, errorsOnly)

    override fun mechanism(ctx: Context): String =
        if (holdsReadLogs(ctx)) "Reader: READ_LOGS granted \u2014 in-process, every app, nothing needs to stay running."
        else "Reader: shell channel (${com.diegonmarcos.superapp.system.AdbReadiness.state.value.let { if (it.usable) it.via else "none ready" }}). Other apps' logs need READ_LOGS or a live channel."
}
