package com.diegonmarcos.cloudcanvas.audio

import kotlin.math.abs
import kotlin.math.roundToLong

/** [x] with one decimal, rounded half up (the Play page's millisecond, beat and hertz figures). */
fun oneDecimal(x: Double): String {
    val t = (abs(x) * 10).roundToLong()
    return (if (x < 0 && t != 0L) "-" else "") + "${t / 10}.${t % 10}"
}

/** What the output is, for the Play page's engine line and files/audio-latency.txt. */
data class OutStatus(
    val path: String,
    val rate: Int,
    val burst: Int,
    val bufferFrames: Int,
    val ringFrames: Int,
    val exclusive: Boolean,
    val lowLatency: Boolean,
    val float: Boolean,
    val latencyMs: Double = -1.0,
    val underruns: Long = 0,
) {
    /** One line: "Oboe AAudio, LowLatency, Exclusive, float, 48000 Hz, burst 96, 14.2 ms, 0 under-runs". */
    fun line(): String = buildString {
        append(path).append(", ").append(if (lowLatency) "LowLatency" else "default latency").append(", ").append(if (exclusive) "Exclusive" else "Shared")
        append(", ").append(if (float) "float" else "16-bit").append(", ").append(rate).append(" Hz, burst ").append(burst)
        append(", ").append(if (latencyMs >= 0) "${oneDecimal(latencyMs)} ms" else "latency pending").append(", ").append(underruns).append(" under-runs")
    }
}

/** A microphone take in progress: [stop] returns what was captured. */
interface Recorder {
    val error: String?

    /** The level of the last chunk read (0..1), for the REC meter. */
    val level: Float
    fun start(): Boolean
    fun stop(): FloatArray
}

/** #2490 the sound the Play page's controller reaches the device for: the output, the SoundFont synth, the sampled bank and the microphone. */
interface PlayAudio {
    /** The engine's sample rate: the device's output rate. */
    val sampleRate: Int

    /** The output now (null while stopped). */
    val status: OutStatus?

    /** The SoundFont configuration, or null where this platform has no synthesizer for it (Classic then plays). */
    val soundFont: SfDecl?

    fun start(engine: MixEngine)
    fun stop()

    /** Loads the bank off the page's thread and hands the synth, or the reason there is none, to [done]. */
    fun openSoundFont(done: (SfBackend?, SfStatus) -> Unit)

    /** A synth of its own at [rate] for the offline export, or null. */
    fun exportSoundFont(rate: Int): SfBackend?

    /** Decodes the bundled samples into [SampleBank.current] once; [done] gets the number decoded and the number that failed. */
    fun loadSamples(done: (ok: Int, failed: Int) -> Unit)

    fun recorder(maxFrames: Int): Recorder
}
