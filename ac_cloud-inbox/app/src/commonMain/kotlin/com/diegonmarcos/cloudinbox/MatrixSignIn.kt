package com.diegonmarcos.cloudinbox

import com.diegonmarcos.fleet.platform.FleetHttpEngine
import com.diegonmarcos.fleet.platform.FleetRequest
import kotlinx.serialization.json.JsonElement

/*
 * #2498 the Matrix OAuth 2.0 sign-in (authorization code with PKCE, a client registered on the spot). The password is typed on
 * the homeserver's own page in the browser, or on the identity provider it delegates to: this app never sees it.
 */

/** This device's end of a browser sign-in. None on the web. */
interface SignInDoor {
    /** The app's own redirect address. */
    val redirect: String
    /** The https page that stands for this app; the redirect scheme is its domain reversed. */
    val clientUri: String
    /** At least 43 unguessable URL-safe characters. */
    fun random(): String
    /** The S256 challenge of [verifier]. */
    fun challenge(verifier: String): String
    /** Opens [url] in the browser and returns the redirect it came back with; null when another sign-in replaced it. */
    suspend fun authorize(url: String): String?
}

private fun query(pairs: List<Pair<String, String>>) = pairs.joinToString("&") { it.first + "=" + encode(it.second) }

private fun decode(part: String): String {
    val out = ArrayList<Byte>()
    var i = 0
    while (i < part.length) {
        if (part[i] == '%' && i + 2 < part.length) {
            out.add(part.substring(i + 1, i + 3).toInt(16).toByte())
            i += 3
        } else {
            part[i].toString().encodeToByteArray().forEach { out.add(it) }
            i++
        }
    }
    return out.toByteArray().decodeToString()
}

internal fun redirectValues(url: String): Map<String, String> = url.substringAfter('?', "").substringBefore('#').split('&')
    .filter { '=' in it }.associate { it.substringBefore('=') to decode(it.substringAfter('=')) }

private suspend fun FleetHttpEngine.form(url: String, pairs: List<Pair<String, String>>): JsonElement {
    val reply = send(FleetRequest(url, "POST", null, "application/json", query(pairs), "application/x-www-form-urlencoded", anonymous = true))
    if (!reply.ok) {
        val said = runCatching { parseJson(reply.body).let { it["error_description"].str.ifEmpty { it["error"].str } } }.getOrDefault("")
        throw ApiError(reply.code, said.ifEmpty { "sign-in refused (HTTP ${reply.code})" })
    }
    return parseJson(reply.body)
}

/** Signs in on [server] through the browser. */
suspend fun matrixSignIn(http: FleetHttpEngine, server: String, door: SignInDoor): MatrixSession {
    val meta = parseJson(http.call("GET", server.trimEnd('/') + "/_matrix/client/v1/auth_metadata", null).body)
    val registration = json(
        "client_name" to "Cloud Inbox", "client_uri" to door.clientUri, "application_type" to "native",
        "redirect_uris" to listOf(door.redirect), "grant_types" to listOf("authorization_code", "refresh_token"),
        "response_types" to listOf("code"), "token_endpoint_auth_method" to "none",
    )
    val client = parseJson(http.call("POST", meta["registration_endpoint"].str, null, registration).body)["client_id"].str
    val verifier = door.random()
    val state = door.random()
    val device = door.random().filter { it.isLetterOrDigit() }.take(10).uppercase()
    val url = meta["authorization_endpoint"].str + "?" + query(
        listOf(
            "response_type" to "code", "response_mode" to "query", "client_id" to client, "redirect_uri" to door.redirect,
            "scope" to "urn:matrix:client:api:* urn:matrix:client:device:$device", "state" to state,
            "code_challenge" to door.challenge(verifier), "code_challenge_method" to "S256",
        ),
    )
    val back = redirectValues(door.authorize(url) ?: throw ApiError(-1, "the sign-in was not finished"))
    if (back["state"] != state) throw ApiError(-1, "the sign-in answer is not the one asked for")
    val code = back["code"] ?: throw ApiError(-1, "the sign-in was refused: " + back["error"].orEmpty())
    val endpoint = meta["token_endpoint"].str
    val tokens = http.form(
        endpoint,
        listOf("grant_type" to "authorization_code", "code" to code, "redirect_uri" to door.redirect, "client_id" to client, "code_verifier" to verifier),
    )
    val access = tokens["access_token"].str
    val me = parseJson(http.call("GET", server.trimEnd('/') + "/_matrix/client/v3/account/whoami", access).body)
    return MatrixSession(
        server, me["user_id"].str, access,
        refresh = tokens["refresh_token"].str, client = client, tokenEndpoint = endpoint,
        revokeEndpoint = meta["revocation_endpoint"].str,
    )
}

/** A new access token for [s]; the refresh token is replaced with it. */
internal suspend fun matrixRefresh(http: FleetHttpEngine, s: MatrixSession): MatrixSession {
    val tokens = http.form(s.tokenEndpoint, listOf("grant_type" to "refresh_token", "refresh_token" to s.refresh, "client_id" to s.client))
    return s.copy(token = tokens["access_token"].str, refresh = tokens["refresh_token"].str.ifEmpty { s.refresh })
}

/** Ends the session on the server: its device goes with it. */
internal suspend fun matrixRevoke(http: FleetHttpEngine, s: MatrixSession) {
    if (s.revokeEndpoint.isNotEmpty()) http.form(s.revokeEndpoint, listOf("token" to s.token, "client_id" to s.client))
}
