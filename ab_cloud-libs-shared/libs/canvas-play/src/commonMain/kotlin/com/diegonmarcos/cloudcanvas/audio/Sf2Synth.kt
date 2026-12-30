package com.diegonmarcos.cloudcanvas.audio

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/*
 * #2490 a SoundFont 2 synthesizer in shared Kotlin, for the platforms without FluidSynth (the browser): the same General MIDI bank and
 * [SfBackend] the mixer drives on the phone. It covers what the bank uses to sound right: preset and instrument zones by key and
 * velocity, the sample offsets and loops, both envelopes, the low-pass filter, the two LFOs, pan, tuning, exclusive classes and the
 * velocity and key modulators (the SoundFont 2.01 defaults and the bank's own). It has no reverb or chorus: the effect planes stay silent.
 */

private const val GEN_COUNT = 61

private class Modulator(val src: Int, val dest: Int, val amount: Int, val amountSrc: Int) {
    fun sameAs(o: Modulator) = src == o.src && dest == o.dest && amountSrc == o.amountSrc
}

private class Zone(
    val keyLo: Int,
    val keyHi: Int,
    val velLo: Int,
    val velHi: Int,
    val gens: Map<Int, Int>,
    val mods: List<Modulator>,
    val link: Int,
)

private class SampleHead(val start: Int, val end: Int, val loopStart: Int, val loopEnd: Int, val rate: Int, val pitch: Int, val correction: Int)

/** One thing to sound: a sample and its generator values after instrument, preset and modulators. */
private class Sounding(val head: SampleHead, val gen: IntArray)

