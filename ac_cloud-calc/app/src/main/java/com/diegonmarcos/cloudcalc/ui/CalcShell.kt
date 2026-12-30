package com.diegonmarcos.cloudcalc.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.res.stringResource
import com.diegonmarcos.cloudcalc.ConvertSearch
import com.diegonmarcos.cloudcalc.Declarations
import com.diegonmarcos.cloudcalc.R
import com.diegonmarcos.cloudcalc.engine.CalcApi
import com.diegonmarcos.superapp.bottomnav.TopBarDrawerWithActions
import com.diegonmarcos.superapp.navbarbottom.NavBarBottomHost
import androidx.activity.compose.BackHandler

/** The APK's shell: the shared [CalcChrome] (src/commonMain) with the engine, the Android screens, the sheet drawer and Back. */
@Composable
fun CalcShell(api: CalcApi, state: CalcState) {
    CompositionLocalProvider(LocalCalcApi provides api, LocalCalcState provides state) {
        CalcChrome(
            state = state,
            appName = stringResource(R.string.app_name),
            island = { entries, selected, onSelect, modifier, content ->
                NavBarBottomHost(entries = entries, selectedId = selected, onSelect = onSelect, modifier = modifier, content = content)
            },
            modeScreen = { ModeScreen(it) },
            extras = {
                // The Sheet page's sheets and workbooks go to the end of the title dropdown.
                if (Declarations.modesOf(state.tab).any { it.kind == "sheet" }) TopBarDrawerWithActions { close -> CalcDrawer(close) }
                // Configs is off the island (the first row's Configs opens it), so Back leaves it.
                BackHandler(enabled = state.onConfigs) { state.toggleConfigs() }
            },
            // A page of converters starts with the box that finds any category, unit, alias or food.
            pageHeader = { modes -> if (modes.any { it.kind in ConvertSearch.KINDS }) ConvertSearchBox(modes) },
        )
    }
}
