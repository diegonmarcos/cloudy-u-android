package com.diegonmarcos.cloudc3.pages

import android.content.Context
import android.os.Bundle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.diegonmarcos.cloudc3.cloud.GitHubFeed
import com.diegonmarcos.cloudc3.cloud.GitHubFeedLoad
import com.diegonmarcos.superapp.uikit.KitComposeFragment
import com.diegonmarcos.superapp.uikit.KitPalette

/** The declared workflow's recent runs from GitHub (unauthenticated, cached by [GitHubFeed]); a failure is a note, never an empty list that reads as "no runs". */
internal suspend fun releaseRuns(ctx: Context, src: TopologyModel.ReleaseSource?): Pair<List<TopologyModel.Run>, String?> {
    if (src == null) return emptyList<TopologyModel.Run>() to "ui.topology.release is not declared"
    val feed = GitHubFeedLoad.runs(ctx, src.owner, src.repo, perPage = 30)
    return releaseRunsOf(feed, src)
}

/** One Ops page: the baked declarations, refreshed live when the page opens. A pivot sets the shared focus and selects the other view's page. */
class TopologyViewFragment : KitComposeFragment() {

    override fun palette(): KitPalette = c3KitPalette(requireContext())

    @Composable
    override fun Content() {
        val view = remember { arguments?.getString(ARG_VIEW).orEmpty() }
        TopologyViewBody(view, parentFragment as? PagedFragment, activity)
    }

    companion object {
        private const val ARG_VIEW = "topology_view"
        fun newInstance(view: String) = TopologyViewFragment().apply {
            arguments = Bundle().apply { putString(ARG_VIEW, view) }
        }
    }
}

/** #1955 A The topology view page body (lifted from [TopologyViewFragment] so the Network viewer's Table mode is the same composable); a pivot opens the other view's page on [host], else asks [activity]. */
@Composable
fun TopologyViewBody(view: String, host: PagedFragment?, activity: android.app.Activity?) {
    val ctx = LocalContext.current.applicationContext
    TopologyViewPage(view, remember { ApiFleetLive(ctx) }, { releaseRuns(ctx, it) }) { page ->
        // #1942 the views live on two tabs (Stores and Ops > Network): a pivot to the other tab goes through the host's page: seam
        if (host != null && host.hasPage(page)) host.openPage(page)
        else (activity as? com.diegonmarcos.cloudc3.cloud.C3StackFragment.TargetListener)?.onTargetClicked("page:c3/$page")
    }
}
