package app.sterna.ui.inbox

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.sterna.R
import app.sterna.ui.mailNav
import app.sterna.ui.theme.LocalSternaDarkTheme
import com.diegonmarcos.superapp.bottomnav.NavGroup
import com.diegonmarcos.superapp.bottomnav.NavPage
import com.diegonmarcos.superapp.bottomnav.NavSection
import com.diegonmarcos.superapp.bottomnav.SecondRowMode
import com.diegonmarcos.superapp.navbartop2.NavBarTopSecondRows
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MarkEmailUnread
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Inbox
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Label
import androidx.compose.material.icons.filled.Drafts
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Refresh

/**
 * #2204 the second block of the list's top navigation shows the list's own controls, as icon + name chips: the Actions, then the Filters.
 * Both come from [ListViewFunction], the ONE declaration the toolbar icons and the overflow menu already walk, so the three can never
 * disagree. The filters are MULTI-select: each chip is on or off by itself (the shared strip's `selectedIds`) and they combine with AND.
 * The account's folders stay one tap away: the side menu tree, the drawer, and the Proj and Pipes pages.
 */

/** The catalog icon name (libs:ui-icons) of a function's chip. */
internal fun ListViewFunction.chipIconName(): String = when (this) {
    ListViewFunction.ACTION_SELECT_ALL -> "checklist"
    ListViewFunction.ACTION_MARK_READ -> "mail"
    ListViewFunction.ACTION_MARK_UNREAD -> "mark_email_unread"
    ListViewFunction.ACTION_IMPORTANT -> "star"
    ListViewFunction.ACTION_ARCHIVE -> "archive"
    ListViewFunction.ACTION_MOVE_TO_BIN -> "delete"
    ListViewFunction.FILTER_ALL -> "inbox"
    ListViewFunction.FILTER_STARRED -> "star"
    ListViewFunction.FILTER_UNREAD -> "folder"
    ListViewFunction.FILTER_UNREAD_MAILS -> "mark_email_unread"
    ListViewFunction.FILTER_READ_MAILS -> "drafts"
    ListViewFunction.FILTER_ATTACHMENTS -> "attach_file"
    ListViewFunction.FILTER_AUTH_CODES -> "key"
    ListViewFunction.FILTER_AUTH_LINKS -> "link"
    ListViewFunction.FILTER_AUTH_ANY -> "lock"
    ListViewFunction.FILTER_ALERTS -> "notifications"
    ListViewFunction.FILTER_NO_ALERTS -> "label"
    ListViewFunction.RESET_DEFAULTS -> "restart_alt"
    ListViewFunction.GROUP_SUBJECT, ListViewFunction.GROUP_SENDER, ListViewFunction.GROUP_DOMAIN, ListViewFunction.GROUP_NONE -> "tabs"
    ListViewFunction.RANK_NEWEST, ListViewFunction.RANK_SENDER, ListViewFunction.RANK_SUBJECT -> "chart"
}

/** The same icon as a vector, for the overflow menu's Actions rows. */
internal fun ListViewFunction.chipIcon(): ImageVector = when (this) {
    ListViewFunction.ACTION_SELECT_ALL -> Icons.Filled.Checklist
    ListViewFunction.ACTION_MARK_READ -> Icons.Filled.DoneAll
    ListViewFunction.ACTION_MARK_UNREAD -> Icons.Filled.MarkEmailUnread
    ListViewFunction.ACTION_IMPORTANT -> Icons.Filled.Star
    ListViewFunction.ACTION_ARCHIVE -> Icons.Filled.Archive
    ListViewFunction.ACTION_MOVE_TO_BIN -> Icons.Filled.Delete
    else -> Icons.Filled.Checklist
}

/** The functions the chip row shows, in order: every Action, then every Filter that is offered (the Reset entry is the toolbar's alone). */
internal fun chipFunctions(ui: ListViewUi): List<ListViewFunction> =
    ListViewFunction.entries.filter { (it.group == ListViewGroup.ACTIONS || it.group == ListViewGroup.FILTER) && it != ListViewFunction.RESET_DEFAULTS && it.visible(ui) }

/** The ids of the chips drawn as ON: the filters that are set (the Actions are never "on"). Pure. */
internal fun chipSelectedIds(ui: ListViewUi): Set<String> =
    chipFunctions(ui).filter { it.group == ListViewGroup.FILTER && it.isActive(ui) }.map { it.name }.toSet()

@Composable
internal fun ListActionFilterChips(ui: ListViewUi, actions: ListViewActions, modifier: Modifier = Modifier) {
    val functions = chipFunctions(ui)
    val labels = functions.associateWith { it.text(ui) }
    val actionsLabel = stringResource(R.string.list_actions)
    val filtersLabel = stringResource(R.string.list_filter)
    val section = remember(functions, labels, actionsLabel, filtersLabel) {
        fun page(fn: ListViewFunction) = NavPage(fn.name, labels.getValue(fn), fn.chipIconName())
        val acts = functions.filter { it.group == ListViewGroup.ACTIONS }.map(::page)
        val filts = functions.filter { it.group == ListViewGroup.FILTER }.map(::page)
        NavSection("list-chips", actionsLabel, "checklist", acts + filts, rows = SecondRowMode.ManyRows,
            groups = listOf(NavGroup("actions", actionsLabel, acts, "checklist"), NavGroup("filters", filtersLabel, filts, "checklist")))
    }
    val dark = LocalSternaDarkTheme.current
    NavBarTopSecondRows(
        section = section,
        selectedId = null,
        onSelect = { page -> ListViewFunction.valueOf(page.id).run(actions) },
        modifier = modifier,
        dark = dark,
        underTopChrome = false,
        surface = mailNav.stripSurface("mail", dark),
        selectedIds = chipSelectedIds(ui),
    )
}