/** A parsed bank; [data] is the file, whose 16 bit samples are read in place. */
class Sf2Bank private constructor(
    private val data: ByteArray,
    private val samplesAt: Int,
    private val presets: Map<Int, List<Zone>>,
    private val names: Map<Int, String>,
    private val instruments: List<List<Zone>>,
    private val heads: List<Any>,
) {
    fun presetName(bank: Int, program: Int): String? = names[bank * 128 + program]

    internal fun sample(i: Int): Float {
        val o = samplesAt + i * 2
        return ((data[o].toInt() and 0xFF) or (data[o + 1].toInt() shl 8)) / 32768f
    }

    internal fun zones(bank: Int, program: Int, key: Int, vel: Int): List<Any> {
        val out = ArrayList<Any>()
        for (pz in presets[bank * 128 + program] ?: return out) {
            if (key !in pz.keyLo..pz.keyHi || vel !in pz.velLo..pz.velHi) continue
            for (iz in instruments.getOrNull(pz.link) ?: continue) {
                if (key !in iz.keyLo..iz.keyHi || vel !in iz.velLo..iz.velHi) continue
                val head = heads.getOrNull(iz.link) as? SampleHead ?: continue
                out.add(Sounding(head, generators(iz, pz, key, vel)))
            }
        }
        return out
    }

    private fun generators(iz: Zone, pz: Zone, key: Int, vel: Int): IntArray {
        val g = IntArray(GEN_COUNT)
        for ((k, v) in DEFAULTS) g[k] = v
        for ((k, v) in iz.gens) if (k < GEN_COUNT) g[k] = v
        // FluidSynth and the EMU hardware the bank was voiced on apply 40 % of the declared attenuation
        for ((k, v) in pz.gens) if (k < GEN_COUNT && k !in ABSOLUTE) g[k] += v
        g[ATTENUATION] = (g[ATTENUATION] * 0.4).toInt()
        val mods = ArrayList(DEFAULT_MODS)
        for (m in iz.mods) { mods.removeAll { it.sameAs(m) }; mods.add(m) }
        mods.addAll(pz.mods)
        for (m in mods) {
            if (m.dest >= GEN_COUNT) continue
            val a = source(m.src, key, vel) ?: continue
            val b = if (m.amountSrc == 0) 1.0 else source(m.amountSrc, key, vel) ?: continue
            g[m.dest] += (m.amount * a * b).toInt()
        }
        return g
    }

    /** A modulator source's value, or null for a source this synth does not track (continuous controllers). */
    private fun source(src: Int, key: Int, vel: Int): Double? {
        if (src and 0x80 != 0) return null
        var x = when (src and 0x7F) {
            0 -> return 1.0
            2 -> vel / 127.0
            3 -> key / 127.0
            else -> return null
        }
        if (src and 0x100 != 0) x = 1 - x
        val bipolar = src and 0x200 != 0
        fun concave(v: Double) = if (v >= 1) 1.0 else min(1.0, -(40.0 / 96) * log10(1 - v))
        val y = when (src shr 10) {
            1 -> concave(x)
            2 -> 1 - concave(1 - x)
            3 -> if (x >= 0.5) 1.0 else 0.0
            else -> x
        }
        return if (bipolar) y * 2 - 1 else y
    }

    companion object {
        private const val ATTENUATION = 48
        private const val INSTRUMENT = 41
        private const val SAMPLE_ID = 53
        private val DEFAULTS = mapOf(
            8 to 13500, 21 to -12000, 23 to -12000, 25 to -12000, 26 to -12000, 27 to -12000, 28 to -12000, 30 to -12000,
            33 to -12000, 34 to -12000, 35 to -12000, 36 to -12000, 38 to -12000, 46 to -1, 47 to -1, 56 to 100, 58 to -1,
        )
        /** Generators a preset zone may not offset: addresses, ranges, indices and sample modes. */
        private val ABSOLUTE = setOf(0, 1, 2, 3, 4, 12, 41, 43, 44, 45, 46, 47, 50, 53, 54, 57, 58)
        private val DEFAULT_MODS = listOf(Modulator(0x0502, ATTENUATION, 960, 0), Modulator(0x0102, 8, -2400, 0))

        /** Reads a .sf2 file; throws when it is not one. */
        fun parse(data: ByteArray): Sf2Bank {
            fun u8(o: Int) = data[o].toInt() and 0xFF
            fun u16(o: Int) = u8(o) or (u8(o + 1) shl 8)
            fun s16(o: Int) = u16(o).toShort().toInt()
            fun u32(o: Int) = u16(o) or (u16(o + 2) shl 16)
            fun tag(o: Int) = CharArray(4) { u8(o + it).toChar() }.concatToString()
            require(data.size > 12 && tag(0) == "RIFF" && tag(8) == "sfbk") { "not a SoundFont file" }
            val chunks = HashMap<String, Pair<Int, Int>>()
            var at = 12
            while (at + 8 <= data.size) {
                val size = u32(at + 4)
                if (tag(at) == "LIST") {
                    var c = at + 12
                    while (c + 8 <= at + 8 + size) {
                        chunks[tag(c)] = c + 8 to u32(c + 4)
                        c += 8 + u32(c + 4) + (u32(c + 4) and 1)
                    }
                }
                at += 8 + size + (size and 1)
            }
            fun chunk(n: String) = requireNotNull(chunks[n]) { "the bank has no $n chunk" }
            fun name(o: Int) = buildString { for (i in 0 until 20) { val c = u8(o + i); if (c == 0) break; append(c.toChar()) } }

            val (phdr, phdrSize) = chunk("phdr")
            val (inst, instSize) = chunk("inst")
            val (shdr, shdrSize) = chunk("shdr")

            fun zones(bag: String, gen: String, mod: String, first: Int, end: Int, linkGen: Int): List<Zone> {
                val bagAt = chunk(bag).first
                val genAt = chunk(gen).first
                val modAt = chunk(mod).first
                val out = ArrayList<Zone>()
                var globalGens: Map<Int, Int> = emptyMap()
                var globalMods: List<Modulator> = emptyList()
                for (b in first until end) {
                    val gens = HashMap<Int, Int>()
                    var keys = 0 to 127
                    var vels = 0 to 127
                    var link = -1
                    for (g in u16(bagAt + b * 4) until u16(bagAt + (b + 1) * 4)) {
                        val o = genAt + g * 4
                        val op = u16(o)
                        when (op) {
                            43 -> keys = u8(o + 2) to u8(o + 3)
                            44 -> vels = u8(o + 2) to u8(o + 3)
                            linkGen -> link = u16(o + 2)
                            else -> gens[op] = s16(o + 2)
                        }
                    }
                    val mods = (u16(bagAt + b * 4 + 2) until u16(bagAt + (b + 1) * 4 + 2)).map { m ->
                        val o = modAt + m * 10
                        Modulator(u16(o), u16(o + 2), s16(o + 4), u16(o + 6))
                    }
                    if (link < 0) {
                        if (b == first) { globalGens = gens; globalMods = mods }
                        continue
                    }
                    val merged = HashMap(globalGens)
                    merged.putAll(gens)
                    out.add(Zone(keys.first, keys.second, vels.first, vels.second, merged, globalMods.filter { g -> mods.none { it.sameAs(g) } } + mods, link))
                }
                return out
            }

            val instruments = (0 until instSize / 22 - 1).map { i -> zones("ibag", "igen", "imod", u16(inst + i * 22 + 20), u16(inst + (i + 1) * 22 + 20), SAMPLE_ID) }
            val presets = HashMap<Int, List<Zone>>()
            val names = HashMap<Int, String>()
            for (i in 0 until phdrSize / 38 - 1) {
                val o = phdr + i * 38
                val id = u16(o + 22) * 128 + u16(o + 20)
                presets[id] = zones("pbag", "pgen", "pmod", u16(o + 24), u16(o + 38 + 24), INSTRUMENT)
                names[id] = name(o)
            }
            val heads = (0 until shdrSize / 46 - 1).map { i ->
                val o = shdr + i * 46
                SampleHead(u32(o + 20), u32(o + 24), u32(o + 28), u32(o + 32), u32(o + 36), u8(o + 40), data[o + 41].toInt())
            }
            return Sf2Bank(data, chunk("smpl").first, presets, names, instruments, heads)
        }
    }
}

