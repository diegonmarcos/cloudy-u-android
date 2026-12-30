package com.diegonmarcos.cloudcanvas.audio

/** PCM helpers the decoder uses, kept pure for the JVM suite. */
object Pcm {
    /** Interleaved [channels]-channel PCM to mono (the channel average). */
    fun toMono(pcm: ShortArray, channels: Int): ShortArray {
        if (channels <= 1) return pcm
        val n = pcm.size / channels
        return ShortArray(n) { f -> (0 until channels).sumOf { pcm[f * channels + it].toInt() }.div(channels).toShort() }
    }
}
