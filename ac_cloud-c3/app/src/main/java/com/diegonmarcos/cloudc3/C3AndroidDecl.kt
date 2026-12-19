package com.diegonmarcos.cloudc3

import com.diegonmarcos.superapp.bottomnav.TopBarDecl

/** #2207 the declarations only the Android shell reads: ui.top_bar (libs:bottomnav TopBarDecl lives in the Android half of that lib). Null = the app declares none. */
object C3AndroidDecl {
    val topBar: TopBarDecl? by lazy { TopBarDecl.fromBuildConfig(BuildConfig.UI_TOP_BAR_B64) }
}