private fun seconds(timecents: Int): Double = if (timecents <= -12000) 0.0 else 2.0.pow(timecents / 1200.0)

private fun hertz(cents: Double): Double = 8.176 * 2.0.pow(cents / 1200.0)

/** Delay, attack, hold, decay, sustain, release over time; the caller reads it once per block. */
private class Envelope(g: IntArray, base: Int, key: Int, holdByKey: Int, decayByKey: Int) {
    private val delay = seconds(g[base])
    private val attack = seconds(g[base + 1])
    private val hold = seconds(g[base + 2] + g[holdByKey] * (60 - key))
    val decay = seconds(g[base + 3] + g[decayByKey] * (60 - key))
    val sustain = g[base + 4]
    val release = seconds(g[base + 5])

    /** The attack's amplitude 0..1, or null once the attack and hold are over. */
    fun rising(t: Double): Double? = when {
        t < delay -> 0.0
        t < delay + attack -> (t - delay) / attack
        t < delay + attack + hold -> 1.0
        else -> null
    }

    fun sinceHold(t: Double) = t - delay - attack - hold
}

private class SfSynthVoice(val bank: Sf2Bank, val channel: Int, val key: Int, s: Sounding, private val rate: Int) {
    private val g = s.gen
    private val h = s.head
    private val start = h.start + g[0] + g[4] * 32768
    private val end = h.end + g[1] + g[12] * 32768
    private val loopStart = h.loopStart + g[2] + g[45] * 32768
    private val loopEnd = h.loopEnd + g[3] + g[50] * 32768
    private val mode = g[54] and 3
    val exclusive = g[57]
    private val root = if (g[58] >= 0) g[58] else h.pitch.coerceAtMost(127)
    private val playKey = if (g[46] >= 0) g[46] else key
    private val cents = (playKey - root) * g[56] + g[51] * 100.0 + g[52] + h.correction
    private val step = h.rate.toDouble() / rate
    private val volume = Envelope(g, 33, playKey, 39, 40)
    private val modulation = Envelope(g, 25, playKey, 31, 32)
    private val gain = 10.0.pow(-g[48].coerceIn(0, 1440) / 200.0)
    private var position = start.toDouble()
    private var age = 0L
    private var releasedAt = -1.0
    private var releasedDb = 0.0
    private var releasedMod = 0.0
    private var db = 0.0
    private var mod = 0.0
    private var level = 0.0
    var released = false
        private set
    var held = false
    var done = false
        private set
    private var x1 = 0f
    private var x2 = 0f
    private var y1 = 0f
    private var y2 = 0f

