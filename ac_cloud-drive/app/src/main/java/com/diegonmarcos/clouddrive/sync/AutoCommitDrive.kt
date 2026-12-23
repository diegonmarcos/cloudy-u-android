package com.diegonmarcos.clouddrive.sync

import com.diegonmarcos.cloudlib.gitrepos.*

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.diegonmarcos.clouddrive.BuildConfig
import com.diegonmarcos.cloudlib.gitsync.GitEngine
import com.diegonmarcos.cloudlib.gitsync.GitOpResult
import com.diegonmarcos.superapp.ai.AiConfig
import com.diegonmarcos.superapp.ai.AiGatewayBackend
import com.diegonmarcos.superapp.ai.AiMsg
import com.diegonmarcos.superapp.ai.AiC3mlBackend
import com.diegonmarcos.superapp.ai.AiOpenRouterBackend
import com.diegonmarcos.superapp.ai.AiRequest
import com.diegonmarcos.superapp.ai.AiToken
import java.io.File

/**
 * #1419 Auto Commit on the phone: the writer choice (Configs ▸ Git ▸ Auto Commit), the model ask and the commit itself.
 * The model writer goes through the fleet's AI client (libs:ai) to the fleet agent gateway, which holds the fleet's
 * OpenRouter key: this app reads no key (decisions-use guard D5). The picker lists OpenRouter's public model list
 * (no key needed to read it); any error or no network falls back to the rule ([AutoCommit.write]).
 */
object AutoCommitDrive {
    private const val PREFS = "drive_auto_commit"
    private const val K_WRITER = "writer"
    private const val K_MODEL = "model"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun writer(ctx: Context): AutoCommit.Writer = AutoCommit.Writer.of(prefs(ctx).getString(K_WRITER, null))
    fun setWriter(ctx: Context, w: AutoCommit.Writer) = prefs(ctx).edit().putString(K_WRITER, w.id).apply()
    fun model(ctx: Context): String = prefs(ctx).getString(K_MODEL, null) ?: runCatching { AiConfig.load(ctx).defaultModel }.getOrDefault("")
    fun setModel(ctx: Context, id: String) = prefs(ctx).edit().putString(K_MODEL, id).apply()

    fun online(ctx: Context): Boolean = runCatching {
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        cm.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    }.getOrDefault(false)

    /**
     * The model ids the picker offers, blocking: #2217 A5 (Drive) the C3 ML Routing gateway's catalogue first (its cached
     * OpenRouter list on the mesh; no service, no key), OpenRouter's public list when the gateway cannot list, else the
     * configured default alone.
     */
    fun models(ctx: Context): List<String> {
        val cfg = runCatching { AiConfig.load(ctx) }.getOrNull() ?: return emptyList()
        val public = AiOpenRouterBackend(cfg, "Cloud Drive", { AiToken(null, "list only") })
        val live = liveIds({ AiC3mlBackend(cfg, BuildConfig.ML_ROUTING_URL, "").models().map { it.id } }, { public.models().map { it.id } })
        return (listOf(cfg.defaultModel) + live).filter { it.isNotBlank() }.distinct()
    }

    /** The id prefix of the C3 ML Routing gateway's self-hosted experts in its /v1/models (embeddings and classifiers, no chat). */
    const val GATEWAY_LOCAL_PREFIX = "local/"

    /**
     * #2217 A5 (Drive) the picker's live ids: [gateway]'s list without the gateway's own local experts (not chat models), or,
     * when that leaves nothing (the gateway down, unreachable, not declared, or its OpenRouter cache unavailable), [public]'s.
     * Neither may throw through: a failure is an empty list.
     */
    fun liveIds(gateway: () -> List<String>, public: () -> List<String>): List<String> =
        runCatching(gateway).getOrDefault(emptyList()).filter { !it.startsWith(GATEWAY_LOCAL_PREFIX) }
            .ifEmpty { runCatching(public).getOrDefault(emptyList()) }

    /** One non-streamed ask through the gateway; null on any error (the caller falls back to the rule). */
    fun ask(ctx: Context): (String, String) -> String? = { model, prompt ->
        val cfg = AiConfig.load(ctx)
        val r = AiGatewayBackend(cfg, BuildConfig.AI_GATEWAY_URL).chat(AiRequest(model, listOf(AiMsg("user", prompt)), stream = false)) { }
        if (r.error != null) throw IllegalStateException(r.error) else r.text
    }

    /** Stage everything, build the message, commit. Never pushes; a clean tree commits nothing. */
    fun run(ctx: Context, dir: File, name: String, email: String): GitOpResult = GitEngine(ctx, dir).use { e ->
        e.stageAll()
        if (e.status().files.none { it.hasStaged }) return@use GitOpResult(true, "auto commit: nothing to commit")
        val diff = e.diff(staged = true)
        val files = AutoCommit.stats(diff, sizeOf = { p -> File(dir, p).let { if (it.isFile) it.length() else 0L } })
        val w = AutoCommit.write(files, diff, writer(ctx), model(ctx), online(ctx), ask(ctx))
        val c = e.commit(w.message, name, email)
        GitOpResult(true, "auto commit: ${c.shortSha} " + w.message.lineSequence().first(), "written by ${w.by}\n\n${w.message}")
    }
}
