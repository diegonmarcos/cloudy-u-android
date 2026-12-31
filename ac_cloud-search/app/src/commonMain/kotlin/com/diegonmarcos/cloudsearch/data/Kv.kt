package com.diegonmarcos.cloudsearch.data

/** The preferences the stores keep their state in: SharedPreferences on a phone, local storage in a browser. */
interface Kv {
    /** Every stored value, typed as it was written (String, Boolean, Int, Long or Float). */
    val all: Map<String, Any?>
    /** Writes [set] and removes [remove] in one edit. */
    fun edit(set: Map<String, Any> = emptyMap(), remove: Collection<String> = emptyList())

    fun getString(key: String, fallback: String?): String? = all[key] as? String ?: fallback
    fun getBoolean(key: String, fallback: Boolean): Boolean = all[key] as? Boolean ?: fallback
    fun getInt(key: String, fallback: Int): Int = all[key] as? Int ?: fallback
    fun getFloat(key: String, fallback: Float): Float = all[key] as? Float ?: fallback
    fun contains(key: String): Boolean = key in all
    fun put(key: String, value: Any) = edit(mapOf(key to value))
}

/** A JSON text read and written whole. */
interface TextFile {
    fun read(): String
    fun write(text: String)
}

/** One store call at a time: @Synchronized on the phone, nothing in a browser, which has one thread. */
@Target(AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.SOURCE)
expect annotation class StoreLock()
