package com.diegonmarcos.cloudcanvas

import com.diegonmarcos.fleet.platform.FleetPlatform
import com.diegonmarcos.superapp.bottomnav.NavDecl

/** build.json::ui as the page carries it (build.json::web.docs). */
internal actual fun declaredNav(): NavDecl {
    val docs = FleetPlatform.current.docs
    return NavDecl.parse(docs.require("ui.sections"), docs.require("ui.bottom_nav"), docs.require("ui.default_section"))
}
