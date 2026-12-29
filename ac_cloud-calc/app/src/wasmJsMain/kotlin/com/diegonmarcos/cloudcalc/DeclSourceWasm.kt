package com.diegonmarcos.cloudcalc

import com.diegonmarcos.fleet.platform.FleetPlatform

/** The web page's [Declarations] source: the parts of build.json::ui that build.json::web.docs names, in the page's document bundle. */
internal actual fun platformDeclSource(): DeclSource = FleetPlatform.current.docs.let { docs ->
    DeclSource(
        docs.require("ui.sections"), docs.require("ui.bottom_nav"), docs.require("ui.default_section"), docs.require("ui.tile_columns").toInt(),
        docs.require("ui.modes"),
    )
}
