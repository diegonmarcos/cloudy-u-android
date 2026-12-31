package com.diegonmarcos.cloudme

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.diegonmarcos.superapp.fleetconfig.FleetHttpSeam
import com.diegonmarcos.superapp.fleetendpoints.android.FleetBoot
import com.diegonmarcos.superapp.fleetendpoints.android.FleetEndpointsClient
import com.diegonmarcos.superapp.fleetendpoints.android.FleetHttpInstall
import org.json.JSONObject
import java.io.File
import kotlin.concurrent.thread

/**
 * Cloud Me's personal data (wallet records, health, repo outline / roadmap / vault rows) is served by cloud-me-api from the
 * private repo cloud-me-pvt-configs (`fleet-data/1/personal/`), through its generic file route
 * `GET /me/repos/cloud-me_configs/file?path=...`. cloud-me-api verifies the fleet bearer itself, mesh or public.
 *
 * Chain per file: cloud-me-api (mesh first, then the c3-pvt public host with the fleet bearer, both chosen by the shared fleet
 * transport from the endpoint pairs Cloud Account publishes) -> the last good copy cached on the phone -> the baked asset.
 * The baked assets stay in the APK as the offline fallback. #2475 EXCEPT [PRIVATE_ASSETS]: the vault's folder names are never baked
 * (the APK is public), so they come from cloud-me-api or the cached copy, else the page says where they stand. Readers are synchronous, so [text] never
 * touches the network: [sync] (background, once per process start) refreshes the cache and the next read picks it up.
 */
object CloudMeApiData {
    const val SERVICE = "cloud-me-api"
    const val REPO = "cloud-me_configs"
    const val DIR = "fleet-data/1/personal"
    private const val CACHE = "cloud-me-api"

    /** #2475 served by cloud-me-api only: no asset of these names exists. */
    val PRIVATE_ASSETS = listOf("roadmap-tree.json", "vault-rows.json")

    /** Where the private documents stand, and a counter that moves when a sync ends (composables re-read on it). */
    var vaultState by mutableStateOf(VaultData.LOADING)
        private set
    var version by mutableIntStateOf(0)
        private set

    /** One GET (url, headers) -> (status, body), or null when the transport does not claim the url. A test hands in its own. */
    @Volatile var http: (String, Map<String, String>) -> Pair<Int, String>? = { url, headers ->
        FleetHttpSeam.exchange("GET", url, headers, null, 15_000, 30_000)?.let { it.code to it.body }
    }

    /** The file name cloud-me-api holds for a baked asset, or null for an asset that is baked only. */
    fun remoteName(asset: String): String? {
        val flat = { s: String -> s.replace('/', '-').replace('_', '-') }
        return when {
            asset.endsWith(".json") && asset.startsWith("wallet/") -> flat(asset)
            asset.startsWith("health_") && asset.endsWith(".json") && !asset.contains('/') -> flat(asset)
            asset in setOf("repos.outline.json", "roadmap-tree.json", "vault-rows.json") -> "repos-$asset"
            asset == PERSONAL_VCARD -> asset
            else -> null
        }
    }

    /** #2514 the contact's private values (the served dataset personal/qrcodes): cloud-me-api or the cached copy, never baked. */
    const val PERSONAL_VCARD = "qrcodes.json"

    private fun cacheFile(ctx: Context, remote: String) = File(File(ctx.filesDir, CACHE), remote)

    /** The cloud-me-api copy last synced, else the baked asset. */
    fun text(ctx: Context, asset: String): String {
        remoteName(asset)?.let { r ->
            val f = cacheFile(ctx, r)
            if (f.isFile) runCatching { f.readText() }.getOrNull()?.takeIf { it.isNotBlank() }?.let { return it }
        }
        if (asset in PRIVATE_ASSETS || asset == PERSONAL_VCARD) return ""
        return ctx.assets.open(asset).bufferedReader().use { it.readText() }
    }

    /** Every baked asset that cloud-me-api also holds. */
    fun mappedAssets(ctx: Context): List<String> {
        fun walk(p: String): List<String> = (ctx.assets.list(p) ?: emptyArray()).flatMap { n ->
            val q = "$p/$n"
            if (n.contains('.')) listOf(q) else walk(q)
        }
        val flat = (ctx.assets.list("") ?: emptyArray()).toList()
        return (walk("wallet") + flat + PRIVATE_ASSETS + PERSONAL_VCARD).filter { remoteName(it) != null }
    }

    fun url(base: String, remote: String): String = "$base/me/repos/$REPO/file?path=" + Uri.encode("$DIR/$remote")

    @Volatile private var started = false

    /** Background refresh; safe to call from onCreate. No Account, no grant or no bearer -> returns quietly, baked data stays. */
    fun sync(ctx: Context, force: Boolean = false, done: () -> Unit = {}) {
        if (started && !force) return
        started = true
        val app = ctx.applicationContext
        vaultState = VaultData.LOADING
        thread(name = "cloud-me-api-sync", isDaemon = true) {
            val failed = runCatching { syncNow(app) }.isFailure
            settle(app, failed)
            android.os.Handler(android.os.Looper.getMainLooper()).post(done)
        }
    }

    /** The state after a sync: READY with any copy held, else ERROR when the transport or the route failed, else EMPTY. */
    fun settle(ctx: Context, failed: Boolean) {
        val held = PRIVATE_ASSETS.all { text(ctx, it).isNotBlank() }
        vaultState = when {
            held -> VaultData.READY
            failed || lastRefused -> VaultData.ERROR
            else -> VaultData.EMPTY
        }
        version++
    }

    @Volatile private var lastRefused = false

    fun syncNow(app: Context): Int {
        lastRefused = true // no Account, no route or no 2xx for the vault documents
        val pulled = FleetEndpointsClient.pull(app) as? FleetEndpointsClient.Outcome.Pulled ?: return 0
        val svc = pulled.published.entries.firstOrNull { it.service == SERVICE } ?: return 0
        FleetHttpInstall.install()
        FleetBoot.register(pulled.published.entries, pulled.published.bearer)
        // the public base routes the request: the shared transport sends it over the mesh first and falls back to this host with the bearer
        val base = svc.public.ifEmpty { svc.mesh }.trimEnd('/')
        var ok = 0
        for (asset in mappedAssets(app)) {
            val remote = remoteName(asset) ?: continue
            val (code, body) = runCatching { http(url(base, remote), mapOf("Accept" to "text/plain")) }.getOrNull() ?: continue
            if (code == 404) lastRefused = false // the route answered: it just holds nothing
            if (code !in 200..299 || runCatching { JSONObject(body) }.isFailure && !body.trimStart().startsWith("[")) continue
            val f = cacheFile(app, remote)
            f.parentFile?.mkdirs()
            val tmp = File(f.parentFile, "${f.name}.tmp")
            tmp.writeText(body)
            if (tmp.renameTo(f)) ok++ else tmp.delete()
            if (asset in PRIVATE_ASSETS) lastRefused = false
        }
        return ok
    }
}
