// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.store

import android.content.SharedPreferences

/** #2490 [KeyboardPrefs] on the phone: the very SharedPreferences the keyboard always used, every value in its native type, nothing migrated. */
class SharedPreferencesKeyboardPrefs(private val prefs: SharedPreferences) : KeyboardPrefs {
    override fun contains(key: String) = prefs.contains(key)
    override fun keys(): Set<String> = prefs.all.keys.toSet()
    override fun getBoolean(key: String, default: Boolean) = prefs.getBoolean(key, default)
    override fun getInt(key: String, default: Int) = prefs.getInt(key, default)
    override fun getLong(key: String, default: Long) = prefs.getLong(key, default)
    override fun getFloat(key: String, default: Float) = prefs.getFloat(key, default)
    override fun getString(key: String, default: String): String = prefs.getString(key, default) ?: default
    override fun getStringSet(key: String, default: Set<String>): Set<String> = prefs.getStringSet(key, default) ?: default
    override fun putBoolean(key: String, value: Boolean) = prefs.edit().putBoolean(key, value).apply()
    override fun putInt(key: String, value: Int) = prefs.edit().putInt(key, value).apply()
    override fun putLong(key: String, value: Long) = prefs.edit().putLong(key, value).apply()
    override fun putFloat(key: String, value: Float) = prefs.edit().putFloat(key, value).apply()
    override fun putString(key: String, value: String) = prefs.edit().putString(key, value).apply()
    override fun putStringSet(key: String, value: Set<String>) = prefs.edit().putStringSet(key, value).apply()
    override fun remove(key: String) = prefs.edit().remove(key).apply()
}
