package com.diegonmarcos.cloudcalc.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.diegonmarcos.cloudcalc.Declarations

/**
 * #1377 Calc ▸ Tools: the form views the APK draws from its libraries or devices (build.json::ui.modes[].forms[].view).
 * The World clock is the Clock's page; FFT and the tone generator are shared screens over the APK's microphone and speaker.
 */
@Composable
internal fun AndroidToolView(mode: Declarations.Mode, view: String) {
    val ctx = LocalContext.current
    val host = remember(ctx) { AndroidSoundHost(ctx) }
    when (view) {
        "world_clock" -> com.diegonmarcos.clocktools.ui.WorldClockScreen()
        "fft" -> FftView(host)
        "tone" -> SoundGeneratorMode(mode)
        else -> Text("no view $view", Modifier.padding(CalcMetrics.gutter))
    }
}
