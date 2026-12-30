package com.diegonmarcos.cloudcalc

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.diegonmarcos.cloudcalc.measure.LfLibrary
import com.diegonmarcos.cloudcalc.measure.LfReader
import com.diegonmarcos.cloudcalc.measure.LfTag
import com.diegonmarcos.cloudcalc.sound.Wav
import com.diegonmarcos.cloudcalc.ui.LfHost
import com.diegonmarcos.cloudcalc.ui.RecorderHost
import com.diegonmarcos.cloudcalc.ui.Recording
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.FleetClock
import com.diegonmarcos.fleet.platform.PickedFile
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@JsFun("(t) => { const d = new Date(t), p = (n) => String(n).padStart(2, '0'); return d.getFullYear() + p(d.getMonth() + 1) + p(d.getDate()) + '_' + p(d.getHours()) + p(d.getMinutes()) + p(d.getSeconds()); }")
private external fun jsRecordingStamp(atMs: Double): String

@JsFun("(n) => new Float32Array(n)")
private external fun jsSamples(n: Int): JsAny

@JsFun("(a, i, v) => { a[i] = v; }")
private external fun jsSetSample(samples: JsAny, i: Int, v: Float)

@JsFun("(a, rate, onEnd) => { const c = new AudioContext(); window.__calcRecording = c; const b = c.createBuffer(1, a.length, rate); b.copyToChannel(a, 0); const s = c.createBufferSource(); s.buffer = b; s.connect(c.destination); s.onended = () => { if (window.__calcRecording === c) { window.__calcRecording = null; c.close(); onEnd(); } }; s.start(); if (c.state === 'suspended') c.resume(); }")
private external fun jsPlayRecording(samples: JsAny, rate: Int, onEnd: () -> Unit)

@JsFun("() => { const c = window.__calcRecording; if (c) { window.__calcRecording = null; c.close(); } }")
private external fun jsStopRecording()

/** The browser's recorder: Web Audio capture into a WAV in the page's own file store; Share downloads it. */
internal class WebRecorder(private val platform: AppPlatform, private val sound: WebSound) : RecorderHost {
    private fun path(dir: String, name: String) = "$dir/$name"

    override suspend fun recordings(dir: String): List<Recording> =
        platform.files.list(dir).filter { !it.directory && it.path.endsWith(".wav") }
            .map { Recording(it.path.substringAfterLast('/'), it.size) }.sortedByDescending { it.name }

    override suspend fun capture(dir: String, rate: Int, onSamples: (Long) -> Unit) {
        val name = "rec_" + jsRecordingStamp(FleetClock.nowMs().toDouble()) + ".wav"
        val chunks = mutableListOf<ShortArray>()
        var samples = 0
        try {
            sound.stream(rate, rate / 10) { pcm -> chunks += pcm; samples += pcm.size; onSamples(samples.toLong()) }
        } finally {
            // however the recording ends, what was heard is kept; a capture that heard nothing leaves no file
            if (samples > 0) withContext(NonCancellable) {
                val all = ShortArray(samples)
                var at = 0
                chunks.forEach { it.copyInto(all, at); at += it.size }
                platform.files.write(path(dir, name), Wav.encode(all, rate))
            }
        }
    }

    override suspend fun play(dir: String, name: String, onEnd: () -> Unit) {
        stopPlay()
        val audio = Wav.decode(platform.files.read(path(dir, name)) ?: error("$name is gone"))
        val floats = jsSamples(audio.pcm.size)
        audio.pcm.forEachIndexed { i, v -> jsSetSample(floats, i, v / 32768f) }
        jsPlayRecording(floats, audio.sampleRate, onEnd)
    }

    override fun stopPlay() = jsStopRecording()

    override suspend fun share(dir: String, name: String) {
        platform.files.export(PickedFile(name, "audio/wav", platform.files.read(path(dir, name)) ?: error("$name is gone")))
    }

    override suspend fun delete(dir: String, name: String) {
        platform.files.delete(path(dir, name))
    }
}

/** The browser's LF-RFID side: no reader link (USB and Bluetooth readers are opened by the APK); the library is kept in this page. */
internal class WebLf(private val platform: AppPlatform) : LfHost {
    private val kv = platform.kv("cloud_calc_lfrfid")
    private val saved = mutableStateListOf<LfTag>().apply { kv.getString("tags")?.let { runCatching { addAll(LfLibrary.fromJson(it)) } } }

    override val reader: LfReader? = null
    override var lastTag: LfTag? by mutableStateOf(null)
    override val log: List<String> = emptyList()
    override val library: List<LfTag> get() = saved

    @Composable
    override fun ReaderCard() {
        Text("No reader on the web: USB and Bluetooth readers are opened by the APK. The library here loads, imports and exports saved tags.",
            style = MaterialTheme.typography.titleSmall)
    }

    override fun send(cmd: String) {}
    override fun add(tags: List<LfTag>) { saved.addAll(tags); keep() }
    override fun removeAt(index: Int) { saved.removeAt(index); keep() }
    private fun keep() = kv.putString("tags", LfLibrary.toJson(saved.toList()))

    private val scope = MainScope()

    override fun share(body: String, mime: String) {
        val name = if (mime.endsWith("json")) "lf-tags.json" else "lf-tags.csv"
        // a page hands a file over with a suspending download
        scope.launch { runCatching { platform.files.export(PickedFile(name, mime, body.encodeToByteArray())) } }
    }

    @Composable
    override fun rememberImport(onText: (Result<String>) -> Unit): () -> Unit {
        val scope = rememberCoroutineScope()
        return {
            scope.launch {
                runCatching { platform.files.pick()?.bytes?.decodeToString() }
                    .onSuccess { text -> if (text != null) onText(Result.success(text)) }
                    .onFailure { onText(Result.failure(it)) }
            }
        }
    }
}
