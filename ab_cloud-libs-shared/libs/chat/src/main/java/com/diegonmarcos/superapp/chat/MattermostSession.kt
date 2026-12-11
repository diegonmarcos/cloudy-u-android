package com.diegonmarcos.superapp.chat

import android.content.Context

/**
 * #2083 One signed-in Mattermost session for an app that reads the chat without a login form (Cloud SI's Topics): the SAME path the
 * SuperApp's chat page takes. The server is [MattermostPrefs.serverUrl] (BuildConfig.MATTERMOST_DEFAULT_SERVER from build.json, or what
 * the user set), the login and password are Cloud Account's App credentials ([ChatCredentials], wired by the host), and the session token
 * is kept in [MattermostPrefs] (encrypted app storage). Nothing is baked into the APK and nothing is logged.
 */
object MattermostSession {
    sealed class Result {
        data class Ready(val client: MattermostClient, val token: String, val serverUrl: String, val user: MattermostUser) : Result()
        /** [line] is one sentence naming what is missing or wrong (never a credential). */
        data class Failed(val line: String) : Result()
    }

    /**
     * BLOCKS. Tries [servers] in order (the caller puts the mesh address first, then the public one; blank entries are skipped; the
     * stored server URL is the last resort): a stored token that still answers wins, else a login with Cloud Account's credentials.
     */
    fun connect(ctx: Context, servers: List<String>): Result {
        val prefs = MattermostPrefs(ctx)
        val candidates = (servers + prefs.serverUrl).map { it.trim().trimEnd('/') }.filter { it.isNotEmpty() }.distinct()
        if (candidates.isEmpty()) return Result.Failed("No chat server is declared")
        var last = "The chat server did not answer"
        if (prefs.token.isNotBlank()) for (u in candidates) {
            val me = runCatching { MattermostClient(u, prefs.token).me() }.getOrNull() ?: continue
            return Result.Ready(MattermostClient(u, prefs.token), prefs.token, u, me)
        }
        val login = runCatching { ChatCredentials.read(ctx, ChatCredentials.ID_LOGIN) }.getOrElse { ChatCredentials.Cred("", "Cloud Account read failed") }
        val password = runCatching { ChatCredentials.read(ctx, ChatCredentials.ID_PASSWORD) }.getOrElse { ChatCredentials.Cred("", "Cloud Account read failed") }
        ChatCredentials.usable(login, password)?.let { return Result.Failed(it) }
        for (u in candidates) {
            val r = runCatching { MattermostClient(u, "").login(login.value.trim(), password.value) }
            r.onFailure { last = "Sign-in to the chat server failed" }
            val ok = r.getOrNull() ?: continue
            prefs.serverUrl = u; prefs.token = ok.token; prefs.userId = ok.user.id
            return Result.Ready(MattermostClient(u, ok.token), ok.token, u, ok.user)
        }
        return Result.Failed(last)
    }
}
