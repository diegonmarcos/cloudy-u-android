package com.diegonmarcos.superapp.wallet

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * #2489 the private half of the pay cards (last four digits, expiry): the served personal dataset `personal/wallet-paycards`
 * (tier 1, Cloud Account), read at runtime and never part of the APK or this repository.
 */
object PayDetails {
    const val DATASET = "personal/wallet-paycards"

    data class Private(val last4: String, val expiry: String)

    fun parse(text: String): Map<String, Private>? = runCatching {
        Json.parseToJsonElement(text).jsonObject.getValue("cards").jsonArray.map { it.jsonObject }.associate { card ->
            fun field(key: String) = card.getValue(key).jsonPrimitive.content
            field("id") to Private(field("last4"), field("expiry"))
        }
    }.getOrNull()

    /** The line under a card's name: its real state, never a placeholder number. */
    fun line(card: WalletStore.Card, served: Map<String, Private>?): String {
        val own = served?.get(card.id)
        return when {
            own != null -> "··${own.last4}, ${own.expiry}"
            card.status != "private" -> "Ready to use"
            else -> "Details not served yet"
        }
    }
}
