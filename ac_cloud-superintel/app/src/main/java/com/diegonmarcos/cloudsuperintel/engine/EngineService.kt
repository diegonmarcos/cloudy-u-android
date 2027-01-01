package com.diegonmarcos.cloudsuperintel.engine

import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Binder
import android.os.IBinder
import com.diegonmarcos.cloudsuperintel.BuildConfig
import com.diegonmarcos.cloudsuperintel.OpenRouterKey
import com.diegonmarcos.cloudsuperintel.source
import com.diegonmarcos.cloudsuperintel.OpenRouterModels
import com.diegonmarcos.cloudsuperintel.OpenRouterStore
import com.diegonmarcos.cloudsuperintel.R
import com.diegonmarcos.superapp.ai.AiBackend
import com.diegonmarcos.superapp.ai.AiConfig
import com.diegonmarcos.superapp.ai.AiGatewayBackend
import com.diegonmarcos.superapp.ai.AiC3mlBackend
import com.diegonmarcos.superapp.ai.AiOpenRouterBackend
import com.diegonmarcos.superapp.ai.AiPublicFetch
import com.diegonmarcos.superapp.ai.AiTokenSource
import com.diegonmarcos.superapp.ai.AiUrlHttp
import com.diegonmarcos.superapp.aiengine.AiEngine
import com.diegonmarcos.superapp.aiengine.AiRoute
import com.diegonmarcos.superapp.aiengine.IAiEngine
import com.diegonmarcos.superapp.aiengine.IAiEngineCallback
import com.diegonmarcos.superapp.fleetdata.MlRow
import com.diegonmarcos.superapp.modelcatalogue.AgentCatalogue
import com.diegonmarcos.cloudsuperintel.Specialists
import com.diegonmarcos.cloudsuperintel.specialists.DeviceSpecialists
import com.diegonmarcos.cloudsuperintel.specialists.MlLibs
import com.diegonmarcos.cloudsuperintel.specialists.SpecialistsCore
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * #1855 P2 SERVES libs:ai-engine: the fleet's apps (Cloud Code first) ask Cloud SuperIntel for the providers, the models and a streamed
 * chat instead of talking to a gateway themselves. The access check is the manifest's: the service is guarded by the CONSTELLATION_DATA
 * signature permission, so the platform refuses any app not signed with the Cloud key; there is deliberately none in code.
 *
 * Every request is performed HERE with libs:ai's backends (AiGatewayBackend for the fleet gateway and claude-cli, AiOpenRouterBackend for
 * OpenRouter with the key read per send from the SuperApp's private store (accountdata door), [OpenRouterKey]): no client holds, sends or receives a key
 * (decisions-use guard D5). The rules are [EngineRequest], [EngineProviders], [EngineModels], [EngineChat] (JVM-tested); this class only
 * gathers the live inputs and owns the threads.
 */
class EngineService : Service() {
    private val pool = Executors.newCachedThreadPool()
    private val running = ConcurrentHashMap<String, AtomicBoolean>()

    private val app: Context get() = applicationContext
    private val cfg by lazy { AiConfig.load(app) }
    private val catalogue by lazy {
        runCatching { AgentCatalogue.parse(app.assets.open(AgentCatalogue.ASSET).bufferedReader().use { it.readText() }) }.getOrNull()
    }
    private val orStore by lazy { OpenRouterStore(File(filesDir, "openrouter"), { url -> AiPublicFetch.get(url) }, sources = OpenRouterModels.sources(BuildConfig.ML_ROUTING_URL)) }
    private val ledger by lazy { EngineUsage(File(filesDir, "engine-usage.json")) }
    private val key by lazy { OpenRouterKey.source(app) }
    private val specialists by lazy { DeviceSpecialists(app) }

    /** #2217 A3 the specialists on this phone, as the binder's rows (no network call). */
    private fun specialistInfos(): List<AiEngine.SpecialistInfo> =
        runCatching { specialists.rows().mapNotNull { AiEngine.SpecialistInfo.decode(it.encode()) } }.getOrDefault(emptyList())

    private fun requestId(): String = "si-" + java.lang.Long.toHexString(System.nanoTime())

    /** #2336 the gateway road of route(): mesh, then the public address with the fleet bearer. No local step: that is dispatch()'s. */
    private fun gatewayRoute() = AiRoute(BuildConfig.ML_ROUTING_URL, BuildConfig.ML_ROUTING_PUBLIC_URL,
        { DeviceSpecialists.bearer(app) }, "si-engine")

