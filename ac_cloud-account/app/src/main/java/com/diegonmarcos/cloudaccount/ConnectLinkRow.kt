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
 * #2091 P7 the link to Cloud Me > Configs > Profile > Connect (ui.connect_link), drawn above every page. Every Account page stays;
 * sign-in, repo keys, repos and the drive connections are Cloud Me's now. Package, activity, extra name, target and labels are declared.
 */
object ConnectLink {
    /** Declared in source (not baked as BuildConfig base64: the runtime-data guard); build.json::ui.connect_link is the documented copy, test-account-link-2091.sh (L3) pins them equal. */
    val decl: JSONObject? by lazy {
        JSONObject().put("package", "com.diegonmarcos.cloudme").put("activity", ".MainActivity").put("extra", "shortcut_action")
            .put("target", "page:declarative/connect").put("caption", "Open Cloud Me > Configs > Profile > Connect").put("missing", "Cloud Me is not installed")
    }

    fun intent(d: JSONObject): Intent {
        val pkg = d.optString("package"); val act = d.optString("activity")
        return Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            .setComponent(ComponentName(pkg, if (act.startsWith(".")) pkg + act else act))
            .putExtra(d.optString("extra"), d.optString("target")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }
}

@Composable
fun ConnectLinkRow() {
    val d = ConnectLink.decl ?: return
    val ctx = LocalContext.current
    Text(
        d.optString("caption"),
        Modifier.fillMaxWidth().testTag("account:connect-link")
            .clickable { runCatching { ctx.startActivity(ConnectLink.intent(d)) }.onFailure { android.widget.Toast.makeText(ctx, d.optString("missing"), android.widget.Toast.LENGTH_SHORT).show() } }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        color = com.diegonmarcos.superapp.uikit.LocalKitPalette.current.accent,
    )
}
