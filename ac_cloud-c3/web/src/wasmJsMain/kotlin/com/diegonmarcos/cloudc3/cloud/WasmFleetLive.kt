package com.diegonmarcos.cloudc3.cloud

import com.diegonmarcos.cloudc3.pages.FleetLive
import kotlinx.coroutines.await
import kotlin.js.JsString
import kotlin.js.Promise

@JsFun("(url) => fetch(url, { credentials: 'include' }).then(r => r.ok ? r.text() : Promise.reject(new Error('HTTP ' + r.status))).catch(e => Promise.reject(new Error(String(e && e.message ? e.message : e))))")
private external fun getText(url: String): Promise<JsString>

/**
 * #2207 the wasm source of [FleetLive]: c3-infra-api over the declared legs of build.json::ui.c3_ops, mesh first (no credential: a browser on the mesh
 * reaches the WireGuard names), then the public route with the session cookie (Authelia forward_auth). Same named-failure rule as the Android client:
 * every leg says why it failed, none is hidden behind an empty answer.
 */
object WasmFleetLive : FleetLive {
    private fun legs(): List<String> {
        val mesh = C3Data.document(C3Doc.C3_OPS_MESH_URLS).split(',').map { it.trim().trimEnd('/') }.filter { it.isNotEmpty() }
        val public = C3Data.document(C3Doc.C3_OPS_BASE_URL).trim().trimEnd('/')
        return mesh + listOfNotNull(public.takeIf { it.isNotEmpty() })
    }

    override suspend fun get(path: String): FleetLive.Result {
        val why = mutableListOf<String>()
        for (base in legs()) {
            try {
                return FleetLive.Result.Body(getText(base + path).await<JsString>().toString())
            } catch (t: Throwable) {
                why += base.substringAfter("://").substringBefore('/') + ": " + (t.message ?: "unreachable")
            }
        }
        return FleetLive.Result.Failed(if (why.isEmpty()) "no ops endpoint in this build (build.json::ui.c3_ops)" else why.joinToString("; "))
    }

    /** A browser page has no app-data volume to report. */
    override fun thisPhoneStorage(): String? = null
}
