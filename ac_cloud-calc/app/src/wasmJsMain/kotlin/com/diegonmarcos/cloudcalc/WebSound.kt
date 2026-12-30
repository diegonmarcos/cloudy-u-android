package com.diegonmarcos.cloudcalc

import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import com.diegonmarcos.cloudcalc.audio.Generated
import com.diegonmarcos.cloudcalc.audio.Knobs
import com.diegonmarcos.cloudcalc.audio.Live
import com.diegonmarcos.cloudcalc.audio.SessionFile
import com.diegonmarcos.cloudcalc.audio.SoundDecl
import com.diegonmarcos.cloudcalc.sound.Generator
import com.diegonmarcos.cloudcalc.sound.Session
import com.diegonmarcos.cloudcalc.sound.Wav
import com.diegonmarcos.cloudcalc.ui.SoundHost
import com.diegonmarcos.cloudlib.cymatics.Cymatics
import com.diegonmarcos.cloudlib.cymatics.CymaticsPlate
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.FleetClock
import com.diegonmarcos.fleet.platform.PickedFile
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch

/** Microphone capture through an AudioWorklet: 16-bit chunks of [chunk] samples at [rate]; the handle stops it. */
@JsFun("""(rate, chunk, onChunk, onError) => { const h = { stop: false }; (async () => { try {
  if (!navigator.mediaDevices) throw new Error('This page may use the microphone only over https');
  const s = await navigator.mediaDevices.getUserMedia({ audio: { echoCancellation: false, noiseSuppression: false, autoGainControl: false } });
  const c = new AudioContext({ sampleRate: rate });
  const code = "class C extends AudioWorkletProcessor{process(i){const x=i[0][0];if(x)this.port.postMessage(x.slice());return true}}registerProcessor('calc-cap',C)";
  await c.audioWorklet.addModule(URL.createObjectURL(new Blob([code], { type: 'text/javascript' })));
  const n = new AudioWorkletNode(c, 'calc-cap'); let buf = new Int16Array(chunk), at = 0;
  n.port.onmessage = (e) => { for (const v of e.data) { buf[at++] = Math.max(-32768, Math.min(32767, Math.round(v * 32767))); if (at === chunk) { onChunk(buf); buf = new Int16Array(chunk); at = 0; } } };
  c.createMediaStreamSource(s).connect(n); n.connect(c.destination); if (c.state === 'suspended') c.resume();
  h.close = () => { n.port.onmessage = null; s.getTracks().forEach(t => t.stop()); c.close(); }; if (h.stop) h.close();
} catch (e) { onError(String((e && e.message) || e)); } })(); return h; }""")
private external fun jsCapture(rate: Int, chunk: Int, onChunk: (JsAny) -> Unit, onError: (String) -> Unit): JsAny

@JsFun("(h) => { h.stop = true; if (h.close) h.close(); }")
private external fun jsEnd(handle: JsAny)

@JsFun("(a, i) => a[i]")
private external fun jsSample(samples: JsAny, i: Int): Int

@JsFun("(n) => new Float32Array(n)")
private external fun jsFloats(n: Int): JsAny

@JsFun("(a, i, v) => { a[i] = v; }")
private external fun jsPut(samples: JsAny, i: Int, v: Float)

@JsFun("(a, rate) => { if (window.__calcPlay) window.__calcPlay.close(); const c = new AudioContext({ sampleRate: rate }); window.__calcPlay = c; const b = c.createBuffer(1, a.length, rate); b.copyToChannel(a, 0); const s = c.createBufferSource(); s.buffer = b; s.connect(c.destination); s.start(); if (c.state === 'suspended') c.resume(); }")
private external fun jsPlay(samples: JsAny, rate: Int)

@JsFun("() => { if (window.__calcPlay) { window.__calcPlay.close(); window.__calcPlay = null; } }")
private external fun jsStopPlay()

@JsFun("(t) => { const d = new Date(t), p = (n) => String(n).padStart(2, '0'); return d.getFullYear() + p(d.getMonth() + 1) + p(d.getDate()) + '-' + p(d.getHours()) + p(d.getMinutes()) + p(d.getSeconds()); }")
private external fun jsStamp(atMs: Double): String

private const val DIR = "sound"

/** The browser's [SoundHost]: Web Audio, the knobs in local storage and the sessions in the page's own file store. */
internal class WebSound(private val platform: AppPlatform) : SoundHost {
    private val kv = platform.kv("cloud_sound")
    override var live: Live? = null

