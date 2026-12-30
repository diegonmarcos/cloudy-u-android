package com.diegonmarcos.cloudagenda.data

import android.content.Context
import android.content.SharedPreferences
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

// The APK's half of the notes (commonMain NotesModel.kt): the clock labels, the prefs file and the asset.

// ── time ───────────────────────────────────────────────────────────────────────────────────────────────────────────────

object NoteTime {
    /** "HH:mm" for a time today, "d MMM" for another day of this year, "d MMM yyyy" otherwise. */
    fun label(ms: Long, now: Long, zone: ZoneId = ZoneId.systemDefault(), locale: Locale = Locale.getDefault()): String {
        if (ms <= 0L) return ""
        val t = Instant.ofEpochMilli(ms).atZone(zone)
        val today = LocalDate.ofInstant(Instant.ofEpochMilli(now), zone)
        return when {
            t.toLocalDate() == today -> t.format(DateTimeFormatter.ofPattern("HH:mm", locale))
            t.year == today.year -> t.format(DateTimeFormatter.ofPattern("d MMM", locale))
            else -> t.format(DateTimeFormatter.ofPattern("d MMM yyyy", locale))
        }
    }
}

fun NotesDecl.Companion.loadAsset(context: Context): NotesDecl = runCatching { parse(context.assets.open(ASSET).bufferedReader().use { it.readText() }) }.getOrDefault(EMPTY)

// ── persistence ────────────────────────────────────────────────────────────────────────────────────────────────────────

class PrefsNotesStore(private val sp: SharedPreferences, private val key: String) : NotesStore {
    constructor(context: Context, decl: NotesDecl) : this(context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE), decl.prefsKey)
    override fun read(): String? = sp.getString(key, null)
    override fun write(text: String) { sp.edit().putString(key, text).apply() }

    companion object {
        /** The prefs file, declared in fleet-config.json (stores.tasks_notes). */
        const val FILE = "tasks_notes"
    }
}
