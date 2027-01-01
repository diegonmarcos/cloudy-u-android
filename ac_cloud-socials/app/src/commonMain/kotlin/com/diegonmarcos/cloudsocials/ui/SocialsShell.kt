package com.diegonmarcos.cloudsocials.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.cloudsocials.Selection
import com.diegonmarcos.cloudsocials.Page
import com.diegonmarcos.cloudsocials.Socials
import com.diegonmarcos.cloudsocials.SocialsBackHandler
import com.diegonmarcos.cloudsocials.aiLauncher
import com.diegonmarcos.cloudsocials.platformNavDecl
import com.diegonmarcos.cloudsocials.platformOpenFleetConfigs
import com.diegonmarcos.fleet.platform.LocalAppPlatform
import com.diegonmarcos.fleet.platform.fleetContext
import com.diegonmarcos.fleet.platform.fleetPage
import com.diegonmarcos.superapp.bottomnav.islandEntries
import com.diegonmarcos.superapp.bottomnav.rememberAccountLauncher
import com.diegonmarcos.superapp.fleetconfigs.FleetConfigsPage
import com.diegonmarcos.superapp.fleetconfigs.FleetConfigsScreen
import com.diegonmarcos.superapp.navbarbottom.NavBarBottomHost
import com.diegonmarcos.superapp.navbartop1.NavBarTopFirstRowScaffold
import com.diegonmarcos.superapp.navbartop1.titleHierarchy
import com.diegonmarcos.superapp.themebg.themeBackground
import com.diegonmarcos.superapp.uiicons.UiIcons
import androidx.compose.ui.graphics.vector.rememberVectorPainter

/**
 * The shell of the approved mock (#2527): the shared first row (the address cloud-socials / tab / app / account, Home, AI, Settings), the app
 * row, the account row when an app has more than one, the favourites pill with the page icons, and the bottom nav with Feed raised in the centre.
 */
@Composable
fun SocialsShell(start: String? = null) {
    val ctx = fleetContext()
    val docs = LocalAppPlatform.current.docs
    val socials = remember { Socials.parse(docs.document(Socials.DOC) ?: error("no ${Socials.DOC} document")) }
    val nav = remember { platformNavDecl() }
    var sel by remember { mutableStateOf(Selection(start?.takeIf { s -> nav.section(s) != null } ?: nav.default()?.id ?: Socials.FEED)) }
    // the embedded page opened over the favourites or search page: its url, in the selected account's store
    var opened by remember { mutableStateOf<String?>(null) }
    var inlineConfigs by remember { mutableStateOf(false) }
    if (inlineConfigs) FleetConfigsScreen(FleetConfigsPage.General, dark = true, onDismiss = { inlineConfigs = false }, onAppConfigs = {})
    val section = nav.section(sel.tab) ?: return
    val app = sel.app(socials)
    val account = sel.account(socials)
    SocialsBackHandler(enabled = opened != null) { opened = null }

    Box(Modifier.fillMaxSize().themeBackground(dark = true).windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.displayCutout))) {
        NavBarTopFirstRowScaffold(
            title = section.label,
            hierarchy = titleHierarchy(section, null),
            onNavigate = { e -> opened = null; sel = sel.open(e.sectionId) },
            onAccount = rememberAccountLauncher(),
            onConfigs = { if (!platformOpenFleetConfigs(ctx)) inlineConfigs = true },
            onAi = aiLauncher(),
            dark = true,
            appName = "cloud-socials",
            sections = nav.sections,
            leaf = sel.address(socials),
        ) {
            NavBarBottomHost(
                entries = nav.islandEntries(),
                selectedId = sel.tab,
                onSelect = { opened = null; sel = sel.open(it.id) },
            ) {
                Column(Modifier.fillMaxSize().fleetPage(sel.tab)) {
                    Strip(Modifier.testTag("apps")) {
                        socials.apps(sel.tab).forEach { a ->
                            val on = a.id == app.id
                            Column(Modifier.clickable { opened = null; sel = sel.pickApp(a.id) }.padding(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Box(
                                    Modifier.size(40.dp).background(Color(a.color), CircleShape)
                                        .border(2.dp, if (on) MaterialTheme.colorScheme.primary else Color.Transparent, CircleShape),
                                )
                                Text(if (a.accounts.size > 1) "${a.label} (${a.accounts.size})" else a.label, fontSize = 10.sp)
                            }
                        }
                    }
                    if (app.accounts.size > 1) Strip(Modifier.testTag("accounts")) {
                        app.accounts.forEach { x -> Chip(x.handle, x.id == account?.id) { opened = null; sel = sel.pickAccount(app.id, x.id) } }
                    }
                    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Chip("★ My ${section.label}", sel.page() == Page.FAVOURITES) { opened = null; sel = sel.pickPage(Page.FAVOURITES) }
                        Spacer(Modifier.weight(1f))
                        Page.of(sel.tab).filter { it != Page.FAVOURITES }.forEach { p ->
                            Icon(
                                rememberVectorPainter(UiIcons.vector(p.icon)), p.id,
                                Modifier.padding(start = 6.dp).size(30.dp)
                                    .background(if (sel.page() == p) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface, CircleShape)
                                    .clickable { opened = null; sel = sel.pickPage(p) }.padding(6.dp),
                            )
                        }
                    }
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        SocialsPage(socials, sel, opened, onOpen = { opened = it })
                    }
                }
            }
        }
    }
}

@Composable
internal fun Strip(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Row(
        modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) { content() }
}
