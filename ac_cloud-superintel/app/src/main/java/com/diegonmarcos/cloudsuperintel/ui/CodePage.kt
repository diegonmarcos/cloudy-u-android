package com.diegonmarcos.cloudsuperintel.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.diegonmarcos.cloudsuperintel.CodeLink
import com.diegonmarcos.cloudsuperintel.CodeLinks
import com.diegonmarcos.cloudsuperintel.res.Res
import com.diegonmarcos.cloudsuperintel.res.code_missing
import com.diegonmarcos.cloudsuperintel.res.code_opens

/** The test tags of the Code section. */
object CodeTags {
    const val PAGE = "code_page"
    const val LINK = "code_link_"
}

/** #2503 Open one declared Cloud Code page; false when Cloud Code is not installed (nothing else claims the link). */
internal fun openCodeLink(ctx: Context, app: String, link: String): Boolean = app.isNotBlank() && runCatching {
    ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link)).setPackage(app).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}.isSuccess

private fun installed(ctx: Context, app: String): Boolean = runCatching { ctx.packageManager.getPackageInfo(app, 0) }.isSuccess

/** #2503 Code: one row per Cloud Code page with its sub-pages under it; [current] is the page the strip marks. */
@Composable
fun CodePage(code: CodeLinks, current: String, modifier: Modifier = Modifier, opens: StringResource = Res.string.code_opens, missing: StringResource = Res.string.code_missing) {
    val ctx = LocalContext.current
    // Installing Cloud Code happens outside the app: look again each time the window gets the focus back.
    val focused = LocalWindowInfo.current.isWindowFocused
    val there = remember(focused, code.app) { installed(ctx, code.app) }
    val dim = MaterialTheme.colorScheme.onSurfaceVariant
    Column(modifier.verticalScroll(rememberScrollState()).padding(16.dp).testTag(CodeTags.PAGE), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            stringResource(if (there) opens else missing),
            style = MaterialTheme.typography.bodySmall,
            color = if (there) dim else MaterialTheme.colorScheme.error,
        )
        code.pages.forEach { p ->
            CodeRow(p, p.id == current, there, 0) { openCodeLink(ctx, code.app, p.link) }
            p.children.forEach { c -> CodeRow(c, false, there, 1) { openCodeLink(ctx, code.app, c.link) } }
        }
    }
}

@Composable
private fun CodeRow(link: CodeLink, marked: Boolean, enabled: Boolean, depth: Int, open: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = open).padding(start = (depth * 24).dp, top = 8.dp, bottom = 8.dp).testTag(CodeTags.LINK + link.id)) {
        Text(
            link.label,
            style = if (depth == 0) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium,
            fontWeight = if (marked) FontWeight.Bold else null,
            color = if (marked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        )
        Text(link.link, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
