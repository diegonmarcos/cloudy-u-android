package com.diegonmarcos.cloudc3.pages

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.fragment.app.Fragment
import com.diegonmarcos.cloudc3.cloud.C3HealthFragment
import com.diegonmarcos.cloudc3.cloud.FleetDownLoad
import com.diegonmarcos.cloudc3.cloud.OpsClient
import com.diegonmarcos.superapp.uikit.KitComposeFragment
import com.diegonmarcos.superapp.uikit.KitPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The phone's run of a Health row, over the ops client and the bearer this device holds. */
suspend fun HealthActions.run(ctx: Context, row: HealthBoard.Row): String {
    val e = engineOf(row) ?: return "refused here: ${row.title} has no action"
    val kind = e.kind
    val xray = EnginesModel.xrayRun(kind, EnginesModel.XRAY_FULL_SUBJECT, emptyList())
    val workflow = EnginesModel.dispatchArgs(e.dispatch)
    return withContext(Dispatchers.IO) {
        val bearer = com.diegonmarcos.cloudc3.cloud.C3Bearer.token(ctx)
        when {
            xray != null -> say("${xray.first} (${xray.second})", OpsClient.runReport(xray.first, xray.second, bearer))
            kind != null && EnginesModel.runBody(kind) != null -> say("${e.dir} ($kind)", OpsClient.runEngine(kind, bearer))
            workflow != null -> say("the dispatch of ${workflow.second}", OpsClient.dispatchCard(workflow.second, bearer))
            else -> "refused here: ${e.id} has no allow-listed trigger"
        }
    }
}

/** Obsv > Health > Summary | Infra | Services | Containers | Engines: one fragment, the declared page picks which. */
class HealthPageFragment : KitComposeFragment() {
    override fun palette(): KitPalette = c3KitPalette(requireContext())

    private fun pager(): PagedFragment? {
        var f: Fragment? = parentFragment
        while (f != null && f !is PagedFragment) f = f.parentFragment
        return f as? PagedFragment
    }

    @Composable
    override fun Content() {
        val page = remember { arguments?.getString(ARG_PAGE)?.takeIf { it in HealthBoard.PAGES } ?: HealthBoard.SUMMARY }
        val view = remember { arguments?.getString(ARG_VIEW).orEmpty() }
        val ctx = LocalContext.current.applicationContext
        val host = remember(ctx) { PhoneHealthHost(ctx) }
        remember(ctx) { HealthStore.prime(ctx, emptyList()) }
        HealthBoardPage(page, view, host)
    }

    private inner class PhoneHealthHost(private val ctx: Context) : HealthHost {
        override val store: HealthReads = HealthStore
        override val keep: HealthKeep = HealthStore.keeper(ctx)
        override fun openPage(pageId: String) { pager()?.openPage(pageId) }
        override fun openUrl(url: String) { (activity as? C3HealthFragment.UrlClickListener)?.onUrlClicked(url) }
        override fun copy(text: String) = (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("evidence", text))
        override suspend fun run(row: HealthBoard.Row): String = HealthActions.run(ctx, row)
        override fun onDemand(): Set<String> = runCatching { FleetDownLoad.lifecycle() }.getOrDefault(emptyMap()).filterValues { it.kind == "on_demand" }.keys
        override suspend fun phoneSource(vms: List<FleetModel.Vm>, publicUrl: String): HealthHeadroom.Source? = HealthNetProbe.phoneSource(vms, publicUrl)
        override suspend fun trace(host: String): List<HealthHeadroom.Hop> = HealthNetProbe.trace(host)
    }

    companion object {
        private const val ARG_PAGE = "page"
        private const val ARG_VIEW = "view"

        /** [page] is one of [HealthBoard.PAGES]: the declared page ops_health_<page>; [view] the #2248 second-row view of Infra or Network ("" = the page itself). */
        fun newInstance(page: String, view: String = "") = HealthPageFragment().apply { arguments = Bundle().apply { putString(ARG_PAGE, page); putString(ARG_VIEW, view) } }
    }
}
