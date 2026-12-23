package app.sterna.ui.intel

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import app.sterna.ui.BottomNavBar
import app.sterna.ui.mailNav
import app.sterna.ui.theme.LocalSternaDarkTheme
import com.diegonmarcos.superapp.navbartop2.NavBarTopSecondRows

/**
 * #2214 M9-M11 the Intelligence section's destination: the shared bar, the section's three declared rows on the fleet's
 * many-rows second row ([NavBarTopSecondRows], as ui/tags/TagPageRows.kt draws Sender/Proj/Pipes) and, under them, the
 * picked page. Opened from the first row's dropdown (offBarItem), never from the bottom bar.
 */
@Composable
internal fun IntelRoute(nav: NavController) {
    BottomNavBar(nav = nav, currentRoute = IntelPages.SECTION) {
        val vm: IntelViewModel = viewModel()
        val ui by vm.state.collectAsStateWithLifecycle()
        var page by rememberSaveable { mutableStateOf(IntelPages.FOLDER_DESIGN) }
        LaunchedEffect(page) { vm.open(page) }
        Column {
            IntelPageRows(selected = page, onSelect = { page = it }, onReselect = { vm.refresh(it) })
            Box(Modifier.weight(1f)) {
                IntelPageContent(page = page, ui = ui, onSetCap = vm::setCap, onRetry = { vm.refresh(page) })
            }
        }
    }
}

/** The section's rows: the declared `groups` of build.json's `intel` section, one selected page across the three rows. */
@Composable
internal fun IntelPageRows(selected: String, onSelect: (String) -> Unit, onReselect: (String) -> Unit) {
    val section = mailNav.section(IntelPages.SECTION) ?: return
    val dark = LocalSternaDarkTheme.current
    NavBarTopSecondRows(
        section = section,
        selectedId = selected,
        onSelect = { onSelect(it.id) },
        onReselect = { onReselect(it.id) },
        dark = dark,
        underTopChrome = false,
        surface = mailNav.stripSurface(IntelPages.SECTION, dark),
    )
}
