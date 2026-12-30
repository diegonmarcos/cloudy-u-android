package com.diegonmarcos.superapp.fleetconfigs

import com.diegonmarcos.superapp.bottomnav.NavPage
import com.diegonmarcos.superapp.navbartop1.platformTestTagsAsResourceId
import com.diegonmarcos.superapp.navbartop2.SecondRowTags
import com.diegonmarcos.superapp.navbartop2.NavBarTopSecondRow
import androidx.compose.ui.graphics.Brush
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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.diegonmarcos.superapp.bottomnav.NavSection
import com.diegonmarcos.superapp.themebg.ThemeColors

/**
 * #2484 the parents of every app's Settings, in order: Profile || Apps Configs, Default Configs | Source, UI. [before] is the group
 * separator drawn in front of the parent.
 */
public enum class FleetSettingsPage(public val id: String, public val label: String, public val icon: String, public val before: String = "") {
    Profile("profile", "Profile", "person"),
    AppsConfigs("apps", "Apps Configs", "tune", "||"),
    DefaultConfigs("defaults", "Default Configs", "settings"),
    Source("source", "Source", "code", "|"),
    Ui("ui", "UI", "palette"),
}

public object FleetSettingsTags {
    public const val SCREEN: String = "fleetsettings_screen"
    public const val PARENTS: String = "fleetsettings_parents"
    public const val INHERITED: String = "fleetsettings_inherited"
    private const val PARENT_PREFIX: String = "settings_"
    public fun pageId(p: FleetSettingsPage): String = PARENT_PREFIX + p.id
    public fun parent(p: FleetSettingsPage): String = SecondRowTags.tab(pageId(p))
    public fun inherit(key: String): String = "fleetsettings_inherit_" + key
}

/**
 * #2484 the parents of Settings on the SAME page bar every app page uses ([NavBarTopSecondRow]), under the shared first row. A group
 * separator is the strip's own "|".
 */
@Composable
public fun FleetSettingsBar(selected: FleetSettingsPage, dark: Boolean, onPick: (FleetSettingsPage) -> Unit) {
    NavBarTopSecondRow(
        pages = FleetSettingsPage.entries.map { NavPage(FleetSettingsTags.pageId(it), it.label, it.icon, separatorBefore = it.before.isNotEmpty()) },
        selectedId = FleetSettingsTags.pageId(selected),
        onSelect = { p -> FleetSettingsPage.entries.firstOrNull { FleetSettingsTags.pageId(it) == p.id }?.let(onPick) },
        onReselect = { p -> FleetSettingsPage.entries.firstOrNull { FleetSettingsTags.pageId(it) == p.id }?.let(onPick) },
        modifier = Modifier.testTag(FleetSettingsTags.PARENTS),
        dark = dark,
        underTopChrome = false,
        compact = false,
        hidden = false,
    )
}

/**
 * #2484 the Settings pages drawn inline in the scaffold's page area: Default Configs (the fleet's shared pages, unchanged), Source and
 * UI; or a shared Configs page the app asked for ([inline]). Profile and the app's own Configs are the host's pages.
 */
@Composable
public fun FleetSettingsBody(
    shown: FleetSettingsPage,
    inline: FleetInlineConfigs?,
    sections: List<NavSection>,
    dark: Boolean,
    onAppConfigs: () -> Unit,
    decl: FleetConfigsDecl = FleetConfigs.current,
) {
    val c = ThemeBackground.colors(dark)
    var tab by rememberSaveable(inline?.startId, inline?.page) { mutableStateOf(inline?.startId ?: inline?.page?.id ?: FleetConfigsPage.General.id) }
    Column(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(c.top, c.bottom))).platformTestTagsAsResourceId().testTag(FleetSettingsTags.SCREEN)) {
        when {
            inline != null -> {
                FleetConfigsTabs(tab, dark) { tab = it }
                SettingsConfigsPage(tab, dark, c) { FleetSettingsRoute.closeInline(); inline.onAppConfigs() }
            }
            shown == FleetSettingsPage.Source -> FleetSourcePage(decl, c, dark = dark)
            shown == FleetSettingsPage.Ui -> FleetUiPage(sections, dark, c)
            else -> {
                var inherited by rememberSaveable { mutableStateOf(false) }
                val ctx = navContext()
                Box(Modifier.padding(horizontal = 10.dp, vertical = 2.dp)) {
                    ActionButton(if (inherited) "Default pages" else "Inherited values", c, FleetSettingsTags.INHERITED) { inherited = !inherited }
                }
                if (inherited) FleetInheritedValues(c, ctx) else {
                    FleetConfigsTabs(tab, dark) { tab = it }
                    SettingsConfigsPage(tab, dark, c, onAppConfigs)
                }
            }
        }
    }
}

/**
 * One shared Configs page under Settings. General carries its title, a tap on it scrolls back up to the anchor grid: Settings' own
 * first row and parents bar have no such tap, so without it a reader deep in General had to swipe all the way back.
 */
@Composable
private fun SettingsConfigsPage(tab: String, dark: Boolean, c: ThemeColors, onAppConfigs: () -> Unit) {
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    if (tab == FleetConfigsPage.General.id) {
        Text(
            fleetConfigsEntryLabel(FleetConfigsPage.General),
            Modifier.padding(horizontal = 6.dp).clip(RoundedCornerShape(8.dp))
                .clickable(role = Role.Button) { scope.launch { scroll.scrollTo(0) } }
                .padding(horizontal = 6.dp, vertical = 6.dp).semantics { heading() }.testTag(FleetConfigsTags.TITLE),
            color = c.ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
        )
    }
    FleetConfigsPageBody(tab, dark, onAppConfigs = onAppConfigs, generalScroll = scroll)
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
