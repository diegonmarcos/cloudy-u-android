package com.diegonmarcos.cloudwallet

import android.content.Context
import android.net.Uri
import com.diegonmarcos.superapp.fleetconfig.FleetHttpSeam
import com.diegonmarcos.superapp.fleetendpoints.android.FleetBoot
import com.diegonmarcos.superapp.fleetendpoints.android.FleetEndpointsClient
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

    /** BLOCKS on the network. Null = never read: the fleet dataset stands. */
    fun qrcodes(ctx: Context): String? {
        val cache = File(ctx.noBackupFilesDir, "qrcodes.json")
        val fresh = runCatching { fetch(ctx) }.getOrNull()
        if (fresh != null) runCatching { cache.writeText(fresh) }
        return fresh ?: runCatching { cache.readText() }.getOrNull()
    }

    private fun fetch(ctx: Context): String? {
        val pulled = FleetEndpointsClient.pull(ctx) as? FleetEndpointsClient.Outcome.Pulled ?: return null
        val service = pulled.published.entries.firstOrNull { it.service == SERVICE } ?: return null
        FleetBoot.register(pulled.published.entries, pulled.published.bearer)
        val base = service.public.ifEmpty { service.mesh }.trimEnd('/')
        val reply = FleetHttpSeam.exchange("GET", "$base/$PATH${Uri.encode(FILE)}", mapOf("Accept" to "text/plain"), null, 15_000, 30_000)
        return reply?.takeIf { it.code in 200..299 && runCatching { JSONObject(it.body).has("contact") }.getOrDefault(false) }?.body
    }
}
