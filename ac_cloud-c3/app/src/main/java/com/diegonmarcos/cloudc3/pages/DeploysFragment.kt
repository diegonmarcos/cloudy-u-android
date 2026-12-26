package com.diegonmarcos.cloudc3.pages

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
        val page = remember { DeploysModel.Page.entries.first { it.id == arguments?.getString(ARG_PAGE) } }
        val ctx = LocalContext.current.applicationContext
        val platform = remember {
            val prefs = ctx.getSharedPreferences("c3_deploys", Context.MODE_PRIVATE)
            DeploysPlatform(
                ApiFleetLive(ctx),
                loadView = { prefs.getString("view_${it.id}", null) },
                saveView = { p, v -> prefs.edit().putString("view_${p.id}", v).apply() },
                export = { share(it) },
                openUrl = { (activity as? C3HealthFragment.UrlClickListener)?.onUrlClicked(it) },
            )
        }
        val client = remember(ctx) { StoresActionClient(ctx) }
        DriftUi.shared.runAction = { r, dry -> client.run(r, dry) }
        DeploysHost(
            page, StoresStore.reads, StoresStore.busy, visible, platform,
            refresh = { keys, force -> StoresStore.prime(ctx, keys); StoresStore.refresh(ctx, keys, force = force) },
            actions = { r ->
                val kind = r.meta["kind"]
                val host = r.meta["hostId"]
                if (kind != null && host != null) ActionRow(kind, StoresPipeline.Host(host, r.meta["hostLabel"].orEmpty().ifBlank { host }, runCatching { StoresPipeline.HostKind.valueOf(r.meta["hostKind"].orEmpty()) }.getOrDefault(StoresPipeline.HostKind.VM)), r.meta["item"].orEmpty(), r.meta["pkg"].orEmpty(), DriftUi.shared)
            },
        )
        DriftUi.shared.action?.let { ActionDialog(it, DriftUi.shared) }
    }

    private fun share(e: DeploysExport) {
        val send = Intent(Intent.ACTION_SEND).setType(e.mime).putExtra(Intent.EXTRA_TEXT, e.text).putExtra(Intent.EXTRA_SUBJECT, e.fileName).putExtra(Intent.EXTRA_TITLE, e.fileName)
        startActivity(Intent.createChooser(send, e.fileName))
    }

    companion object {
        private const val ARG_PAGE = "deploys_page"
        fun newInstance(page: DeploysModel.Page) = DeploysFragment().apply { arguments = Bundle().apply { putString(ARG_PAGE, page.id) } }
    }
}
