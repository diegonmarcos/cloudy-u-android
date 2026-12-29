package com.diegonmarcos.cloudbrowser.webagent

import android.content.Context
import android.content.Intent
import com.diegonmarcos.cloudbrowser.search.SearchAddon
import com.diegonmarcos.superapp.decisions.link.BuildConfig
import com.diegonmarcos.superapp.decisions.link.DecisionsLink

/**
 * #2476 the user's consent for the WebView agents' page pictures. The engine holds it and refuses the call without it
 * (`no_consent`, nothing sent); this app can only read the state and open the engine's consent screen, never grant.
 */
object WebAgentConsent {
    const val REFUSED = "no_consent"

    /** The engine's own answer for this app: allowed, not allowed, or null when it cannot say. Blocking. */
    fun granted(ctx: Context): Boolean? = DecisionsLink.status(ctx).optJSONObject("relay")?.optJSONObject("uses")
        ?.optJSONObject(SearchAddon.AGENT_USE)?.let { if (it.has("consent")) it.optBoolean("consent") else null }

    fun open(ctx: Context): Boolean = runCatching {
        val engine = BuildConfig.DECISIONS_ENGINE_PACKAGE
        ctx.startActivity(Intent("$engine.CONSENT").setPackage(engine).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra("use", SearchAddon.AGENT_USE).putExtra("app", ctx.packageName))
    }.isSuccess
}
