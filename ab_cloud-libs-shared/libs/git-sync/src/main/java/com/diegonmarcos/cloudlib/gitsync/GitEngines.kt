package com.diegonmarcos.cloudlib.gitsync

import android.content.Context
import java.io.File
import com.diegonmarcos.cloudlib.gitcore.CloneMode

/**
 * [GitClient] on a work tree of the device's file system (#2490): what every Android host builds. [readText] is
 * what the JVM suite replaces.
 */
class GitEngine(
    transport: GitTransport,
    val workTree: File,
    readText: (String) -> String? = { p -> File(p).takeIf { it.isFile }?.readText() },
) : GitClient(transport, workTree.absolutePath, FileDisk(readText)) {

    companion object {
        /** Set by a host that routes some directories elsewhere ([GitTransports]): true/false when it knows, null when it cannot say (for example on the main thread). */
        @Volatile var repositoryProbe: ((File) -> Boolean?)? = null

        private const val REPO_TTL_MS = 30_000L
        private val repoCache = java.util.concurrent.ConcurrentHashMap<String, Pair<Boolean, Long>>()

        /** Forget what was learned about [dir] (after a clone or init changed the answer). */
        fun forgetRepository(dir: File) { repoCache.remove(dir.absolutePath) }

        /**
         * Blocking: a directory the host routes (a repo in the shared store, asked of cld.termux) is answered by
         * the host's probe, cached per path for [REPO_TTL_MS]. Call it OFF the main thread, or use
         * [isRepositoryAsync]: from the main thread a routed directory has no answer unless one is cached.
         */
        fun isRepository(dir: File): Boolean {
            if (File(dir, ".git").exists()) return true
            val key = dir.absolutePath
            val now = System.currentTimeMillis()
            repoCache[key]?.let { (v, at) -> if (now - at < REPO_TTL_MS) return v }
            val asked = repositoryProbe?.invoke(dir) ?: return false
            repoCache[key] = asked to now
            return asked
        }

        /** [isRepository] on the IO dispatcher: what UI code calls. */
        suspend fun isRepositoryAsync(dir: File): Boolean = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { isRepository(dir) }

        fun init(transport: GitTransport, dir: File): GitEngine {
            GitEngine(transport, dir).initRepository()
            forgetRepository(dir)
            return GitEngine(transport, dir)
        }

        /**
         * @param depth above 0 clones SHALLOW to that many commits.
         *   #603 the host seeds its store with depth 1: a working tree is what the user wants and
         *   the full history is megabytes it never asked for. 0 keeps the complete clone.
         */
        fun clone(transport: GitTransport, url: String, dir: File, auth: GitAuth = GitAuth.None, depth: Int = 0, bare: Boolean = false, mode: CloneMode? = null): GitEngine {
            GitEngine(transport, dir).cloneRepository(url, auth, depth, bare, mode)
            forgetRepository(dir)
            return GitEngine(transport, dir)
        }
    }
}

/**
 * The Android side of [GitEngine]'s construction (#871 move 11): the engine is found through a Context
 * (#1408 in-process: [InProcessGitTransport] runs libs:git-core in the host), and [GitClient] itself is pure Kotlin so the
 * JVM suite runs it against a fake transport. These keep every call site reading as it always did, with
 * the Context as the new first argument.
 */
/**
 * Where a repository's git calls go. The default is the in-process engine ([InProcessGitTransport], #1408); the host app may route a
 * directory elsewhere (Cloud Drive sends repos in the shared store, which lives in cld.termux's private home
 * and which the engine's uid cannot open, through cld.termux). One seam for every screen and worker.
 */
object GitTransports {
    /** Null = use the in-process engine for this directory. */
    @Volatile var router: ((Context, File) -> GitTransport?)? = null

    fun forDir(context: Context, dir: File): GitTransport = router?.invoke(context, dir) ?: InProcessGitTransport.get(context)
}

fun GitEngine(context: Context, workTree: File): GitEngine = GitEngine(GitTransports.forDir(context, workTree), workTree)

fun GitEngine.Companion.init(context: Context, dir: File): GitEngine = init(GitTransports.forDir(context, dir), dir)

fun GitEngine.Companion.clone(context: Context, url: String, dir: File, auth: GitAuth = GitAuth.None, depth: Int = 0, bare: Boolean = false, mode: CloneMode? = null): GitEngine =
    clone(GitTransports.forDir(context, dir), url, dir, auth, depth, bare, mode)
