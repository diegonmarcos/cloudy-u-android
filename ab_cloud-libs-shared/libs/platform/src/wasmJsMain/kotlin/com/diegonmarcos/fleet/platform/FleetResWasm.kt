package com.diegonmarcos.fleet.platform

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** The resource table of the page, by name: installed by the generated web host before AppRoot (colours are ARGB). */
object WasmFleetResources : FleetResources {
    var strings: Map<String, String> = emptyMap()
    var colors: Map<String, Long> = emptyMap()
    override fun string(name: String): String? = strings[name]
    override fun color(name: String): Color? = colors[name]?.let { Color(it.toInt()) }
}

@Composable
internal actual fun platformFleetResources(): FleetResources = WasmFleetResources

@JsModule("@js-joda/timezone")
private external object JsJodaTimeZones

private var zones: Any? = null

/** kotlinx-datetime on the web knows only UTC and the system zone until the IANA database is loaded. */
internal actual fun platformZoneData() { if (zones == null) zones = JsJodaTimeZones }