    override suspend fun stream(rate: Int, chunk: Int, onChunk: (ShortArray) -> Unit) {
        val chunks = Channel<ShortArray>(64)
        val handle = jsCapture(
            rate, chunk,
            { a -> chunks.trySend(ShortArray(chunk) { jsSample(a, it).toShort() }) },
            { why -> chunks.close(IllegalStateException(why)) },
        )
        try {
            for (pcm in chunks) onChunk(pcm)
        } finally {
            jsEnd(handle)
        }
    }

    override suspend fun record(rate: Int, ms: Int): ShortArray {
        val out = ShortArray((rate.toLong() * ms / 1000).toInt())
        var got = 0
        val chunks = Channel<ShortArray>(Channel.UNLIMITED)
        val handle = jsCapture(
            rate, 1024,
            { a -> chunks.trySend(ShortArray(1024) { jsSample(a, it).toShort() }) },
            { why -> chunks.close(IllegalStateException(why)) },
        )
        try {
            while (got < out.size) {
                val pcm = chunks.receive()
                val n = minOf(pcm.size, out.size - got)
                pcm.copyInto(out, got, 0, n)
                got += n
            }
        } finally {
            jsEnd(handle)
        }
        return out
    }

    override fun plateMode(hz: Double): Pair<Int, Int> = Cymatics.modeOf(hz)
    override fun plateBlend(partials: List<Pair<Double, Double>>, size: Int): FloatArray = Cymatics.blend(partials, size)
    @Composable override fun Plate(field: FloatArray, grid: Int, modifier: Modifier) = CymaticsPlate(field, grid, modifier)

    override fun knobs(): Knobs {
        val c = SoundDecl.config
        fun d(k: String, def: Double) = kv.getString(k)?.toDoubleOrNull() ?: def
        return Knobs(d("calibration_db", c.calibrationDb), d("a4_hz", c.a4Hz), d("temperature_c", c.temperatureC))
    }

    override fun setKnobs(knobs: Knobs) {
        kv.putString("calibration_db", knobs.calibrationDb.toString())
        kv.putString("a4_hz", knobs.a4Hz.toString())
        kv.putString("temperature_c", knobs.temperatureC.toString())
    }

    override fun generate(spec: Generator.Spec): Generated {
        val cfg = SoundDecl.config
        // the volume cannot be read here, so the guard takes it as full
        val g = Generator.guard(spec, cfg.limits, cfg.sampleRate, 1.0)
        val pcm = Generator.pcm16(Generator.render(g.spec, cfg.sampleRate, cfg.limits.fadeMs))
        val played = pcm.isNotEmpty() && runCatching {
            val floats = jsFloats(pcm.size)
            pcm.forEachIndexed { i, v -> jsPut(floats, i, v / 32768f) }
            jsPlay(floats, cfg.sampleRate)
        }.isSuccess
        return Generated(g.spec, g.notes, pcm, cfg.sampleRate, FleetClock.nowMs(), played)
    }

    override fun stop() = jsStopPlay()
    override fun volume(): Double? = null

    override suspend fun sessions(): List<SessionFile> =
        platform.files.list(DIR).filter { !it.directory }.map { SessionFile(it.path.substringAfterLast('/'), it.size) }.sortedByDescending { it.name }

    override suspend fun save(session: Live): List<String> {
        val base = "session-" + jsStamp(session.startedAt.toDouble())
        val out = mutableListOf("$base.csv")
        platform.files.writeText("$DIR/$base.csv", Session.csv(session.snapshot()))
        val audio = session.audio()
        if (audio.isNotEmpty()) {
            platform.files.write("$DIR/$base.wav", Wav.encode(audio, session.sampleRate))
            out += "$base.wav"
        }
        return out
    }

    @Composable
    override fun rememberSessionExport(onNote: (String) -> Unit): (String) -> Unit {
        val scope = rememberCoroutineScope()
        return { name ->
            scope.launch {
                runCatching {
                    val bytes = platform.files.read("$DIR/$name") ?: return@launch
                    val mime = if (name.endsWith(".wav")) "audio/wav" else "text/csv"
                    if (platform.files.export(PickedFile(name, mime, bytes))) onNote(webStrings.getValue("sound_exported").replace("%1\$s", name))
                }.onFailure { onNote(it.message ?: it.toString()) }
            }
        }
    }
}
