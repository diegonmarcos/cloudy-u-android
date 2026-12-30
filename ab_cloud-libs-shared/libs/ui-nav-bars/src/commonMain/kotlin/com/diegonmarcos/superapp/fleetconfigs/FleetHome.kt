package com.diegonmarcos.superapp.fleetconfigs

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.diegonmarcos.superapp.bottomnav.NavPage
import com.diegonmarcos.superapp.bottomnav.NavSection
import com.diegonmarcos.superapp.homegrid.HomeGridBody
import com.diegonmarcos.superapp.homegrid.HomeGridTagSet
import com.diegonmarcos.superapp.homegrid.HomeGroup
import com.diegonmarcos.superapp.homegrid.HomeSection
import com.diegonmarcos.superapp.homegrid.HomeTile
import com.diegonmarcos.superapp.navbartop1.platformTestTagsAsResourceId
import com.diegonmarcos.superapp.themebg.ThemeBackground
import com.diegonmarcos.superapp.themebg.ThemeColors
import com.diegonmarcos.superapp.uiicons.UiIcons

/** #2484 the Home grid's test tags (`fleethome:tile:<section>:<page>`). */
public object FleetHomeTags : HomeGridTagSet("fleethome") {
    public const val SCREEN: String = "fleethome_screen"

    /** Ends in `_configs_back`: the runtime nav walk leaves a full screen by that suffix. */
    public const val BACK: String = "fleethome_configs_back"
}

/** #2484 the section that IS an app's own Home, or null: such an app keeps its page, the others get the generated grid. */
public fun appHomeSection(sections: List<NavSection>): NavSection? =
    sections.firstOrNull { it.id == "home" || it.label.equals("Home", ignoreCase = true) }

/**
 * #2484 the Home grid, generated from the navigation declaration and never hand-listed: one tile per page, grouped by parent (the
 * section's declared groups, else its direct pages, then each container page with its children). A section with no page is one tile.
 */
public fun homeSections(sections: List<NavSection>): List<HomeSection> = sections.map { s ->
    fun tile(p: NavPage) = HomeTile(s.id, p.id, p.label, p.icon)
    fun flat(p: NavPage): List<NavPage> = listOf(p) + p.pages.flatMap { flat(it) }
    val groups = when {
        s.groups.isNotEmpty() -> s.rowGroups().map { g -> HomeGroup(g.label, g.pages.flatMap { flat(it) }.map { tile(it) }) }
        s.pages.isEmpty() -> listOf(HomeGroup(s.label, listOf(HomeTile(s.id, s.id, s.label, s.icon))))
        else -> {
            val (containers, leaves) = s.pages.partition { it.pages.isNotEmpty() }
            val own = if (leaves.isEmpty()) emptyList() else listOf(HomeGroup(s.label, leaves.map { tile(it) }))
            own + containers.map { c -> HomeGroup(c.label, flat(c).map { tile(it) }, s.label) }
        }
    }
    HomeSection(s.id, s.label, groups)
}

/**
 * #2499 the generated grid as the top of an app's OWN Home page (its dashboard stays below): every declared section but Home itself.
 * It does not scroll; the page that holds it does.
 */
@Composable
public fun FleetHomeGrid(sections: List<NavSection>, dark: Boolean, modifier: Modifier = Modifier, onOpen: (HomeTile) -> Unit) {
    val c = ThemeBackground.colors(dark)
    val home = appHomeSection(sections)
    Column(modifier.fillMaxWidth()) { HomeGridBody(homeSections(sections.filter { it.id != home?.id }), FleetHomeTags, c.accent, c.ink, onOpen) }
}

/** A full screen over the app with a Back row and [title]: the frame of Home and of Settings. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun FleetFullScreen(title: String, screenTag: String, backTag: String, dark: Boolean, onDismiss: () -> Unit, body: @Composable (ThemeColors) -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = platformFullScreenDialog()) {
        val c = ThemeBackground.colors(dark)
        Column(
            Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(c.top, c.bottom)))
                .platformTestTagsAsResourceId().testTag(screenTag).statusBarsPadding().navigationBarsPadding(),
        ) {
            Row(Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(44.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onDismiss)
                        .semantics { contentDescription = "Back" }.testTag(backTag),
                    contentAlignment = Alignment.Center,
                ) { Icon(UiIcons.filledMirrored("ArrowBack"), contentDescription = null, tint = c.ink) }
                Text(title, Modifier.padding(start = 4.dp).semantics { heading() }, color = c.ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            }
            body(c)
        }
    }
}

/** #2484 the Home of an app that declares none: the fleet's icon grid of all its pages; a tap opens the page. */
@Composable
public fun FleetHomeScreen(sections: List<NavSection>, dark: Boolean, onDismiss: () -> Unit, onOpen: (HomeTile) -> Unit) {
    FleetFullScreen("Home", FleetHomeTags.SCREEN, FleetHomeTags.BACK, dark, onDismiss) { c ->
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp)) {
            HomeGridBody(homeSections(sections), FleetHomeTags, c.accent, c.ink) { onOpen(it) }
        }
    }
}
