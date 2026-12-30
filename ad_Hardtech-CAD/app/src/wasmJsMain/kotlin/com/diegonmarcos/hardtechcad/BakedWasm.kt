package com.diegonmarcos.hardtechcad

import com.diegonmarcos.fleet.platform.FleetPlatform
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/** The web page's baked values: the parts of build.json that build.json::web.docs names, in the page's document bundle. */
@OptIn(ExperimentalEncodingApi::class)
internal actual fun platformBaked(): Baked = FleetPlatform.current.docs.let { docs ->
    fun b64(name: String) = Base64.encode(docs.require(name).encodeToByteArray())
    Baked(
        b64("ui.sections"), docs.require("ui.bottom_nav"), docs.require("ui.default_section"), b64("ui.stacks"), b64("ui.targets"), b64("ui.libraries"),
        docs.require("models_base"), docs.require("version_name"), docs.require("version_code").toInt(), docs.require("git_short_sha"),
    )
}
