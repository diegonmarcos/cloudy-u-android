package com.diegonmarcos.cloudcalc.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.diegonmarcos.cloudcalc.Declarations

/** Where the app is: the shown page and mode, and the section and Configs moves [CalcChrome] makes. The APK's CalcState extends it. */
open class CalcNav {
    private var shown by mutableStateOf(Declarations.defaultTab.takeIf { d -> Declarations.tabs.any { it.id == d } } ?: Declarations.tabs.first().id)
    /** The shown page; an old page id (#1409 Tools) lands on the page that replaced it. */
    var tab: String
        get() = shown
        set(v) { shown = Declarations.resolve(v) }
    val modeByTab = mutableStateMapOf<String, String>()
    /** #770 the tab last shown in each section, so switching sections comes back to it. */
    val tabBySection = mutableStateMapOf<String, String>()

    /** The section [tab] belongs to: the segmented row at the top shows it selected. */
    val section: String get() = Declarations.sectionOf(tab)

    /** Show section [id]: its last tab, else its first. An unknown or empty section changes nothing. */
    fun showSection(id: String) {
        val tabs = Declarations.tabsOf(id)
        if (tabs.isEmpty()) return
        tabBySection[section] = tab
        tab = tabBySection[id]?.takeIf { t -> tabs.any { it.id == t } } ?: tabs.first().id
    }
    /** The page the round Configs button came from, so a second press goes back to it. */
    private var configsFrom: String? = null
    val onConfigs: Boolean get() = Declarations.configsTab?.id == tab

    /** The top bar's Settings > Configs: open Configs, remembering the page to go back to; already there changes nothing. */
    fun openConfigs() {
        val c = Declarations.configsTab ?: return
        if (tab != c.id) toggleConfigs()
    }

    /** Open Configs, or from Configs go back to the page it was opened from (Back does the latter). */
    fun toggleConfigs() {
        val c = Declarations.configsTab ?: return
        if (tab == c.id) {
            tab = configsFrom?.takeIf { t -> Declarations.tabs.any { it.id == t } } ?: Declarations.defaultTab
            configsFrom = null
        } else {
            configsFrom = tab
            tab = c.id
        }
    }
}

/** The mode [CalcChrome] shows on the current page: the chosen one, else the first of the strip. */
fun CalcNav.shownMode(): Declarations.Mode? = ConfigsTail.order(tab, Declarations.modesOf(tab)).let { modes ->
    modes.firstOrNull { it.id == modeByTab[tab] } ?: modes.firstOrNull()
}
