package com.diegonmarcos.clocktools

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri

/**
 * #2060 runs once at the start of every process of every app that carries the lib (Cloud Tasks, Cloud Calc, the SuperApp),
 * before any of its screens, services or receivers: [ClockEngine.restore] plans the wakeups again and puts the next-alarm
 * card back when it is missing. A force-stop (Settings, or a phone's sleeping-app handling) cancels an app's notifications and
 * its AlarmManager alarms and delivers nothing until the app runs again; before this only Cloud Calc's screen, a Clock write
 * or a boot re-posted them. Not exported and answers no query: it exists for its onCreate alone.
 */
class ClockStartup : ContentProvider() {
    override fun onCreate(): Boolean {
        val ctx = context ?: return true
        runCatching { ClockEngine.restore(ctx) }
        return true
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
}
