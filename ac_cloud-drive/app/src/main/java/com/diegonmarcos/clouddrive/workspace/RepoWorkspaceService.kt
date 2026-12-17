package com.diegonmarcos.clouddrive.workspace

import android.app.Service
import android.content.Intent
import android.os.IBinder
import com.diegonmarcos.clouddrive.Declarations
import com.diegonmarcos.clouddrive.SharedStore
import com.diegonmarcos.clouddrive.sync.GitStatusReader
import com.diegonmarcos.clouddrive.sync.GitSyncCoordinator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import com.diegonmarcos.superapp.repoworkspace.RepoWorkspace.DoorReply
import com.diegonmarcos.clouddrive.sync.GitStorage
import com.diegonmarcos.clouddrive.sync.StatusCache
import com.diegonmarcos.cloudlib.gitsync.GitEngine
import com.diegonmarcos.cloudlib.gitsync.RepoRegistry
import com.diegonmarcos.superapp.repoworkspace.IRepoWorkspace
import com.diegonmarcos.superapp.repoworkspace.RepoWorkspace
import java.io.File

/**
 * #1855 P1 SERVES libs:repo-workspace: the fleet asks Drive which repositories it holds and where (every volume, nothing moved),
 * and asks it to clone one. The access check is the manifest's: the service is guarded by the CONSTELLATION_DATA signature
 * permission, so the platform refuses any app not signed with the Cloud key; there is deliberately none in code. All the rules
 * are [RepoWorkspaceCatalog]'s (JVM-tested); this class only gathers the roots and the cached statuses.
 */
class RepoWorkspaceService : Service() {

    private fun cached(): Map<String, GitStatusReader.Status> =
        runCatching { StatusCache(File(filesDir, StatusCache.FILE)).load().values.associateBy { it.path } }.getOrDefault(emptyMap())

    private fun rows() = runCatching {
        RepoWorkspaceCatalog.list(RepoWorkspaceCatalog.sources(roots(), runCatching { SharedStore.legacyRoot() }.getOrNull()), cached())
    }.getOrDefault(emptyList())

    private fun roots() = GitStorage.Roots(
        runCatching { SharedStore.root() }.getOrNull(),
        runCatching { android.os.Environment.getExternalStorageDirectory() }.getOrNull(),
        runCatching { com.diegonmarcos.superapp.usbdrive.StorageVolumes.drives(this).map { File(it.path) } }.getOrDefault(emptyList()),
    )

