package com.diegonmarcos.cloudagenda.data

import android.content.Context
import android.net.Uri
import com.diegonmarcos.superapp.fleetconfig.FleetHttpSeam
import com.diegonmarcos.superapp.fleetendpoints.android.FleetBoot
import com.diegonmarcos.superapp.fleetendpoints.android.FleetEndpointsClient
import com.diegonmarcos.superapp.fleetendpoints.android.FleetHttpInstall
import org.json.JSONObject
import java.io.File
import kotlin.concurrent.thread

/** #2475 where the private vault rows stand; [note] is what a tab shows while it has none. */
enum class VaultState(val note: String) {
    LOADING("Loading your vault folders from cloud-me-api."),
    READY(""),
    EMPTY("cloud-me-api holds no vault folders yet. Nothing is shown until it does."),
    ERROR("The vault folders could not be read from cloud-me-api. Check Cloud Account and the network, then retry."),
}

/**
 * #2475 the vault's folder names are private and this APK is public, so they ship in neither: fetched at runtime from
 * cloud-me-api (the route Cloud Me reads, CloudMeApiData) and kept as the last good copy in this app's files.
 */
object VaultSync {
    private const val PATH = "fleet-data/1/personal/repos-vault-rows.json"

    fun file(ctx: Context): File = File(ctx.filesDir, "cloud-me-api/repos-vault-rows.json")

    /** The cached rows document, "" when none was ever fetched. */
    fun cached(ctx: Context): String = runCatching { file(ctx).readText() }.getOrDefault("")

    /** One fetch, off the main thread; [done] gets where it ended (a held copy is READY whatever this fetch did). */
    fun refresh(ctx: Context, done: (VaultState) -> Unit) {
        val app = ctx.applicationContext
        thread(name = "tasks-vault-sync", isDaemon = true) {
            val fetched = runCatching { fetch(app) }.getOrDefault(VaultState.ERROR)
            val state = if (cached(app).isNotBlank()) VaultState.READY else fetched
            android.os.Handler(android.os.Looper.getMainLooper()).post { done(state) }
        }
    }

    private fun fetch(app: Context): VaultState {
        val pulled = FleetEndpointsClient.pull(app) as? FleetEndpointsClient.Outcome.Pulled ?: return VaultState.ERROR
        val svc = pulled.published.entries.firstOrNull { it.service == "cloud-me-api" } ?: return VaultState.ERROR
        FleetHttpInstall.install()
        FleetBoot.register(pulled.published.entries, pulled.published.bearer)
        val base = svc.public.ifEmpty { svc.mesh }.trimEnd('/')
        val url = "$base/me/repos/cloud-me_configs/file?path=" + Uri.encode(PATH)
        val r = FleetHttpSeam.exchange("GET", url, mapOf("Accept" to "text/plain"), null, 15_000, 30_000) ?: return VaultState.ERROR
        if (r.code == 404) return VaultState.EMPTY
        if (r.code !in 200..299 || runCatching { JSONObject(r.body) }.isFailure) return VaultState.ERROR
        val f = file(app)
        f.parentFile?.mkdirs()
        f.writeText(r.body)
        return VaultState.READY
    }
}
