// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.store

import kotlinx.serialization.builtins.SetSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/**
 * #2490 the keyboard's settings store, the shape its settings are already written in (boolean, int, long, float, string, string set).
 * Android: the same SharedPreferences (SharedPreferencesKeyboardPrefs). Browser: [TextKeyboardPrefs] over a text store (localStorage).
 */
interface KeyboardPrefs {
    fun contains(key: String): Boolean
    fun keys(): Set<String>
    fun getBoolean(key: String, default: Boolean): Boolean
    fun getInt(key: String, default: Int): Int
    fun getLong(key: String, default: Long): Long
    fun getFloat(key: String, default: Float): Float
    fun getString(key: String, default: String): String
    fun getStringSet(key: String, default: Set<String>): Set<String>
    fun putBoolean(key: String, value: Boolean)
    fun putInt(key: String, value: Int)
    fun putLong(key: String, value: Long)
    fun putFloat(key: String, value: Float)
    fun putString(key: String, value: String)
    fun putStringSet(key: String, value: Set<String>)
    fun remove(key: String)
}

private val stringSet = SetSerializer(String.serializer())

/** Named text values, what a browser stores: localStorage is one (bound by the web build), [MapKeyboardText] the tests'. */
interface KeyboardText {
    fun get(key: String): String?
    fun set(key: String, value: String)
    fun remove(key: String)
    fun keys(): Set<String>
}

class MapKeyboardText : KeyboardText {
    private val map = LinkedHashMap<String, String>()
    override fun get(key: String) = map[key]
    override fun set(key: String, value: String) { map[key] = value }
    override fun remove(key: String) { map.remove(key) }
    override fun keys(): Set<String> = map.keys.toSet()
}

/** [KeyboardPrefs] over a [KeyboardText]; a value that does not read as the asked type answers the default. */
class TextKeyboardPrefs(private val text: KeyboardText) : KeyboardPrefs {
    override fun contains(key: String) = text.get(key) != null
    override fun keys() = text.keys()
    override fun getBoolean(key: String, default: Boolean) = text.get(key)?.toBooleanStrictOrNull() ?: default
    override fun getInt(key: String, default: Int) = text.get(key)?.toIntOrNull() ?: default
    override fun getLong(key: String, default: Long) = text.get(key)?.toLongOrNull() ?: default
    override fun getFloat(key: String, default: Float) = text.get(key)?.toFloatOrNull() ?: default
    override fun getString(key: String, default: String) = text.get(key) ?: default
    override fun getStringSet(key: String, default: Set<String>) =
        text.get(key)?.let { runCatching { Json.decodeFromString(stringSet, it) }.getOrNull() } ?: default
    override fun putBoolean(key: String, value: Boolean) = text.set(key, value.toString())
    override fun putInt(key: String, value: Int) = text.set(key, value.toString())
    override fun putLong(key: String, value: Long) = text.set(key, value.toString())
    override fun putFloat(key: String, value: Float) = text.set(key, value.toString())
    override fun putString(key: String, value: String) = text.set(key, value)
    override fun putStringSet(key: String, value: Set<String>) = text.set(key, Json.encodeToString(stringSet, value))
    override fun remove(key: String) = text.remove(key)
}
