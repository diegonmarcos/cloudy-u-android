package com.diegonmarcos.cloudcalc

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import com.diegonmarcos.cloudcalc.ui.LfRfidPage
import com.diegonmarcos.cloudcalc.ui.ProtractorPage
import com.diegonmarcos.cloudcalc.ui.RecorderPage
import com.diegonmarcos.cloudcalc.ui.RulerPage
import com.diegonmarcos.cloudcalc.ui.SensorAllPage
import com.diegonmarcos.cloudcalc.ui.SensorCompassPage
import com.diegonmarcos.cloudcalc.ui.SensorGroupPage
import com.diegonmarcos.cloudcalc.ui.SensorMetalPage
import com.diegonmarcos.cloudcalc.ui.SensorSeismoPage
import com.diegonmarcos.cloudcalc.ui.TrackerPage
import com.diegonmarcos.cloudcalc.ui.CalcMetrics
import com.diegonmarcos.cloudcalc.ui.BaseConverterMode
import com.diegonmarcos.cloudcalc.ui.CalcRoundingMode
import com.diegonmarcos.cloudcalc.ui.CalcSession
import com.diegonmarcos.cloudcalc.ui.CatalogMode
import com.diegonmarcos.cloudcalc.ui.ConverterMode
import com.diegonmarcos.cloudcalc.ui.DataConverterMode
import com.diegonmarcos.cloudcalc.ui.FormMode
import com.diegonmarcos.cloudcalc.ui.LocalCalcHost
import com.diegonmarcos.cloudcalc.ui.LocalCalcSession
import com.diegonmarcos.cloudcalc.ui.MeterPage
import com.diegonmarcos.cloudcalc.ui.NutritionMode
import com.diegonmarcos.cloudcalc.ui.SoundEventsPage
import com.diegonmarcos.cloudcalc.ui.SoundGeneratorPage
import com.diegonmarcos.cloudcalc.ui.SoundHistoryPage
import com.diegonmarcos.cloudcalc.ui.ExpressionMode
import com.diegonmarcos.cloudcalc.ui.HistoryMode
import com.diegonmarcos.cloudcalc.ui.HomeMode
import com.diegonmarcos.cloudcalc.ui.PlotMode
import com.diegonmarcos.cloudcalc.ui.probed
import com.diegonmarcos.superapp.fleetconfigs.FleetConfigsPage
import com.diegonmarcos.superapp.fleetconfigs.FleetConfigsPageBody
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** The page's own record of what is on screen, read by the browser test (the canvas has no DOM to query). */
@JsFun("(at) => { document.body.dataset.calcPage = at; }")
private external fun jsShown(at: String)

/** What works in the browser, per mode kind: every kind the APK's ModeScreen draws has a line (test/test-calc-web.sh). */
private val WORKS: Map<String, String> = buildMap {
    fun on(why: String, vararg kinds: String) = kinds.forEach { put(it, why) }
    on("this page's controls and declarations are listed. The LaTeX renderer is in the APK.", "latex_library", "latex_editor", "latex_graph")
    on("this page's controls and declarations are listed. The microphone tools are in the APK.", "sound_identify")
    on("this page's controls and declarations are listed. The camera and image engine are in the APK.", "camera_measure", "camera_level", "camera_identify", "camera_colour", "camera_text", "image_route")
    on("this page's controls and declarations are listed. The light is the phone's torch and screen.", "light")
    on("this page's controls are listed. Decision models are called with a key held on the phone.", "jev", "jev_token", "jev_routing", "jev_models", "jev_test")
    on("this page's controls are listed. Device settings, permissions and logs are the phone's.", "fleet_agents", "fleet_cache")
}

private const val CSS_DPI = 96.0

/** Every kind that reaches the last branch is a listing only. */
private val LISTED_ONLY: Set<String> get() = WORKS.keys

/** build.json sections a kind's screen reads besides its own mode declaration. */
private fun docOf(kind: String): String? = when {
    kind.startsWith("jev") -> "jev"
    kind.startsWith("sound_") || kind == "meter" -> "sound"
    kind.startsWith("camera_") || kind == "image_route" -> "camera"
    kind.startsWith("sensor_") -> "sensors"
    kind.startsWith("latex_") -> "latex"
    else -> null
}

private fun parse(doc: String): JsonElement? = webDocs[doc]?.let { Json.parseToJsonElement(it) }

private val declaredModes: Map<String, JsonObject> by lazy {
    (parse("ui.modes") as JsonArray).map { it as JsonObject }.associateBy { (it["id"] as JsonPrimitive).content }
}

/** Every key and value of [e] as indented lines: nothing declared is left out. */
private fun lines(e: JsonElement, name: String, depth: Int, out: MutableList<Pair<Int, String>>) {
    when {
        name.startsWith("_") -> Unit
        e is JsonObject -> { out += depth to name; e.forEach { (k, v) -> lines(v, k, depth + 1, out) } }
        e is JsonArray && e.any { it !is JsonPrimitive } -> { out += depth to name; e.forEachIndexed { i, v -> lines(v, "${i + 1}", depth + 1, out) } }
        e is JsonArray -> out += depth to "$name: " + e.joinToString { (it as JsonPrimitive).content }
        else -> out += depth to "$name: " + (e as JsonPrimitive).content
    }
}

