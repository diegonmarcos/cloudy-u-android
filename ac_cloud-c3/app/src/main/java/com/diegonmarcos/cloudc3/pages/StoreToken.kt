package com.diegonmarcos.cloudc3.pages

import android.content.Context
import android.net.Uri

/**
 * #2327 the GH_TOKEN_REPO typed in Cloud Store > Configs > General > Fleet access (#2318), asked from the Store's signature-protected door when the mesh and the public
 * route did not answer. Held in memory for one refresh only, sent to api.github.com only, never logged or shown.
 */
object StoreToken {
    const val AUTHORITY = "cloud.store.fleettoken"
    const val METHOD = "gh_token_repo"
    const val KEY = "token"

    /** (token, why there is none). */
    fun read(ctx: Context): Pair<String, String> {
        val answer = runCatching { ctx.contentResolver.call(Uri.parse("content://$AUTHORITY"), METHOD, null, null) }.getOrNull()
            ?: return "" to "Cloud Store did not answer (not installed, or older than this app: update Cloud Store)"
        val token = answer.getString(KEY).orEmpty().trim()
        return token to if (token.isBlank()) "no GH_TOKEN_REPO entered in Cloud Store > Configs > General > Fleet access" else ""
    }
}
