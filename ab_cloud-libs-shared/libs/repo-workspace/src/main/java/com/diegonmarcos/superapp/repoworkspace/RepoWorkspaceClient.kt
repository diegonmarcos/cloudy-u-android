package com.diegonmarcos.superapp.repoworkspace

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.os.SystemClock
import android.util.Log
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Binds [IRepoWorkspace] of the first app in [RepoWorkspace.SERVICE_PACKAGES] that publishes it.
 * The bind lifecycle is TextToolsClient's: resolved by intent on every bind, rebound after a died
 * binding (an update), rate-limited retries while unbound. Every call BLOCKS on the calling thread
 * (up to [CALL_WAIT_MS] for the first connect): never call on a main thread.
 * Every method answers a value and never throws: not installed / not bound = empty.
 */
class RepoWorkspaceClient(context: Context) {
    private val app = context.applicationContext

    @Volatile private var ws: IRepoWorkspace? = null
    @Volatile private var lastBindAttempt = 0L
    @Volatile private var connected = CountDownLatch(1)

    private val conn = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            ws = IRepoWorkspace.Stub.asInterface(binder)
            connected.countDown()
            Log.i(TAG, "connected to $name")
        }

        override fun onServiceDisconnected(name: ComponentName) {
            ws = null
            connected = CountDownLatch(1)
            bind()
        }

        override fun onBindingDied(name: ComponentName) {
            ws = null
            connected = CountDownLatch(1)
            runCatching { app.unbindService(this) }
            bind()
        }

        override fun onNullBinding(name: ComponentName) {
            Log.w(TAG, "$name returned a null binder")
        }
    }

    init { bind() }

    private fun resolveServingPackage(): String? {
        val publishing = runCatching {
            app.packageManager.queryIntentServices(Intent(RepoWorkspace.ACTION), 0).mapNotNull { it.serviceInfo?.packageName }.toSet()
        }.getOrDefault(emptySet<String>())
        return RepoWorkspace.SERVICE_PACKAGES.firstOrNull { it in publishing }
    }

    @Synchronized
    private fun bind() {
        lastBindAttempt = SystemClock.elapsedRealtime()
        val target = resolveServingPackage() ?: run {
            Log.w(TAG, "no installed app publishes ${RepoWorkspace.ACTION}")
            return
        }
        val ok = runCatching {
            app.bindService(Intent(RepoWorkspace.ACTION).apply { setPackage(target) }, conn, Context.BIND_AUTO_CREATE)
        }.getOrDefault(false)
        if (!ok) Log.w(TAG, "bindService to $target failed - is it force-stopped?")
    }

    private fun bound(): IRepoWorkspace? {
        ws?.let { return it }
        // Drive not installed: answer at once, never wait out the connect deadline for a peer that cannot come.
        if (resolveServingPackage() == null) return null
        if (SystemClock.elapsedRealtime() - lastBindAttempt > REBIND_MS) bind()
        runCatching { connected.await(CALL_WAIT_MS, TimeUnit.MILLISECONDS) }
        return ws
    }

    /** A serving app is installed (asked of the package manager, not of the binding). */
    fun isServingAppInstalled(): Boolean = resolveServingPackage() != null

    fun isConnected(): Boolean = bound() != null

    /** Every repository on every volume Drive knows; empty when Drive is absent. */
    fun listRepos(): List<RepoWorkspace.RepoInfo> =
        bound()?.let { w -> runCatching { RepoWorkspace.RepoInfo.decodeAll(w.listRepos()) }.getOrNull() }.orEmpty()

    /** Every clone of [name] on any volume; empty when it is nowhere (or Drive is absent). */
    fun findRepo(name: String): List<RepoWorkspace.RepoInfo> =
        bound()?.let { w -> runCatching { RepoWorkspace.RepoInfo.decodeAll(w.findRepo(name)) }.getOrNull() }.orEmpty()

    fun status(path: String): RepoWorkspace.RepoInfo? =
        bound()?.let { w -> runCatching { RepoWorkspace.RepoInfo.decode(w.status(path)) }.getOrNull() }

    /**
     * Open Drive's clone flow (Sync > Git, the clone dialog prefilled with [name]). Returns "" when the
     * request was handed over, else a readable reason. Returns at once; [activity] must be a foreground
     * context (only a foreground app may start an activity).
     */
    fun requestClone(activity: Context, name: String): String {
        if (!RepoWorkspace.validName(name)) return "not a repository name"
        val target = resolveServingPackage() ?: return RepoWorkspace.NOT_INSTALLED
        val refused = bound()?.let { w -> runCatching { w.requestClone(name) }.getOrNull() }
        if (!refused.isNullOrEmpty()) return refused
        return runCatching {
            activity.startActivity(Intent(RepoWorkspace.ACTION_CLONE).setPackage(target)
                .putExtra(RepoWorkspace.EXTRA_NAME, name.trim()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            ""
        }.getOrElse { "Cloud Drive did not open: ${it.message}" }
    }

    // ---- v2 (#1855 P4a). Each asks the server's version() first: a v1 Drive has no such method and the call would fail. ----

    private fun reviewServer(): IRepoWorkspace? = bound()?.takeIf { w -> (runCatching { w.version() }.getOrDefault(1)) >= RepoWorkspace.VERSION_REVIEW }

    /** The changed files of the repository folder [path] (one of [listRepos]' paths); empty when Drive is absent, too old or does not know it. */
    fun changedFiles(path: String): List<RepoWorkspace.ChangedFile> =
        reviewServer()?.let { w -> runCatching { RepoWorkspace.ChangedFile.decodeAll(w.changedFiles(path)) }.getOrNull() }.orEmpty()

    /** The unified diff of [relpath] (staged part, then worktree part), at most [maxBytes]; "" when there is none. */
    fun diff(path: String, relpath: String, maxBytes: Int = RepoWorkspace.DIFF_DEFAULT_BYTES): String {
        if (!RepoWorkspace.validRelPath(relpath)) return ""
        return reviewServer()?.let { w -> runCatching { w.diff(path, relpath, maxBytes.coerceIn(1, RepoWorkspace.DIFF_MAX_BYTES)) }.getOrNull() }.orEmpty()
    }

    /** Open Drive's Commit screen for the repository folder [path]. "" = handed over, else a readable reason. [activity] must be foreground. */
    fun requestCommit(activity: Context, path: String): String = handOff(activity, path, RepoWorkspace.ACTION_COMMIT) { w -> w.requestCommit(path) }

    /** Open Drive's Push screen for the repository folder [path]. "" = handed over, else a readable reason. [activity] must be foreground. */
    fun requestPush(activity: Context, path: String): String = handOff(activity, path, RepoWorkspace.ACTION_PUSH) { w -> w.requestPush(path) }

    private fun handOff(activity: Context, path: String, action: String, validate: (IRepoWorkspace) -> String): String {
        if (path.isBlank()) return "not a repository path"
        val target = resolveServingPackage() ?: return RepoWorkspace.NOT_INSTALLED
        val w = bound() ?: return "Cloud Drive is not answering"
        if (runCatching { w.version() }.getOrDefault(1) < RepoWorkspace.VERSION_REVIEW) return RepoWorkspace.TOO_OLD
        val refused = runCatching { validate(w) }.getOrElse { "Cloud Drive did not answer" }
        if (refused.isNotEmpty()) return refused
        return runCatching {
            activity.startActivity(Intent(action).setPackage(target).putExtra(RepoWorkspace.EXTRA_PATH, path)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            ""
        }.getOrElse { "Cloud Drive did not open: ${it.message}" }
    }

    // ---- v3 (#2091 P2): the door. Each answers a DoorReply (never throws); a Drive older than v3 or absent answers a refusal. ----

    private fun door(call: (IRepoWorkspace) -> String): RepoWorkspace.DoorReply {
        if (resolveServingPackage() == null) return RepoWorkspace.DoorReply.no(RepoWorkspace.NOT_INSTALLED)
        val w = bound() ?: return RepoWorkspace.DoorReply.no("Cloud Drive is not answering")
        if (runCatching { w.version() }.getOrDefault(1) < RepoWorkspace.VERSION_DOOR) return RepoWorkspace.DoorReply.no(RepoWorkspace.TOO_OLD)
        return runCatching { RepoWorkspace.DoorReply.decode(call(w)) }.getOrElse { RepoWorkspace.DoorReply.no("Cloud Drive did not answer") }
    }

    /** The text of [relpath] in the repository folder [path]. */
    fun readFile(path: String, relpath: String, maxBytes: Int = RepoWorkspace.FILE_MAX_BYTES): RepoWorkspace.DoorReply =
        if (!RepoWorkspace.validDoorPath(relpath)) RepoWorkspace.DoorReply.no("not a repository file path")
        else door { w -> w.readFile(path, relpath, maxBytes.coerceIn(1, RepoWorkspace.FILE_MAX_BYTES)) }

    /** Write [content] to [relpath] in [path]; does not commit. */
    fun writeFile(path: String, relpath: String, content: String): RepoWorkspace.DoorReply =
        RepoWorkspace.writeRefusal(relpath, content).let { r -> if (r.isNotEmpty()) RepoWorkspace.DoorReply.no(r) else door { w -> w.writeFile(path, relpath, content) } }

    /** Start Drive's commit job on [path]. */
    fun commit(path: String, message: String): RepoWorkspace.DoorReply =
        RepoWorkspace.commitRefusal(message).let { r -> if (r.isNotEmpty()) RepoWorkspace.DoorReply.no(r) else door { w -> w.commit(path, message.trim()) } }

    /** Start Drive's push job on [path]. */
    fun push(path: String): RepoWorkspace.DoorReply = door { w -> w.push(path) }

    // ---- v4 (#2091 P3): the keys. ----

    private fun keysDoor(call: (IRepoWorkspace) -> String): RepoWorkspace.DoorReply {
        if (resolveServingPackage() == null) return RepoWorkspace.DoorReply.no(RepoWorkspace.NOT_INSTALLED)
        val w = bound() ?: return RepoWorkspace.DoorReply.no("Cloud Drive is not answering")
        if (runCatching { w.version() }.getOrDefault(1) < RepoWorkspace.VERSION_KEYS) return RepoWorkspace.DoorReply.no(RepoWorkspace.TOO_OLD)
        return runCatching { RepoWorkspace.DoorReply.decode(call(w)) }.getOrElse { RepoWorkspace.DoorReply.no("Cloud Drive did not answer") }
    }

    /** Hand the private-repo keys to Cloud Drive. The answer names only the kinds stored. */
    fun handKeys(keys: RepoWorkspace.KeysHandOver): RepoWorkspace.DoorReply =
        keys.json().let { j -> RepoWorkspace.keysRefusal(j).let { r -> if (r.isNotEmpty()) RepoWorkspace.DoorReply.no(r) else keysDoor { w -> w.handKeys(j) } } }

    /** The repositories Drive is to hold, with whether each is on disk and whether keys are held. Empty when Drive is absent or older than v4. */
    fun heldRepos(): List<RepoWorkspace.HeldRepo> =
        bound()?.takeIf { w -> (runCatching { w.version() }.getOrDefault(1)) >= RepoWorkspace.VERSION_KEYS }
            ?.let { w -> RepoWorkspace.HeldRepo.decodeAll(runCatching { w.heldRepos() }.getOrNull()) }.orEmpty()

    /** Ask Drive to clone the held repository [name] with the handed keys (asynchronous; read heldRepos or status for the outcome). */
    fun cloneRepo(name: String): RepoWorkspace.DoorReply =
        if (!RepoWorkspace.validName(name)) RepoWorkspace.DoorReply.no("not a repository name") else keysDoor { w -> w.cloneRepo(name) }

    // ---- v5 (#2153): where a repository came from. ----

    /** The git remote (host, owner, name) of the listed repository folder [path]; null when Drive is absent or older than v5, the path is unknown or the repository has no remote. */
    fun remoteOf(path: String): RepoWorkspace.Remote? =
        bound()?.takeIf { w -> (runCatching { w.version() }.getOrDefault(1)) >= RepoWorkspace.VERSION_REMOTE }
            ?.let { w -> RepoWorkspace.DoorReply.decode(runCatching { w.remoteOf(path) }.getOrNull()).takeIf { it.ok }?.let { RepoWorkspace.Remote.decode(it.text) } }

    companion object {
        private const val TAG = "RepoWorkspaceClient"
        private const val REBIND_MS = 5_000L
        private const val CALL_WAIT_MS = 2_500L
    }
}
