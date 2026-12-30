package com.diegonmarcos.cloudme

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.diegonmarcos.superapp.uikit.KitTextButton

/** Read once per process: the outline asset is ~40 KB and identical for every page that shows it. */
private object RepoOutlineAsset {
    @Volatile private var cached: List<RepoNode>? = null
    fun get(ctx: Context, asset: String): List<RepoNode> = cached ?: runCatching {
        RepoOutline.parse(CloudMeApiData.text(ctx, asset))
    }.getOrDefault(emptyList()).also { cached = it }
}

/**
 * Lnktree > Proj > <area>: [areaCode] non-null shows that registry area's projects; null shows every shown area
 * (the full outline the Proj label opens). The tree is the shared [RepoTreeView]; this app supplies the outline, its
 * stored open set ([RepoTreeStore]) and what a leaf opens.
 */
@Composable
fun RepoTreeScreen(areaCode: String?, modifier: Modifier = Modifier, config: RepoTreeConfig = RepoTreeConfig.baked) {
    val ctx = LocalContext.current
    val outline = remember(config.outlineAsset) { RepoOutlineAsset.get(ctx, config.outlineAsset) }
    val roots = remember(outline, areaCode) {
        if (areaCode == null) config.shown(outline) else config.area(outline, areaCode)?.children.orEmpty()
    }
    val store = remember { RepoTreeStore(ctx) }
    // #1323 the scroll position outlives a tab switch: the activity-scoped holder keeps it per area page.
    val listState = LocalLnktreeHolder.current?.list("repo-tree:${areaCode.orEmpty()}") ?: rememberLazyListState()
    RepoTreeView(roots, store::load, store::save, { openRepo(ctx, config.target(it)) }, modifier, listState)
}

/** The whole outline (every shown area), opened by tapping the Proj label. */
@Composable
fun RepoTreeFullDialog(onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).testTag(RepoTreeTags.FULL)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.repo_tree_title), Modifier.weight(1f), fontWeight = FontWeight.Bold, fontSize = 18.sp)
                KitTextButton(onClick = onDismiss, modifier = Modifier.testTag(RepoTreeTags.CLOSE)) { Text(stringResource(R.string.repo_tree_close)) }
            }
            RepoTreeScreen(null, Modifier.weight(1f))
        }
    }
}

private fun openRepo(ctx: Context, target: RepoTarget) {
    val url = when (target) {
        is RepoTarget.App -> {
            val launch = ctx.packageManager.getLaunchIntentForPackage(target.pkg)
            if (launch != null) { ctx.startActivity(launch); return }
            target.fallbackUrl
        }
        is RepoTarget.Url -> target.url
    }
    if (url.isBlank()) return
    try {
        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: ActivityNotFoundException) { }
}
