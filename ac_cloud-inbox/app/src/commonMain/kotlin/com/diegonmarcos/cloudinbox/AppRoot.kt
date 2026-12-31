package com.diegonmarcos.cloudinbox

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.LocalAppPlatform
import com.diegonmarcos.superapp.bottomnav.NavDecl
import com.diegonmarcos.superapp.bottomnav.islandEntries
import com.diegonmarcos.superapp.bottomnav.rememberAccountLauncher
import com.diegonmarcos.superapp.fleetconfigs.FleetConfigsPage
import com.diegonmarcos.superapp.fleetconfigs.FleetConfigsScreen
import com.diegonmarcos.superapp.navbarbottom.NavBarBottom
import com.diegonmarcos.superapp.navbartop1.HierarchyEntry
import com.diegonmarcos.superapp.navbartop1.NavBarTopFirstRowScaffold
import kotlinx.coroutines.delay

internal val Panel = Color(0xFF151B2E)
internal val Muted = Color(0xFF8A93AD)
internal val Accent = Color(0xFFA78BFA)

/** What is on screen: the section of the bottom bar and, over it, one conversation. */
internal class Screen(start: String) {
    var section by mutableStateOf(start)
    var open by mutableStateOf<Conversation?>(null)
    var archive by mutableStateOf(false)
    var filter by mutableStateOf(Filter.ALL)
    var searching by mutableStateOf(false)
    var query by mutableStateOf("")
    var workspace by mutableStateOf("")

    fun go(to: String) {
        section = to
        open = null
    }
}

/** THE root on both targets. There is no sign-in gate: the app opens on the inbox with or without an account. */
@Composable
fun AppRoot(
    platform: AppPlatform,
    start: String?,
    push: PushDoor? = null,
    signIn: SignInDoor? = null,
    keys: CryptoDoor? = null,
    calls: Calls? = null,
) {
    CompositionLocalProvider(LocalAppPlatform provides platform) {
        MaterialTheme(darkColorScheme(primary = Accent, background = Color(0xFF0B1020), surface = Color(0xFF0B1020), surfaceContainer = Panel)) {
            Shell(platform, start, push, signIn, keys, calls)
        }
    }
}

@Composable
private fun Shell(platform: AppPlatform, start: String?, push: PushDoor?, signIn: SignInDoor?, keys: CryptoDoor?, calls: Calls?) {
    val decl = remember { NavDecl.parse(AppConfig.SECTIONS, AppConfig.BOTTOM_NAV, AppConfig.DEFAULT_SECTION) }
    val model = remember { Inbox(platform, networks(AppConfig.NETWORKS, DEPLOYED_SERVICES), push = push, signIn = signIn, keys = keys, calls = calls) }
    val screen = remember { Screen(start?.takeIf { decl.section(it) != null } ?: AppConfig.DEFAULT_SECTION) }
    var configs by remember { mutableStateOf(false) }

    LaunchedEffect(model) {
        while (true) {
            model.refresh()
            delay(15_000)
        }
    }

    val section = decl.section(screen.section)
    NavBarTopFirstRowScaffold(
        title = screen.open?.name ?: section?.label.orEmpty(),
        hierarchy = listOf(HierarchyEntry(screen.section, section?.label.orEmpty(), 0, screen.section, selected = true)),
        sections = decl.sections,
        leaf = screen.open?.name,
        onNavigate = { screen.go(it.sectionId) },
        onAccount = rememberAccountLauncher(),
        onConfigs = { configs = true },
        modifier = Modifier.background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.displayCutout)),
    ) {
        Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
            model.calls?.let { CallPanel(it) }
            VerifyPanel(model)
            Box(Modifier.weight(1f)) {
                val open = screen.open
                if (open != null) ConversationScreen(model, screen, open) else when (screen.section) {
                    "workspaces" -> WorkspacesScreen(model, screen)
                    "home" -> HomeScreen(decl) { screen.go(it) }
                    "accounts" -> AccountsScreen(model, screen)
                    "spaces" -> SpacesScreen(model, screen)
                    else -> MessagesScreen(model, screen)
                }
            }
            if (screen.open == null) BottomBar(decl, model, screen) { configs = true }
        }
    }
    if (configs) FleetConfigsScreen(FleetConfigsPage.General, dark = true, onDismiss = { configs = false }, onAppConfigs = { configs = false })
}

/** Filters, the declared bar, Actions. Each side button drops a card up above itself. */
@Composable
private fun BottomBar(decl: NavDecl, model: Inbox, screen: Screen, onSettings: () -> Unit) {
    var filters by remember { mutableStateOf(false) }
    var actions by remember { mutableStateOf(false) }
    Row(Modifier.navigationBarsPadding().padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        SideButton("≡", "Filters", "side_filters", { filters = true }) {
            DropUp(filters, { filters = false }) {
                Filter.entries.forEach { f ->
                    Entry(f.label, "filter_${f.name.lowercase()}", f == screen.filter) {
                        screen.filter = f
                        screen.go("messages")
                        filters = false
                    }
                }
            }
        }
        // The weight sits on a Box: NavBarBottom puts its modifier inside its visibility wrapper, where a weight is ignored and the
        // bar takes the whole row, leaving no width for the Actions button.
        Box(Modifier.weight(1f)) { NavBarBottom(decl.islandEntries(), screen.section, { screen.go(it.id) }, dark = true) }
        SideButton("⋮", "Actions", "side_actions", { actions = true }) {
            DropUp(actions, { actions = false }) {
                actions(model.spaces + model.workspaces.filter { it.account != "matrix" }).forEach { a ->
                    Entry(a.label, "action_${a.tag}") {
                        actions = false
                        if (a.tag == "settings") {
                            onSettings()
                        } else {
                            if (a.tag == "search") screen.searching = true
                            screen.workspace = a.workspace
                            screen.archive = a.archive
                            screen.go("messages")
                        }
                    }
                }
            }
        }
    }
}

/** The one card of both side buttons; it opens above its button, on the button's side. */
@Composable
private fun DropUp(open: Boolean, onClose: () -> Unit, entries: @Composable () -> Unit) {
    DropdownMenu(open, onClose, shape = RoundedCornerShape(18.dp), containerColor = Panel) { entries() }
}

@Composable
private fun Entry(label: String, tag: String, checked: Boolean = false, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(label) },
        onClick = onClick,
        modifier = Modifier.padding(horizontal = 6.dp).clip(RoundedCornerShape(12.dp))
            .background(if (checked) Color(0xFF1D2540) else Color.Transparent).testTag(tag),
        leadingIcon = { Text(if (checked) "✓" else "") },
    )
}

@Composable
private fun SideButton(glyph: String, label: String, tag: String, onClick: () -> Unit, menu: @Composable () -> Unit) {
    Box {
        Column(
            Modifier.size(48.dp).clip(CircleShape).background(Panel).clickable(onClickLabel = label, onClick = onClick).testTag(tag),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(glyph, Modifier.padding(top = 2.dp), style = MaterialTheme.typography.titleMedium)
            Text(label, color = Muted, style = MaterialTheme.typography.labelSmall)
        }
        menu()
    }
}
