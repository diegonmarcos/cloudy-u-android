package com.diegonmarcos.hardtechcad

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** One line of the personal holdings list: what the user typed, nothing fetched (no price, no quote). */
data class Holding(val ticker: String, val quantity: Double, val cost: Double)

/** The simple local holdings list of the `holdings` kind: parse, serialise, add, remove, cost basis. Pure, so the JVM suite covers it. */
object Holdings {
    fun parse(json: String): List<Holding> {
        val arr = runCatching { Json.parseToJsonElement(json) as? JsonArray }.getOrNull() ?: return emptyList()
        return arr.objects().mapNotNull { o ->
            val ticker = o.str("ticker").trim()
            if (ticker.isEmpty()) null else Holding(ticker, o.double("quantity"), o.double("cost"))
        }
    }

    fun toJson(list: List<Holding>): String =
        JsonArray(list.map { JsonObject(mapOf("ticker" to JsonPrimitive(it.ticker), "quantity" to JsonPrimitive(it.quantity), "cost" to JsonPrimitive(it.cost))) }).toString()

    /** The list with one more line, or null when the ticker is empty or the quantity / cost is not a finite number (quantity > 0, cost >= 0). */
    fun add(list: List<Holding>, ticker: String, quantity: String, cost: String): List<Holding>? {
        val t = ticker.trim().uppercase()
        val q = quantity.trim().toDoubleOrNull() ?: return null
        val c = cost.trim().toDoubleOrNull() ?: return null
        if (t.isEmpty() || !q.isFinite() || !c.isFinite() || q <= 0.0 || c < 0.0) return null
        return list + Holding(t, q, c)
    }

    fun remove(list: List<Holding>, index: Int): List<Holding> = list.filterIndexed { i, _ -> i != index }

    /** Sum of quantity x unit cost, in whatever currency the user typed. */
    fun costBasis(list: List<Holding>): Double = list.sumOf { it.quantity * it.cost }
}
