package com.diegonmarcos.superapp.decisions.core

import com.diegonmarcos.superapp.decisions.EngineKeyedHttp
import com.diegonmarcos.superapp.decisions.Http
import org.json.JSONObject

/**
 * #2217 decisions.json::gateway, the C3 ML Routing gateway for the engine's OWN decisions (the top-level endpoint:
 * updater urgency, phone folders, store shelves, writer and keyboard routes, search scopes, mail targets, alerts).
 * [endpoint] is its Decisions passthrough on the mesh (keyless, http allowed on a mesh name only); [service] is the
 * gateway's declared service id; after a transport failure or one of [fallThrough] the engine makes today's keyed
 * call to the top-level endpoint. Absent block = exactly the contract-3 behaviour.
 */
data class GatewayRules(val endpoint: String, val service: String, val fallThrough: Set<String>) {
    companion object {
        fun parse(g: JSONObject): GatewayRules {
            val endpoint = g.optString("endpoint")
            require(RelayProvider.addressOk(endpoint, RelayProvider.AUTH_NONE)) { "gateway.endpoint must be https or http on a mesh name" }
            val service = g.optString("service").also { require(it.isNotBlank()) { "gateway.service is empty" } }
            return GatewayRules(endpoint, service, g.optJSONArray("fall_through").strings().toSet())
        }
    }
}

/**
 * The keyless transport to the gateway: adds X-C3-Service / X-C3-Purpose, sends no Authorization, and remembers
 * whether the call failed in transport and which typed error the gateway answered, so [Engine] can tell
 * "fall through" from "this is the answer".
 */
class GatewayHttp(private val inner: Http, private val service: String, private val purpose: String) : EngineKeyedHttp {
    var transportFailed = false
        private set
    var errorType: String? = null
        private set

    override fun send(url: String, token: String?, body: String?, timeoutMs: Int): Http.Response {
        val res = try {
            inner.sendWith(url, null, body, timeoutMs, mapOf(RelayEngine.SERVICE_HEADER to service, RelayEngine.PURPOSE_HEADER to purpose))
        } catch (e: Exception) {
            transportFailed = true
            throw e
        }
        if (res.code !in 200..299) errorType = RelayEngine.errorType(res.body)
        return res
    }
}
