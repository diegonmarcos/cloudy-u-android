package com.diegonmarcos.cloudlib.gitsync

import com.diegonmarcos.cloudlib.gitcore.CloneMode
import com.diegonmarcos.cloudlib.gitcore.GitErrorKind
import com.diegonmarcos.cloudlib.gitcore.GitException
import com.diegonmarcos.cloudlib.gitcore.IoFailure
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/**
 * The git manager's engine, as the screens and the host see it: every verb the manager screen offers, on
 * ONE repository at [dir]. Blocking — callers run it on an IO dispatcher.
 *
 * #1408: THIS CLASS RUNS NO GIT ITSELF. JGit lives in libs:git-core, answered in-process, and every verb is one
 * call to it over [GitTransport] (the binder in the app, a fake in the JVM suite). What the callers were
 * written against is unchanged — the same verbs, the same models, the same [GitOpResult] for a transport
 * outcome. A verb whose engine is absent, too old or refused (no All-files access on the shared store) throws
 * an [IoFailure] (IOException on Android) with the sentence that says what to do.
 *
 * #2490 it is pure Kotlin: the files it needs are [GitDisk]'s. On Android it is built as `GitEngine` (a
 * [java.io.File] work tree, or a Context through GitEngines.kt).
 *
 * Credentials are the caller's: [GitAuth] travels in each call, the engine keeps none. An ssh key and its
 * known_hosts are files in the caller's private storage, so their TEXT travels, and a known_hosts the
 * engine extended (a first contact) is written back here.
 *
 * Each verb opens the repository, runs and closes it in the engine; nothing is held between calls, so
 * [close] has nothing to release and exists to keep `use { }` call sites as they were.
 */
