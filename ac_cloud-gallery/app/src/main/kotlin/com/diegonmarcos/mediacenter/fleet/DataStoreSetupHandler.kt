package com.diegonmarcos.mediacenter.fleet

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import com.diegonmarcos.superapp.fleetconfig.SetupStores
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

/**
 * #2265 A `datastore:<name>` store of the fleet setup contract over the app's own DataStore instance (a second
 * instance over the same file is an error). Keys keep their stored type; a new key takes its value's type.
 * // ponytail: same handler as Cloud Matrix, Mail and Notes; a shared lib would rebuild the whole fleet.
 */
class DataStoreSetupHandler(private val store: () -> DataStore<Preferences>) : SetupStores.SetupHandler {
    override fun read(ctx: Context, file: String): Map<String, Any?>? = runBlocking {
        store().data.first().asMap().mapKeys { it.key.name }.ifEmpty { null }
    }

    override fun write(ctx: Context, file: String, set: Map<String, Any?>, remove: Set<String>): Boolean = runCatching {
        runBlocking {
            store().edit { p ->
                val held = p.asMap().keys.associateBy { it.name }
                for (k in remove) held[k]?.let { p.remove(it) }
                for ((k, v) in set) put(p, held[k]?.let { p[it] }, k, v)
            }
        }
        true
    }.getOrDefault(false)

    private fun put(p: MutablePreferences, old: Any?, name: String, v: Any?) {
        if (v == null) return
        fun n() = v as? Number
        when (old ?: v) {
            is Boolean -> p[booleanPreferencesKey(name)] = v.toString().toBoolean()
            is Int -> p[intPreferencesKey(name)] = n()?.toInt() ?: v.toString().toInt()
            is Long -> p[longPreferencesKey(name)] = n()?.toLong() ?: v.toString().toLong()
            is Float -> p[floatPreferencesKey(name)] = n()?.toFloat() ?: v.toString().toFloat()
            is Double -> p[doublePreferencesKey(name)] = n()?.toDouble() ?: v.toString().toDouble()
            is Collection<*> -> p[stringSetPreferencesKey(name)] = (v as? Collection<*>)?.map { it.toString() }?.toSet() ?: setOf(v.toString())
            else -> p[stringPreferencesKey(name)] = v.toString()
        }
    }
}
