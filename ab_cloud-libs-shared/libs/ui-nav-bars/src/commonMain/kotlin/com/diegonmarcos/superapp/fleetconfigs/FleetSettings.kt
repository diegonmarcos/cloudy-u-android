package com.diegonmarcos.superapp.fleetconfigs

import com.diegonmarcos.superapp.themebg.ThemeBackground
import com.diegonmarcos.superapp.navbartop2.navUiModeLabel
import com.diegonmarcos.superapp.navbartop2.NAV_UI_SCROLL_HIDE_LABEL
import com.diegonmarcos.superapp.bottomnav.rememberNavUiPrefs
import com.diegonmarcos.superapp.bottomnav.navContext
import com.diegonmarcos.superapp.bottomnav.NavContext
import com.diegonmarcos.superapp.bottomnav.LocalNavUiStore
import com.diegonmarcos.superapp.bottomnav.LocalNavUiDefault
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.superapp.bottomnav.NavSection
import com.diegonmarcos.superapp.themebg.ThemeColors

/**
 * #2484 the parents of every app's Settings, in order: Profile || Apps Configs, Default Configs | Source, UI. [before] is the group
 * separator drawn in front of the parent.
 */
public enum class FleetSettingsPage(public val id: String, public val label: String, public val before: String = "") {
    Profile("profile", "Profile"),
    AppsConfigs("apps", "Apps Configs", "||"),
    DefaultConfigs("defaults", "Default Configs"),
    Source("source", "Source", "|"),
    Ui("ui", "UI"),
}

public object FleetSettingsTags {
    public const val SCREEN: String = "fleetsettings_screen"

    /** Ends in `_configs_back`: the runtime nav walk leaves a full screen by that suffix. */
    public const val BACK: String = "fleetsettings_configs_back"
    public const val PARENTS: String = "fleetsettings_parents"
    public const val INHERITED: String = "fleetsettings_inherited"
    public const val STRIP: String = "fleetsettings_strip"
    public fun stripParent(p: FleetSettingsPage): String = "fleetsettings_strip_" + p.id
    public fun inherit(key: String): String = "fleetsettings_inherit_" + key
    public fun parent(p: FleetSettingsPage): String = "fleetsettings_parent_" + p.id
}

/**
 * #2484 Settings: the one entry of the top bar that replaces Profile and Configs. Profile is the app's Profile page ([onProfile]),
 * Apps Configs the app's own Configs ([onAppConfigs]); Default Configs is the fleet's shared pages, unchanged; Source and UI are
 * drawn here. Default Configs is shown first.
 */
