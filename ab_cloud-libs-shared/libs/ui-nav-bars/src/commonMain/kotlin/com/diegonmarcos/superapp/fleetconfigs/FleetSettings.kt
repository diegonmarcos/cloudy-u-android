package com.diegonmarcos.superapp.fleetconfigs

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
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
) {
    FleetFullScreen("Settings", FleetSettingsTags.SCREEN, FleetSettingsTags.BACK, dark, onDismiss) { c ->
        var shown by rememberSaveable { mutableStateOf(FleetSettingsPage.DefaultConfigs) }
        var tab by rememberSaveable { mutableStateOf(FleetConfigsPage.General.id) }
        FleetSettingsParents(shown, c) { p ->
            when (p) {
                FleetSettingsPage.Profile -> { onDismiss(); onProfile() }
                FleetSettingsPage.AppsConfigs -> { onDismiss(); onAppConfigs() }
                else -> shown = p
            }
        }
        when (shown) {
            FleetSettingsPage.Source -> FleetSourcePage(decl, c)
            FleetSettingsPage.Ui -> FleetUiPage(sections, dark, c)
            else -> {
                FleetConfigsTabs(tab, dark) { tab = it }
                FleetConfigsPageBody(tab, dark, onAppConfigs = { onDismiss(); onAppConfigs() })
            }
        }
    }
}

@Composable
private fun FleetSettingsParents(shown: FleetSettingsPage, c: ThemeColors, onPick: (FleetSettingsPage) -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).testTag(FleetSettingsTags.PARENTS).padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FleetSettingsPage.entries.forEach { p ->
            if (p.before.isNotEmpty()) Text(p.before, Modifier.padding(horizontal = 6.dp), color = c.inkDim, fontSize = 13.sp)
            val on = p == shown
            val shape = RoundedCornerShape(10.dp)
            Box(
                Modifier.padding(horizontal = 2.dp).clip(shape).background(if (on) c.tabSelected else c.island, shape)
                    .clickable(role = Role.Tab) { onPick(p) }.semantics { selected = on }
                    .padding(horizontal = 10.dp, vertical = 8.dp).testTag(FleetSettingsTags.parent(p)),
            ) {
                Text(p.label, color = if (on) c.onTabSelected else c.onIsland, fontSize = 12.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium)
            }
        }
    }
}
