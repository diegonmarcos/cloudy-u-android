package com.diegonmarcos.cloudcanvas

import com.diegonmarcos.superapp.bottomnav.NavDecl

/** build.json::ui as app/build.gradle baked it into BuildConfig. */
internal actual fun declaredNav(): NavDecl =
    NavDecl.fromBuildConfig(BuildConfig.UI_SECTIONS_B64, BuildConfig.UI_BOTTOM_NAV, BuildConfig.UI_DEFAULT_SECTION)
