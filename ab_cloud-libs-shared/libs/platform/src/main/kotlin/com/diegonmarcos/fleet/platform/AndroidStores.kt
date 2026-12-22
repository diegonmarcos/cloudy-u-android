package com.diegonmarcos.fleet.platform

import android.content.SharedPreferences

/**
 * #2216 S4 the key/value stores an app hands to [AndroidAppPlatform]. The platform opens no store of its own: the app opens each one where it always did
 * (`getSharedPreferences("<its declared name>", MODE_PRIVATE)`, declared in the fleet manifest, fleet-config guard C1/C5) and maps the seam's store
 * names onto them, so a screen that moves to [KvStore] keeps reading and writing the very file it used before and a new phone migrates it.
 */
class AndroidStores(
    private val kv: (name: String) -> KvStore,
    private val secure: (name: String) -> SecureStore,
) {
    fun kv(name: String): KvStore = kv.invoke(name)
    fun secure(name: String): SecureStore = secure.invoke(name)
}

/** One of the app's SharedPreferences (already opened by the app) as a seam store. */
class SharedPreferencesStore(private val prefs: SharedPreferences) : SecureStore {
    override fun getString(key: String): String? = prefs.all[key]?.toString()
    override fun putString(key: String, value: String) { prefs.edit().putString(key, value).apply() }
    override fun remove(key: String) { prefs.edit().remove(key).apply() }
    override fun keys(): Set<String> = prefs.all.keys.toSet()
}
