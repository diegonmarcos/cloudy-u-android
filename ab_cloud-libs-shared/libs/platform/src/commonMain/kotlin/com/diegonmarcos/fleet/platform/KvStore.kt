package com.diegonmarcos.fleet.platform

/**
 * #2216 S4 small named key/value stores. Android: SharedPreferences (the same file name the app used, so nothing a user saved is lost when a screen moves to
 * this seam). Browser: localStorage under "<store>/<key>". [SecureStore] is for secrets: Android keeps them in a private preference file of the app sandbox;
 * a browser never puts them in localStorage and persists them (WebCrypto over IndexedDB) only on a [SecretOrigins] origin, else for the session only.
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

/**
 * #2387 THE declaration of the browser origins that may persist secrets: the edge vhosts that serve exactly one fleet web app each (cloudy-u-containers
 * infra-sec_caddy, proxying GitHub Pages /cloud-web/apps/<app>). Any other origin, above all the shared diegonmarcos.github.io, is session-only:
 * one script injected into any page of an origin can use every secret persisted on it.
 */
object SecretOrigins {
    private val apps = listOf(
        "browser", "camera", "canvas", "code", "dialer", "drive", "keyboard", "kg-store", "me", "myterminal", "nav", "news", "notes", "office",
        "search", "shopping", "store", "superapp", "superintel", "tools-small-llms", "vault", "wallet", "wiki",
    )
    val persisting: Set<String> = apps.map { "https://cloud-$it.diegonmarcos.com" }.toSet()

    /** [origin] as location.origin gives it (scheme://host[:port]); exact match only. */
    fun mayPersist(origin: String): Boolean = origin in persisting
}

/** An in-memory store: the fixture platform's, and a unit test's. */
open class MemoryKvStore(initial: Map<String, String> = emptyMap()) : SecureStore {
    private val map = LinkedHashMap(initial)
    override fun getString(key: String): String? = map[key]
    override fun putString(key: String, value: String) { map[key] = value }
    override fun remove(key: String) { map.remove(key) }
    override fun keys(): Set<String> = map.keys.toSet()
}
