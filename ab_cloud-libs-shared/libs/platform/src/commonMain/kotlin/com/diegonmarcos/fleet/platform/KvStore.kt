package com.diegonmarcos.fleet.platform

/**
 * #2216 S4 small named key/value stores. Android: SharedPreferences (the same file name the app used, so nothing a user saved is lost when a screen moves to
 * this seam). Browser: localStorage under "<store>/<key>". [SecureStore] is for secrets: Android keeps them in a private preference file of the app sandbox;
 * a browser keeps them for the session only (sessionStorage), never in localStorage, so a public page never persists a credential.
 */
interface KvStore {
    fun getString(key: String): String?
    fun putString(key: String, value: String)
    fun remove(key: String)
    fun keys(): Set<String>

    fun getBoolean(key: String, default: Boolean): Boolean = getString(key)?.toBooleanStrictOrNull() ?: default
    fun putBoolean(key: String, value: Boolean) = putString(key, value.toString())
    fun getLong(key: String, default: Long): Long = getString(key)?.toLongOrNull() ?: default
    fun putLong(key: String, value: Long) = putString(key, value.toString())
    fun getInt(key: String, default: Int): Int = getString(key)?.toIntOrNull() ?: default
    fun putInt(key: String, value: Int) = putString(key, value.toString())
}

interface SecureStore : KvStore

/** An in-memory store: the fixture platform's, and a unit test's. */
open class MemoryKvStore(initial: Map<String, String> = emptyMap()) : SecureStore {
    private val map = LinkedHashMap(initial)
    override fun getString(key: String): String? = map[key]
    override fun putString(key: String, value: String) { map[key] = value }
    override fun remove(key: String) { map.remove(key) }
    override fun keys(): Set<String> = map.keys.toSet()
}
