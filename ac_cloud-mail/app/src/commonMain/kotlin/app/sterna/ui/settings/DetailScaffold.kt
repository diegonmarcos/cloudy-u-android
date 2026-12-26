package app.sterna.ui.settings

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import app.sterna.ui.components.Icon
import app.sterna.ui.components.IconButton
import app.sterna.ui.theme.MailMetrics
import com.diegonmarcos.fleet.platform.fleetString
import com.diegonmarcos.superapp.bottomnav.ChromeBarVisibility
import com.diegonmarcos.superapp.uiicons.UiIcons

/** True while a page is drawn under the Configs chrome: [DetailScaffold] then draws no bar of its own. */
internal val LocalEmbeddedDetail = staticCompositionLocalOf { false }

/** Shared scaffold for the hub and detail screens: a [LargeTopAppBar] that collapses on scroll,
 *  matching the inbox pattern (DESIGN.md). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DetailScaffold(
    title: String,
    onBack: () -> Unit,
    content: @Composable (PaddingValues) -> Unit,
) {
    // #2406 under the Configs chrome the page has no bar of its own: the chrome carries Back and the page's name.
    if (LocalEmbeddedDetail.current) {
        Scaffold(contentWindowInsets = WindowInsets.navigationBars, content = content)
        return
    }
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            ChromeBarVisibility { LargeTopAppBar(
                title = {
                    // 16dp mirrors the platform's start inset (#146). No maxLines, no overflow,
                    // no softWrap = false: this title is the account address when the name field is
                    // empty, and an ellipsised address is unreadable.
                    Text(
                        title,
                        modifier = Modifier.padding(end = MailMetrics.s16),
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(UiIcons.filledMirrored("ArrowBack"), contentDescription = fleetString("settings_back"))
                    }
                },
                scrollBehavior = scrollBehavior,
            ) }
        },
        content = content,
    )
}
