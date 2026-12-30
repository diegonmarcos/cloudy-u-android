package com.diegonmarcos.superapp.wallet

import android.content.Context
import org.json.JSONObject

/**
 * #2489 wallet.json `mock` and `specimens`: which plain front and back image each document kind is drawn on, and where on it each
 * mock field goes (x, y, w, h as fractions of the image; `bg` paints over the specimen's own text).
 */
class Specimens(val holder: MockHolder, private val kinds: JSONObject) {
    data class Field(val key: String, val x: Float, val y: Float, val w: Float, val h: Float, val bg: String)
    data class Face(val image: String, val fields: List<Field>)

    fun face(kind: String, back: Boolean): Face {
        val side = if (back) "back" else "front"
        val face = kinds.optJSONObject(kind)?.optJSONObject(side)
            ?: return Face("plain_document_$side", emptyList())
        val fields = face.optJSONArray("fields")
        return Face(
            face.getString("image"),
            (0 until (fields?.length() ?: 0)).map { fields!!.getJSONArray(it) }.map {
                Field(
                    it.getString(0), it.getDouble(1).toFloat(), it.getDouble(2).toFloat(),
                    it.getDouble(3).toFloat(), it.getDouble(4).toFloat(), it.optString(5, ""),
                )
            },
        )
    }

    companion object {
        fun parse(walletJson: String): Specimens {
            val root = JSONObject(walletJson)
            val mock = root.getJSONObject("mock")
            val holder = MockHolder(mock.getInt("seed"), mock.getString("surnames"), mock.getString("given"))
            return Specimens(holder, root.getJSONObject("specimens"))
        }

        @Volatile private var cached: Specimens? = null

        fun load(ctx: Context): Specimens =
            cached ?: parse(ctx.assets.open("wallet.json").bufferedReader().use { it.readText() }).also { cached = it }
    }
}
