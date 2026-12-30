package com.diegonmarcos.cloudcalc.audio

import android.content.Context
import com.diegonmarcos.cloudcalc.sound.Session
import com.diegonmarcos.cloudcalc.sound.Wav
import java.io.File

/**
 * What the Sound tools keep: the three per-device knobs (SharedPreferences `cloud_sound`), the
 * last generated buffer (the debug loopback re-reads it), the running History session, and the
 * saved sessions — CSV and WAV in the app's own storage, exported anywhere the user picks
 * (ui/SoundScreens.kt, the system file picker; the Cloud Drive store is one tap away there).
 */
object SoundStore {
    private const val PREFS = "cloud_sound"
    private const val K_CAL = "calibration_db"
    private const val K_A4 = "a4_hz"
    private const val K_TEMP = "temperature_c"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun knobs(ctx: Context): Knobs {
        val c = SoundDecl.config
        val p = prefs(ctx)
        fun d(k: String, def: Double) = p.getString(k, null)?.toDoubleOrNull() ?: def
        return Knobs(d(K_CAL, c.calibrationDb), d(K_A4, c.a4Hz), d(K_TEMP, c.temperatureC))
    }

    fun setKnobs(ctx: Context, k: Knobs) {
        prefs(ctx).edit().putString(K_CAL, k.calibrationDb.toString()).putString(K_A4, k.a4Hz.toString())
            .putString(K_TEMP, k.temperatureC.toString()).commit()
    }

    @Volatile var lastGenerated: Generated? = null

    /** The History mode's running session, kept outside the screen so leaving the tab keeps it. */
    @Volatile var live: Live? = null

    fun dir(ctx: Context): File = File(ctx.filesDir, "sound").apply { mkdirs() }

    /** `session-<stamp>.csv` and, when audio was kept, `.wav`; the files written. */
    fun save(ctx: Context, session: Live): List<File> {
        val stamp = java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.ROOT).format(java.util.Date(session.startedAt))
        val base = File(dir(ctx), "session-$stamp")
        val out = mutableListOf(File(base.path + ".csv").apply { writeText(Session.csv(session.snapshot())) })
        val audio = session.audio()
        if (audio.isNotEmpty()) out += File(base.path + ".wav").apply { writeBytes(Wav.encode(audio, session.sampleRate)) }
        return out
    }

    fun sessions(ctx: Context): List<File> =
        dir(ctx).listFiles()?.filter { it.isFile }?.sortedByDescending { it.name }.orEmpty()
}
