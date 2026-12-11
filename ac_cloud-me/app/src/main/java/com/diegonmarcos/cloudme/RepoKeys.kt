package com.diegonmarcos.cloudme

import android.content.Context
import com.diegonmarcos.superapp.fleetendpoints.android.AccountClient
import com.diegonmarcos.superapp.profile.AppCredentialsStore
import com.diegonmarcos.superapp.repoworkspace.RepoWorkspace
import com.diegonmarcos.superapp.settings.AccountVault
import org.json.JSONObject

/**
 * #2091 P3 REPO KEYS, the pure rules: Cloud Me signs the owner in (Cloud Account's App credentials today), FETCHES the private-repo keys and
 * HANDS them to Cloud Drive over the door (libs:repo-workspace v4 handKeys), which clones every cloud-me repository with them. Which credential
 * feeds which kind is the page file's `fetch` list (data/ui/declarative/me-profile/connect/connect-keys.json), not code. No value is ever put
 * in a sentence, a log or a [Row]: the page shows the kind, whether it is held and where it came from.
 */
object RepoKeys {
    /** One declared source: the hand-over [kind] (RepoWorkspace.KEY_*), the App credential [credential] it is read from, and its [label]. */
    data class Source(val kind: String, val credential: String, val label: String)

    fun sources(page: JSONObject): List<Source> = page.optJSONArray("fetch")?.let { a ->
        (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            Source(o.optString("kind"), o.optString("credential"), o.optString("label")).takeIf { it.kind in RepoWorkspace.KEY_KINDS && it.credential.isNotBlank() }
        }
    }.orEmpty()

    /** What one fetch answered, per kind: the [value] (empty when not filed) and the [line] naming where it came from or the fix. */
    data class Fetched(val kind: String, val value: String, val line: String) {
        val held: Boolean get() = value.isNotBlank()
        /** The row the page shows: never the value. */
        fun row(label: String): List<String> = listOf(label, if (held) "held" else "missing", line)
        override fun toString() = "Fetched(kind=$kind, value=${if (held) "<redacted>" else "none"})"
    }

    /** #2091 P3 One key: Cloud Me's OWN credential store first (it owns the stores now), Cloud Account's App credentials as the fallback until the migration ran. */
    fun fetch(ctx: Context, s: Source): Fetched {
        val own = runCatching { AppCredentialsStore.get(AccountVault(ctx), s.credential) }.getOrDefault("")
        if (own.isNotBlank()) return Fetched(s.kind, own, "Cloud Me credential store")
        val r = AccountClient.credential(ctx, s.credential, s.label)
        return Fetched(s.kind, r.value, r.line)
    }

    /** The hand-over of what was fetched (the token's https user is [user], blank = the forge's default); null when nothing was held. */
    fun handOver(f: List<Fetched>, user: String = ""): RepoWorkspace.KeysHandOver? {
        fun v(k: String) = f.firstOrNull { it.kind == k }?.value.orEmpty()
        return RepoWorkspace.KeysHandOver(v(RepoWorkspace.KEY_TOKEN), user, v(RepoWorkspace.KEY_DEPLOY), v(RepoWorkspace.KEY_SSH)).takeIf { it.kinds.isNotEmpty() }
    }

    /** The sentence under the table: what was handed over (kinds only) or why nothing was. */
    fun summary(f: List<Fetched>, reply: RepoWorkspace.DoorReply?): String = when {
        f.none { it.held } -> "No key is filed yet: file the forge token, deploy key or ssh key in Cloud Account > App credentials, then fetch again"
        reply == null -> "Keys fetched (" + f.filter { it.held }.joinToString(", ") { it.kind } + "), not yet handed to Cloud Drive"
        reply.ok -> "Handed to Cloud Drive: " + reply.text
        else -> "Cloud Drive did not take the keys: " + reply.text
    }

    /** The repositories still to clone: held by Drive, not on disk, and Drive has keys. */
    fun toClone(held: List<RepoWorkspace.HeldRepo>): List<String> = held.filter { !it.cloned && it.keys }.map { it.name }
}
