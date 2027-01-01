package com.diegonmarcos.superapp.chat.json

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.JsonArray as ElementArray
import kotlinx.serialization.json.JsonObject as ElementObject

/* Browser: org.json's reading rules (the opt* coercions, NULL, key removal on a null put) over kotlinx.serialization's parser and writer. */

class JSONException(message: String) : Exception(message)

private object Null {
    override fun toString() = "null"
}

actual val jsonNull: Any get() = Null

actual class JSONObject {
    internal val map = LinkedHashMap<String, Any>()
    actual constructor()
    actual constructor(json: String) {
        val e = parse(json) as? ElementObject ?: throw JSONException("Not a JSON object")
        e.forEach { (k, v) -> map[k] = value(v) }
    }
    override fun toString(): String = element(this).toString()
}

actual class JSONArray {
    internal val list = ArrayList<Any>()
    actual constructor()
    actual constructor(json: String) {
        val e = parse(json) as? ElementArray ?: throw JSONException("Not a JSON array")
        e.forEach { list.add(value(it)) }
    }
    override fun toString(): String = element(this).toString()
}

private fun parse(json: String): JsonElement = try { Json.parseToJsonElement(json) } catch (e: IllegalArgumentException) { throw JSONException("Malformed JSON") }

private fun value(e: JsonElement): Any = when (e) {
    JsonNull -> Null
    is ElementObject -> JSONObject().also { o -> e.forEach { (k, v) -> o.map[k] = value(v) } }
    is ElementArray -> JSONArray().also { a -> e.forEach { a.list.add(value(it)) } }
    is JsonPrimitive -> if (e.isString) e.content else e.booleanOrNull ?: e.longOrNull ?: e.doubleOrNull ?: e.content
}

private fun element(v: Any): JsonElement = when (v) {
    Null -> JsonNull
    is JSONObject -> ElementObject(v.map.mapValues { element(it.value) })
    is JSONArray -> ElementArray(v.list.map { element(it) })
    is Boolean -> JsonPrimitive(v)
    is Number -> JsonPrimitive(v)
    else -> JsonPrimitive(v.toString())
}

private fun wrap(v: Any?): Any = when (v) {
    null -> Null
    is Map<*, *> -> JSONObject().also { o -> v.forEach { (k, x) -> o.map[k.toString()] = wrap(x) } }
    is Collection<*> -> jsonArray(v)
    else -> v
}

private fun string(v: Any?): String? = v?.toString()
private fun long(v: Any?): Long? = when (v) { is Number -> v.toLong(); is String -> v.toDoubleOrNull()?.toLong(); else -> null }
private fun int(v: Any?): Int? = when (v) { is Number -> v.toInt(); is String -> v.toDoubleOrNull()?.toInt(); else -> null }
private fun bool(v: Any?): Boolean? = when (v) { is Boolean -> v; is String -> v.lowercase().toBooleanStrictOrNull(); else -> null }
private fun <T : Any> required(v: T?, what: Any): T = v ?: throw JSONException("No value for $what")

actual fun jsonArray(values: Collection<*>): JSONArray = JSONArray().also { a -> values.forEach { a.list.add(wrap(it)) } }

private fun JSONObject.set(name: String, value: Any?): JSONObject { if (value == null) map.remove(name) else map[name] = wrap(value); return this }
actual fun JSONObject.put(name: String, value: Boolean): JSONObject = set(name, value)
actual fun JSONObject.put(name: String, value: Int): JSONObject = set(name, value)
actual fun JSONObject.put(name: String, value: Long): JSONObject = set(name, value)
actual fun JSONObject.put(name: String, value: Any?): JSONObject = set(name, value)
actual fun JSONObject.has(name: String): Boolean = name in map
actual fun JSONObject.isNull(name: String): Boolean = map[name].let { it == null || it == Null }
actual fun JSONObject.keys(): Iterator<String> = map.keys.iterator()
actual fun JSONObject.opt(name: String): Any? = map[name]
actual fun JSONObject.optString(name: String): String = optString(name, "")
actual fun JSONObject.optString(name: String, fallback: String): String = string(map[name]) ?: fallback
actual fun JSONObject.optInt(name: String): Int = optInt(name, 0)
actual fun JSONObject.optInt(name: String, fallback: Int): Int = int(map[name]) ?: fallback
actual fun JSONObject.optLong(name: String): Long = long(map[name]) ?: 0L
actual fun JSONObject.optBoolean(name: String): Boolean = optBoolean(name, false)
actual fun JSONObject.optBoolean(name: String, fallback: Boolean): Boolean = bool(map[name]) ?: fallback
actual fun JSONObject.optJSONObject(name: String): JSONObject? = map[name] as? JSONObject
actual fun JSONObject.optJSONArray(name: String): JSONArray? = map[name] as? JSONArray
actual fun JSONObject.getString(name: String): String = required(string(map[name]), name)
actual fun JSONObject.getInt(name: String): Int = required(int(map[name]), name)
actual fun JSONObject.getLong(name: String): Long = required(long(map[name]), name)
actual fun JSONObject.getJSONObject(name: String): JSONObject = required(optJSONObject(name), name)
actual fun JSONObject.getJSONArray(name: String): JSONArray = required(optJSONArray(name), name)

actual fun JSONArray.put(value: Any?): JSONArray { list.add(wrap(value)); return this }
actual fun JSONArray.length(): Int = list.size
actual fun JSONArray.opt(index: Int): Any? = list.getOrNull(index)
actual fun JSONArray.optString(index: Int): String = string(list.getOrNull(index)) ?: ""
actual fun JSONArray.optInt(index: Int): Int = int(list.getOrNull(index)) ?: 0
actual fun JSONArray.optJSONObject(index: Int): JSONObject? = list.getOrNull(index) as? JSONObject
actual fun JSONArray.optJSONArray(index: Int): JSONArray? = list.getOrNull(index) as? JSONArray
actual fun JSONArray.getString(index: Int): String = required(string(list.getOrNull(index)), index)
actual fun JSONArray.getJSONObject(index: Int): JSONObject = required(optJSONObject(index), index)