open class GitClient(
    private val transport: GitTransport,
    val dir: String,
    private val disk: GitDisk,
) : AutoCloseable {

    override fun close() {}

    /** `git init` in [dir]. */
    fun initRepository() { call("init") }

    /** Clone [url] into [dir]; a declared [mode] wins over [depth] / [bare] (#1491). */
    fun cloneRepository(url: String, auth: GitAuth = GitAuth.None, depth: Int = 0, bare: Boolean = false, mode: CloneMode? = null) {
        call("clone", buildJsonObject {
            put("url", url); put("depth", mode?.depth ?: depth); put("bare", mode?.bare ?: bare)
            if (mode != null) { put("single_branch", mode.singleBranch); put("filter", mode.filter) }
        }, auth)
    }

    // ── status ───────────────────────────────────────────────────────────

    fun status(): GitStatusSnapshot = decode(GitStatusSnapshot.serializer(), call("status"))

    fun stage(paths: Collection<String>) { call("stage", paths("paths", paths)) }
    fun stageAll() { call("stage_all") }
    fun unstage(paths: Collection<String>) { call("unstage", paths("paths", paths)) }
    fun unstageAll() { call("unstage_all") }
    fun discard(path: String) { call("discard", buildJsonObject { put("path", path) }) }

    // ── commit ───────────────────────────────────────────────────────────

    fun commit(message: String, authorName: String, authorEmail: String, amend: Boolean = false): GitCommitInfo {
        require(message.isNotBlank()) { "commit message is empty" }
        return decode(GitCommitInfo.serializer(), call("commit",
            buildJsonObject { put("message", message); put("name", authorName); put("email", authorEmail); put("amend", amend) }))
    }

    // ── push / pull / fetch ──────────────────────────────────────────────

    fun push(remote: String = "origin", auth: GitAuth = GitAuth.None): GitOpResult = op("push", remote, auth)
    fun fetch(remote: String = "origin", auth: GitAuth = GitAuth.None): GitOpResult = op("fetch", remote, auth)
    fun forcePush(remote: String = "origin", auth: GitAuth = GitAuth.None): GitOpResult = op("force_push", remote, auth)
    fun forcePull(remote: String = "origin", auth: GitAuth = GitAuth.None): GitOpResult = op("force_pull", remote, auth)

    fun pull(remote: String = "origin", rebase: Boolean = true, auth: GitAuth = GitAuth.None): GitOpResult =
        op("pull", remote, auth) { put("rebase", rebase) }

    /** GitSync's one-tap sync: stage everything, commit if anything changed, pull, push. */
    fun sync(message: String, authorName: String, authorEmail: String, remote: String = "origin",
             rebase: Boolean = true, auth: GitAuth = GitAuth.None): GitOpResult =
        op("sync", remote, auth) { put("message", message); put("name", authorName); put("email", authorEmail); put("rebase", rebase) }

    // ── branches (read-only) ─────────────────────────────────────────────

    fun branches(): List<GitBranchInfo> = decode(ListSerializer(GitBranchInfo.serializer()), call("branches"))

    // ── log / diff ───────────────────────────────────────────────────────

    fun log(max: Int = 100, path: String? = null): List<GitCommitInfo> =
        decode(ListSerializer(GitCommitInfo.serializer()), call("log", buildJsonObject { put("max", max); if (path != null) put("path", path) }))

    /** Unified diff of the worktree (or the index, when [staged]) — one path or everything. */
    fun diff(path: String? = null, staged: Boolean = false): String =
        call("diff", buildJsonObject { put("staged", staged); if (path != null) put("path", path) })

    /** Unified diff of one commit against its first parent (or the empty tree for a root commit). */
    fun commitDiff(sha: String): String = call("commit_diff", buildJsonObject { put("sha", sha) })

    // ── remotes ──────────────────────────────────────────────────────────

    fun remotes(): List<GitRemoteInfo> = decode(ListSerializer(GitRemoteInfo.serializer()), call("remotes"))
    fun addRemote(name: String, url: String) { call("add_remote", buildJsonObject { put("name", name); put("url", url) }) }
    fun removeRemote(name: String) { call("remove_remote", buildJsonObject { put("name", name) }) }
    fun setRemoteUrl(name: String, url: String, push: Boolean = false) {
        call("set_remote_url", buildJsonObject { put("name", name); put("url", url); put("push", push) })
    }

    // ── conflicts ────────────────────────────────────────────────────────

    /** Take one whole side of a conflicted path and stage it as resolved. */
    fun resolve(path: String, side: ConflictSide) { call("resolve", buildJsonObject { put("path", path); put("side", side.name) }) }

    /** The user edited the markers away by hand: stage the path as resolved. */
    fun markResolved(path: String) { call("mark_resolved", buildJsonObject { put("path", path) }) }

    /** Abort an in-progress merge: back to HEAD, worktree included. */
    fun abortMerge() { call("abort_merge") }

    // #1408 stash and upstream.
    fun stashPush(message: String = "", includeUntracked: Boolean = true): GitOpResult =
        decode(GitOpResult.serializer(), call("stash_push", buildJsonObject { put("message", message); put("untracked", includeUntracked) }))
    fun stashPop(): GitOpResult = decode(GitOpResult.serializer(), call("stash_pop"))
    fun stashList(): List<String> = decode(ListSerializer(String.serializer()), call("stash_list"))
    fun setUpstream(remote: String = "origin", branch: String? = null): GitOpResult =
        decode(GitOpResult.serializer(), call("set_upstream", buildJsonObject { put("remote", remote); if (branch != null) put("branch", branch) }))
    /** "remote/branch", or null when the current branch tracks nothing. */
    fun upstream(): String? = call("upstream").ifEmpty { null }

    // ── the one call ─────────────────────────────────────────────────────

    private fun op(verb: String, remote: String, auth: GitAuth, extra: JsonObjectBuilder.() -> Unit = {}): GitOpResult =
        decode(GitOpResult.serializer(), call(verb, buildJsonObject { extra(); put("remote", remote) }, auth))

    private fun paths(key: String, paths: Collection<String>) = buildJsonObject { put(key, JsonArray(paths.map { JsonPrimitive(it) })) }

    private fun <T> decode(serializer: KSerializer<T>, text: String): T = GitWire.json.decodeFromString(serializer, text)

    private fun answer(text: String): JsonObject = GitWire.json.parseToJsonElement(text).jsonObject
    private fun JsonObject.text(key: String): String = (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()
    private fun JsonObject.flag(key: String): Boolean = (this[key] as? JsonPrimitive)?.booleanOrNull == true

    /** One verb through the engine; its result text (the model as JSON, or a diff), reassembled from chunks. */
    private fun call(verb: String, args: JsonObject = JsonObject(emptyMap()), auth: GitAuth = GitAuth.None): String =
        transport.session().use { s ->
            val a = answer(s.git(GitWire.request(dir, verb, args, GitWire.authToJson(auth, disk::readText)).toString()))
            if (!a.flag("ok")) {
                val why = a.text("error").ifBlank { "git refused $verb" }
                val kind = GitErrorKind.of(a.text("kind")).takeIf { it != GitErrorKind.UNKNOWN } ?: GitErrorKind.classify(why)
                throw GitException(kind, why)
            }
            keepKnownHosts(auth, a)
            val out = StringBuilder(a.text("result"))
            var more = a.flag("more")
            val id = a.text("id")
            while (more) {
                val c = answer(s.chunk(buildJsonObject { put("id", id); put("offset", out.length) }.toString()))
                if (!c.flag("ok")) throw IoFailure(c.text("error").ifBlank { "git lost the rest of $verb" })
                out.append(c.text("result")); more = c.flag("more")
            }
            out.toString()
        }

    /** A first contact with an ssh host extended the known_hosts the engine was given: keep it where it came from. */
    private fun keepKnownHosts(auth: GitAuth, answer: JsonObject) {
        if (auth !is GitAuth.Ssh || "known_hosts" !in answer) return
        disk.writeText(auth.knownHostsPath, answer.text("known_hosts"))
    }
}
