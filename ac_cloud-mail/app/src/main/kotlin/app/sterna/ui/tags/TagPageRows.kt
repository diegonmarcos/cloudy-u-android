package app.sterna.ui.tags

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.sterna.BuildConfig
import app.sterna.core.jmap.model.Mailbox
import app.sterna.ui.inbox.InboxViewModel
import app.sterna.ui.inbox.TagReadScope
import app.sterna.ui.mailNav
import app.sterna.ui.theme.LocalSternaDarkTheme
import com.diegonmarcos.superapp.bottomnav.NavSection
import com.diegonmarcos.superapp.navbartop2.NavBarTopSecondRows
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/**
 * #2183 the rows of a tag page (Sender, Proj, Pipes), drawn by the fleet's many-rows second row ([NavBarTopSecondRows], the rows are the
 * declared `groups` of the page's section in build.json) over the ONE list the app already has: choosing an option puts the list on that
 * tag's mailboxes ([InboxViewModel.selectTags]) and the page's All | Unread | Read row narrows it ([InboxViewModel.setTagReadScope]).
 */
@Composable
internal fun TagPageRows(declared: TagPageSpec, viewModel: InboxViewModel) {
    val base = mailNav.section(declared.section) ?: return
    val ui by viewModel.state.collectAsStateWithLifecycle()
    // #2488 Sender's rows are generated from the folder tree; Proj and Pipes keep their declared rows.
    val generated = if (declared.section == SenderNav.ALL) remember(base, ui.mailboxes) { senderSection(base, ui.mailboxes) } else null
    LaunchedEffect(generated) { if (generated != null) SenderNavState.section = generated }
    val section = generated ?: base
    val spec = remember(declared, generated) { generated?.let(TagPages::sender) ?: declared }
    var active by rememberSaveable(spec.section) { mutableStateOf(spec.rootId) }
    var read by rememberSaveable(spec.section) { mutableStateOf(TagReadScope.ALL.name) }
    // The page the reader tapped last, in whichever row: the strip reports it, so the first row's title path ends on it (#1982 independent rows).
    var last by rememberSaveable(spec.section) { mutableStateOf(spec.rootId) }
    val state = TagPageState(active, TagReadScope.valueOf(read))
    val ids = remember(spec, state.active, ui.mailboxes) {
        state.tagPick(spec)?.let { resolveTagIds(it, ui.mailboxes) }.orEmpty()
    }
    LaunchedEffect(spec.section, ids) { viewModel.selectTags(spec.section, ids) }
    LaunchedEffect(spec.section, state.read) { viewModel.setTagReadScope(spec.section, state.read) }
    val dark = LocalSternaDarkTheme.current
    NavBarTopSecondRows(
        section = section,
        selectedId = last,
        onSelect = { page ->
            val next = state.picked(spec, page.id)
            active = next.active
            last = page.id
            read = next.read.name
        },
        dark = dark,
        underTopChrome = false,
        surface = mailNav.stripSurface(spec.section, dark),
        selectedIds = state.selectedIds(spec),
    )
}

/** #2488 the declared Sender section filled from the account's mailboxes ([SenderNav]). */
internal fun senderSection(base: NavSection, mailboxes: List<Mailbox>): NavSection =
    SenderNav.section(base, mailboxes.map { SenderFolder(it.id, it.parentId, it.name, it.unreadForList, it.totalEmails) }, senderRowLabels)

/** #2488 the last generated Sender section, for the first row's dropdown and title path. */
internal object SenderNavState {
    var section by mutableStateOf<NavSection?>(null)
}

/** The short row names declared beside the section (build.json::ui.sections sender `row_labels`). */
@OptIn(ExperimentalEncodingApi::class)
private val senderRowLabels: Map<String, String> by lazy {
    Json.parseToJsonElement(Base64.decode(BuildConfig.UI_SECTIONS_B64).decodeToString()).jsonArray.map { it.jsonObject }
        .firstOrNull { it["id"]?.jsonPrimitive?.content == SenderNav.ALL }
        ?.get("row_labels")?.jsonObject?.mapValues { it.value.jsonPrimitive.content }.orEmpty()
}
