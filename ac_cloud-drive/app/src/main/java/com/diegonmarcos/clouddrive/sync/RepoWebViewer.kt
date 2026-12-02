package com.diegonmarcos.clouddrive.sync

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.WebView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.diegonmarcos.clouddrive.R
import com.diegonmarcos.clouddrive.ui.DriveMetrics
import com.diegonmarcos.clouddrive.ui.DriveTags
import com.diegonmarcos.cloudlib.web.CloudWeb
import com.diegonmarcos.cloudlib.web.CloudWebClient
import com.diegonmarcos.cloudlib.web.WebProfile
import com.diegonmarcos.superapp.bottomnav.ChromeBarVisibility
import com.diegonmarcos.superapp.bottomnav.ChromeWebScroll
import com.diegonmarcos.superapp.bottomnav.LocalNavChromeCollapse

/** #1395 the menu of the repository web viewer, in order; pure so RepoWebViewerTest pins it. */
object RepoWebMenu {
    enum class Item { OTHER_BROWSER, CHROME, COPY, SHARE, RELOAD }
    val ORDER = listOf(Item.OTHER_BROWSER, Item.CHROME, Item.COPY, Item.SHARE, Item.RELOAD)

    /** #2045 the test tag of the viewer's bar (close, title, menu), the bar that hides on a downward scroll. */
    const val BAR = "sync_git_storage_web_bar"

    /** The system chooser over every app that views [url] (never this viewer). */
    fun chooser(url: String, title: String): Intent =
        Intent.createChooser(Intent(Intent.ACTION_VIEW, Uri.parse(url)), title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun share(url: String, title: String): Intent =
        Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, url), title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}

/**
 * #1395 Git ▸ Open repo on web, IN the app: libs:web-core's CloudWeb with the BROWSER profile (the fleet's one web view, not a
 * fork), full screen; a top-right ⋮ menu (Open in another browser, Open in Chrome, Copy link, Share, Reload); Back closes it.
 *
 * #2045 the viewer's bar hides on a downward scroll of the page and comes back on an upward one, like the nav chrome of every other page:
 * the WebView's scroll feeds the shell's ONE chrome collapse (LocalNavChromeCollapse reaches the dialog's composition; no page owns a
 * second one, ChromeScrollGuardTest) through libs:bottomnav ChromeWebScroll, and the viewer's bar follows its first row. The chrome is
 * restored when the viewer opens and when it closes, so the app's bars under it never stay hidden. Never setOnTouchListener /
 * setOnScrollChangeListener on the WebView: the bridge holds both slots (cloud-android-webview-chrome-guard.py).
 */
@Composable
fun RepoWebViewer(url: String, onClose: () -> Unit) {
    val ctx = LocalContext.current
    var web by remember { mutableStateOf<WebView?>(null) }
    var title by remember { mutableStateOf(url) }
    var menu by remember { mutableStateOf(false) }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        BackHandler(onBack = onClose)
        val collapse = LocalNavChromeCollapse.current
        DisposableEffect(collapse) {
            collapse?.restore()
            onDispose { collapse?.restore() }
        }
        Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).systemBarsPadding().testTag(DriveTags.SYNC_GIT_STORAGE + "_web")) {
            ChromeBarVisibility(hidden = collapse?.firstRowVisible == false) {
            Row(Modifier.fillMaxWidth().padding(horizontal = DriveMetrics.gap).testTag(RepoWebMenu.BAR), verticalAlignment = Alignment.CenterVertically) {
                com.diegonmarcos.clouddrive.ui.IslandAction(Icons.Filled.Close, stringResource(R.string.repo_status_window_close)) { onClose() }
                Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Box {
                    Box(Modifier.testTag(DriveTags.SYNC_GIT_STORAGE + "_web_menu")) { com.diegonmarcos.clouddrive.ui.IslandAction(Icons.Filled.MoreVert, stringResource(R.string.repo_web_menu)) { menu = true } }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        val current = web?.url ?: url
                        RepoWebMenu.ORDER.forEach { item ->
                            DropdownMenuItem(
                                text = { Text(stringResource(when (item) {
                                    RepoWebMenu.Item.OTHER_BROWSER -> R.string.repo_web_other_browser
                                    RepoWebMenu.Item.CHROME -> R.string.repo_web_chrome
                                    RepoWebMenu.Item.COPY -> R.string.repo_web_copy
                                    RepoWebMenu.Item.SHARE -> R.string.repo_web_share
                                    RepoWebMenu.Item.RELOAD -> R.string.repo_web_reload
                                })) },
                                onClick = {
                                    menu = false
                                    when (item) {
                                        RepoWebMenu.Item.OTHER_BROWSER -> runCatching { ctx.startActivity(RepoWebMenu.chooser(current, ctx.getString(R.string.repo_web_other_browser))) }
                                        RepoWebMenu.Item.CHROME -> CloudWeb.openInCloudBrowser(ctx, current)
                                        RepoWebMenu.Item.COPY -> ctx.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("url", current))
                                        RepoWebMenu.Item.SHARE -> runCatching { ctx.startActivity(RepoWebMenu.share(current, ctx.getString(R.string.repo_web_share))) }
                                        RepoWebMenu.Item.RELOAD -> web?.reload()
                                    }
                                },
                                modifier = Modifier.testTag(DriveTags.SYNC_GIT_STORAGE + "_web_" + item.name.lowercase()),
                            )
                        }
                    }
                }
            }
            }
            AndroidView(
                factory = { c: Context ->
                    CloudWeb.create(c, WebProfile.BROWSER).apply {
                        webViewClient = object : CloudWebClient(WebProfile.BROWSER) {
                            override fun onPageFinished(view: WebView?, u: String?) {
                                super.onPageFinished(view, u)
                                view?.title?.takeIf { it.isNotBlank() }?.let { title = it }
                                view?.let { ChromeWebScroll.inject(it) }   // #2045 the inner-scroller reporter, in every loaded page
                            }

                            override fun onRecovered(dead: WebView, fresh: WebView?) { if (fresh != null) { web = fresh; ChromeWebScroll.attach(fresh, collapse) } }
                        }
                        // the bridge's JavaScript interface must exist BEFORE the first load: one added later only reaches pages loaded after it
                        ChromeWebScroll.attach(this, collapse)
                        loadUrl(url)
                    }.also { web = it }
                },
                update = { ChromeWebScroll.attach(web ?: it, collapse) },
                onRelease = { it.destroy() },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}
