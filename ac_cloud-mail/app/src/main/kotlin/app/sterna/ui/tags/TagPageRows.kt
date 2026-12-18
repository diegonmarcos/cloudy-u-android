package app.sterna.ui.tags

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.sterna.ui.inbox.InboxViewModel
import app.sterna.ui.inbox.TagReadScope
import app.sterna.ui.mailNav
import app.sterna.ui.theme.LocalSternaDarkTheme
import com.diegonmarcos.superapp.navbartop2.NavBarTopSecondRows

/**
 * #2183 the rows of a tag page (Sender, Proj, Pipes), drawn by the fleet's many-rows second row ([NavBarTopSecondRows], the rows are the
 * declared `groups` of the page's section in build.json) over the ONE list the app already has: choosing an option puts the list on that
 * tag's mailboxes ([InboxViewModel.selectTags]) and the page's All | Unread | Read row narrows it ([InboxViewModel.setTagReadScope]).
 */
@Composable
internal fun TagPageRows(spec: TagPageSpec, viewModel: InboxViewModel) {
    val section = mailNav.section(spec.section) ?: return
    val ui by viewModel.state.collectAsStateWithLifecycle()
    var active by rememberSaveable(spec.section) { mutableStateOf(spec.rootId) }
    var read by rememberSaveable(spec.section) { mutableStateOf(TagReadScope.ALL.name) }
    // The page the reader tapped last, in whichever row: the strip reports it, so the first row's title path ends on it (#1982 independent rows).
    var last by rememberSaveable(spec.section) { mutableStateOf(spec.rootId) }
    val state = TagPageState(active, TagReadScope.valueOf(read))
    val ids = remember(state.active, ui.mailboxes) {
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
