package com.diegonmarcos.cloudwebserver.json

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

// #2490 the org.json calls the pages make, over kotlinx.serialization, so one source reads the server's JSON on Android and in the
// browser. Same answers as org.json:json for every call below (JsonCompatTest holds it against it); a JSON null reads as the default.

private fun wrap(e: JsonElement): Any = when (e) {
    is JsonNull -> JSONObject.NULL
    is JsonObject -> JSONObject().also { o -> e.forEach { (k, v) -> o.map[k] = wrap(v) } }
    is JsonArray -> JSONArray().also { a -> e.forEach { a.list.add(wrap(it)) } }
    is JsonPrimitive -> when {
        e.isString -> e.content
        e.content == "true" -> true
        e.content == "false" -> false
        else -> e.content.toIntOrNull() ?: e.content.toLongOrNull() ?: e.content.toDouble()
    }
}

private fun element(v: Any?): JsonElement = when (v) {
    null, JSONObject.NULL -> JsonNull
    is JSONObject -> JsonObject(v.map.mapValues { element(it.value) })
    is JSONArray -> JsonArray(v.list.map { element(it) })
    is Boolean -> JsonPrimitive(v)
    is Number -> JsonPrimitive(v)
    else -> JsonPrimitive(v.toString())
}

private val pretty = mutableMapOf<Int, Json>()

@OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
private fun text(e: JsonElement, indent: Int): String =
    if (indent <= 0) e.toString()
    else pretty.getOrPut(indent) { Json { prettyPrint = true; prettyPrintIndent = " ".repeat(indent) } }
        .encodeToString(JsonElement.serializer(), e)

private fun bool(v: Any?): Boolean? = when {
    v is Boolean -> v
    v is String && v.equals("true", true) -> true
    v is String && v.equals("false", true) -> false
    else -> null
}

private fun long(v: Any?): Long? = when (v) { is Number -> v.toLong(); is String -> v.toDoubleOrNull()?.toLong(); else -> null }

/** The parsed value of [text] (an object, an array or a scalar); throws on text that is no JSON. */
fun parseJson(text: String): Any = wrap(Json.parseToJsonElement(text))

class JSONObject() {
    internal val map = LinkedHashMap<String, Any>()

    constructor(text: String) : this() {
        map.putAll((parseJson(text) as? JSONObject ?: throw IllegalArgumentException("not a JSON object")).map)
    }

    object NULL {
        override fun toString() = "null"
    }

    fun put(key: String, value: Any?): JSONObject {
        if (value == null) map.remove(key) else map[key] = value
        return this
    }

    fun has(key: String): Boolean = key in map
    fun isNull(key: String): Boolean = map[key].let { it == null || it === NULL }
    fun opt(key: String): Any? = map[key]
    fun keys(): Iterator<String> = map.keys.iterator()
    fun length(): Int = map.size
    fun optString(key: String, def: String = ""): String = map[key].takeUnless { it === NULL }?.toString() ?: def
    fun optBoolean(key: String, def: Boolean = false): Boolean = bool(map[key]) ?: def
    fun optInt(key: String, def: Int = 0): Int = long(map[key])?.toInt() ?: def
    fun optLong(key: String, def: Long = 0L): Long = long(map[key]) ?: def
    fun optJSONObject(key: String): JSONObject? = map[key] as? JSONObject
    fun optJSONArray(key: String): JSONArray? = map[key] as? JSONArray
    fun getString(key: String): String = map[key]?.toString() ?: throw NoSuchElementException(key)
    fun getBoolean(key: String): Boolean = bool(map[key]) ?: throw NoSuchElementException(key)
    fun getInt(key: String): Int = long(map[key])?.toInt() ?: throw NoSuchElementException(key)
    fun getJSONObject(key: String): JSONObject = optJSONObject(key) ?: throw NoSuchElementException(key)
    fun getJSONArray(key: String): JSONArray = optJSONArray(key) ?: throw NoSuchElementException(key)
    fun toString(indent: Int): String = text(element(this), indent)
    override fun toString(): String = toString(0)
}

class JSONArray() {
    internal val list = ArrayList<Any>()

    constructor(text: String) : this() {
        list.addAll((parseJson(text) as? JSONArray ?: throw IllegalArgumentException("not a JSON array")).list)
    }

    constructor(items: Collection<Any?>) : this() {
        items.forEach { put(it) }
    }

    fun put(value: Any?): JSONArray {
        list.add(value ?: JSONObject.NULL)
        return this
    }

    fun length(): Int = list.size
    fun opt(i: Int): Any? = list.getOrNull(i)
    fun optString(i: Int, def: String = ""): String = list.getOrNull(i).takeUnless { it === JSONObject.NULL }?.toString() ?: def
    fun optJSONObject(i: Int): JSONObject? = list.getOrNull(i) as? JSONObject
    fun optJSONArray(i: Int): JSONArray? = list.getOrNull(i) as? JSONArray
    fun getJSONObject(i: Int): JSONObject = optJSONObject(i) ?: throw NoSuchElementException("$i")
    fun toString(indent: Int): String = text(element(this), indent)
    override fun toString(): String = toString(0)
}