@Composable
public fun FleetSettingsScreen(
    sections: List<NavSection>,
    dark: Boolean,
    onDismiss: () -> Unit,
    onProfile: () -> Unit,
    onAppConfigs: () -> Unit,
    decl: FleetConfigsDecl = FleetConfigs.current,
    initial: FleetSettingsPage = FleetSettingsPage.DefaultConfigs,
) {
    FleetFullScreen("Settings", FleetSettingsTags.SCREEN, FleetSettingsTags.BACK, dark, onDismiss) { c ->
        var shown by rememberSaveable { mutableStateOf(initial) }
        var tab by rememberSaveable { mutableStateOf(FleetConfigsPage.General.id) }
        FleetSettingsParents(shown, c) { p ->
            when (p) {
                FleetSettingsPage.Profile -> { onDismiss(); onProfile() }
                FleetSettingsPage.AppsConfigs -> { onDismiss(); onAppConfigs() }
                else -> { shown = p }
            }
        }
        when (shown) {
            FleetSettingsPage.Source -> FleetSourcePage(decl, c)
            FleetSettingsPage.Ui -> FleetUiPage(sections, dark, c)
            else -> {
                var inherited by rememberSaveable { mutableStateOf(false) }
                val ctx = navContext()
                Box(Modifier.padding(horizontal = 10.dp, vertical = 2.dp)) {
                    ActionButton(if (inherited) "Default pages" else "Inherited values", c, FleetSettingsTags.INHERITED) { inherited = !inherited }
                }
                if (inherited) FleetInheritedValues(c, ctx) else {
                    FleetConfigsTabs(tab, dark) { tab = it }
                    FleetConfigsPageBody(tab, dark, onAppConfigs = { onDismiss(); onAppConfigs() })
                }
            }
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun FleetSettingsParents(
    shown: FleetSettingsPage,
    c: ThemeColors,
    tags: String = FleetSettingsTags.PARENTS,
    tag: (FleetSettingsPage) -> String = FleetSettingsTags::parent,
    onPick: (FleetSettingsPage) -> Unit,
) {
    // wraps on a narrow phone, so every parent stays on screen
    FlowRow(Modifier.fillMaxWidth().testTag(tags).padding(horizontal = 8.dp, vertical = 4.dp)) {
        FleetSettingsPage.entries.forEach { p ->
            if (p.before.isNotEmpty()) Text(p.before, Modifier.align(Alignment.CenterVertically).padding(horizontal = 6.dp), color = c.inkDim, fontSize = 13.sp)
            val on = p == shown
            val shape = RoundedCornerShape(10.dp)
            Box(
                Modifier.padding(horizontal = 2.dp, vertical = 2.dp).clip(shape).background(if (on) c.tabSelected else c.island, shape)
                    .clickable(role = Role.Tab) { onPick(p) }.semantics { selected = on }
                    .padding(horizontal = 10.dp, vertical = 8.dp).testTag(tag(p)),
            ) {
                Text(p.label, color = if (on) c.onTabSelected else c.onIsland, fontSize = 12.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium)
            }
        }
    }
}

/**
 * #2484 the parents under the first row while the host shows its Profile or its Apps Configs, so both are Settings subpages wherever
 * the app was led there from (an old deep link included). The pages themselves are the host's, unchanged.
 */
@Composable
public fun FleetSettingsStrip(shown: FleetSettingsPage, dark: Boolean, onProfile: () -> Unit, onAppConfigs: () -> Unit, onPage: (FleetSettingsPage) -> Unit) {
    FleetSettingsParents(shown, ThemeBackground.colors(dark), FleetSettingsTags.STRIP, FleetSettingsTags::stripParent) { p ->
        when (p) {
            shown -> Unit
            FleetSettingsPage.Profile -> onProfile()
            FleetSettingsPage.AppsConfigs -> onAppConfigs()
            else -> onPage(p)
        }
    }
}

/** #2484 every setting an app inherits, with its effective value and where it comes from; a value kept here can fall back. */
@Composable
private fun FleetInheritedValues(c: ThemeColors, ctx: NavContext) {
    val view = fleetViewMode()
    val placement = fleetPlacement()
    val theme = fleetPref(FleetPrefKeys.THEME)
    val web = FleetWebChoice.of(fleetPref(FleetPrefKeys.BUILD))
    val declared = LocalNavUiDefault.current
    val store = LocalNavUiStore.current ?: rememberNavUiPrefs()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        @Composable
        fun row(key: String, label: String, value: String, origin: FleetOrigin, fallBack: () -> Unit) {
            SectionCard(label, sectionIcon("ui"), c, state = origin.label) {
                KeyValue("Effective", value, c)
                if (origin == FleetOrigin.ThisApp) ActionButton("Use default", c, FleetSettingsTags.inherit(key), fallBack)
            }
        }
        val themeValue = FleetTheme.entries.firstOrNull { it.id == theme }
        row(FleetPrefKeys.THEME, "Theme", (themeValue ?: FleetDefaults.theme).label,
            if (themeValue == null || themeValue == FleetDefaults.theme) FleetOrigin.FleetDefault else FleetOrigin.ThisApp) {
            platformSetTheme(ctx, FleetDefaults.theme); FleetPrefs.set(ctx, FleetPrefKeys.THEME, null)
        }
        row(FleetPrefKeys.VIEW, "View mode", view.value.label, view.origin) { FleetPrefs.set(ctx, FleetPrefKeys.VIEW, null) }
        row(FleetPrefKeys.PLACEMENT, "Navigation bar placement", placement.value.label, placement.origin) { FleetPrefs.set(ctx, FleetPrefKeys.PLACEMENT, null) }
        row("nav_mode", "Navigation mode", navUiModeLabel(store.mode() ?: declared.mode),
            if (store.mode() == null) FleetOrigin.AppDeclared else FleetOrigin.ThisApp) { store.setMode(null) }
        row("scroll_hide", NAV_UI_SCROLL_HIDE_LABEL, if (store.scrollHide() ?: declared.scrollHide) "On" else "Off",
            if (store.scrollHide() == null) FleetOrigin.AppDeclared else FleetOrigin.ThisApp) { store.setScrollHide(null) }
        row(FleetPrefKeys.BUILD, "Build", web?.kind?.label ?: FleetBuildKind.BinApk.label,
            if (web == null) FleetOrigin.FleetDefault else FleetOrigin.ThisApp) { FleetPrefs.set(ctx, FleetPrefKeys.BUILD, null) }
    }
}
