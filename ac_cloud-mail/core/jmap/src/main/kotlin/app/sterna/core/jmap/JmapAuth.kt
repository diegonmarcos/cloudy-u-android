package app.sterna.core.jmap

import java.util.Base64

/** How a JMAP request authenticates. Basic auth for now; Bearer/OAuth-ready. */
sealed interface JmapAuth {
    fun authorizationHeader(): String
}

data class BasicAuth(val username: String, val password: String) : JmapAuth {
    override fun authorizationHeader(): String {
        // #2203 never a request without credentials: an empty password is "sign in again", not "send anyway" (the edge then answers with its login redirect).
        if (username.isBlank() || password.isEmpty()) throw missingCredential()
        val token = Base64.getEncoder()
            .encodeToString("$username:$password".toByteArray(Charsets.UTF_8))
        return "Basic $token"
    }
}

data class BearerAuth(val token: String) : JmapAuth {
    override fun authorizationHeader(): String {
        if (token.isBlank()) throw missingCredential()
        // #2203 the fleet's Authelia bearer is the EDGE gate's credential (X-Fleet-Authorization); Stalwart cannot decode it and answers 401.
        if (FleetBearerGuard.isFleetToken(token)) throw JmapException("The fleet gate token is not a mailbox credential: sign in again", httpCode = 401)
        return "Bearer $token"
    }
}

/**
 * #2203 raised while a request is BUILT, before any network call, when there is no credential to send. It is an HTTP-401-shaped
 * [JmapException], so the one auth-recovery path (refresh, re-authenticate, back off) treats a missing token exactly as a refused one.
 */
fun missingCredential(): JmapException = JmapException("No credential to send: sign in again", httpCode = 401)

/**
 * #2203 recognises the fleet's own Authelia JWT (issuer auth.diegonmarcos.com, the fleet's `cloud-admin` client) so it is never sent as the
 * `Authorization` of a mailbox request. Reads the unsigned payload only; a token that is not a JWT is not a fleet token.
 */
object FleetBearerGuard {
    private val issuer = Regex(""""iss"\s*:\s*"[^"]*auth\.diegonmarcos\.com[^"]*"""")
    private val client = Regex(""""client_id"\s*:\s*"cloud-admin"""")

    fun isFleetToken(token: String): Boolean {
        val parts = token.trim().split('.')
        if (parts.size != 3) return false
        val payload = runCatching { String(Base64.getUrlDecoder().decode(parts[1]), Charsets.UTF_8) }.getOrNull() ?: return false
        return issuer.containsMatchIn(payload) || client.containsMatchIn(payload)
    }
}
