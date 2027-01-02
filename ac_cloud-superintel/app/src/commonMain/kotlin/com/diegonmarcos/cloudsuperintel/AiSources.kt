package com.diegonmarcos.cloudsuperintel

import androidx.compose.runtime.Composable
import com.diegonmarcos.superapp.ai.AiDesign
import com.diegonmarcos.superapp.chat.json.*
import com.diegonmarcos.superapp.notificationcenter.AiUsageModel
import kotlinx.coroutines.flow.Flow

/* What the AIs, API and Cost pages ask of the platform: AiSourcesAndroid.kt on the phone, AiSourcesWasm.kt in the browser. */
internal interface AiSources {
    /** Fires whenever a served row dataset changes, so a rows page redraws. */
    fun changes(): Flow<Unit>
    /** The declaration or derived asset [name]; "" = not served. */
    fun asset(name: String): String
    /** The composer's shared design (the MCP-KG page's homes). */
    fun design(): AiDesign
    fun privateSource(authority: String, method: String): PrivateSource
    /** The gateway's /health `agents`, null while it does not answer. */
    suspend fun healthAgents(): JSONObject?
    /** One read of the usage table. Blocking. */
    fun usage(cfg: CostConfig, bearer: String): Pair<AiUsageModel.Snapshot?, String>
    fun open(url: String)
    /** #2523 The body of the router's GET /probe (the deployed health of every backend), null while it does not answer. */
    suspend fun routerProbe(): String?
    /** #2544 Opens Cloud Vault, where a service's credential is added; null where there is no Vault to open. */
    val openVault: (() -> Unit)? get() = null
    /** #2523 Whether this device is signed in to the owner's account: the private pages show only then. */
    fun unlocked(): Boolean
}

@Composable
internal expect fun rememberAiSources(): AiSources
