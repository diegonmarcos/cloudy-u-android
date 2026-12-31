package com.diegonmarcos.cloudsearch.ui

import com.diegonmarcos.cloudsearch.BuildConfig
import com.diegonmarcos.superapp.bottomnav.NavDecl

/** build.json::ui as baked into BuildConfig (#868): the island's items and each vertical's sub-page strip. */
actual val NAV: NavDecl by lazy {
    NavDecl.fromBuildConfig(BuildConfig.UI_SECTIONS_B64, BuildConfig.UI_BOTTOM_NAV, BuildConfig.UI_DEFAULT_SECTION, BuildConfig.UI_STYLE)
}
