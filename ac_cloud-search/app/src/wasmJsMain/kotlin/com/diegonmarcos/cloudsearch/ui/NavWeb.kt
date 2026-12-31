package com.diegonmarcos.cloudsearch.ui

import com.diegonmarcos.cloudsearch.webDoc
import com.diegonmarcos.superapp.bottomnav.NavDecl

actual val NAV: NavDecl by lazy {
    NavDecl.fromBuildConfig(webDoc("ui.sections_b64"), webDoc("ui.bottom_nav"), webDoc("ui.default"), webDoc("ui.style"))
}
