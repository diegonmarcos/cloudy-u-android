package com.diegonmarcos.cloudme

import android.content.Context
import com.diegonmarcos.superapp.repoworkspace.RepoWorkspace
import com.diegonmarcos.superapp.repoworkspace.RepoWorkspaceClient
import org.json.JSONObject

/** #2172 the door to the repos Cloud Drive holds on this phone, as the Cloud Me readers need it (a test hands in a fixture tree). */
interface RepoDoorSource {
    /** The folder of the cloned repo named by one of [names]: its path, or null with the reason it cannot be read. */
    fun locate(names: List<String>): Pair<String?, String>
    fun read(path: String, rel: String): RepoWorkspace.DoorReply
}

/** The real door: Cloud Drive over IPC (RepoWorkspaceClient), read only. */
class ClientRepoDoor(ctx: Context) : RepoDoorSource {
    private val client = RepoWorkspaceClient(ctx)
    override fun locate(names: List<String>): Pair<String?, String> = when {
        !client.isServingAppInstalled() -> null to "Cloud Drive is not installed"
        !client.isConnected() -> null to "Cloud Drive is not answering over IPC"
        else -> client.listRepos().firstOrNull { it.name in names }?.path?.let { it to "" } ?: (null to "${names.firstOrNull().orEmpty()} is not on this phone")
    }
    override fun read(path: String, rel: String) = client.readFile(path, rel, RepoWorkspace.FILE_MAX_BYTES)
}

/**
 * #2172 THE repo read path of the private Cloud Me data. A Buro pack is, by construction (buro-pack/bake-buro-pack.py), the full text of the JSON source files that the repo's own
 * `packs.json` lists (`buro-pack/packs.json` of that repo, or the place its role declares with `packs`: #2517 Vault's is `Buro/Packs/packs.json` of the Buro repo), stored verbatim under a
 * dataset name; so the same datasets are read straight from the cloned repo through Cloud Drive's door, with the SAME result as the
 * pack ([BuroState.Ready.datasets] and `json` are equal). Nothing is verified against the pack key here: the files are the owner's own clone, trusted the way the clone is. The repo name comes
 * from build.json ui.cloud_me_repos through [BuroPacks.repoOf]'s role, never from here.
 */
class BuroRepoSource(private val door: (Context) -> RepoDoorSource = { ClientRepoDoor(it) }) {
    sealed class Attempt {
        data class Ok(val state: BuroState.Ready) : Attempt()
        /** The repo could not be used: [reason] is shown on the page next to the fallback. */
        data class Missing(val reason: String) : Attempt()
    }

    fun attempt(ctx: Context, pack: String): Attempt {
        val d = CloudMeRepos.load(ctx)
        val role = BuroPacks.roleOf(pack)?.let { CloudMeRepos.role(d, it) } ?: return Attempt.Missing("no Cloud Me repo is declared for $pack")
        val dr = door(ctx)
        val (path, why) = dr.locate(listOf(role.repo, role.target))
        if (path == null) return Attempt.Missing(why)
        val holder = if (role.packsRole.isBlank()) role else CloudMeRepos.role(d, role.packsRole) ?: return Attempt.Missing("no Cloud Me repo is declared for the packs of ${role.repo}")
        val packsFile = role.packsFile.ifBlank { PACKS_FILE }
        val (holderPath, holderWhy) = if (holder == role) path to "" else dr.locate(listOf(holder.repo, holder.target))
        if (holderPath == null) return Attempt.Missing(holderWhy)
        val listed = dr.read(holderPath, packsFile)
        if (!listed.ok) return Attempt.Missing("${holder.repo} has no $packsFile (${listed.text})")
        val sources = runCatching {
            val packs = JSONObject(listed.text).getJSONArray("packs")
            (0 until packs.length()).map { packs.getJSONObject(it) }.firstOrNull { it.optString("id") == pack }?.getJSONArray("sources")
                ?.let { a -> (0 until a.length()).map { a.getJSONObject(it).let { s -> s.getString("name") to s.getString("file") } } }
        }.getOrNull() ?: return Attempt.Missing("$packsFile of ${holder.repo} does not declare the pack $pack")
        val datasets = java.util.TreeMap<String, String>()
        for ((name, file) in sources) {
            val r = dr.read(path, file.removePrefix("./"))
            if (!r.ok) return Attempt.Missing("$file of ${role.repo} could not be read (${r.text})")
            if (runCatching { if (r.text.trimStart().startsWith("[")) org.json.JSONArray(r.text) else JSONObject(r.text) }.isFailure) return Attempt.Missing("$file of ${role.repo} is not JSON")
            datasets[name] = r.text
        }
        if (datasets.isEmpty()) return Attempt.Missing("$pack holds no dataset in ${role.repo}")
        return Attempt.Ok(BuroState.Ready(BuroPacks.combine(datasets), fromCache = false, datasets = datasets, note = "Read from ${role.repo} on this phone (Cloud Drive's copy).", fromRepo = true))
    }

    companion object { const val PACKS_FILE = "buro-pack/packs.json" }
}

/**
 * The installed [BuroSource]: the cloned repo first; when it is not on this phone (or unreadable) the online copy of the same pack ([online], [BuroPackLoader]) with a note that says so and
 * where to clone it. Lnktree is not served here: it stays online.
 */
class BuroRepoFirst(private val repo: BuroRepoSource, private val online: BuroSource) : BuroSource {
    override fun load(ctx: Context, pack: String): BuroState = when (val a = repo.attempt(ctx, pack)) {
        is BuroRepoSource.Attempt.Ok -> a.state
        is BuroRepoSource.Attempt.Missing -> {
            val tail = " Clone it in Profile > Repos > Cloud Me."
            when (val s = online.load(ctx, pack)) {
                is BuroState.Ready -> s.copy(note = "Repo not on this phone (${a.reason}), showing the online copy" + (if (s.fromCache) " as last downloaded" else "") + "." + tail)
                is BuroState.SignedOut -> BuroState.NoAccess("Repo not on this phone (${a.reason}).$tail Or sign in with GitHub (Profile > Connect) to read the online copy.")
                is BuroState.NoAccess -> BuroState.NoAccess(s.reason + " Repo not on this phone (${a.reason}).$tail")
                is BuroState.Error -> BuroState.Error(s.message + " Repo not on this phone (${a.reason}).$tail")
                else -> s
            }
        }
    }
}
