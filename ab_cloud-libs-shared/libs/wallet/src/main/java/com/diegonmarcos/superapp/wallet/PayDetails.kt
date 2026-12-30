package com.diegonmarcos.superapp.wallet

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import com.diegonmarcos.superapp.fleetdata.FleetData
import org.json.JSONObject

/**
 * #2489 the private half of the pay cards (last four digits, expiry): the served personal dataset `personal/wallet-paycards`
 * (tier 1, Cloud Account), read at runtime and never part of the APK or this repository.
 */
object PayDetails {
    const val DATASET = "personal/wallet-paycards"

    data class Private(val last4: String, val expiry: String)

    fun parse(text: String): Map<String, Private>? = runCatching {
        val cards = JSONObject(text).getJSONArray("cards")
        (0 until cards.length()).map { cards.getJSONObject(it) }
            .associate { it.getString("id") to Private(it.getString("last4"), it.getString("expiry")) }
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

    @Composable
    fun live(ctx: Context): State<Map<String, Private>?> = produceState<Map<String, Private>?>(null, ctx) {
        FleetData.observe(ctx, DATASET) { parse(it) }.collect { served -> if (served != null) value = served }
    }
}
