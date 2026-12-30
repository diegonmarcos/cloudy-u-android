package com.diegonmarcos.cloudcanvas.audio

import android.content.Context

/** [PlayAudio] on the phone: the Oboe / AudioTrack output, FluidSynth, the MediaCodec sample decoder and AudioRecord. */
class AndroidPlayAudio(private val ctx: Context) : PlayAudio {
    private val out = AudioOut(ctx)
    override val sampleRate: Int get() = out.sampleRate
    override val status: OutStatus? get() = out.status
    override val soundFont: SfDecl? = runCatching { SfDecl.load(ctx.assets) }.getOrNull()

    override fun start(engine: MixEngine) = out.start(engine)
    override fun stop() = out.stop()

    override fun openSoundFont(done: (SfBackend?, SfStatus) -> Unit) {
        val d = soundFont ?: return
        Thread({
            val (b, st) = FluidSynthBackend.open(ctx.assets, d, sampleRate)
            done(b, st)
        }, "canvas-soundfont").apply { priority = Thread.NORM_PRIORITY - 1 }.start()
    }

    override fun exportSoundFont(rate: Int): SfBackend? = soundFont?.let { FluidSynthBackend.open(ctx.assets, it, rate).first }

    override fun loadSamples(done: (ok: Int, failed: Int) -> Unit) = SampleLoader.loadAsync(ctx, done)

    override fun recorder(maxFrames: Int): Recorder = MicRecorder(sampleRate, maxFrames)
}