    private val binder = object : IRepoWorkspace.Stub() {
        override fun version(): Int = RepoWorkspace.VERSION
        override fun listRepos(): Array<String> = rows().map { it.encode() }.toTypedArray()
        override fun findRepo(name: String?): Array<String> = RepoWorkspaceCatalog.find(rows(), name.orEmpty()).map { it.encode() }.toTypedArray()
        override fun requestClone(name: String?): String = RepoWorkspaceCatalog.refusal(name)
        override fun status(path: String?): String = RepoWorkspaceCatalog.statusOf(rows(), path.orEmpty())?.encode().orEmpty()

        // ---- v2 (#1855 P4a): read-only review + validated hand-offs. Nothing here writes to a repository. ----
        override fun changedFiles(path: String?): Array<String> = runCatching {
            val p = path.orEmpty().trimEnd('/')
            if (RepoChanges.reviewRefusal(rows(), p).isNotEmpty()) emptyArray()
            else GitEngine(this@RepoWorkspaceService, File(p)).use { RepoChanges.read(it, File(p)) }.map { it.encode() }.toTypedArray()
        }.getOrDefault(emptyArray())

        override fun diff(path: String?, relpath: String?, maxBytes: Int): String = runCatching {
            val p = path.orEmpty().trimEnd('/')
            if (RepoChanges.reviewRefusal(rows(), p).isNotEmpty() || !RepoWorkspace.validRelPath(relpath)) ""
            else GitEngine(this@RepoWorkspaceService, File(p)).use { e ->
                if (RepoChanges.diffRefusal(RepoChanges.read(e, File(p)), relpath).isNotEmpty()) "" else RepoChanges.diffOf(e, File(p), relpath!!, maxBytes)
            }
        }.getOrDefault("")

        override fun requestCommit(path: String?): String = handOff(path)
        override fun requestPush(path: String?): String = handOff(path)

        // ---- v3 (#2091 P2): the door. Rules are RepoDoor's; commit and push start Drive's own jobs on a registered clone. ----
        override fun readFile(path: String?, relpath: String?, maxBytes: Int): String = runCatching { RepoDoor.read(rows(), path, relpath, maxBytes) }
            .getOrElse { DoorReply.no("Cloud Drive could not read the file") }.encode()
        override fun writeFile(path: String?, relpath: String?, content: String?): String = runCatching { RepoDoor.write(rows(), path, relpath, content) }
            .getOrElse { DoorReply.no("Cloud Drive could not write the file") }.encode()
        override fun commit(path: String?, message: String?): String = jobOf(path, GitSyncCoordinator.OP_COMMIT, RepoDoor.commitRefusal(rows(), registered(), path, message), message.orEmpty().trim())
        override fun push(path: String?): String = jobOf(path, GitSyncCoordinator.OP_PUSH, RepoChanges.handOffRefusal(rows(), registered(), path), "")

        // ---- v4 (#2091 P3): the keys Cloud Me hands over, and the clone job that uses them. No verb returns a key. ----
        override fun handKeys(json: String?): String = runCatching {
            RepoWorkspace.keysRefusal(json).let { if (it.isNotEmpty()) return@runCatching DoorReply.no(it) }
            val k = RepoWorkspace.KeysHandOver.parse(json) ?: return@runCatching DoorReply.no("no usable key in the hand-over")
            keyStore.put(k)
            DoorKeys.handReply(k.kinds)
        }.getOrElse { DoorReply.no("Cloud Drive could not store the keys") }.encode()

        override fun heldRepos(): Array<String> = runCatching {
            val onDisk = rows().map { it.name }.toSet(); val has = keyStore.kinds().isNotEmpty()
            DoorKeys.held(Declarations.repoSot.repos).map { RepoWorkspace.HeldRepo(it, it in onDisk, has).encode() }.toTypedArray()
        }.getOrDefault(emptyArray())

        // ---- v5 (#2153): where a repository came from ----
        override fun remoteOf(path: String?): String = runCatching { RepoDoor.remote(rows(), path) }.getOrElse { DoorReply.no("Cloud Drive could not read the remote") }.encode()

        override fun cloneRepo(name: String?): String = runCatching {
            val held = DoorKeys.held(Declarations.repoSot.repos); val kinds = keyStore.kinds()
            val refusal = DoorKeys.cloneRefusal(name, held, rows().map { it.name }.toSet(), kinds)
            if (refusal.isNotEmpty()) return@runCatching DoorReply.no(refusal)
            val n = name!!.trim()
            when (val way = DoorKeys.wayOf(kinds)) {
                DoorKeys.Way.HTTPS_TOKEN -> coordinator.cloneInto(n, Declarations.sync.git.cloneUrl(n, Declarations.REMOTE_HTTPS), "https", keyStore.user(), keyStore.token())
                DoorKeys.Way.SSH_DEPLOY, DoorKeys.Way.SSH_OWNER ->
                    coordinator.cloneInto(n, Declarations.sync.git.cloneUrl(n, Declarations.REMOTE_SSH), "ssh", "git", "", keyStore.keyFile(way)?.absolutePath.orEmpty())
                DoorKeys.Way.NONE -> return@runCatching DoorReply.no("no keys")
            }
            DoorReply.ok("clone started")
        }.getOrElse { DoorReply.no("Cloud Drive could not start the clone") }.encode()
    }

    private val keyStore by lazy { DoorKeys.Store(applicationContext) }
    private val jobScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val coordinator by lazy { GitSyncCoordinator(applicationContext, jobScope) }

    /** Starts Drive's own git job [op] for the registered clone [path] unless [refusal] says no; the outcome is read through status. */
    private fun jobOf(path: String?, op: String, refusal: String, message: String): String {
        if (refusal.isNotEmpty()) return DoorReply.no(refusal).encode()
        return runCatching {
            val clone = coordinator.repos.value.firstOrNull { it.path.trimEnd('/') == path.orEmpty().trimEnd('/') }
                ?: return DoorReply.no("not on Cloud Drive's Git page yet: add the repository there first").encode()
            coordinator.runOp(clone, op, message)
            DoorReply.ok().encode()
        }.getOrElse { DoorReply.no("Cloud Drive could not start the job").encode() }
    }

    private fun registered(): Set<String> =
        runCatching { RepoRegistry(File(filesDir, com.diegonmarcos.clouddrive.GitSyncWorker.REGISTRY_FILE)).load().map { it.path.trimEnd('/') }.toSet() }.getOrDefault(emptySet())

    private fun handOff(path: String?): String = runCatching { RepoChanges.handOffRefusal(rows(), registered(), path) }.getOrElse { "Cloud Drive could not check the repository" }

    override fun onBind(intent: Intent?): IBinder = binder
}
