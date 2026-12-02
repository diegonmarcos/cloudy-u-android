package com.diegonmarcos.superapp.devcontrol

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.diegonmarcos.superapp.MainActivity
import com.diegonmarcos.superapp.ShellActivity
import com.diegonmarcos.superapp.datamanager.DataUsageDialog
import com.diegonmarcos.superapp.datamanager.DataUsageHistoryStore
import com.diegonmarcos.superapp.datamanager.DataUsagePage
import com.diegonmarcos.superapp.datamanager.DataUsageProvider
import com.diegonmarcos.superapp.ui.LauncherPalette
import com.diegonmarcos.superapp.uikit.KitComposeFragment

/**
 * #2032 Configs > Watchtower - Obsv > X-Ray Device > Data usage (page:config/data-usage, declared hidden in build.json the
 * way Battery is): libs:datamanager's [DataUsagePage], the one implementation the Notify > Data board and the Data badge's
 * dialog draw too.
 */
class DataUsageFragment : KitComposeFragment() {

    override fun palette() = LauncherPalette.kit(requireContext())

    private var revision by mutableIntStateOf(0)

    /** Back from the Permissions page (or any other): re-read every provider. */
    override fun onResume() { super.onResume(); revision++ }

    @Composable
    override fun Content() {
        val ctx = LocalContext.current
        DataUsagePage.Page(
            openPerms = { ids -> com.diegonmarcos.superapp.perms.PermsLink.open(ctx, DataUsageProvider.PERMS_FEATURE, ids) },
            revision = revision,
            links = DataUsagePage.defaultLinks(ctx),
            estimations = DataUsageDialog.estimationsSlot,
        )
    }

    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        // Fold the current month in on open, as the dialog does, so history accumulates without the worker.
        runCatching { DataUsageHistoryStore.refresh(requireContext()) }
    }

    companion object {
        fun newInstance() = DataUsageFragment()
    }
}

/** #2032 the one door to page:config/data-usage: the X-Ray Device button and the Notify board's links open it through here. */
object DataUsagePageNav {
    const val SECTION = "config"
    const val PAGE = "data-usage"
    const val SHORTCUT = "page:config/data-usage"

    fun intent(ctx: Context): Intent = Intent(ctx, MainActivity::class.java)
        .putExtra("shortcut_action", SHORTCUT)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)

    fun open(ctx: Context) {
        var c: Context? = ctx
        while (c != null) {
            if (c is ShellActivity) { runCatching { c.openSectionPage(SECTION, PAGE) }; return }
            c = (c as? ContextWrapper)?.baseContext
        }
        runCatching { ctx.startActivity(intent(ctx)) }
            .onFailure { Toast.makeText(ctx, "Could not open Data usage", Toast.LENGTH_SHORT).show() }
    }
}

/** #2032 Notify > Boards > Data: the Data Usage page drawn inline (the board scrolls, the page does not). */
@Composable
fun DataUsageBoard(xrayPage: String = DataUsagePageNav.SHORTCUT) {
    val ctx = LocalContext.current
    DataUsagePage.Page(
        openPerms = { ids -> com.diegonmarcos.superapp.perms.PermsLink.open(ctx, DataUsageProvider.PERMS_FEATURE, ids) },
        scroll = false,
        // the declared door (stack_data's url, page:config/data-usage): the same page under X-Ray Device
        links = listOfNotNull(DataUsagePage.Link("X-Ray Device: Data usage") { DataUsagePageNav.open(ctx) }.takeIf { xrayPage == DataUsagePageNav.SHORTCUT }) +
            DataUsagePage.defaultLinks(ctx),
        estimations = DataUsageDialog.estimationsSlot,
    )
}
