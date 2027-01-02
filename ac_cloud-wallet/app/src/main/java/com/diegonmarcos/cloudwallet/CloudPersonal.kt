package com.diegonmarcos.cloudwallet

import android.content.Context
import android.net.Uri
import com.diegonmarcos.superapp.fleetconfig.FleetHttpSeam
import com.diegonmarcos.superapp.fleetendpoints.android.FleetBoot
import com.diegonmarcos.superapp.fleetendpoints.android.FleetEndpointsClient
import com.diegonmarcos.superapp.wallet.WalletSync
import org.json.JSONObject
import java.io.File

/**
 * #2528 personal/qrcodes as Cloud Me reads it (CloudMeApiData): cloud-me-api's copy of the private repo, so both apps draw the same
 * universal ID cards; the fleet dataset can lag behind it. The last good copy is kept outside backups; private, never baked.
 */
object CloudPersonal {
    private const val SERVICE = "cloud-me-api"
    private const val PATH = "me/repos/cloud-me_configs/file?path="
    private const val FILE = "fleet-data/1/personal/qrcodes.json"

    /** BLOCKS on the network. Null = never read: the fleet dataset stands. [WalletSync.why] names the failing step. */
    fun qrcodes(ctx: Context): String? {
        val cache = File(ctx.noBackupFilesDir, "qrcodes.json")
        val fresh = runCatching { fetch(ctx) }.getOrElse { WalletSync.why = "network error (${it.javaClass.simpleName})"; null }
        if (fresh != null) { WalletSync.why = null; runCatching { cache.writeText(fresh) } }
        return fresh ?: runCatching { cache.readText() }.getOrNull()
    }

    private fun fetch(ctx: Context): String? {
        val pulled = when (val outcome = FleetEndpointsClient.pull(ctx)) {
            is FleetEndpointsClient.Outcome.Pulled -> outcome
            FleetEndpointsClient.Outcome.AccountMissing -> { WalletSync.why = "Cloud SuperApp is not installed"; return null }
            is FleetEndpointsClient.Outcome.Refused -> { WalletSync.why = "Cloud SuperApp refused the fleet endpoints (${outcome.why})"; return null }
        }
        val service = pulled.published.entries.firstOrNull { it.service == SERVICE }
            ?: run { WalletSync.why = "cloud-me-api is not in the SuperApp's endpoints"; return null }
        FleetBoot.register(pulled.published.entries, pulled.published.bearer)
        val base = service.public.ifEmpty { service.mesh }.trimEnd('/')
        val reply = FleetHttpSeam.exchange("GET", "$base/$PATH${Uri.encode(FILE)}", mapOf("Accept" to "text/plain"), null, 15_000, 30_000)
            ?: run { WalletSync.why = "cloud-me-api did not answer"; return null }
        if (reply.code !in 200..299) { WalletSync.why = "cloud-me-api answered HTTP ${reply.code}"; return null }
        if (!runCatching { JSONObject(reply.body).has("contact") }.getOrDefault(false)) { WalletSync.why = "cloud-me-api sent a file without the contact"; return null }
        return reply.body
    }
}
