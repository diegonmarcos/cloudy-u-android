package com.diegonmarcos.cloudsearch

import com.diegonmarcos.cloudsearch.data.Kv
import com.diegonmarcos.cloudsearch.data.TextFile
import com.diegonmarcos.fleet.platform.KvStore

/** [Kv] over the page's key-value store, which holds text: each value is kept with its type's letter in front. */
internal class WebKv(private val store: KvStore) : Kv {
    override val all: Map<String, Any?> get() = store.keys().associateWith { decode(store.getString(it)) }

    override fun getString(key: String, fallback: String?): String? = decode(store.getString(key)) as? String ?: fallback
    override fun getBoolean(key: String, fallback: Boolean): Boolean = decode(store.getString(key)) as? Boolean ?: fallback
    override fun getInt(key: String, fallback: Int): Int = decode(store.getString(key)) as? Int ?: fallback
    override fun getFloat(key: String, fallback: Float): Float = decode(store.getString(key)) as? Float ?: fallback
    override fun contains(key: String): Boolean = store.getString(key) != null

    override fun edit(set: Map<String, Any>, remove: Collection<String>) {
        remove.forEach { store.remove(it) }
        for ((k, v) in set) {
            val type = when (v) {
                is Boolean -> "b"
                is Int -> "i"
                is Long -> "l"
                is Float -> "f"
                else -> "s"
            }
            store.putString(k, "$type:$v")
        }
    }

    private fun decode(text: String?): Any? {
        val v = text?.drop(2) ?: return null
        return when (text.take(2)) {
            "b:" -> v.toBooleanStrictOrNull()
            "i:" -> v.toIntOrNull()
            "l:" -> v.toLongOrNull()
            "f:" -> v.toFloatOrNull()
            "s:" -> v
            else -> null
        }
    }
}

internal class WebTextFile(private val store: KvStore, private val name: String) : TextFile {
    override fun read(): String = store.getString(name).orEmpty()
    override fun write(text: String) = store.putString(name, text)
}
