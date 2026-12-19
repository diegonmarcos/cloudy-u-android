package app.sterna.ui.inbox

import androidx.compose.runtime.Composable
import app.sterna.ui.theme.MailMetrics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.Alignment
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.Text
import app.sterna.ui.components.Icon
import androidx.compose.material3.FilterChip
import androidx.compose.material3.AssistChip
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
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
    ListViewFunction.FILTER_ALL -> Icons.Filled.Inbox
    ListViewFunction.FILTER_STARRED -> Icons.Filled.Star
    ListViewFunction.FILTER_UNREAD -> Icons.Filled.Folder
    ListViewFunction.FILTER_UNREAD_MAILS -> Icons.Filled.MarkEmailUnread
    ListViewFunction.FILTER_READ_MAILS -> Icons.Filled.Drafts
    ListViewFunction.FILTER_ATTACHMENTS -> Icons.Filled.AttachFile
    ListViewFunction.FILTER_AUTH_CODES -> Icons.Filled.Key
    ListViewFunction.FILTER_AUTH_LINKS -> Icons.Filled.Link
    ListViewFunction.FILTER_AUTH_ANY -> Icons.Filled.Lock
    ListViewFunction.FILTER_ALERTS -> Icons.Filled.Notifications
    ListViewFunction.FILTER_NO_ALERTS -> Icons.Filled.Label
    else -> Icons.Filled.Checklist
}

/** The functions the chip row shows, in order: every Action, then every Filter that is offered (the Reset entry is the toolbar's alone). */
internal fun chipFunctions(ui: ListViewUi): List<ListViewFunction> =
    ListViewFunction.entries.filter { (it.group == ListViewGroup.ACTIONS || it.group == ListViewGroup.FILTER) && it != ListViewFunction.RESET_DEFAULTS && it.visible(ui) }

/** The ids of the chips drawn as ON: the filters that are set (the Actions are never "on"). Pure. */
internal fun chipSelectedIds(ui: ListViewUi): Set<String> =
    chipFunctions(ui).filter { it.group == ListViewGroup.FILTER && it.isActive(ui) }.map { it.name }.toSet()

/** The tag of one chip in the row (by [ListViewFunction] name), and of the divider between the two groups. */
internal fun listChipTag(fn: ListViewFunction) = "list_chip_${fn.name}"
internal const val LIST_CHIPS_ROW_TAG = "list_chips_row"
internal const val LIST_CHIPS_DIVIDER_TAG = "list_chips_divider"

/**
 * ONE horizontal row, the way Home's quickmarks row is drawn (a sideways-scrolling row of chips, so a small phone never wraps them): the
 * Actions chips, a divider, then the Filters chips. An Action is a plain chip; a Filter is a chip with its own selected state, so any
 * number of them are on at once (AND). Every chip has its icon before its name.
 */
@Composable
internal fun ListActionFilterChips(ui: ListViewUi, actions: ListViewActions, modifier: Modifier = Modifier) {
    val functions = chipFunctions(ui)
    val on = chipSelectedIds(ui)
    val dark = LocalSternaDarkTheme.current
    @Suppress("UNUSED_VARIABLE") val unused = dark
    androidx.compose.foundation.layout.Row(
        modifier.fillMaxWidth().testTag(LIST_CHIPS_ROW_TAG).horizontalScroll(rememberScrollState())
            .padding(horizontal = MailMetrics.s12, vertical = MailMetrics.s4),
        horizontalArrangement = Arrangement.spacedBy(MailMetrics.s8),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        var dividerDrawn = false
        for (fn in functions) {
            if (fn.group == ListViewGroup.FILTER && !dividerDrawn) {
                dividerDrawn = true
                VerticalDivider(Modifier.height(MailMetrics.s24).testTag(LIST_CHIPS_DIVIDER_TAG))
            }
            val icon = @Composable { Icon(fn.chipIcon(), contentDescription = null, modifier = Modifier.size(18.dp)) }
            if (fn.group == ListViewGroup.ACTIONS) {
                AssistChip(onClick = { fn.run(actions) }, label = { Text(fn.text(ui)) }, leadingIcon = icon, modifier = Modifier.testTag(listChipTag(fn)))
            } else {
                FilterChip(selected = fn.name in on, onClick = { fn.run(actions) }, label = { Text(fn.text(ui)) }, leadingIcon = icon, modifier = Modifier.testTag(listChipTag(fn)))
            }
        }
    }
}
