package com.diegonmarcos.cloudcalc.audio

import com.diegonmarcos.cloudcalc.calcDecl
import com.diegonmarcos.cloudcalc.sound.Analysis
import com.diegonmarcos.cloudcalc.sound.Generator
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * build.json::sound (#772), decoded once: the analysis thresholds, the three per-device knobs'
 * defaults, how long to listen, the history session and the generator's safe-volume guard.
 * [parse] is pure so DeclarationsTest runs it against this repository's own build.json.
 */
object SoundDecl {
    data class History(val refreshMs: Int, val maxSamples: Int, val rows: Int, val bands: Int, val fminHz: Double, val maxWavSeconds: Int)

    data class Config(
        val sampleRate: Int,
        val analysis: Analysis.Params,
        val calibrationDb: Double,
        val a4Hz: Double,
        val temperatureC: Double,
        val recordMs: Int,
        val maxRecordMs: Int,
        val history: History,
        val limits: Generator.Limits,
        val generatorDefaults: Generator.Spec,
        val spectrogramWidth: Int,
        val spectrogramHeight: Int,
    )

    val config: Config by lazy { parse(calcDecl("sound")) }

    fun parse(json: String): Config {
        val o = Json.parseToJsonElement(json).jsonObject
        fun JsonObject.obj(k: String) = getValue(k).jsonObject
        fun JsonObject.str(k: String) = getValue(k).jsonPrimitive.content
        fun JsonObject.num(k: String) = str(k).toDouble()
        fun JsonObject.int(k: String) = str(k).toInt()
        fun JsonObject.opt(k: String, d: Double) = this[k]?.jsonPrimitive?.content?.toDoubleOrNull() ?: d
        fun JsonObject.opt(k: String, d: Int) = this[k]?.jsonPrimitive?.content?.toDoubleOrNull()?.toInt() ?: d
        val a = o.obj("analysis")
        val d = Analysis.Params()
        val def = o.obj("defaults")
        val h = o.obj("history")
        val g = o.obj("generator")
        val gd = g.obj("defaults")
        val sp = o.obj("identify").obj("spectrogram")
        return Config(
            sampleRate = o.int("sample_rate"),
            analysis = Analysis.Params(
                frame = a.opt("frame", d.frame), hop = a.opt("hop", d.hop), block = a.opt("block", d.block),
                fmin = a.opt("fmin", d.fmin), fmax = a.opt("fmax", d.fmax), yinThreshold = a.opt("yin_threshold", d.yinThreshold),
                gateDb = a.opt("gate_db", d.gateDb), silenceDb = a.opt("silence_db", d.silenceDb),
                minEventMs = a.opt("min_event_ms", d.minEventMs), mergeGapMs = a.opt("merge_gap_ms", d.mergeGapMs),
                impulseMs = a.opt("impulse_ms", d.impulseMs), impulseDecayMs = a.opt("impulse_decay_ms", d.impulseDecayMs),
                noiseFlatness = a.opt("noise_flatness", d.noiseFlatness), toneStability = a.opt("tone_stability", d.toneStability),
                chirpChange = a.opt("chirp_change", d.chirpChange), periodicCv = a.opt("periodic_cv", d.periodicCv),
                harmonics = a.opt("harmonics", d.harmonics), onsetK = a.opt("onset_k", d.onsetK),
                onsetWindow = a.opt("onset_window", d.onsetWindow), onsetDelta = a.opt("onset_delta", d.onsetDelta),
                onsetRiseDb = a.opt("onset_rise_db", d.onsetRiseDb),
            ),
            calibrationDb = def.num("calibration_db"),
            a4Hz = def.num("a4_hz"),
            temperatureC = def.num("temperature_c"),
            recordMs = o.int("record_ms"),
            maxRecordMs = o.int("max_record_ms"),
            history = History(h.int("refresh_ms"), h.int("max_samples"), h.int("waterfall_rows"), h.int("bands"), h.num("fmin_hz"), h.int("max_wav_seconds")),
            limits = Generator.Limits(
                maxAmplitude = g.num("max_amplitude"), minHz = g.num("min_hz"), maxHz = g.num("max_hz"),
                maxBeatHz = g.num("max_beat_hz"), maxMs = g.int("max_ms"), fadeMs = g.int("fade_ms"),
                loudVolume = g.num("loud_volume"), loudAmplitude = g.num("loud_amplitude"),
            ),
            generatorDefaults = Generator.Spec(gd.str("kind"), gd.str("wave"), gd.num("f1"), gd.num("f2"), gd.num("amplitude"), gd.int("ms")),
            spectrogramWidth = sp.int("width"),
            spectrogramHeight = sp.int("height"),
        )
    }
}
