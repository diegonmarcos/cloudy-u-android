package com.diegonmarcos.cloudcanvas.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import com.diegonmarcos.cloudcanvas.audio.WebPlayAudio
import com.diegonmarcos.fleet.platform.LocalAppPlatform
import com.diegonmarcos.fleet.platform.PickedFile
import kotlinx.coroutines.launch

/** The Play page's controller over Web Audio; its settings are the browser's "canvas_play" store. */
@Composable
fun rememberPlayController(demo: Boolean, defaultEngine: String): PlayController {
    val platform = LocalAppPlatform.current
    val scope = rememberCoroutineScope()
    return remember {
        val audio = WebPlayAudio(scope, platform.docs.require("audio.soundfont"), platform.docs.require("audio.soundfont.web_url"))
        PlayController(audio, platform.kv("canvas_play"), demo, defaultEngine)
    }
}

/** The browser: the WAV is rendered and downloaded. */
@Composable
actual fun rememberPlayFiles(ctl: PlayController): PlayFiles {
    val files = LocalAppPlatform.current.files
    val scope = rememberCoroutineScope()
    return PlayFiles(
        export = {
            var wav: PickedFile? = null
            ctl.exportWav { name, bytes -> wav = PickedFile(name, "audio/wav", bytes); true }
            wav?.let { f -> scope.launch { if (!files.export(f)) ctl.message = "The browser refused the download." } }
        },
        folder = { ctl.message = "The browser saves exports to its download folder." },
    )
}

/** The browser asks for the microphone itself when the take starts. */
@Composable
actual fun rememberMicGate(ctl: PlayController): () -> Boolean = { true }
