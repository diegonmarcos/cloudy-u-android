package com.diegonmarcos.superapp.wallet

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.float
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * #2489 wallet.json `mock` and `specimens`: which plain front and back image each document kind is drawn on, and where on it each
 * mock field goes (x, y, w, h as fractions of the image; `bg` paints over the specimen's own text).
 */
class Specimens(val holder: MockHolder, private val kinds: JsonObject) {
    data class Field(val key: String, val x: Float, val y: Float, val w: Float, val h: Float, val bg: String)
    data class Face(val image: String, val fields: List<Field>)

    fun face(kind: String, back: Boolean): Face {
        val side = if (back) "back" else "front"
        val face = (kinds[kind] as? JsonObject)?.get(side) as? JsonObject
            ?: return Face("plain_document_$side", emptyList())
        return Face(
            face.text("image"),
            (face["fields"] as? JsonArray).orEmpty().map { it.jsonArray }.map {
                fun at(i: Int) = it[i].jsonPrimitive.float
                Field(it[0].jsonPrimitive.content, at(1), at(2), at(3), at(4), it.getOrNull(5)?.jsonPrimitive?.content.orEmpty())
            },
        )
    }

    companion object {
        fun parse(walletJson: String): Specimens {
            val root = Json.parseToJsonElement(walletJson).jsonObject
            val mock = root.getValue("mock").jsonObject
            val holder = MockHolder(mock.long("seed").toInt(), mock.text("surnames"), mock.text("given"))
            return Specimens(holder, root.getValue("specimens").jsonObject)
        }
    }
}
