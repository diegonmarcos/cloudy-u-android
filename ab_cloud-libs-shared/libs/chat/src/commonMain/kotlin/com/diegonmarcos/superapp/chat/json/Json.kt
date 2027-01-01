package com.diegonmarcos.superapp.chat.json

/*
 * The JSON facade of the shared chat code: on Android these ARE org.json's classes (every public signature of this lib stays the same),
 * in the browser a small implementation over kotlinx.serialization with org.json's reading rules.
 */
expect class JSONObject {
    constructor()
    constructor(json: String)
}

expect class JSONArray {
    constructor()
    constructor(json: String)
}

/** org.json's JSONObject.NULL. */
expect val jsonNull: Any

expect fun jsonArray(values: Collection<*>): JSONArray

expect fun JSONObject.put(name: String, value: Boolean): JSONObject
expect fun JSONObject.put(name: String, value: Int): JSONObject
expect fun JSONObject.put(name: String, value: Long): JSONObject
expect fun JSONObject.put(name: String, value: Any?): JSONObject
expect fun JSONObject.has(name: String): Boolean
expect fun JSONObject.isNull(name: String): Boolean
expect fun JSONObject.keys(): Iterator<String>
expect fun JSONObject.opt(name: String): Any?
expect fun JSONObject.optString(name: String): String
expect fun JSONObject.optString(name: String, fallback: String): String
expect fun JSONObject.optInt(name: String): Int
expect fun JSONObject.optInt(name: String, fallback: Int): Int
expect fun JSONObject.optLong(name: String): Long
expect fun JSONObject.optBoolean(name: String): Boolean
expect fun JSONObject.optBoolean(name: String, fallback: Boolean): Boolean
expect fun JSONObject.optJSONObject(name: String): JSONObject?
expect fun JSONObject.optJSONArray(name: String): JSONArray?
expect fun JSONObject.getString(name: String): String
expect fun JSONObject.getInt(name: String): Int
expect fun JSONObject.getLong(name: String): Long
expect fun JSONObject.getJSONObject(name: String): JSONObject
expect fun JSONObject.getJSONArray(name: String): JSONArray

expect fun JSONArray.put(value: Any?): JSONArray
expect fun JSONArray.length(): Int
expect fun JSONArray.opt(index: Int): Any?
expect fun JSONArray.optString(index: Int): String
expect fun JSONArray.optInt(index: Int): Int
expect fun JSONArray.optJSONObject(index: Int): JSONObject?
expect fun JSONArray.optJSONArray(index: Int): JSONArray?
expect fun JSONArray.getString(index: Int): String
expect fun JSONArray.getJSONObject(index: Int): JSONObject
