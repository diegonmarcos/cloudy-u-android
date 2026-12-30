package com.diegonmarcos.cloudcanvas

import com.diegonmarcos.cloudcanvas.audio.GmMap
import com.diegonmarcos.cloudcanvas.audio.Sf2Bank
import com.diegonmarcos.cloudcanvas.audio.Sf2Synth
import com.diegonmarcos.cloudcanvas.audio.SfDecl
import java.io.File
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2490 the web build's SoundFont synth, run here against the very bank and declaration the APK bundles. */
class Sf2SynthTest {
    private val assets = File(CanvasSources.root(), "app/src/main/assets")
    private val decl = SfDecl.parse(File(assets, "soundfont/soundfont.json").readText())
    private val bank = Sf2Bank.parse(File(assets, decl.bankAsset).readBytes())
    private val rate = 44100

    private fun synth() = Sf2Synth.open(bank, decl, rate).let { (s, status) -> assertEquals(null, status.error); assertNotNull(s); s!! }

    private fun render(s: Sf2Synth, frames: Int): FloatArray {
        val planes = FloatArray((2 * s.groups + 4) * frames)
        s.process(planes, frames, 0, frames)
        return planes
    }

    private fun peak(planes: FloatArray, plane: Int, frames: Int) = (0 until frames).maxOf { abs(planes[plane * frames + it]) }

    @Test fun everyKindSoundsOnItsTrackAndDiesAfterTheNoteOff() {
        for ((inst, wave) in GmMap.allKinds()) {
            val s = synth()
            val ch = GmMap.channel(decl, 3, inst, wave)
            val key = GmMap.key(decl, inst, if (inst == com.diegonmarcos.cloudcanvas.audio.Inst.Drums) 0 else 60)
            s.noteOn(ch, key, 100)
            val out = render(s, rate / 2)
            val left = peak(out, 4, rate / 2)
            assertTrue("$inst $wave is silent ($left)", left > 0.01f)
            assertTrue("$inst $wave is over full scale ($left)", left < 1.5f)
            assertEquals("only track 3's planes sound", 0f, peak(out, 0, rate / 2), 0f)
            assertEquals("the effect planes stay silent", 0f, peak(out, 2 * s.groups, rate / 2), 0f)
            s.noteOff(ch, key)
            repeat(20) { render(s, rate / 2) }
            assertEquals("$inst $wave still sounds 10 s after the note off", 0, s.voiceCount)
        }
    }

    @Test fun aHarderTouchIsLouderAndAMutedChannelIsSilent() {
        fun level(vel: Int, volume: Int = 100): Float {
            val s = synth()
            val ch = GmMap.channel(decl, 1, com.diegonmarcos.cloudcanvas.audio.Inst.Piano, com.diegonmarcos.cloudcanvas.audio.Wave.Sine)
            s.cc(ch, 7, volume)
            s.noteOn(ch, 60, vel)
            return peak(render(s, rate / 4), 0, rate / 4)
        }
        assertTrue(level(120) > level(40) * 1.5f)
        assertEquals(0f, level(120, 0), 0f)
    }
}
