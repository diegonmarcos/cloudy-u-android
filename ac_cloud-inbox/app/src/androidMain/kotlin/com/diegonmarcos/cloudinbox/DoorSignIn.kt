package com.diegonmarcos.cloudinbox

import android.content.Context
import com.diegonmarcos.superapp.fleetendpoints.FleetEndpointsContract
import com.diegonmarcos.superapp.fleetendpoints.android.AccountClient
import com.diegonmarcos.superapp.fleetendpoints.android.AccountDoor
import com.diegonmarcos.superapp.perms.GrantRetry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

// The wire words of libs:account's MatrixOAuthSessions (this app may not link that lib); SignInWireTest holds them equal.
internal const val SIGN_IN_GRANT = "matrix.oauth"
internal const val SIGN_IN_TAKE = "matrix_session"
internal const val SIGN_IN_JSON = "matrix_session_json"

/** #1693 the link to Cloud Me, which runs the whole sign-in; the session comes back over the account door, behind [SIGN_IN_GRANT]. */
class DoorSignIn(private val context: Context) : SignInDoor {
    override fun open(): String? = AccountClient.openSignIn(context, "matrix")

    override suspend fun take(): MatrixSession? = withContext(Dispatchers.IO) {
        val reply = GrantRetry.ensureBundle(context, SIGN_IN_GRANT) { AccountDoor.call(context, SIGN_IN_TAKE, null) }
            ?: throw ApiError(-1, "Cloud Me did not answer; update the SuperApp and Cloud Me")
        if (!reply.getBoolean(FleetEndpointsContract.KEY_OK)) {
            throw ApiError(-1, reply.getString(FleetEndpointsContract.KEY_ERROR) ?: "the account door refused the session")
        }
        val json = reply.getString(SIGN_IN_JSON).orEmpty()
        if (json.isEmpty()) {
            null
        } else {
            val s = JSONObject(json)
            MatrixSession(
                s.getString("server"), s.getString("user_id"), s.getString("access_token"),
                refresh = s.optString("refresh_token"), client = s.optString("client_id"),
                tokenEndpoint = s.optString("token_endpoint"), revokeEndpoint = s.optString("revocation_endpoint"),
            )
        }
    }
}
