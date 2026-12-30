package com.diegonmarcos.cloudinbox

import com.diegonmarcos.fleet.platform.FleetHttpEngine
import com.diegonmarcos.fleet.platform.FleetRequest

/*
 * #2498 the fleet Matrix account is signed in by Cloud Me, never here (#1693): this app links to Cloud Me, takes the session it
 * earned over the account door, and then only keeps that session alive (refresh) or ends it (revoke).
 */

/** The link to Cloud Me's sign-in. None on the web. */
interface SignInDoor {
    /** Opens Cloud Me's Connect page; null when it opened, else why it could not. */
    fun open(): String?

    /** The session Cloud Me signed in, handed over once; null when none waits. */
    suspend fun take(): MatrixSession?
}

private suspend fun FleetHttpEngine.form(url: String, pairs: List<Pair<String, String>>): String {
    val body = pairs.joinToString("&") { it.first + "=" + encode(it.second) }
    val reply = send(FleetRequest(url, "POST", null, "application/json", body, "application/x-www-form-urlencoded", anonymous = true))
    if (!reply.ok) throw ApiError(reply.code, "the session was refused (HTTP ${reply.code})")
    return reply.body
}

/** A new access token for [s]; the refresh token is replaced with it. */
internal suspend fun matrixRefresh(http: FleetHttpEngine, s: MatrixSession): MatrixSession {
    val tokens = parseJson(http.form(s.tokenEndpoint, listOf("grant_type" to "refresh_token", "refresh_token" to s.refresh, "client_id" to s.client)))
    return s.copy(token = tokens["access_token"].str, refresh = tokens["refresh_token"].str.ifEmpty { s.refresh })
}

/** Ends the session on the server: its device goes with it. */
internal suspend fun matrixRevoke(http: FleetHttpEngine, s: MatrixSession) {
    if (s.revokeEndpoint.isNotEmpty()) http.form(s.revokeEndpoint, listOf("token" to s.token, "client_id" to s.client))
}