    /** #2336 every row of the catalogue (both tiers) with its state here: list() and status(). No gateway call. */
    private fun mlRows(): List<Specialists.Row> {
        val catalog = Specialists.catalog(app)
        val experts = Specialists.cachedExperts(app)
        val device = specialists.rows().associate { it.id to it.state }
        return listOf(Specialists.LITE, Specialists.TINY).flatMap { Specialists.page(it, catalog, experts, device, Specialists.installed(app)) }
    }

    /** One local call metered at 0 USD under provider `local` and the specialist's task (a gateway answer is not local). */
    private fun meterLocal(answer: String): String {
        runCatching {
            val o = org.json.JSONObject(answer)
            if (o.has("result") && o.optString("route_taken") == SpecialistsCore.ROUTE_TAKEN) ledger.record(EngineProviders.LOCAL, o.optString("task"), 0, 0, 0.0)
        }
        return answer
    }

    /** The gateway's /health, with a short timeout: a down mesh must not hold a caller for the chat's long one. */
    private fun gateway(): GatewayState = runCatching {
        val r = AiUrlHttp.get(BuildConfig.AI_GATEWAY_URL.trimEnd('/') + cfg.gatewayHealthPath, emptyMap(), HEALTH_TIMEOUT_MS)
        if (r.code in 200..299) GatewayState.parse(r.body) else GatewayState.DOWN
    }.getOrDefault(GatewayState.DOWN)

    /** The C3 ML Routing gateway's /health (short timeout); null when its address is not declared. */
    private fun c3mlUp(): Boolean? {
        if (BuildConfig.ML_ROUTING_URL.isBlank()) return null
        return runCatching { AiUrlHttp.get(BuildConfig.ML_ROUTING_URL.trimEnd('/') + "/health", emptyMap(), HEALTH_TIMEOUT_MS).code in 200..299 }.getOrDefault(false)
    }

    private fun providerRows(): List<String> {
        val hasKey = runCatching { key().value != null }.getOrNull()
        val snap = runCatching { orStore.get() }.getOrNull()
        return (EngineProviders.rows(gateway(), catalogue, hasKey, snap != null, cfg.defaultModel) + EngineProviders.c3ml(c3mlUp(), cfg.defaultModel) + EngineProviders.local(specialistInfos())).map { it.encode() }
    }

    private fun modelRows(provider: String): List<String> {
        val rows = when (provider) {
            EngineProviders.OPENROUTER, EngineProviders.C3ML -> EngineModels.openRouter(runCatching { orStore.get()?.models }.getOrNull().orEmpty())
            EngineProviders.CLAUDE_CLI -> EngineModels.claude(runCatching { orStore.get()?.models }.getOrNull().orEmpty(), catalogue)
            EngineProviders.GATEWAY -> {
                val gw = gateway()
                EngineModels.gateway(catalogue, gw, if (gw.up == true) runCatching { AiGatewayBackend(cfg, BuildConfig.AI_GATEWAY_URL).models() }.getOrDefault(emptyList()) else emptyList())
            }
            else -> emptyList()
        }
        return rows.map { it.encode() }
    }

    private fun openRouter(): AiBackend = AiOpenRouterBackend(cfg, app.getString(R.string.app_name), AiTokenSource { key() })

    /** [service] is the gateway service of the c3ml provider's call (EngineProviders.c3mlService of the calling app). */
    private fun backend(provider: String, service: String): AiBackend = when (provider) {
        EngineProviders.OPENROUTER -> openRouter()
        // #2217 A5 the gateway first, the direct road only when it falls through (until A7).
        EngineProviders.C3ML -> AiC3mlBackend(cfg, BuildConfig.ML_ROUTING_URL, service, openRouter())
        else -> AiGatewayBackend(cfg, BuildConfig.AI_GATEWAY_URL)
    }

    /** The packages of the uid calling the binder right now (only valid on the binder thread, before any hand-off). */
    private fun callerPackages(): List<String> =
        runCatching { packageManager.getPackagesForUid(Binder.getCallingUid())?.toList() }.getOrNull().orEmpty()