    fun release(fast: Boolean = false) {
        if (released && !fast) return
        released = true
        held = false
        releasedAt = age.toDouble() / rate
        releasedDb = db
        releasedMod = mod
        if (fast) fastRelease = true
    }

    private var fastRelease = false

    /** Adds [len] frames into the two planes at [left] and [right]; [volume] and [pan] come from the channel. */
    fun render(planes: FloatArray, left: Int, right: Int, len: Int, channelGain: Double, channelPan: Int, wheelVibrato: Double) {
        var at = 0
        while (at < len && !done) {
            val n = min(BLOCK, len - at)
            block(planes, left + at, right + at, n, channelGain, channelPan, wheelVibrato)
            at += n
        }
    }

    private fun block(planes: FloatArray, left: Int, right: Int, n: Int, channelGain: Double, channelPan: Int, wheelVibrato: Double) {
        val t = age.toDouble() / rate
        val before = level
        val amp: Double
        if (released) {
            val r = t - releasedAt
            val full = if (fastRelease) 0.01 else max(0.005, volume.release)
            db = releasedDb + 96 * r / full
            mod = max(0.0, releasedMod - r / max(0.005, modulation.release))
            amp = 10.0.pow(-db / 20)
            if (db >= 96) done = true
        } else {
            val rising = volume.rising(t)
            if (rising != null) {
                amp = rising
                db = if (rising > 0) -20 * log10(rising) else 96.0
            } else {
                val sustain = volume.sustain.coerceIn(0, 960) / 10.0
                db = min(sustain, 96 * volume.sinceHold(t) / max(0.001, volume.decay))
                amp = 10.0.pow(-db / 20)
                if (db >= 96) done = true
            }
            mod = modulation.rising(t) ?: max(1 - modulation.sustain.coerceIn(0, 1000) / 1000.0, 1 - modulation.sinceHold(t) / max(0.001, modulation.decay))
        }
        fun lfo(delay: Int, freq: Int): Double {
            val d = seconds(delay)
            if (t < d) return 0.0
            val phase = (t - d) * hertz(freq.toDouble()) % 1.0
            return if (phase < 0.25) phase * 4 else if (phase < 0.75) 2 - phase * 4 else phase * 4 - 4
        }
        val modLfo = lfo(g[21], g[22])
        val vibLfo = lfo(g[23], g[24])
        val pitch = cents + g[7] * mod + g[6] * vibLfo + wheelVibrato * vibLfo + g[5] * modLfo
        val delta = step * 2.0.pow(pitch / 1200)
        level = amp * gain * channelGain * if (g[13] != 0) 10.0.pow(g[13] * modLfo / 200.0) else 1.0

        val fc = g[8] + g[11] * mod + g[10] * modLfo
        val filtered = fc < 13500 || g[9] > 0
        var b0 = 1.0f
        var b1 = 0f
        var a1 = 0f
        var a2 = 0f
        if (filtered) {
            val f = min(rate * 0.45, hertz(fc.coerceIn(1500.0, 13500.0)))
            val q = 10.0.pow((g[9].coerceIn(0, 960) / 10.0 - 3.01) / 20)
            val w = 2 * PI * f / rate
            val alpha = sin(w) / (2 * q)
            val a0 = 1 + alpha
            b0 = ((1 - cos(w)) / 2 / a0).toFloat()
            b1 = ((1 - cos(w)) / a0).toFloat()
            a1 = (-2 * cos(w) / a0).toFloat()
            a2 = ((1 - alpha) / a0).toFloat()
        }
        val pan = ((g[17] / 1000.0 + (channelPan - 64) / 127.0).coerceIn(-0.5, 0.5) + 0.5) * PI / 2
        val gl = cos(pan).toFloat()
        val gr = sin(pan).toFloat()
        val loops = loopEnd > loopStart + 1 && (mode == 1 || (mode == 3 && !released))
        var v = before
        val dv = (level - before) / n
        for (i in 0 until n) {
            var p = position.toInt()
            if (loops) {
                while (position >= loopEnd) position -= loopEnd - loopStart
                p = position.toInt()
            } else if (p >= end - 1) { done = true; break }
            val next = if (loops && p + 1 >= loopEnd) loopStart else p + 1
            val a = bank.sample(p)
            var s = a + (bank.sample(next) - a) * (position - p).toFloat()
            if (filtered) {
                val y = b0 * s + b1 * x1 + b0 * x2 - a1 * y1 - a2 * y2
                x2 = x1; x1 = s; y2 = y1; y1 = y
                s = y
            }
            v += dv
            val o = (s * v).toFloat()
            planes[left + i] += o * gl
            planes[right + i] += o * gr
            position += delta
        }
        age += n
    }

