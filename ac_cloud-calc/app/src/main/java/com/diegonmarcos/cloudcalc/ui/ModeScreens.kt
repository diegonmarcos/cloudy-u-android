@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.diegonmarcos.cloudcalc.ui

import com.diegonmarcos.clocktools.ui.WorldClockScreen
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.diegonmarcos.cloudcalc.Declarations
import com.diegonmarcos.cloudcalc.WorkingDays
import com.diegonmarcos.cloudcalc.R

/**
 * THE ONE DISPATCH from a mode's declared `kind` to its renderer. test/test-calc-shell.sh reads
 * these branch labels and diffs them against every kind build.json declares, both ways.
 */
@Composable
fun ModeScreen(mode: Declarations.Mode) {
    Box(Modifier.fillMaxSize().testTag(CalcTags.mode(mode.id))) {
        when (mode.kind) {
            "expression" -> ExpressionMode(mode)
            "catalog" -> CatalogMode(mode)
            "converter" -> ConverterMode(mode)
            "data_converter" -> DataConverterMode(mode)
            "base_converter" -> BaseConverterMode(mode)
            "nutrition" -> NutritionMode(mode)
            "form" -> FormMode(mode)
            "exchange" -> ExchangeMode(mode)
            "plot" -> PlotMode(mode)
            "meter" -> MeterMode(mode)
            "sound_events" -> SoundEventsMode(mode)
            "sound_history" -> SoundHistoryMode(mode)
            "sound_generator" -> SoundGeneratorMode(mode)
            "sound_identify" -> SoundIdentifyMode(mode)
            "camera_measure" -> CameraMeasureMode(mode)
            "camera_level" -> CameraLevelMode(mode)
            "camera_identify" -> CameraIdentifyMode(mode)
            "camera_colour" -> CameraColourMode(mode)
            "camera_text" -> CameraTextMode(mode)
            "image_route" -> ImageRouteMode(mode)
            "calc_rounding" -> CalcRoundingMode(mode)   // #2240 Configs ▸ Calc result rounding
            "fleet_general" -> FleetGeneralMode()
            "fleet_perms" -> FleetPermsMode()
            "fleet_about" -> FleetAboutMode()
            "fleet_notifications" -> FleetTailMode("notifications")
            "fleet_agents" -> FleetTailMode("agents")
            "fleet_cache" -> FleetTailMode("cache")   // #2031 Cache & Data, right before Permissions
            "fleet_logcat" -> FleetTailMode("logcat")
            "fleet_xray" -> FleetTailMode("xray")
            "fleet_remote" -> FleetTailMode("remote")
            "history" -> HistoryMode(mode)
            "latex_library" -> LatexLibraryMode(mode)
            "latex_editor" -> LatexEditorMode(mode)
            "latex_graph" -> LatexGraphMode(mode)
            // #1987 Tools > Clock keeps only the World clock; the other Clock pages live in Cloud Tasks (CalcState.show hands them over)
            "worldclock" -> WorldClockScreen()
            "sheet" -> SheetMode(mode)
            "home" -> HomeMode()
            "jev" -> JevMode(mode)
            "jev_token" -> JevTokenMode(mode)
            "jev_routing" -> JevRoutingMode(mode)
            "jev_models" -> JevModelsMode(mode)
            "jev_test" -> JevTestMode(mode)
            "light" -> LightMode(mode)
            "bluetooth" -> BluetoothMode(mode)
            "nfc" -> NfcMode(mode)
            "lfrfid" -> LfRfidMode(mode)
            "wifi" -> WifiMode(mode)
            "tools_sensors" -> ToolsSensorsMode(mode)
            "recorder" -> RecorderMode(mode)
            "tracker_link" -> TrackerLinkMode(mode)
            "sensor_group" -> SensorGroupMode(mode)
            "sensor_all" -> SensorAllMode(mode)
            "sensor_compass" -> SensorCompassMode(mode)
            "sensor_seismo" -> SensorSeismoMode(mode)
            "sensor_metal" -> SensorMetalMode(mode)
            "ruler" -> RulerMode(mode)
            "protractor" -> ProtractorMode(mode)
            else -> Text(stringResource(R.string.unknown_kind, mode.kind), Modifier.padding(CalcMetrics.gutter))
        }
    }
}

/** The holiday rules the mode's spec names (a runtime dataset served by Cloud Store, #1547: "datetime/holidays.json" is the dataset datetime/holidays), an empty book when the mode names none, null while not served yet. */
internal fun holidayBook(ctx: android.content.Context, mode: Declarations.Mode): WorkingDays.Book? {
    val path = runCatching { org.json.JSONObject(mode.spec).optString("holidays") }.getOrDefault("")
    if (path.isEmpty()) return WorkingDays.Book(emptyList())
    return runCatching { com.diegonmarcos.superapp.fleetdata.FleetData.get(ctx, path.removeSuffix(".json"), own = true) { WorkingDays.parse(it) } }.getOrNull()
}
