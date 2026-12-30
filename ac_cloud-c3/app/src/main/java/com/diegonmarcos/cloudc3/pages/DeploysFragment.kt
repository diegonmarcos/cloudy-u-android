package com.diegonmarcos.cloudc3.pages

import com.diegonmarcos.cloudc3.cloud.C3Bearer
import com.diegonmarcos.cloudc3.cloud.OpsClient
import com.diegonmarcos.cloudc3.cloud.OpsOutcome
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.diegonmarcos.cloudc3.cloud.C3HealthFragment
import com.diegonmarcos.superapp.uikit.KitComposeFragment
import com.diegonmarcos.superapp.uikit.KitPalette
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * #2459 Stores > Deploys > Declared | Deployed: the shared [DeploysHost] over the kept reads of [StoresStore] (cache first, like every Stores page), with
 * this phone's share sheet for the exports, its preferences for the view mode, and the gated container actions of [ActionRow].
 */
class DeploysFragment : KitComposeFragment() {
    private var visible by mutableStateOf(false)
    override fun palette(): KitPalette = c3KitPalette(requireContext())
    override fun onResume() { super.onResume(); visible = true }
    override fun onPause() { visible = false; super.onPause() }

    @Composable
    override fun Content() {
        val id = arguments?.getString(ARG_PAGE).orEmpty()
        val shelf = remember { DeployWebapps.Shelf.entries.firstOrNull { it.id == id } }
        val ctx = LocalContext.current.applicationContext
        val platform = remember {
            val prefs = ctx.getSharedPreferences("c3_deploys", Context.MODE_PRIVATE)
            DeploysPlatform(
                ApiFleetLive(ctx),
                loadView = { prefs.getString("view_${it.id}", null) },
                saveView = { p, v -> prefs.edit().putString("view_${p.id}", v).apply() },
                export = { share(it) },
                loadPref = { prefs.getString(it, null) },
                savePref = { k, v -> prefs.edit().putString(k, v).apply() },
                openUrl = { (activity as? C3HealthFragment.UrlClickListener)?.onUrlClicked(it) },
                probe = { httpProbe(it) },
                published = { com.diegonmarcos.cloudc3.cloud.C3Http.get(ContainersSource.PUBLISHED_URL).takeIf { it.code in 200..299 }?.body },
                runWorkflow = { body, what ->
                    withContext(Dispatchers.IO) {
                        when (val o = OpsClient.dispatchShip(body, what, C3Bearer.token(ctx))) {
                            is OpsOutcome.Ok -> o.message
                            is OpsOutcome.Failed -> o.message
                        }
                    }
                },
            )
        }
        val client = remember(ctx) { StoresActionClient(ctx) }
        DriftUi.shared.runAction = { r, dry -> client.run(r, dry) }
        val refresh: suspend (List<String>, Boolean) -> Unit = { keys, force -> StoresStore.prime(ctx, keys); StoresStore.refresh(ctx, keys, force = force) }
        DeployTheme(platform) {
            when {
                shelf != null -> DeployWebappsHost(shelf, visible, platform)
                id == ACTIONS -> DeployActionsHost(StoresStore.reads, StoresStore.busy, visible, platform, refresh)
                DeployBins.Kind.entries.any { it.id == id } -> DeployBinsHost(DeployBins.Kind.entries.first { it.id == id }, StoresStore.reads, StoresStore.busy, visible, platform, refresh)
                else -> DeployContainersHost(
                    StoresStore.reads, StoresStore.busy, visible, platform, refresh,
                    actions = { r ->
                        val kind = r.meta["kind"]
                        val host = r.meta["hostId"]
                        if (kind != null && host != null) ActionRow(kind, StoresPipeline.Host(host, r.meta["hostLabel"].orEmpty().ifBlank { host }, runCatching { StoresPipeline.HostKind.valueOf(r.meta["hostKind"].orEmpty()) }.getOrDefault(StoresPipeline.HostKind.VM)), r.meta["item"].orEmpty(), r.meta["pkg"].orEmpty(), DriftUi.shared)
                    },
                )
            }
        }
        DriftUi.shared.action?.let { ActionDialog(it, DriftUi.shared) }
    }

    /** A HEAD of one published page; a failure says why, never a zero. */
    private suspend fun httpProbe(url: String): DeployWebapps.Probe = withContext(Dispatchers.IO) {
        runCatching {
            val c = URL("https://$url").openConnection() as HttpURLConnection
            c.requestMethod = "HEAD"; c.connectTimeout = 8_000; c.readTimeout = 8_000
            try { DeployWebapps.Probe(c.responseCode) } finally { c.disconnect() }
        }.getOrElse { DeployWebapps.Probe(null, it.message ?: it.javaClass.simpleName) }
    }

    private fun share(e: DeploysExport) {
        val send = Intent(Intent.ACTION_SEND).setType(e.mime).putExtra(Intent.EXTRA_TEXT, e.text).putExtra(Intent.EXTRA_SUBJECT, e.fileName).putExtra(Intent.EXTRA_TITLE, e.fileName)
        startActivity(Intent.createChooser(send, e.fileName))
    }

    companion object {
        private const val ARG_PAGE = "deploys_page"
        const val ACTIONS = "actions"
        const val CONTAINERS = "containers"
        /** #2464 [id] = [CONTAINERS], a webapps shelf id, a [DeployBins.Kind] id or [ACTIONS]. */
        fun of(id: String) = DeploysFragment().apply { arguments = Bundle().apply { putString(ARG_PAGE, id) } }
    }
}
