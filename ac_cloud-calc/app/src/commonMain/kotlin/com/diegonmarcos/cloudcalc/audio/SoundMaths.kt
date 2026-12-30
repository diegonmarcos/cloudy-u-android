package com.diegonmarcos.cloudcalc.audio

import com.diegonmarcos.cloudcalc.calcLocked
import com.diegonmarcos.cloudcalc.sound.Air
import com.diegonmarcos.cloudcalc.sound.Analysis
import com.diegonmarcos.cloudcalc.sound.Dsp
import com.diegonmarcos.cloudcalc.sound.Generator
import com.diegonmarcos.cloudcalc.sound.Notes
import com.diegonmarcos.cloudcalc.sound.Pitch
import com.diegonmarcos.cloudcalc.sound.Session
import com.diegonmarcos.fleet.platform.FleetClock
import kotlin.math.min
import kotlin.math.roundToLong
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** The three per-device knobs: level calibration, tuning reference, air temperature. */
data class Knobs(val calibrationDb: Double, val a4Hz: Double, val temperatureC: Double) {
    val speed: Double get() = Air.speedOfSound(temperatureC)
}

data class Generated(val spec: Generator.Spec, val notes: List<String>, val pcm: ShortArray, val sampleRate: Int, val at: Long, val played: Boolean)

/** A saved History session file. */
data class SessionFile(val name: String, val bytes: Long)

/** The History mode's running session, kept outside the screen so leaving the tab keeps it. */
class Live(val sampleRate: Int, val maxSamples: Int, val maxAudio: Int, rows: Int, bands: Int) {
    val samples = ArrayList<Session.Sample>()
    val spectrogram = Spectrogram(rows, bands)
    private val kept = ShortArray(maxAudio)
    var audioLength = 0; private set
    var running = false
    val startedAt = FleetClock.nowMs()

    fun add(s: Session.Sample): Unit = calcLocked(this) {
        samples += s
        if (samples.size > maxSamples) samples.removeAt(0)
    }

    fun snapshot(): List<Session.Sample> = calcLocked(this) { samples.toList() }

    fun keep(pcm: ShortArray): Unit = calcLocked(this) {
        val n = minOf(pcm.size, maxAudio - audioLength)
        if (n > 0) { pcm.copyInto(kept, audioLength, 0, n); audioLength += n }
    }

    fun audio(): ShortArray = calcLocked(this) { kept.copyOf(audioLength) }
}

/** What the Sound tools compute from samples, the same on the APK and the web page. */
object SoundMaths {
    const val FLOOR_DB = -100.0

    /** One live reading: what the meter, the History graphs and the waterfall show. */
    data class Reading(
        val levelDb: Double,
        val aDb: Double,
        val cDb: Double,
        val peakDb: Double,
        val dominantHz: Double,
        val f0: Double?,
        val note: Notes.Note?,
        val wavelengthM: Double?,
        val spectrumDb: DoubleArray,
        val pcm: ShortArray,
    )

    /** [pcm]'s size must be a power of two (the FFT size). Levels are calibrated by [knobs]. */
    fun reading(pcm: ShortArray, sampleRate: Int, cfg: SoundDecl.Config, knobs: Knobs): Reading {
        val level = Dsp.levelDbfs(pcm)
        val spectrum = Dsp.spectrumDb(pcm, pcm.size)
        val a = cfg.analysis
        val f0 = if (level < a.silenceDb) null
            else Pitch.yin(Dsp.toDoubles(pcm, min(pcm.size, a.frame)), sampleRate, a.fmin, a.fmax, a.yinThreshold)?.hz
        val dominant = Dsp.peakHzInterpolated(spectrum, sampleRate)
        return Reading(
            level + knobs.calibrationDb,
            Dsp.aWeightedDbfs(level, spectrum, sampleRate) + knobs.calibrationDb,
            Dsp.cWeightedDbfs(level, spectrum, sampleRate) + knobs.calibrationDb,
            Dsp.peakDbfs(pcm),
            dominant,
            f0,
            f0?.let { Notes.of(it, knobs.a4Hz) },
            Air.wavelength(f0 ?: dominant, knobs.speed),
            spectrum,
            pcm,
        )
    }

    fun analyze(pcm: ShortArray, sampleRate: Int, cfg: SoundDecl.Config = SoundDecl.config): Analysis.Result =
        Analysis.analyze(Dsp.toDoubles(pcm), sampleRate, cfg.analysis)

    /** What a screen and the debug route report for a buffer: the model's summary plus wavelength. */
    fun summary(r: Analysis.Result, knobs: Knobs): JsonObject {
        val f = r.f0 ?: r.peakHz
        val note = r.f0?.let { Notes.of(it, knobs.a4Hz) }
        fun num(v: Number?) = v?.let { JsonPrimitive(it) } ?: JsonNull
        return JsonObject(
            Session.describe(r, knobs.calibrationDb, knobs.a4Hz) + mapOf(
                "frequency_hz" to num((f * 10).roundToLong() / 10.0),
                "cents" to num(note?.let { it.cents.roundToLong() }),
                "wavelength_m" to num(Air.wavelength(f, knobs.speed)?.let { (it * 10000).roundToLong() / 10000.0 }),
                "speed_of_sound_m_s" to num((knobs.speed * 10).roundToLong() / 10.0),
            ),
        )
    }
}
