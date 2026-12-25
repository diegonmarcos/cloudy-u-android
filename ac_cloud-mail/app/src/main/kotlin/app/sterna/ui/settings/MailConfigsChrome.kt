package app.sterna.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.sterna.R
import app.sterna.core.data.account.StoredAccount
import app.sterna.ui.components.Icon
import app.sterna.ui.components.IconButton
import app.sterna.ui.theme.LocalSternaDarkTheme
import app.sterna.ui.theme.MailMetrics
import com.diegonmarcos.superapp.navbartop2.NavBarTopSecondRow

internal object ConfigTags {
    const val ACCOUNTS = "mailcfg_accounts"
    const val SYNC_LINE = "mailcfg_sync_line"
    const val MANAGE = "mailcfg_manage"
    const val ADD = "mailcfg_add"
    fun parent(p: ConfigParent) = "mailcfg_parent_" + p.name
    fun account(id: String) = "mailcfg_account_$id"
}

/** What a dot says, from the account's real state: signed in and checking, last check failed, needs sign-in, nothing observed yet. */
internal enum class AccountDot(val says: String, val color: Color) {
    OK("connected", Color(0xFF51CF66)),
    ERROR("last check failed", Color(0xFFFCC419)),
    SIGN_IN("sign-in needed", Color(0xFFFF6B6B)),
    UNKNOWN("not checked yet", Color(0xFF8A93A3)),
}

internal data class AccountChip(val id: String, val label: String, val unread: Int?, val dot: AccountDot)

/** The header, the parent split, the Accounts row (Cloud Mail configs) and the named rows. */
@Composable
internal fun MailConfigsChrome(
    page: ConfigPage,
    accounts: List<AccountChip>,
    selectedId: String?,
    syncLine: String,
    onBack: () -> Unit,
    onParent: (ConfigParent) -> Unit,
    onPage: (ConfigPage) -> Unit,
    onSelectAccount: (String) -> Unit,
    onOpen: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val parent = parentOf(page)
    val scheme = MaterialTheme.colorScheme
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.settings_back)) }
            val row = page.row.ifEmpty { "Default" }
            Text("Configs / $row / ${page.label}", style = MaterialTheme.typography.titleSmall, maxLines = 1)
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = MailMetrics.s12), horizontalArrangement = Arrangement.spacedBy(MailMetrics.s10)) {
            ConfigParent.entries.forEach { p ->
                val on = p == parent
                val shape = RoundedCornerShape(MailMetrics.s18)
                Column(
                    Modifier.weight(1f).clip(shape).background(if (on) scheme.primary else scheme.surfaceVariant)
                        .clickable(role = Role.Tab) { onParent(p) }.padding(vertical = MailMetrics.s6).testTag(ConfigTags.parent(p)),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    val ink = if (on) scheme.onPrimary else scheme.onSurfaceVariant
                    Text(p.label, color = ink, style = MaterialTheme.typography.labelLarge)
                    Text(p.sub, color = ink, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        if (parent == ConfigParent.APP) {
            AccountsRow(accounts, selectedId, onSelectAccount, onOpen)
            Text(
                syncLine, style = MaterialTheme.typography.labelSmall, color = scheme.primary,
                modifier = Modifier.padding(horizontal = MailMetrics.s16).testTag(ConfigTags.SYNC_LINE),
            )
        }
        NavBarTopSecondRow(
            pages = stripPages(parent, selectedId == RSS_ACCOUNT_ID),
            selectedId = page.id,
            onSelect = { p -> if (p.enabled) (APP_PAGES + DEFAULT_PAGES).firstOrNull { it.id == p.id }?.let(onPage) },
            onReselect = { p -> (APP_PAGES + DEFAULT_PAGES).firstOrNull { it.id == p.id }?.let(onPage) },
            dark = LocalSternaDarkTheme.current,
            underTopChrome = false,
            compact = false,
            hidden = false,
        )
    }
}

/** Every account as a chip (dot, name, unread), then Manage accounts and Add account. */
@Composable
internal fun AccountsRow(accounts: List<AccountChip>, selectedId: String?, onSelect: (String) -> Unit, onOpen: (String) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(MailMetrics.s14)
    var add by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = MailMetrics.s10, vertical = MailMetrics.s6).clip(shape).background(scheme.secondaryContainer)
            .horizontalScroll(rememberScrollState()).padding(horizontal = MailMetrics.s10).testTag(ConfigTags.ACCOUNTS),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MailMetrics.s6),
    ) {
        Text("Accounts |", style = MaterialTheme.typography.titleSmall, color = scheme.onSecondaryContainer)
        accounts.forEach { a ->
            val on = a.id == selectedId
            Row(
                Modifier.clip(shape).then(if (on) Modifier.border(MailMetrics.hair, scheme.primary, shape) else Modifier)
                    .clickable(role = Role.Tab) { onSelect(a.id) }.padding(horizontal = MailMetrics.s10, vertical = MailMetrics.s10)
                    .semantics { contentDescription = "${a.label}, ${a.dot.says}" + (if (on) ", selected" else "") }
                    .testTag(ConfigTags.account(a.id)),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(MailMetrics.s6),
            ) {
                Box(Modifier.size(MailMetrics.s10).clip(CircleShape).background(a.dot.color))
                Text(a.label, style = MaterialTheme.typography.labelMedium, color = scheme.onSecondaryContainer)
                if (a.unread != null && a.unread > 0) Text(
                    a.unread.toString(), style = MaterialTheme.typography.labelSmall, color = scheme.onPrimary,
                    modifier = Modifier.clip(shape).background(scheme.primary).padding(horizontal = MailMetrics.s6),
                )
            }
        }
        Chip("Manage accounts", ConfigTags.MANAGE) { onOpen("accounts") }
        Box {
            Chip("+ Add account", ConfigTags.ADD) { add = true }
            DropdownMenu(expanded = add, onDismissRequest = { add = false }) {
                listOf("JMAP" to "addAccount", "IMAP/SMTP" to "addAccount", "RSS" to "alertAccounts", "Alias" to "identities").forEach { (label, route) ->
                    DropdownMenuItem(text = { Text(label) }, onClick = { add = false; onOpen(route) })
                }
            }
        }
    }
}

@Composable
private fun Chip(label: String, tag: String, onClick: () -> Unit) {
    Text(
        label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSecondaryContainer,
        modifier = Modifier.clip(RoundedCornerShape(MailMetrics.s14)).clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = MailMetrics.s10, vertical = MailMetrics.s10).testTag(tag),
    )
}