    private val binder = object : IAiEngine.Stub() {
        override fun version(): Int = AiEngine.VERSION
        override fun providers(): Array<String> = runCatching { providerRows() }.getOrDefault(emptyList()).toTypedArray()
        override fun models(providerId: String?): Array<String> = runCatching { modelRows(providerId.orEmpty()) }.getOrDefault(emptyList()).toTypedArray()
        override fun usage(): String = runCatching { ledger.summary() }.getOrDefault("{}")

        override fun chat(requestJson: String?, callback: IAiEngineCallback?): String {
            val (p, why) = EngineRequest.parse(requestJson)
            if (p == null) return why
            if (callback == null) return "no callback"
            val flag = AtomicBoolean(false)
            if (running.putIfAbsent(p.id, flag) != null) return "request '${p.id}' is already running"
            // #2217 A5 (Code): attributed by who is calling, read here on the binder thread.
            val service = EngineProviders.c3mlService(callerPackages())
            pool.execute {
                val out = object : AiEngine.Listener {
                    override fun onChunk(text: String) { runCatching { callback.onChunk(text) } }
                    override fun onDone(usageJson: String) { runCatching { callback.onDone(usageJson) } }
                    override fun onError(reason: String) { runCatching { callback.onError(reason) } }
                }
                try {
                    EngineChat.run(p, EngineRequest.toAi(p, EngineProviders.claudeMode(catalogue)), backend(p.provider, service), { flag.get() }, out) { pr, co, cost ->
                        runCatching { ledger.record(p.provider, p.model, pr, co, cost) }
                    }
                } catch (t: Throwable) {
                    out.onError(t.message ?: t.javaClass.simpleName)
                } finally {
                    running.remove(p.id, flag)
                }
            }
            return ""
        }

        override fun cancel(requestId: String?) { running[requestId.orEmpty()]?.set(true) }

        // ---- v2 (#2217 A3): the local model API, IPC only ----

        override fun specialists(): Array<String> = specialistInfos().map { it.encode() }.toTypedArray()

        override fun route(requestJson: String?): String =
            runCatching { meterLocal(SpecialistsCore.dispatch(requestJson, gatewayRoute()) { SpecialistsCore.route(it, specialists.localExperts(), requestId(), embedder = { specialists.embedder() }) }) }
                .getOrElse { SpecialistsCore.error("internal", "the specialist failed: ${it.javaClass.simpleName}") }

        override fun routeFd(requestJson: String?, input: android.os.ParcelFileDescriptor?): String {
            if (input == null) return SpecialistsCore.error("bad_request", "no descriptor")
            return runCatching {
                val id = requestId()
                meterLocal(SpecialistsCore.routeFd(requestJson, android.os.ParcelFileDescriptor.AutoCloseInputStream(input), specialists.localExperts(), id) { req ->
                    SpecialistsCore.dispatch(req, gatewayRoute()) { SpecialistsCore.route(it, specialists.localExperts(), id) }
                })
            }.getOrElse { SpecialistsCore.error("internal", "the specialist failed: ${it.javaClass.simpleName}") }
        }

        override fun install(specialistId: String?, progress: IAiEngineCallback?): String {
            val id = specialistId.orEmpty()
            if (id.isEmpty()) return "no specialist id"
            if (progress == null) return "no callback"
            val flag = AtomicBoolean(false)
            if (running.putIfAbsent("install:$id", flag) != null) return "$id is already being installed"
            pool.execute {
                try {
                    val lib = Specialists.catalog(app)?.rows?.firstOrNull { it.id == id && it.kind == MlRow.LOCAL }
                    val why = if (lib != null) MlLibs.install(app, id) { line -> runCatching { progress.onChunk(line) } }
                        else specialists.install(id) { line -> runCatching { progress.onChunk(line) } }
                    if (why.isEmpty()) runCatching { progress.onDone("") } else runCatching { progress.onError(why) }
                } catch (t: Throwable) {
                    runCatching { progress.onError(t.message ?: t.javaClass.simpleName) }
                } finally {
                    running.remove("install:$id", flag)
                }
            }
            return ""
        }

        override fun uninstall(specialistId: String?): String = runCatching {
            val id = specialistId.orEmpty()
            if (id.startsWith("lib-ml-")) "Android asks for confirmation to remove an app: remove $id in Cloud SI > Models"
            else specialists.uninstall(id)
        }.getOrElse { it.message ?: it.javaClass.simpleName }

        // ---- v3 (#2336): the catalogue over IPC ----

        override fun list(): Array<String> = runCatching { mlRows().map { Specialists.encode(it) } }.getOrDefault(emptyList()).toTypedArray()

        override fun status(id: String?): String = runCatching { mlRows().firstOrNull { it.id == id }?.let { Specialists.encode(it) } }.getOrNull().orEmpty()
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onDestroy() {
        running.values.forEach { it.set(true) }
        pool.shutdownNow()
        specialists.dropEmbedder()   // #2217 A3 the e5-small session (its native memory) goes with the service
        super.onDestroy()
    }

    private companion object {
        const val HEALTH_TIMEOUT_MS = 3_000
    }
}
