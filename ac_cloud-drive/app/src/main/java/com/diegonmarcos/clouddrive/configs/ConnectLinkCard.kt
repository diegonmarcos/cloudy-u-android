package com.diegonmarcos.clouddrive.configs

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import com.diegonmarcos.clouddrive.Declarations
import com.diegonmarcos.clouddrive.ui.DriveCard
import com.diegonmarcos.clouddrive.ui.DriveMetrics
import com.diegonmarcos.clouddrive.ui.Pill
import com.diegonmarcos.clouddrive.ui.PillRow
import com.diegonmarcos.clouddrive.ui.StatusLight

/**
 * #2091 P2 Configs > Drive | Git | Fsync | Mounts are connection settings that live in Cloud Me > Configs > Profile > Connect.
 * The page keeps all of its own content (nothing is removed); this one card above it opens the Cloud Me page declared in
 * build.json::ui.connect_link.pages for that page id. Package, activity, extra name, label and targets are all declared.
 */
object ConnectLink {
    /** The Cloud Me launch intent for the Configs page [pageId]; null when the page has no declared target. */
    fun intent(d: Declarations.ConnectLinkDecl, pageId: String): Intent? {
        val target = d.pages[pageId] ?: return null
        val cls = if (d.activity.startsWith(".")) d.packageName + d.activity else d.activity
        return Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(ComponentName(d.packageName, cls))
            .putExtra(d.extra, target).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }

    fun installed(ctx: Context, d: Declarations.ConnectLinkDecl): Boolean =
        runCatching { ctx.packageManager.getPackageInfo(d.packageName, 0); true }.getOrDefault(false)
}

/** The link card; draws nothing for a page with no declared target. */
@Composable
fun ConnectLinkCard(pageId: String, modifier: Modifier = Modifier) {
    val d = Declarations.connectLink ?: return
    if (pageId !in d.pages) return
    val ctx = LocalContext.current
    var installed by remember(d) { mutableStateOf(ConnectLink.installed(ctx, d)) }
    Column(modifier.padding(horizontal = DriveMetrics.gap)) {
        DriveCard(d.caption, light = StatusLight.of(installed), summary = if (installed) d.pages.getValue(pageId) else d.missing, tag = "drive:configs:connect-link:$pageId") {
            PillRow {
                Pill(d.caption, { installed = ConnectLink.intent(d, pageId)?.let { i -> runCatching { ctx.startActivity(i); true }.getOrDefault(false) } ?: false }, Modifier.testTag("drive:configs:connect-link-open:$pageId"), filled = installed)
            }
        }
    }
}
