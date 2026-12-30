package com.diegonmarcos.cloudcanvas.audio

import android.content.res.AssetManager

@Volatile private var cached: SfDecl? = null

/** The app's configuration, read once from the APK. */
fun SfDecl.Companion.load(assets: AssetManager): SfDecl = cached ?: parse(assets.open(ASSET).use { String(it.readBytes()) }).also { cached = it }

/** The FluidSynth calls of libcanvasaudio.so. */
object SfNative {
    /** False when the native library could not be loaded (an ABI without it): the Classic engine plays. */
    val available: Boolean = runCatching { System.loadLibrary("canvasaudio") }.isSuccess

    @JvmStatic external fun create(assets: AssetManager, bank: String, rate: Int, groups: Int, channels: Int, keys: Array<String>, values: Array<String>): Long
    @JvmStatic external fun lastError(): String
    @JvmStatic external fun version(): String
    @JvmStatic external fun destroy(h: Long)
    @JvmStatic external fun program(h: Long, chan: Int, bank: Int, prog: Int, drum: Boolean): Boolean
    @JvmStatic external fun presetName(h: Long, bank: Int, prog: Int): String?
    @JvmStatic external fun noteOn(h: Long, chan: Int, key: Int, vel: Int)
    @JvmStatic external fun noteOff(h: Long, chan: Int, key: Int)
    @JvmStatic external fun cc(h: Long, chan: Int, num: Int, value: Int)
    @JvmStatic external fun allNotesOff(h: Long)
    @JvmStatic external fun process(h: Long, len: Int, offset: Int, stride: Int, planes: FloatArray): Int
}

class FluidSynthBackend private constructor(private var h: Long, override val groups: Int) : SfBackend {
    override fun noteOn(ch: Int, key: Int, vel: Int) { if (h != 0L) SfNative.noteOn(h, ch, key, vel) }
    override fun noteOff(ch: Int, key: Int) { if (h != 0L) SfNative.noteOff(h, ch, key) }
    override fun cc(ch: Int, num: Int, value: Int) { if (h != 0L) SfNative.cc(h, ch, num, value) }
    override fun allNotesOff() { if (h != 0L) SfNative.allNotesOff(h) }
    override fun process(planes: FloatArray, stride: Int, offset: Int, len: Int) { if (h != 0L) SfNative.process(h, len, offset, stride, planes) }
    override fun close() { val x = h; h = 0L; if (x != 0L) SfNative.destroy(x) }

    companion object {
        /**
         * Loads the bank (about a second for 32 MB, read in place from the APK) and puts each kind's preset on its channels for every
         * track. Null with the reason when the library is missing, the bank does not load or a declared preset is not in it.
         */
        fun open(assets: AssetManager, d: SfDecl, rate: Int): Pair<FluidSynthBackend?, SfStatus> {
            if (!SfNative.available) return null to SfStatus("", emptyMap(), "the SoundFont library is not built for this device")
            val h = SfNative.create(assets, d.bankAsset, rate, d.groups, d.midiChannels, d.settings.map { it.first }.toTypedArray(), d.settings.map { it.second }.toTypedArray())
            val version = SfNative.version()
            if (h == 0L) return null to SfStatus(version, emptyMap(), SfNative.lastError())
            val names = LinkedHashMap<String, String>()
            for ((inst, wave) in GmMap.allKinds()) {
                val p = GmMap.preset(d, inst, wave)
                val name = SfNative.presetName(h, p.bank, p.program)
                if (name == null) { SfNative.destroy(h); return null to SfStatus(version, names, "the bank has no preset ${p.bank}:${p.program} for ${GmMap.kind(inst, wave)}") }
                names[GmMap.kind(inst, wave)] = name
                for (t in 1..d.groups) SfNative.program(h, GmMap.channel(d, t, inst, wave), p.bank, p.program, inst == Inst.Drums)
            }
            return FluidSynthBackend(h, d.groups) to SfStatus(version, names)
        }
    }
}
