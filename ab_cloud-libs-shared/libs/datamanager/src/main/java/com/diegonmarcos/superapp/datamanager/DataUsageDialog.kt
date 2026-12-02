package com.diegonmarcos.superapp.datamanager

import android.app.Dialog
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.fragment.app.DialogFragment

/**
 * Data Usage manager as a full-screen dialog: the Data badge's button and the notification card tap open it here.
 *
 * #2032 a thin host: the page itself is [DataUsagePage] (one implementation, also Configs > X-Ray Device > Data usage and
 * Notify > Boards > Data). Everything the dialog drew (live periods, stored months, the per-network summary, By SIM, By app
 * with the drill-down, every note) is drawn by that page, which adds the Source / Apps / Range / Months filters. The host
 * contract (DialogFragment, [TAG]) is unchanged.
 *
 * 2026-10-16 owner decision: all apps must be Compose. The dialog is a ComposeView under CloudKitTheme (libs:ui-kit); the
 * palette comes from the dm_* colour resources.
 */
class DataUsageDialog : DialogFragment() {

    /** Bumped to re-read every provider (a grant). */
    private var revision by mutableIntStateOf(0)

    /** #1274 back from the host's Permissions page: re-read every provider. */
    override fun onResume() { super.onResume(); revision++ }

    /** The "Open Permissions" banner action: the host's Permissions page on [ids]; this lib never asks itself. */
    private fun openPerms(ids: List<String>) =
        com.diegonmarcos.superapp.perms.PermsLink.open(requireContext(), DataUsageProvider.PERMS_FEATURE, ids)

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val dialog = super.onCreateDialog(savedInstanceState)
        dialog.window?.setBackgroundDrawable(
            android.graphics.drawable.ColorDrawable(
                androidx.core.content.ContextCompat.getColor(requireContext(), R.color.dm_bg)))
        return dialog
    }

    override fun onStart() {
        super.onStart()
        dialog?.window?.setLayout(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
    }

    override fun onCreateView(
        inflater: LayoutInflater, c: ViewGroup?, s: Bundle?,
    ): View {
        val ctx = inflater.context
        // Fold the current month in on open too, so history still accumulates
        // for a user whose device never lets the 15-min worker run.
        runCatching { DataUsageHistoryStore.refresh(ctx) }
        return ComposeView(ctx).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                DataUsagePage.Page(openPerms = ::openPerms, onClose = { dismiss() }, revision = revision,
                    links = DataUsagePage.defaultLinks(ctx), estimations = estimationsSlot)
            }
        }
    }

    companion object {
        const val TAG = "data_usage_dialog"

        /** #2032 the host app's Estimations table (plan sizes live in the host / Cloud Dialer), drawn under the page. */
        @Volatile var estimationsSlot: (@androidx.compose.runtime.Composable (DataUsageFilters.State) -> Unit)? = null
    }
}
