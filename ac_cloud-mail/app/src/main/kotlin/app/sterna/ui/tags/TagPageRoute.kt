package app.sterna.ui.tags

import android.app.Application
import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.withResumed
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import app.sterna.container
import app.sterna.core.data.account.StoredAccount
import app.sterna.ui.BottomNavBar
import app.sterna.ui.PaneConversion
import app.sterna.ui.PaneSplit
import app.sterna.ui.inbox.InboxScreen
import app.sterna.ui.inbox.InboxViewModel
import app.sterna.ui.inbox.MessageAnchor
import app.sterna.ui.inbox.ReadingPane
import app.sterna.ui.navigateOnce

/**
 * #2183 a tag page's destination (Sender, Proj, Pipes): the bar, the page's rows ([TagPageRows]) and, under them, the app's ONE list
 * ([InboxScreen]) on the INBOX entry's view model, so the reader pages over exactly what this page shows. The wiring is the Mail route's own.
 */
@Composable
internal fun TagPageRoute(
    nav: NavController,
    entry: NavBackStackEntry,
    route: String,
    spec: TagPageSpec,
    panes: PaneSplit?,
    accounts: List<StoredAccount>,
    currentAccountId: String,
    onSwitchAccount: (String) -> Unit,
) {
    val navContext = LocalContext.current
    BottomNavBar(nav = nav, currentRoute = route) {
        val inboxViewModel: InboxViewModel = viewModel(nav.getBackStackEntry("inbox"))
        val pane by inboxViewModel.readingPane.collectAsStateWithLifecycle()
        val anchor = pane.anchor
        if (PaneConversion.paneToReader(panes != null, anchor != null) && anchor != null) {
            LaunchedEffect(anchor) {
                entry.lifecycle.withResumed {
                    entry.navigateOnce { nav.navigate(anchor.toRoute(Uri::encode)) }
                    inboxViewModel.closePane()
                    inboxViewModel.onEmailOpened(anchor.emailId)
                }
            }
        }
        Column {
            TagPageRows(spec, inboxViewModel)
            Box(Modifier.weight(1f)) {
                InboxScreen(
                    onOpenEmail = { id, accountId, index, fromSearch ->
                        (navContext.applicationContext as Application).container.mailRepository.preloadReader(accountId, id)
                        val opened = MessageAnchor(id, accountId, if (fromSearch) "search" else "list", index, null)
                        if (panes != null) inboxViewModel.openInPane(opened)
                        else entry.navigateOnce { nav.navigate(opened.toRoute(Uri::encode)) }
                    },
                    onOpenThreadMessage = { id, accountId, threadKey, index ->
                        val opened = MessageAnchor(id, accountId, "thread", index, threadKey.encode())
                        if (panes != null) inboxViewModel.openInPane(opened)
                        else entry.navigateOnce { nav.navigate(opened.toRoute(Uri::encode)) }
                    },
                    onCompose = { entry.navigateOnce { nav.navigate("compose") } },
                    onReopenDraft = { nav.navigate("compose?restore=true") },
                    onEditDraft = { id, accountId ->
                        entry.navigateOnce {
                            nav.navigate("compose?draftId=${Uri.encode(id)}&accountId=${Uri.encode(accountId.orEmpty())}")
                        }
                    },
                    onOpenSettings = { entry.navigateOnce { nav.navigate("settings") } },
                    onOpenSync = { entry.navigateOnce { nav.navigate("sync") } },
                    onOpenHome = { entry.navigateOnce { nav.navigate("home") } },
                    onOpenSearch = { q -> entry.navigateOnce { nav.navigate("search?q=${Uri.encode(q)}") } },
                    onOpenStarred = { entry.navigateOnce { nav.navigate("search?flagged=true") } },
                    onOpenAssigned = { entry.navigateOnce { nav.navigate("assigned") } },
                    onOpenScheduled = { entry.navigateOnce { nav.navigate("scheduled") } },
                    onOpenSnoozed = { entry.navigateOnce { nav.navigate("snoozed") } },
                    onOpenOutbox = { entry.navigateOnce { nav.navigate("outbox") } },
                    onOpenMailBySender = { entry.navigateOnce { nav.navigate("bysender") } },
                    accounts = accounts,
                    currentAccountId = currentAccountId,
                    onSwitchAccount = onSwitchAccount,
                    onOpenAccountSettings = { id -> entry.navigateOnce { nav.navigate("settings?accountId=$id") } },
                    viewModel = inboxViewModel,
                    panes = panes,
                    detail = panes?.let {
                        {
                            ReadingPane(
                                state = pane,
                                inboxViewModel = inboxViewModel,
                                onReply = { mode, replyToId, replyAccountId ->
                                    entry.navigateOnce {
                                        val accountArg = replyAccountId?.let { "&accountId=${Uri.encode(it)}" }.orEmpty()
                                        nav.navigate("compose?replyTo=${Uri.encode(replyToId)}&mode=$mode$accountArg")
                                    }
                                },
                                onComposeTo = { address ->
                                    entry.navigateOnce { nav.navigate("compose?to=${Uri.encode(address)}") }
                                },
                            )
                        }
                    },
                )
            }
        }
    }
}
