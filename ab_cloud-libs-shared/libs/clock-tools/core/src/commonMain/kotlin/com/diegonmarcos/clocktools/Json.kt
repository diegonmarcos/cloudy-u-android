package com.diegonmarcos.clocktools

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/*
 * #2490 the clock's stored JSON over kotlinx.serialization, with the few org.json calls and their readings it was written
 * with: a missing key is the fallback, a number or boolean reads as its text, a JSON null reads as "null", a numeric or
 * "true" / "false" string reads as the number or boolean, a get* of a missing key throws. What the phone already stored
 * decodes as before (StoredJsonParityTest).
 */
internal class JSONObject private constructor(private val map: LinkedHashMap<String, JsonElement>) {
    constructor() : this(LinkedHashMap<String, JsonElement>())
    constructor(text: String) : this(LinkedHashMap(Json.parseToJsonElement(text) as JsonObject))

    fun put(key: String, value: Any?): JSONObject {
        if (value == null) map.remove(key) else map[key] = element(value)
        return this
    }

    fun isNull(key: String): Boolean = map[key].let { it == null || it is JsonNull }

    private fun need(key: String): JsonElement = requireNotNull(map[key]) { "No value for $key" }

    fun getString(key: String): String = text(need(key))
    fun getBoolean(key: String): Boolean =
        requireNotNull((need(key) as? JsonPrimitive)?.content?.lowercase()?.toBooleanStrictOrNull()) { "$key is not a boolean" }
    fun optString(key: String, fallback: String = ""): String = map[key]?.let(::text) ?: fallback
    fun getLong(key: String): Long = requireNotNull(long(need(key))) { "$key is not a number" }
    fun optLong(key: String, fallback: Long = 0L): Long = map[key]?.let(::long) ?: fallback
    fun getInt(key: String): Int = getLong(key).toInt()
    fun optInt(key: String, fallback: Int = 0): Int = map[key]?.let(::long)?.toInt() ?: fallback
    fun optBoolean(key: String, fallback: Boolean = false): Boolean =
        (map[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content?.lowercase()?.toBooleanStrictOrNull() ?: fallback

    fun getJSONObject(key: String): JSONObject = of(need(key))
    fun optJSONObject(key: String): JSONObject? = (map[key] as? JsonObject)?.let(::of)
    fun getJSONArray(key: String): JSONArray = JSONArray((need(key) as JsonArray).toMutableList())
    fun optJSONArray(key: String): JSONArray? = (map[key] as? JsonArray)?.let { JSONArray(it.toMutableList()) }

    fun json(): JsonObject = JsonObject(map)

    override fun toString(): String = json().toString()

    internal companion object {
        /** org.json's NULL: the key is written as a JSON null. */
        val NULL: Any = JsonNull

        fun of(e: JsonElement): JSONObject = JSONObject(LinkedHashMap(e as JsonObject))

        fun element(value: Any): JsonElement = when (value) {
            is JsonElement -> value
            is JSONObject -> value.json()
            is JSONArray -> value.json()
            is String -> JsonPrimitive(value)
            is Boolean -> JsonPrimitive(value)
            is Number -> JsonPrimitive(value)
            else -> error("not a JSON value: $value")
        }

        fun text(e: JsonElement): String = if (e is JsonPrimitive && e !is JsonNull) e.content else e.toString()

        fun long(e: JsonElement): Long? =
            (e as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content?.let { it.toLongOrNull() ?: it.toDoubleOrNull()?.toLong() }
    }
}

internal class JSONArray(private val list: MutableList<JsonElement>) {
    constructor() : this(mutableListOf<JsonElement>())
    constructor(values: Collection<Any>) : this(values.map { JSONObject.element(it) }.toMutableList())
    constructor(text: String) : this((Json.parseToJsonElement(text) as JsonArray).toMutableList())

    fun put(value: Any): JSONArray {
        list += JSONObject.element(value)
        return this
    }

    fun length(): Int = list.size
    fun getString(i: Int): String = JSONObject.text(list[i])
    fun getLong(i: Int): Long = requireNotNull(JSONObject.long(list[i])) { "$i is not a number" }
    fun getInt(i: Int): Int = getLong(i).toInt()
    fun getJSONObject(i: Int): JSONObject = JSONObject.of(list[i])

    fun json(): JsonArray = JsonArray(list)

    override fun toString(): String = json().toString()
}
