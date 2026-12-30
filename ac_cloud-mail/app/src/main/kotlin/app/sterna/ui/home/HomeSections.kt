package app.sterna.ui.home

import com.diegonmarcos.superapp.fleetconfigs.FleetHomeGrid
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Mail
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.RssFeed
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Inbox
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Home
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import app.sterna.ui.itemDescription
import app.sterna.ui.mailNav

/**
 * #2203 Home lists EVERY section of the app's navigation declaration (build.json::ui.sections), the ones on the bar and the ones that left it
 * (Mail, Alerts, Video): the tiles come from the declaration alone, never from a mail session, so Home is never blank while an account is
 * signing in or failing to. [onOpenSection] is the bar's own tap for that section.
 */
internal const val HOME_SECTION_TAG = "home_section"

/** The ids Home does not list: Home itself. */
internal val HOME_SECTIONS_SKIPPED = setOf("home")

/** The section ids Home draws, in the declaration's order. */
internal fun homeSectionIds(declared: List<String> = mailNav.sections.map { it.id }): List<String> =
    declared.filter { it !in HOME_SECTIONS_SKIPPED }

internal fun homeSectionIcon(id: String): ImageVector = when (id) {
    "sender" -> Icons.Filled.Person
    "proj" -> Icons.Filled.Folder
    "pipes" -> Icons.Filled.AccountTree
    "mail" -> Icons.Filled.Mail
    "rss" -> Icons.Filled.RssFeed
    "tasks" -> Icons.Filled.CheckCircle
    "chat" -> Icons.Filled.Chat
    "video" -> Icons.Filled.Videocam
    "contacts" -> Icons.Filled.Contacts
    "intel" -> Icons.Filled.Psychology
    else -> Icons.Filled.Inbox
}

@Composable
internal fun homeSectionTiles(onOpenSection: (String) -> Unit): List<HomeAction> =
    homeSectionIds().map { id -> HomeAction(homeSectionIcon(id), stringResource(itemDescription(id))) { onOpenSection(id) } }

/** #2499 the generated grid of every declared page, the top of Home; a tile opens its section as the bar would. */
@Composable
internal fun homeGridHeader(onOpenSection: (String) -> Unit): @Composable () -> Unit = {
    FleetHomeGrid(mailNav.sections, app.sterna.ui.theme.LocalSternaDarkTheme.current) { onOpenSection(it.section) }
}
