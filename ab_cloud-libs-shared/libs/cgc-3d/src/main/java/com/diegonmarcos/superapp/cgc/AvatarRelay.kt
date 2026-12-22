package com.diegonmarcos.superapp.cgc

/**
 * #2217 A5 (Omniverse) one call the Decisions Engine relayed for a declared use (the AI-key owner, #1801; it tries the C3 ML
 * Routing gateway first and the provider second, attributed to the use's service). [made] true: [code] and [body] are the
 * provider's own status and answer, untouched (an HTTP error is an answer, read as the direct call's would be). [made] false:
 * the engine did not make the call; [reason] is its typed reason (no_engine, no_key, no_consent, over_budget, network, ...) and
 * [why] the sentence it gave. No key is in it: the engine added the key and kept it.
 */
data class Relayed(val made: Boolean, val code: Int = 0, val body: String = "", val reason: String = "", val why: String = "")

/**
 * The relay the app hands the connector: [use] is the declaration's relay use, [body] the chat request the direct call would
 * POST. CG Omniverse passes DecisionsLink.relay on the endpoint name "chat"; tests pass a fake. Blocking; call it off the main
 * thread. May throw: the connector reads a throw as "the engine did not make the call".
 */
fun interface RelayPort {
    fun relay(use: String, body: String): Relayed
}

/**
 * What the editor's AI call answered and which road answered it: [ROAD_ENGINE] the relay, [ROAD_OWN_KEY] the person's own key
 * (direct), [ROAD_NONE] no call was made. [engineWhy] is set when the relay was asked and did not make the call: why not, in
 * the engine's words (never a key).
 */
data class AiAnswer(val result: AiResult, val road: String, val engineWhy: String? = null) {
    companion object {
        const val ROAD_ENGINE = "engine"
        const val ROAD_OWN_KEY = "own_key"
        const val ROAD_NONE = "none"
    }
}
