package com.diegonmarcos.cloudc3.pages

import android.content.Context
import android.content.Intent
import com.diegonmarcos.cloudc3.cloud.C3Reply
import com.diegonmarcos.superapp.devtools.FleetIpc

/**
 * #2435 Cloud Drive as the holder of the ticket repository's clone, asked over the fleet IPC door (`repo/<op>`, ac_cloud-drive RepoIpc; signature guarded,
 * no network, no token in this app). Blocking: call off the main thread. The decisions on the answers are [TicketSources]'.
 */
object DriveClone {
    private const val READ_MS = 30_000L
    private const val PULL_MS = 130_000L
    private const val OPEN_SIGN_IN = "com.diegonmarcos.superapp.repoworkspace.CLONE"

    private fun ask(ctx: Context, op: String, query: Map<String, String>, timeoutMs: Long): Pair<Int, String> {
        if (!FleetIpc.hasDoor(ctx, TicketSources.DRIVE_PACKAGE)) return 0 to "not installed"
        val r = FleetIpc.call(ctx, TicketSources.DRIVE_PACKAGE, "repo/$op", mapOf("repo" to TicketSources.DRIVE_REPO) + query, timeoutMs = timeoutMs, httpFallback = false)
        return r.status to when {
            r.ok -> r.body
            r.status == 404 -> "this version cannot serve its clone: update Cloud Drive"
            else -> r.body.trim().ifBlank { "HTTP ${r.status}" }
        }
    }

    /** One file or folder of the clone, in the shape [TicketSources.Env.drive] states. */
    fun read(ctx: Context, rel: String): C3Reply {
        val (status, body) = ask(ctx, "read", mapOf("path" to rel), READ_MS)
        val error = if (status == 200) Regex("\"error\":\"([^\"]*)\"").takeIf { body.startsWith("{\"ok\":false") }?.find(body)?.groupValues?.get(1) else null
        return when {
            status != 200 -> C3Reply(-1, body, emptyMap())
            error == null -> C3Reply(200, body, emptyMap())
            error.startsWith("HTTP 404") -> C3Reply(404, error, emptyMap())
            else -> C3Reply(-1, error, emptyMap())
        }
    }

    /** The clone's state, pulled first when [pull]; a missing clone is asked for (Drive clones with the sign-in it holds). */
    fun state(ctx: Context, pull: Boolean): String {
        var (status, body) = ask(ctx, "state", emptyMap(), READ_MS)
        val now = if (status == 200) TicketSources.clone(body) else null
        if (now != null && !now.cloned && !now.cloning) ask(ctx, "clone", emptyMap(), READ_MS).let { (s, b) -> status = s; body = b }
        else if (now != null && now.cloned && pull) ask(ctx, "pull", emptyMap(), PULL_MS).let { (s, b) -> status = s; body = b }
        return if (status == 200) body else org.json.JSONObject().put("cloned", false).put("error", body).toString()
    }

    /** Drive's Sync > Git page, where its GitHub sign-in is; null = opened, else why not. */
    fun openSignIn(ctx: Context): String? = runCatching {
        ctx.startActivity(Intent(OPEN_SIGN_IN).setPackage(TicketSources.DRIVE_PACKAGE).putExtra("name", TicketSources.DRIVE_REPO).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.exceptionOrNull()?.let { "Cloud Drive did not open: ${it.message ?: it.javaClass.simpleName}" }
}
