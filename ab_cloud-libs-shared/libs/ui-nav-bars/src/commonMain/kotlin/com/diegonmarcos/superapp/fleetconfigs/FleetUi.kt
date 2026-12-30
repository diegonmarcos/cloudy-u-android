package com.diegonmarcos.superapp.fleetconfigs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
}

/** #2484 Settings > UI: the navigation mode, where each section's child pages sit, and the theme. Each applies at once and is kept per app. */
@Composable
public fun FleetUiPage(sections: List<NavSection>, dark: Boolean, c: ThemeColors) {
    val ctx = navContext()
    var theme by remember { mutableStateOf(platformTheme(ctx)) }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).testTag(FleetUiTags.PAGE).padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        NavUiConfigCard(dark = dark)
        NavModeConfigCard(sections, dark = dark)
        SectionCard("Theme", sectionIcon("ui"), c, state = theme?.label.orEmpty()) {
            val current = theme
            if (current == null) Body("Not available here: the theme follows the system (an app can set its own from Android 12).", c)
            else {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FleetTheme.entries.forEach { t ->
                        ActionButton(if (t == current) "• " + t.label else t.label, c, FleetUiTags.theme(t)) { platformSetTheme(ctx, t); theme = t }
                    }
                }
                Body("Screens that follow the system theme change; a screen the app always draws dark stays dark.", c)
            }
        }
    }
}
