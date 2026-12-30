package com.diegonmarcos.superapp.fleetconfigs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.diegonmarcos.superapp.bottomnav.NavSection
import com.diegonmarcos.superapp.bottomnav.navContext
import com.diegonmarcos.superapp.navbartop2.NavModeConfigCard
import com.diegonmarcos.superapp.navbartop2.NavUiConfigCard
import com.diegonmarcos.superapp.themebg.ThemeColors

/** #2484 the theme choice of Settings > UI. */
public enum class FleetTheme(public val id: String, public val label: String) {
    System("system", "Follow system"),
    Light("light", "Light"),
    Dark("dark", "Dark"),
}

public object FleetUiTags {
    public const val PAGE: String = "fleetui_page"
    public fun theme(t: FleetTheme): String = "fleetui_theme_" + t.id
    public fun view(v: FleetViewMode): String = "fleetui_view_" + v.id
    public fun placement(p: FleetNavPlacement): String = "fleetui_placement_" + p.id
}

/** #2484 Settings > UI: the navigation mode, where each section's child pages sit, and the theme. Each applies at once and is kept per app. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
public fun FleetUiPage(sections: List<NavSection>, dark: Boolean, c: ThemeColors) {
    val ctx = navContext()
    var theme by remember { mutableStateOf(platformTheme(ctx)) }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).testTag(FleetUiTags.PAGE).padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val view = fleetViewMode()
        val placement = fleetPlacement()
        SectionCard("View mode", sectionIcon("ui"), c, state = view.value.label) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                FleetViewMode.entries.forEach { v ->
                    ActionButton(if (v == view.value) "• " + v.label else v.label, c, FleetUiTags.view(v)) { FleetPrefs.set(ctx, FleetPrefKeys.VIEW, v.id) }
                }
            }
            Body("Phone keeps the bar at the bottom; Tablet puts an icon rail on the left; Desktop a labelled side bar.", c)
        }
        SectionCard("Navigation bar placement", sectionIcon("ui"), c, state = placement.value.label) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                FleetNavPlacement.entries.forEach { p ->
                    ActionButton(if (p == placement.value) "• " + p.label else p.label, c, FleetUiTags.placement(p)) { FleetPrefs.set(ctx, FleetPrefKeys.PLACEMENT, p.id) }
                }
            }
        }
        NavUiConfigCard(dark = dark)
        NavModeConfigCard(sections, dark = dark)
        SectionCard("Theme", sectionIcon("ui"), c, state = theme?.label.orEmpty()) {
            val current = theme
            if (current == null) Body("Not available here: the theme follows the system (an app can set its own from Android 12).", c)
            else {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FleetTheme.entries.forEach { t ->
                        ActionButton(if (t == current) "• " + t.label else t.label, c, FleetUiTags.theme(t)) { platformSetTheme(ctx, t); FleetPrefs.version++; theme = t }
                    }
                }
                Body("Screens that follow the system theme change; a screen the app always draws dark stays dark.", c)
            }
        }
    }
}
