package com.diegonmarcos.clouddrive.workspace

import android.content.Context
import android.os.Environment
import com.diegonmarcos.clouddrive.Declarations
import com.diegonmarcos.clouddrive.GitSyncWorker
import com.diegonmarcos.clouddrive.SharedStore
import com.diegonmarcos.clouddrive.configs.DriveAuthApply
import com.diegonmarcos.clouddrive.configs.DriveGitChain
import com.diegonmarcos.clouddrive.sync.GhEngine
import com.diegonmarcos.clouddrive.sync.GitStorage
import com.diegonmarcos.clouddrive.sync.GitSyncCoordinator
import com.diegonmarcos.cloudlib.gitsync.ManagedRepo
import com.diegonmarcos.cloudlib.gitsync.RepoRegistry
import com.diegonmarcos.superapp.devtools.AppDebugServer
import com.diegonmarcos.superapp.repoworkspace.RepoWorkspace.RepoInfo
import java.io.File
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/**
 * #2435 `repo/<op>` on Drive's fleet IPC door (`<pkg>.fleet`, signature guarded): Cloud C3 reads the ticket system from the clone this app already holds.
 * `read` answers one file or folder ([RepoContents]), `state` the clone's commit and last pull, `pull` runs Drive's own pull of that one clone, and `clone`
 * clones it with the GitHub sign-in Drive already holds (gh's git-credential, #689; else the vault or chain token). No credential ever leaves this app.
 */
object RepoIpc {
    private const val PULL_WAIT_MS = 100_000L
    private const val GITHUB = "github.com"

    fun register(app: Context, coordinator: () -> GitSyncCoordinator) {
        AppDebugServer.route(
            "repo",
            listOf(
                AppDebugServer.Op("state", "repo=<name>", "#2435 the clone: cloned, commit, last pull, cloning"),
                AppDebugServer.Op("read", "repo=<name>&path=<file or folder>", "#2435 read-only: one file (base64) or folder of the clone, in GitHub's contents shape"),
                AppDebugServer.Op("pull", "repo=<name>", "#2435 Drive's own pull of that clone, then its state"),
                AppDebugServer.Op("clone", "repo=<name>", "#2435 clone it with the GitHub sign-in Drive holds; signed_in=false when it holds none"),
            ),
        ) { op, query ->
            val repo = query["repo"].orEmpty()
            when {
                repo !in RepoContents.SERVED -> JSONObject().put("ok", false).put("error", "not a repository this route serves").toString()
                op == "state" -> state(app, repo, coordinator()).toString()
                op == "read" -> read(app, repo, query["path"].orEmpty())
                op == "pull" -> pull(app, repo, coordinator()).toString()
                op == "clone" -> clone(app, repo, coordinator()).toString()
                else -> null
            }
        }
    }

    /** The working clone of [repo] on any volume (a bare one has no files to read), the most recently synced first. */
    private fun find(ctx: Context, repo: String): RepoInfo? {
        val roots = GitStorage.Roots(
            runCatching { SharedStore.root() }.getOrNull(),
            runCatching { Environment.getExternalStorageDirectory() }.getOrNull(),
            runCatching { com.diegonmarcos.superapp.usbdrive.StorageVolumes.drives(ctx).map { File(it.path) } }.getOrDefault(emptyList()),
        )
        val rows = RepoWorkspaceCatalog.list(RepoWorkspaceCatalog.sources(roots, runCatching { SharedStore.legacyRoot() }.getOrNull()))
        return RepoWorkspaceCatalog.find(rows, repo).maxByOrNull { it.lastSyncMs }
    }

    private fun state(ctx: Context, repo: String, c: GitSyncCoordinator): JSONObject {
        val row = find(ctx, repo)
        val cloning = c.cloning.value.contains(repo)
        val out = JSONObject().put("ok", true).put("cloned", row != null && !cloning).put("cloning", cloning)
        if (row != null) {
            // a clone never pulled has no FETCH_HEAD: the time its index was written is the time of its content
            val synced = row.lastSyncMs.takeIf { it > 0 } ?: File(row.path, ".git/index").lastModified()
            out.put("commit", RepoContents.head(File(row.path))).put("synced_ms", synced)
        } else {
            out.put("error", c.opResults.value[RepoRegistry.idFor(SharedStore.repoDir(repo).absolutePath)]?.takeIf { !it.ok }?.summary.orEmpty())
        }
        return out
    }

    private fun read(ctx: Context, repo: String, rel: String): String {
        fun no(why: String) = JSONObject().put("ok", false).put("error", why).toString()
        RepoContents.refusal(repo, rel).let { if (it.isNotEmpty()) return no(it) }
        val row = find(ctx, repo) ?: return no("no clone of $repo")
        return RepoContents.answer(File(row.path), rel, Declarations.sync.git.webUrl(repo)) ?: no("HTTP 404: not in the clone")
    }

    private fun pull(ctx: Context, repo: String, c: GitSyncCoordinator): JSONObject {
        val row = find(ctx, repo) ?: return state(ctx, repo, c)
        val registry = RepoRegistry(File(ctx.filesDir, GitSyncWorker.REGISTRY_FILE))
        val id = registry.load().firstOrNull { File(it.path).absolutePath == row.path }?.id
            ?: RepoRegistry.idFor(row.path).also { registry.upsert(ManagedRepo(id = it, name = repo, path = row.path, remoteUrl = Declarations.sync.git.cloneUrl(repo), authKind = "https")) }
        val job = c.pullAll(force = false, only = setOf(id))
        val failed = when {
            job == null -> "Cloud Drive is busy with another pull"
            runBlocking { withTimeoutOrNull(PULL_WAIT_MS) { job.join(); true } } == null -> "the pull is still running"
            else -> c.bulk.value?.results?.values?.firstOrNull { !it.ok }?.summary.orEmpty()
        }
        return state(ctx, repo, c).put("pull_error", failed)
    }

    private fun clone(ctx: Context, repo: String, c: GitSyncCoordinator): JSONObject {
        if (find(ctx, repo) != null || c.cloning.value.contains(repo)) return state(ctx, repo, c)
        val gh = runCatching { GhEngine(ctx).credential(GITHUB) }.getOrNull()
        val token = gh?.secret ?: DriveAuthApply.vaultGitToken(ctx).ifBlank { runCatching { DriveGitChain.resolve(ctx).token.orEmpty() }.getOrDefault("") }
        if (token.isBlank()) return state(ctx, repo, c).put("signed_in", false)
        c.cloneInto(repo, Declarations.sync.git.cloneUrl(repo), "https", gh?.username ?: Declarations.sync.git.owner, token)
        return state(ctx, repo, c).put("signed_in", true)
    }
}