private val FORMAT_ARG = Regex("%(\\d\\$)?\\.?\\d*[sdf]")

@Composable
fun WebScreen(mode: Declarations.Mode) {
    LaunchedEffect(mode.id) { jsShown("${mode.tab}/${mode.id}") }
    val note = "On the web: " + (WORKS[mode.kind] ?: "this page's declarations are listed; the rest is in the APK.")
    val sound = (LocalCalcHost.current as WebHost).sound
    val session = LocalCalcSession.current
    when (mode.kind) {
        // the APK's own screens, over the web engine
        "expression" -> ExpressionMode(mode)
        "catalog" -> CatalogMode(mode)
        "converter" -> ConverterMode(mode)
        "plot" -> PlotMode(mode)
        "history" -> HistoryMode(mode)
        "base_converter" -> BaseConverterMode(mode)
        "home" -> HomeMode()
        "calc_rounding" -> CalcRoundingMode(mode)
        "sheet" -> WebSheet()
        "worldclock" -> WebWorldClock()
        "exchange" -> WebExchange(mode)
        "form" -> FormMode(mode)
        "data_converter" -> DataConverterMode(mode)
        "nutrition" -> NutritionMode(mode)
        "meter" -> MeterPage(mode, sound)
        "recorder" -> RecorderPage(mode, (LocalCalcHost.current as WebHost).recorder)
        "tracker_link" -> TrackerPage(mode, null, "Cloud Navigation's Tracker opens from the phone app; a page cannot launch it.", listWhenMissing = true)
        // the browser's reference density: a page cannot read the screen's true one
        "ruler" -> RulerPage(mode, CSS_DPI * LocalDensity.current.density, "Drawn at the browser's reference of 96 pixels per inch, which may differ from this screen: check it against a real ruler.")
        "protractor" -> ProtractorPage()
        "sensor_group" -> SensorGroupPage(mode, (LocalCalcHost.current as WebHost).sensors)
        "sensor_all" -> SensorAllPage((LocalCalcHost.current as WebHost).sensors)
        "sensor_compass" -> SensorCompassPage(mode, (LocalCalcHost.current as WebHost).sensors)
        "sensor_seismo" -> SensorSeismoPage(mode, (LocalCalcHost.current as WebHost).sensors)
        "sensor_metal" -> SensorMetalPage(mode, (LocalCalcHost.current as WebHost).sensors)
        "lfrfid" -> LfRfidPage(mode, (LocalCalcHost.current as WebHost).lf)
        // the fleet's shared General and About pages, as the APK draws them
        "fleet_general" -> Box(Modifier.fillMaxSize().probed("calc_fleet_general")) { FleetConfigsPageBody(FleetConfigsPage.General.id, onAppConfigs = { session.open("jev_token") }) }
        "fleet_about" -> Box(Modifier.fillMaxSize().probed("calc_fleet_about")) { FleetConfigsPageBody(FleetConfigsPage.About.id) }
        "sound_events" -> SoundEventsPage(mode, sound)
        "sound_history" -> SoundHistoryPage(mode, sound)
        "sound_generator" -> SoundGeneratorPage(mode, sound)
        "bluetooth", "nfc", "wifi", "tools_sensors", "fleet_perms", "fleet_notifications", "fleet_logcat", "fleet_xray", "fleet_remote" -> WebUnavailable(mode)
        else -> {
            val declared = remember(mode.id) {
                mutableListOf<Pair<Int, String>>().also { out ->
                    declaredModes[mode.id]?.let { lines(it, "Declared", 0, out) }
                    docOf(mode.kind)?.let { d -> parse(d)?.let { lines(it, "Settings ($d)", 0, out) } }
                }
            }
            val labels = webScreenLabels[mode.kind].orEmpty().mapNotNull { webStrings[it] }.map { it.replace(FORMAT_ARG, "…") }
            // the modes not yet ported list their declaration and texts; the walk fails a ported mode that still lands here
            val dump = if (mode.kind in LISTED_ONLY) Modifier.probed("web_text_dump") else Modifier
            LazyColumn(dump.fillMaxSize().padding(horizontal = CalcMetrics.gutter), verticalArrangement = Arrangement.spacedBy(CalcMetrics.small)) {
                item { Text(note, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall) }
                if (labels.isNotEmpty()) item { Heading("Controls and texts of this page") }
                items(labels) { Text(it, style = MaterialTheme.typography.bodySmall) }
                item { Heading("Declaration") }
                items(declared) { (depth, text) ->
                    Text(text, Modifier.padding(start = CalcMetrics.gutter * depth), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun Heading(text: String) = Text(text, Modifier.padding(top = CalcMetrics.gap), style = MaterialTheme.typography.titleSmall)

/** Show the mode [id] on its page. */
private fun CalcSession.open(id: String) {
    val m = Declarations.mode(id) ?: return
    modeByTab[m.tab] = m.id
    tab = m.tab
}
