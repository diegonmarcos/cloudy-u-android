package com.diegonmarcos.cloudcanvas.audio

import com.diegonmarcos.cloudcanvas.json.jsonObjectOf
import com.diegonmarcos.cloudcanvas.json.num
import com.diegonmarcos.cloudcanvas.json.obj
import com.diegonmarcos.cloudcanvas.json.str
import com.diegonmarcos.cloudcanvas.json.text
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.math.roundToInt

/**
 * #1809 the Play page's SoundFont engine: FluidSynth (LGPL-2.1, its official Android build, dynamically linked) playing the bundled
 * General MIDI bank GeneralUser GS through libcanvasaudio.so (app/src/main/cpp). Everything here but [SfNative] and [FluidSynthBackend]
 * is pure Kotlin, so the JVM suite checks the declaration, the GM map and the channel layout against build.json and the bank itself.
 */
enum class EngineKind(val id: String, val label: String) {
    SoundFont("soundfont", "SoundFont"), Classic("classic", "Classic");

    companion object {
        fun of(id: String?): EngineKind = entries.firstOrNull { it.id == id } ?: SoundFont
    }
}

data class Preset(val bank: Int, val program: Int, val name: String)

/** assets/soundfont/soundfont.json (build.json::audio.soundfont.config_asset), decoded: the engine's configuration for the bundled bank. */
class SfDecl(
    val engine: String,
    val engineVersion: String,
    val engineLicence: String,
    val bankAsset: String,
    val bankName: String,
    val bankVersion: String,
    val bankAuthor: String,
    val bankLicence: String,
    val groups: Int,
    val midiChannels: Int,
    val kinds: List<String>,
    val presets: Map<String, Preset>,
    val drumNotes: Map<String, Int>,
    val settings: List<Pair<String, String>>,
    val exclusive: Boolean,
    val ringBursts: Int,
) {
    /** The same bank and layout played by another synthesizer, named as what it is. */
    fun playedBy(name: String, version: String, licence: String): SfDecl = SfDecl(
        name, version, licence, bankAsset, bankName, bankVersion, bankAuthor, bankLicence, groups, midiChannels, kinds, presets, drumNotes,
        settings, exclusive, ringBursts,
    )

    companion object {
        fun parse(json: String): SfDecl {
            val o = jsonObjectOf(json)
            val bank = o.getValue("bank").jsonObject
            val pr = o.getValue("presets").jsonObject
            val dn = o.getValue("drum_notes").jsonObject
            val st = o.getValue("settings").jsonObject
            val out = o.obj("output")
            val kinds = o.getValue("kinds").jsonArray.map { it.jsonPrimitive.content }
            return SfDecl(
                o.text("engine"), o.text("engine_version"), o.text("engine_licence"),
                bank.text("asset"), bank.text("name"), bank.text("version"), bank.text("author"), bank.text("licence"),
                o.int("audio_groups"), o.int("midi_channels"), kinds,
                pr.keys.associateWith { k -> pr.getValue(k).jsonObject.let { Preset(it.int("bank"), it.int("program"), it.text("name")) } },
                dn.keys.associateWith { dn.int(it) },
                st.keys.map { it to st.text(it) },
                (out?.str("sharing_mode", "Exclusive") ?: "Exclusive") == "Exclusive",
                out?.num("ring_bursts")?.toInt() ?: 3,
            )
        }

        private fun JsonObject.int(key: String): Int = getValue(key).jsonPrimitive.int

        /** Where the configuration sits in the APK's assets. */
        const val ASSET = "soundfont/soundfont.json"
    }
}

/** Instruments to General MIDI: the preset of each kind, the GM drum key of each pad, and the MIDI channel of a (track, kind). */
object GmMap {
    fun kind(inst: Inst, wave: Wave): String = when (inst) {
        Inst.Piano -> "piano"
        Inst.Drums -> "drums"
        Inst.Synth -> "synth_" + wave.name.lowercase()
    }

    /** Every kind the Play page can play: the piano, the kit and the synth in each of its waves. */
    fun allKinds(): List<Pair<Inst, Wave>> = listOf(Inst.Piano to Wave.Sine, Inst.Drums to Wave.Sine) + Wave.entries.map { Inst.Synth to it }

    /** channel = kind index * groups + (track - 1): the channel's output group is its track (FluidSynth renders channel c into group c % groups). */
    fun channel(d: SfDecl, track: Int, inst: Inst, wave: Wave): Int {
        val k = d.kinds.indexOf(kind(inst, wave))
        require(k >= 0) { "no SoundFont kind for $inst/$wave" }
        return k * d.groups + (track - 1).coerceIn(0, d.groups - 1)
    }

    /** The drum pad a stored drum note names (a loop stores the pad's ordinal). */
    fun drum(note: Int): Drum = Drum.entries[note.mod(Drum.entries.size)]

    /** The MIDI key a note plays: the GM percussion key of a drum pad, the note itself otherwise. */
    fun key(d: SfDecl, inst: Inst, note: Int): Int =
        if (inst == Inst.Drums) d.drumNotes.getValue(drum(note).name) else note.coerceIn(0, 127)

    /** A touch velocity 0..1 to MIDI 1..127. */
    fun velocity(vel: Float): Int = (1f + vel.coerceIn(0f, 1f) * 126f).roundToInt()

    fun preset(d: SfDecl, inst: Inst, wave: Wave): Preset = d.presets.getValue(kind(inst, wave))
}

/**
 * The SoundFont synth as the mixer sees it (MixEngine): MIDI in, one stereo plane pair per output group plus the four effects planes
 * (reverb L/R, chorus L/R) out. The JVM suite drives MixEngine through a fake.
 */
interface SfBackend {
    val groups: Int
    fun noteOn(ch: Int, key: Int, vel: Int)
    fun noteOff(ch: Int, key: Int)
    fun cc(ch: Int, num: Int, value: Int)
    fun allNotesOff()

    /** ADDS [len] frames at [offset] into [planes]: plane p (0 until 2 * groups + 4) starts at p * [stride]. */
    fun process(planes: FloatArray, stride: Int, offset: Int, len: Int)
    fun close()
}

/** What the SoundFont engine resolved: the version, every kind's preset as the bank names it, or why it is not available. */
data class SfStatus(val engineVersion: String, val presetNames: Map<String, String>, val error: String? = null)
