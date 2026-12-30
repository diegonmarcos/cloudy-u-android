package com.diegonmarcos.cloudcalc.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.diegonmarcos.cloudcalc.ConvertSearch
import com.diegonmarcos.cloudcalc.Declarations
import com.diegonmarcos.cloudcalc.R
import com.diegonmarcos.cloudcalc.engine.CalcApi
import com.diegonmarcos.superapp.bottomnav.TopBarDrawerWithActions
import androidx.activity.compose.BackHandler

/** The APK's shell: the shared [CalcChrome] (src/commonMain) with the engine, the Android screens, the sheet drawer and Back. */
@Composable
fun CalcShell(api: CalcApi, state: CalcState) {
    val ctx = LocalContext.current
    val host = remember(ctx) { AndroidCalcHost(ctx) }
    CompositionLocalProvider(LocalCalcApi provides api, LocalCalcState provides state, LocalCalcSession provides state, LocalCalcHost provides host) {
        CalcChrome(
            state = state,
            appName = stringResource(R.string.app_name),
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
