package com.diegonmarcos.cgomniverse

import com.diegonmarcos.fleet.platform.FleetPlatform
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/** The web page's baked values: the documents the web build writes from the same declarations the APK bakes (app/build.gradle). */
@OptIn(ExperimentalEncodingApi::class)
internal actual fun platformBaked(): Baked = FleetPlatform.current.docs.let { docs ->
    fun b64(name: String) = Base64.encode(docs.require(name).encodeToByteArray())
    Baked(
        b64("ui.sections"), docs.require("ui.bottom_nav"), docs.require("ui.default_section"), b64("ui.stacks"), b64("ui.targets"),
        b64("store"), b64("avatar"), docs.require("galaxy_tabs"), docs.require("version_name"), docs.require("git_short_sha"),
    )
}
