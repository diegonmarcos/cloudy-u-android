package com.diegonmarcos.cloudc3.cloud

/**
 * #2207 stage B: what one call to the ops API came back as. Pure (no network): the Android client (OpsClient) and the wasm page's fetch both
 * answer with it, and FleetDown, the Home and Down card model, reads it. Moved out of OpsClient unchanged (it was OpsClient.Kind / OpsClient.Outcome).
 */
enum class OpsKind { UNAUTHORIZED, FORBIDDEN, NOT_FOUND, SERVER, NETWORK, NO_TOKEN, NOT_CONFIGURED }

sealed class OpsOutcome {
    /** [body] is the whole response; [message] is the one-line summary a status line prints. */
    /** [via] = the route that answered ("mesh" | "public"), "" when the client did not say. */
    data class Ok(val message: String, val body: String = "", val via: String = "") : OpsOutcome()
    data class Failed(val kind: OpsKind, val message: String) : OpsOutcome()
}
