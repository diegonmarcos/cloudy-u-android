package com.diegonmarcos.capitalfinterm.json

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/*
 * #2490 the org.json calls the app's parsers make, over kotlinx.serialization, so one source reads the data on Android and in the browser.
 * Grown from the Cloud C3 webserver's OrgJson.kt. Same answers as ANDROID's org.json, the one the phone ran, for every call below
 * (OrgJsonParityTest): the text of a JSON null is "null", a text is a number whenever Double.valueOf takes it ("91D" is 91, a
 * zero-padded "0000320193" is 320193), keys keep their order.
 */

private fun wrap(e: JsonElement): Any = when (e) {
    is JsonNull -> JSONObject.NULL
    is JsonObject -> JSONObject().also { o -> e.forEach { (k, v) -> o.map[k] = wrap(v) } }
    is JsonArray -> JSONArray().also { a -> e.forEach { a.list.add(wrap(it)) } }
    is JsonPrimitive -> when {
        e.isString -> e.content
        e.content == "true" -> true
        e.content == "false" -> false
        else -> e.content.toIntOrNull() ?: e.content.toLongOrNull() ?: double(e.content) ?: e.content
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

private fun bool(v: Any?): Boolean? = when {
    v is Boolean -> v
    v is String && v.equals("true", true) -> true
    v is String && v.equals("false", true) -> false
    else -> null
}

/** The texts read as numbers: Java's Double.valueOf, written out because Kotlin/Wasm's parser is not it. No hex floats: no source sends one. */
private val JAVA_DOUBLE = Regex("""[\u0000- ]*([+-]?(?:NaN|Infinity|(?:\d+(?:\.\d*)?|\.\d+)(?:[eE][+-]?\d+)?[fFdD]?))[\u0000- ]*""")

private fun parsed(text: String): Double? {
    val body = JAVA_DOUBLE.matchEntire(text)?.groupValues?.get(1) ?: return null
    return when {
        body.endsWith("NaN") -> Double.NaN
        body.endsWith("Infinity") -> if (body.startsWith("-")) Double.NEGATIVE_INFINITY else Double.POSITIVE_INFINITY
        else -> body.trimEnd('f', 'F', 'd', 'D').toDouble()
    }
}

private fun double(v: Any?): Double? = when (v) {
    is Number -> v.toDouble()
    is String -> parsed(v)
    else -> null
}

/** optInt as Android: a number's intValue; a text's double cut to an Int (which stops at the ends, where a Long cut to an Int wraps). */
private fun int(v: Any?): Int? = when (v) {
    is Int -> v
    is Long -> v.toInt()
    else -> double(v)?.toInt()
}

private fun long(v: Any?): Long? = when (v) {
    is Int -> v.toLong()
    is Long -> v
    else -> double(v)?.toLong()
}

private fun parse(source: String): Any = wrap(Json.parseToJsonElement(source.removePrefix("\uFEFF")))

private fun missing(key: Any): Nothing = throw NoSuchElementException("JSON value $key is missing or of another type")

class JSONObject() {
    internal val map = LinkedHashMap<String, Any>()

    constructor(source: String) : this() {
        map.putAll((parse(source) as? JSONObject ?: throw IllegalArgumentException("not a JSON object")).map)
    }

    object NULL {
        override fun toString() = "null"
    }

    fun put(key: String, value: Any?): JSONObject {
        if (value == null) map.remove(key) else map[key] = value
        return this
    }

    fun remove(key: String): Any? = map.remove(key)
    fun has(key: String): Boolean = key in map
    fun isNull(key: String): Boolean = map[key].let { it == null || it === NULL }
    fun opt(key: String): Any? = map[key]
    fun get(key: String): Any = map[key] ?: missing(key)
    fun keys(): Iterator<String> = map.keys.iterator()
    fun length(): Int = map.size
    fun optString(key: String, def: String = ""): String = map[key]?.toString() ?: def
    fun optBoolean(key: String, def: Boolean = false): Boolean = bool(map[key]) ?: def
    fun optInt(key: String, def: Int = 0): Int = int(map[key]) ?: def
    fun optLong(key: String, def: Long = 0L): Long = long(map[key]) ?: def
    fun optDouble(key: String, def: Double = Double.NaN): Double = double(map[key]) ?: def
    fun optJSONObject(key: String): JSONObject? = map[key] as? JSONObject
    fun optJSONArray(key: String): JSONArray? = map[key] as? JSONArray
    fun getString(key: String): String = map[key]?.toString() ?: missing(key)
    fun getBoolean(key: String): Boolean = bool(map[key]) ?: missing(key)
    fun getInt(key: String): Int = int(map[key]) ?: missing(key)
    fun getLong(key: String): Long = long(map[key]) ?: missing(key)
    fun getDouble(key: String): Double = double(map[key]) ?: missing(key)
    fun getJSONObject(key: String): JSONObject = optJSONObject(key) ?: missing(key)
    fun getJSONArray(key: String): JSONArray = optJSONArray(key) ?: missing(key)
    override fun toString(): String = element(this).toString()
}

class JSONArray() {
    internal val list = ArrayList<Any>()

    constructor(source: String) : this() {
        list.addAll((parse(source) as? JSONArray ?: throw IllegalArgumentException("not a JSON array")).list)
    }

    constructor(items: Collection<Any?>) : this() {
        items.forEach { put(it) }
    }

    fun put(value: Any?): JSONArray {
        list.add(value ?: JSONObject.NULL)
        return this
    }

    fun length(): Int = list.size
    fun isNull(i: Int): Boolean = list.getOrNull(i).let { it == null || it === JSONObject.NULL }
    fun opt(i: Int): Any? = list.getOrNull(i)
    fun get(i: Int): Any = list.getOrNull(i) ?: missing(i)
    fun optString(i: Int, def: String = ""): String = list.getOrNull(i)?.toString() ?: def
    fun optBoolean(i: Int, def: Boolean = false): Boolean = bool(list.getOrNull(i)) ?: def
    fun optInt(i: Int, def: Int = 0): Int = int(list.getOrNull(i)) ?: def
    fun optLong(i: Int, def: Long = 0L): Long = long(list.getOrNull(i)) ?: def
    fun optDouble(i: Int, def: Double = Double.NaN): Double = double(list.getOrNull(i)) ?: def
    fun optJSONObject(i: Int): JSONObject? = list.getOrNull(i) as? JSONObject
    fun optJSONArray(i: Int): JSONArray? = list.getOrNull(i) as? JSONArray
    fun getString(i: Int): String = list.getOrNull(i)?.toString() ?: missing(i)
    fun getInt(i: Int): Int = int(list.getOrNull(i)) ?: missing(i)
    fun getLong(i: Int): Long = long(list.getOrNull(i)) ?: missing(i)
    fun getDouble(i: Int): Double = double(list.getOrNull(i)) ?: missing(i)
    fun getJSONObject(i: Int): JSONObject = optJSONObject(i) ?: missing(i)
    fun getJSONArray(i: Int): JSONArray = optJSONArray(i) ?: missing(i)
    override fun toString(): String = element(this).toString()
}
