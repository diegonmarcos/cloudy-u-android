package com.diegonmarcos.cgomniverse.ui

import android.content.Context
import com.diegonmarcos.superapp.cgc.RelayPort
import com.diegonmarcos.superapp.cgc.Relayed
import com.diegonmarcos.superapp.decisions.link.DecisionsLink
import com.diegonmarcos.superapp.decisions.link.RelayReply

/**
 * #2217 A5 (Omniverse) the editor's relay: "Describe your avatar" hands the chat body to the Decisions Engine (the fleet's
 * AI-key owner, #1801) under the relay use data/avatar.json::ai.relay_use declares (omniverse_avatar, the private
 * decisions.json lists this app for it). The engine adds the key, tries the C3 ML Routing gateway first (service
 * omniverse-avatar) and the provider second, and returns the provider's answer untouched. This app never sees the engine's
 * key; the person's own key in the AI sheet answers only when the engine did not make the call (libs:cgc-3d ask).
 */
object AvatarRelayLink {
    /** The endpoint NAME of the use's provider (the relay takes names, never URLs). */
    const val ENDPOINT = "chat"

    fun port(context: Context): RelayPort = RelayPort { use, body -> of(DecisionsLink.relay(context, use, ENDPOINT, body)) }

    /** The engine's reply as the connector reads it: made with the provider's code and body, or not made with the engine's reason. */
    fun of(r: RelayReply): Relayed =
        if (r.ok) Relayed(true, r.code, r.body) else Relayed(false, reason = r.reason, why = r.why)
}
