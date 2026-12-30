package com.diegonmarcos.cloudcalc

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.diegonmarcos.cloudcalc.ui.CalcHost
import com.diegonmarcos.cloudcalc.ui.FftView
import com.diegonmarcos.cloudcalc.ui.SoundGeneratorPage
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.FleetRequest
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** The browser's [CalcHost]: what the shared screens ask that the APK answers from its libraries. */
internal class WebHost(private val platform: AppPlatform) : CalcHost {
    val sound = WebSound(platform)
    val recorder = WebRecorder(platform, sound)
    val lf = WebLf(platform)
    val sensors = WebSensors()

    /** The same served file the APK reads through Cloud Store, from the mode spec's web address; retried until it answers. */
    @Composable
    override fun rememberHolidays(mode: Declarations.Mode): WorkingDays.Book? {
        var book by remember(mode.id) { mutableStateOf<WorkingDays.Book?>(null) }
        LaunchedEffect(mode.id) {
            val url = Json.parseToJsonElement(mode.spec).jsonObject["web_holidays_url"]?.jsonPrimitive?.content ?: return@LaunchedEffect
            while (book == null) {
                val reply = runCatching { platform.http.send(FleetRequest(url, anonymous = true)) }.getOrNull()?.takeIf { it.ok }
                book = reply?.let { runCatching { WorkingDays.parse(it.body) }.getOrNull() }
                if (book == null) delay(3_000)
            }
        }
        return book
    }

    @Composable
    override fun ToolView(mode: Declarations.Mode, view: String) = when (view) {
        "fft" -> FftView(sound)
        "tone" -> SoundGeneratorPage(mode, sound)
        "world_clock" -> WebWorldClock()
        else -> error("no web view $view")
    }
}
