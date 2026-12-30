@file:OptIn(ExperimentalWasmJsInterop::class)

package com.diegonmarcos.cloudcanvas.audio

import kotlin.js.Promise
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.await
import kotlinx.coroutines.launch

/**
 * [PlayAudio] in the browser: Web Audio. The engine renders into a script processor's blocks, the bundled Ogg samples are decoded by
 * decodeAudioData and a microphone take is captured from getUserMedia. There is no SoundFont synthesizer here yet, so Classic plays.
 */
class WebPlayAudio(private val scope: CoroutineScope) : PlayAudio {
    private val context = jsContext()
    override val sampleRate: Int = jsRate(context)
    override var status: OutStatus? = null
        private set
    override val soundFont: SfDecl? = null
    private var node: JsAny? = null
    private var loading = false

    override fun start(engine: MixEngine) {
        if (node != null) return
        val l = FloatArray(BLOCK)
        val r = FloatArray(BLOCK)
        node = jsProcessor(context, BLOCK, 0) { _, left, right ->
            engine.render(l, r, BLOCK)
            for (i in 0 until BLOCK) { jsSet(left, i, l[i]); jsSet(right, i, r[i]) }
        }
        status = OutStatus("Web Audio", sampleRate, BLOCK, BLOCK, 0, exclusive = false, lowLatency = false, float = true, latencyMs = BLOCK * 1000.0 / sampleRate)
    }

    override fun stop() {
        node?.let { jsDisconnect(it) }
        node = null
        status = null
    }

    override fun openSoundFont(done: (SfBackend?, SfStatus) -> Unit) = done(null, SfStatus("", emptyMap(), "the browser has no SoundFont synthesizer"))

    override fun exportSoundFont(rate: Int): SfBackend? = null

    override fun loadSamples(done: (ok: Int, failed: Int) -> Unit) {
        if (loading) return
        loading = true
        scope.launch {
            var ok = 0
            var failed = 0
            suspend fun one(path: String): Sample? = runCatching {
                val pcm = jsDecode(context, path).await<JsAny>()
                Sample(ShortArray(jsLength(pcm)) { (jsGet(pcm, it).coerceIn(-1f, 1f) * 32767f).toInt().toShort() }, sampleRate)
            }.getOrNull().also { if (it != null) ok++ else failed++ }
            val drums = LinkedHashMap<Drum, Layered>()
            for (d in SampleBank.DRUM_FILES.keys) {
                val layers = (1..SampleBank.DRUM_LAYERS).mapNotNull { one(SampleBank.drumAsset(d, it)) }
                if (layers.isNotEmpty()) drums[d] = Layered(layers)
            }
            SampleBank.current = SampleBank(emptyMap(), drums)
            val piano = LinkedHashMap<Int, Layered>()
            for (root in SampleBank.PIANO_ROOTS) {
                val layers = (1..SampleBank.PIANO_LAYERS).mapNotNull { one(SampleBank.pianoAsset(root, it)) }
                if (layers.isNotEmpty()) piano[root] = Layered(layers)
            }
            SampleBank.current = SampleBank(piano, drums)
            done(ok, failed)
        }
    }

    override fun recorder(maxFrames: Int): Recorder = WebRecorder(context, maxFrames)

    private companion object { const val BLOCK = 2048 }
}

/** A take from the microphone; the browser asks for the permission when the first take starts. */
private class WebRecorder(private val context: JsAny, private val maxFrames: Int) : Recorder {
    override var error: String? = null
        private set
    override var level: Float = 0f
        private set
    private var buf = FloatArray(0)
    private var len = 0
    private var capture: JsAny? = null

    override fun start(): Boolean {
        if (!jsHasMicrophone()) { error = "This browser has no microphone access"; return false }
        buf = FloatArray(maxFrames.coerceAtLeast(1))
        len = 0
        capture = jsCapture(context, { samples ->
            var peak = 0f
            for (i in 0 until jsLength(samples)) {
                val v = jsGet(samples, i)
                if (len < buf.size) { buf[len] = v; len++ }
                if (kotlin.math.abs(v) > peak) peak = kotlin.math.abs(v)
            }
            level = peak.coerceIn(0f, 1f)
        }, { why -> error = why.toString() })
        return true
    }

    override fun stop(): FloatArray {
        capture?.let { jsStopCapture(it) }
        capture = null
        level = 0f
        return buf.copyOf(len)
    }
}

@JsFun("() => new (window.AudioContext || window.webkitAudioContext)()")
private external fun jsContext(): JsAny

@JsFun("(c) => c.sampleRate | 0")
private external fun jsRate(c: JsAny): Int

@JsFun("""(c, size, inputs, render) => { const p = c.createScriptProcessor(size, inputs, 2);
  p.onaudioprocess = e => render(e, e.outputBuffer.getChannelData(0), e.outputBuffer.getChannelData(1)); p.connect(c.destination); c.resume(); return p; }""")
private external fun jsProcessor(c: JsAny, size: Int, inputs: Int, render: (JsAny, JsAny, JsAny) -> Unit): JsAny

@JsFun("(p) => { p.onaudioprocess = null; p.disconnect(); }")
private external fun jsDisconnect(p: JsAny)

@JsFun("(a, i, v) => { a[i] = v; }")
private external fun jsSet(a: JsAny, i: Int, v: Float)

@JsFun("(a, i) => a[i]")
private external fun jsGet(a: JsAny, i: Int): Float

@JsFun("(a) => a.length")
private external fun jsLength(a: JsAny): Int

@JsFun("""(c, url) => fetch(url).then(r => { if (!r.ok) throw new Error(url); return r.arrayBuffer(); }).then(b => c.decodeAudioData(b)).then(a => {
  const out = new Float32Array(a.length);
  for (let ch = 0; ch < a.numberOfChannels; ch++) { const d = a.getChannelData(ch); for (let i = 0; i < out.length; i++) out[i] += d[i] / a.numberOfChannels; }
  return out; })""")
private external fun jsDecode(c: JsAny, url: String): Promise<JsAny>

@JsFun("() => !!(navigator.mediaDevices && navigator.mediaDevices.getUserMedia)")
private external fun jsHasMicrophone(): Boolean

@JsFun("""(c, data, fail) => { const h = { stopped: false };
  navigator.mediaDevices.getUserMedia({ audio: true }).then(s => {
    if (h.stopped) { s.getTracks().forEach(t => t.stop()); return; }
    h.stream = s; h.source = c.createMediaStreamSource(s); h.node = c.createScriptProcessor(2048, 1, 1);
    h.node.onaudioprocess = e => data(e.inputBuffer.getChannelData(0));
    h.source.connect(h.node); h.node.connect(c.destination); c.resume();
  }).catch(e => fail(e && e.name === 'NotAllowedError' ? 'Microphone permission is missing' : 'The microphone could not be opened'));
  return h; }""")
private external fun jsCapture(c: JsAny, data: (JsAny) -> Unit, fail: (JsString) -> Unit): JsAny

@JsFun("(h) => { h.stopped = true; if (h.node) { h.node.onaudioprocess = null; h.node.disconnect(); h.source.disconnect(); h.stream.getTracks().forEach(t => t.stop()); } }")
private external fun jsStopCapture(h: JsAny)