    private companion object { const val BLOCK = 64 }
}

private class Channel {
    var volume = 100
    var expression = 127
    var pan = 64
    var modWheel = 0
    var sustain = false
    var bank = 0
    var program = 0
}

/** [SfBackend] over an [Sf2Bank]: each mixer track's channels render into that track's pair of planes. */
class Sf2Synth(private val sf: Sf2Bank, override val groups: Int, channelCount: Int, private val rate: Int, private val gain: Double) : SfBackend {
    private val channels = Array(channelCount) { Channel() }
    private val voices = ArrayList<SfSynthVoice>()

    fun program(ch: Int, bank: Int, program: Int) {
        channels.getOrNull(ch)?.let { it.bank = bank; it.program = program }
    }

    val voiceCount: Int get() = voices.size

    override fun noteOn(ch: Int, key: Int, vel: Int) {
        val c = channels.getOrNull(ch) ?: return
        if (vel <= 0) { noteOff(ch, key); return }
        val zones = sf.zones(c.bank, c.program, key, vel)
        val started = zones.map { SfSynthVoice(sf, ch, key, it as Sounding, rate) }
        for (n in started) if (n.exclusive != 0) voices.filter { it.channel == ch && it.exclusive == n.exclusive }.forEach { it.release(fast = true) }
        voices.addAll(started)
        while (voices.size > POLYPHONY) voices.removeAt(0)
    }

    override fun noteOff(ch: Int, key: Int) {
        val c = channels.getOrNull(ch) ?: return
        for (v in voices) if (v.channel == ch && v.key == key && !v.released) if (c.sustain) v.held = true else v.release()
    }

    override fun cc(ch: Int, num: Int, value: Int) {
        val c = channels.getOrNull(ch) ?: return
        when (num) {
            1 -> c.modWheel = value
            7 -> c.volume = value
            10 -> c.pan = value
            11 -> c.expression = value
            64 -> {
                c.sustain = value >= 64
                if (!c.sustain) voices.filter { it.channel == ch && it.held }.forEach { it.release() }
            }
            123 -> voices.filter { it.channel == ch }.forEach { it.release() }
        }
    }

    override fun allNotesOff() = voices.forEach { it.release() }

    override fun process(planes: FloatArray, stride: Int, offset: Int, len: Int) {
        for (v in voices) {
            val c = channels[v.channel]
            val volume = (c.volume / 127.0).pow(2) * (c.expression / 127.0).pow(2)
            val left = (2 * (v.channel % groups)) * stride + offset
            v.render(planes, left, left + stride, len, gain * volume, c.pan, c.modWheel * 50.0 / 127)
        }
        voices.removeAll { it.done }
    }

    override fun close() = voices.clear()

    companion object {
        private const val POLYPHONY = 96

        /** Puts each kind's preset on its channels for every track, as the phone's synth does; null with the reason when one is missing. */
        fun open(bank: Sf2Bank, d: SfDecl, rate: Int): Pair<Sf2Synth?, SfStatus> {
            val gain = d.settings.firstOrNull { it.first == "synth.gain" }?.second?.toDoubleOrNull() ?: 0.6
            val synth = Sf2Synth(bank, d.groups, d.midiChannels, rate, gain)
            val names = LinkedHashMap<String, String>()
            for ((inst, wave) in GmMap.allKinds()) {
                val p = GmMap.preset(d, inst, wave)
                val name = bank.presetName(p.bank, p.program)
                    ?: return null to SfStatus(d.engineVersion, names, "the bank has no preset ${p.bank}:${p.program} for ${GmMap.kind(inst, wave)}")
                names[GmMap.kind(inst, wave)] = name
                for (t in 1..d.groups) synth.program(GmMap.channel(d, t, inst, wave), p.bank, p.program)
            }
            return synth to SfStatus(d.engineVersion, names)
        }
    }
}
