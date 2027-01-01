package com.diegonmarcos.superapp.chat.json

/* Android: org.json itself. Inside each extension the class member of the same signature wins, so these are plain delegations. */
actual typealias JSONObject = org.json.JSONObject
actual typealias JSONArray = org.json.JSONArray

actual val jsonNull: Any get() = org.json.JSONObject.NULL

actual fun jsonArray(values: Collection<*>): JSONArray = org.json.JSONArray(values)

actual fun JSONObject.put(name: String, value: Boolean): JSONObject = put(name, value)
actual fun JSONObject.put(name: String, value: Int): JSONObject = put(name, value)
actual fun JSONObject.put(name: String, value: Long): JSONObject = put(name, value)
actual fun JSONObject.put(name: String, value: Any?): JSONObject = put(name, value)
actual fun JSONObject.has(name: String): Boolean = has(name)
actual fun JSONObject.isNull(name: String): Boolean = isNull(name)
actual fun JSONObject.keys(): Iterator<String> = keys()
actual fun JSONObject.opt(name: String): Any? = opt(name)
actual fun JSONObject.optString(name: String): String = optString(name)
actual fun JSONObject.optString(name: String, fallback: String): String = optString(name, fallback)
actual fun JSONObject.optInt(name: String): Int = optInt(name)
actual fun JSONObject.optInt(name: String, fallback: Int): Int = optInt(name, fallback)
actual fun JSONObject.optLong(name: String): Long = optLong(name)
actual fun JSONObject.optBoolean(name: String): Boolean = optBoolean(name)
actual fun JSONObject.optBoolean(name: String, fallback: Boolean): Boolean = optBoolean(name, fallback)
actual fun JSONObject.optJSONObject(name: String): JSONObject? = optJSONObject(name)
actual fun JSONObject.optJSONArray(name: String): JSONArray? = optJSONArray(name)
actual fun JSONObject.getString(name: String): String = getString(name)
actual fun JSONObject.getInt(name: String): Int = getInt(name)
actual fun JSONObject.getLong(name: String): Long = getLong(name)
actual fun JSONObject.getJSONObject(name: String): JSONObject = getJSONObject(name)
actual fun JSONObject.getJSONArray(name: String): JSONArray = getJSONArray(name)
actual fun JSONArray.put(value: Any?): JSONArray = put(value)
actual fun JSONArray.length(): Int = length()
actual fun JSONArray.opt(index: Int): Any? = opt(index)
actual fun JSONArray.optString(index: Int): String = optString(index)
actual fun JSONArray.optInt(index: Int): Int = optInt(index)
actual fun JSONArray.optJSONObject(index: Int): JSONObject? = optJSONObject(index)
actual fun JSONArray.optJSONArray(index: Int): JSONArray? = optJSONArray(index)
actual fun JSONArray.getString(index: Int): String = getString(index)
actual fun JSONArray.getJSONObject(index: Int): JSONObject = getJSONObject(index)
