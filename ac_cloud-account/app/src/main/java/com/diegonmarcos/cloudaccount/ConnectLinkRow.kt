package com.diegonmarcos.cloudaccount

import android.content.ComponentName
import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import org.json.JSONObject

/**
 * #2091 P7 the link to Cloud Me > Profile > Connect (ui.connect_link), drawn above every page, and (owner correction: the bottom nav is Connect | Sync)
 * the link to Cloud Me > Profile > Sync (ui.sync_link). Every Account page stays; sign-in, repo keys, repos, the drive connections, drift and
 * the syncer are Cloud Me's now. Package, activity, extra name, target and labels are declared.
 */
object ConnectLink {
    /** Declared in source (not baked as BuildConfig base64: the runtime-data guard); build.json::ui.connect_link is the documented copy, test-account-link-2091.sh (L3) pins them equal. */
    val decl: JSONObject? by lazy {
        JSONObject().put("package", "com.diegonmarcos.cloudme").put("activity", ".MainActivity").put("extra", "shortcut_action")
            .put("target", "page:me-profile/connect").put("caption", "Open Cloud Me > Profile > Connect").put("missing", "Cloud Me is not installed")
    }

    /** ui.sync_link: the same wire, the Sync page (Cloud Me > Profile > Sync: drift, Sync now, health, activity incl. Fleet Data). */
    val syncDecl: JSONObject? by lazy {
        JSONObject().put("package", "com.diegonmarcos.cloudme").put("activity", ".MainActivity").put("extra", "shortcut_action")
            .put("target", "page:me-profile/sync").put("caption", "Open Cloud Me > Profile > Sync").put("missing", "Cloud Me is not installed")
    }

    /** The link a bottom-nav section is: `connect` and `sync`; null for any other section. */
    fun declFor(section: String?): JSONObject? = when (section) { "connect" -> decl; "sync" -> syncDecl; else -> null }

    /** Opens the link of [section] in Cloud Me; false (with the declared toast) when Cloud Me is not installed, so the link page stays. */
    fun open(ctx: android.content.Context, section: String?): Boolean {
        val d = declFor(section) ?: return false
        return runCatching { ctx.startActivity(intent(d)); true }.getOrElse { android.widget.Toast.makeText(ctx, d.optString("missing"), android.widget.Toast.LENGTH_SHORT).show(); false }
    }

    fun intent(d: JSONObject): Intent {
        val pkg = d.optString("package"); val act = d.optString("activity")
        return Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            .setComponent(ComponentName(pkg, if (act.startsWith(".")) pkg + act else act))
            .putExtra(d.optString("extra"), d.optString("target")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }
}

@Composable
fun ConnectLinkRow(section: String? = "connect") {
    val d = ConnectLink.declFor(section) ?: return
    val ctx = LocalContext.current
    Text(
        d.optString("caption"),
        Modifier.fillMaxWidth().testTag(if (section == "sync") "account:sync-link" else "account:connect-link")
            .clickable { ConnectLink.open(ctx, section) }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        color = com.diegonmarcos.superapp.uikit.LocalKitPalette.current.accent,
    )
}
