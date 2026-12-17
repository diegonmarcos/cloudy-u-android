package com.diegonmarcos.superapp.repoworkspace

/**
 * Where Drive's git workspace lives, and what a caller may assume about it (#1855 P1).
 *
 * [SERVICE_PACKAGES] is a constellation ADDRESS, like TextTools.SERVICE_PACKAGES: not read from a
 * build.json (a lib shared by reference reads the CONSUMING app's file).
 */
object RepoWorkspace {
    val SERVICE_PACKAGES = listOf("com.diegonmarcos.clouddrive")

    /** The intent action [IRepoWorkspace] is published under. */
    const val ACTION = "com.diegonmarcos.superapp.repoworkspace.IRepoWorkspace"

    /** The activity intent Drive handles: Sync > Git with the clone dialog prefilled with [EXTRA_NAME]. */
    const val ACTION_CLONE = "com.diegonmarcos.superapp.repoworkspace.CLONE"
    const val EXTRA_NAME = "name"

    /** Signature-level: the platform refuses any caller not signed with the Cloud key. */
    const val PERMISSION = "com.diegonmarcos.cloud.permission.CONSTELLATION_DATA"

    /** v2 (#1855 P4a): the activity intents Drive handles to open its own Commit screen / Push screen for the repository folder [EXTRA_PATH]. */
    const val ACTION_COMMIT = "com.diegonmarcos.superapp.repoworkspace.COMMIT"
    const val ACTION_PUSH = "com.diegonmarcos.superapp.repoworkspace.PUSH"
    const val EXTRA_PATH = "path"

    /** The first contract version that has changedFiles / diff / requestCommit / requestPush. */
    const val VERSION_REVIEW = 2
    const val VERSION = 5

    /** #2091 P2 the first contract version that has the door verbs readFile / writeFile / commit / push. */
    const val VERSION_DOOR = 3

    /** #2091 P3 the first contract version that has handKeys / heldRepos / cloneRepo. */
    const val VERSION_KEYS = 4

    /** #2153 the first contract version that has remoteOf. */
    const val VERSION_REMOTE = 5

    /** The most a keys hand-over may hold (an SSH private key, a token and a deploy key fit well below this). */
    const val KEYS_MAX_BYTES = 16 * 1024

    /** The most a file crossing the door may hold, either way (text only). Declared in ac_cloud-drive/build.json::ui.repo_door.file_max_bytes; test-drive-repo-door-2091.sh pins the two together. */
    const val FILE_MAX_BYTES = 1024 * 1024
    const val COMMIT_MESSAGE_MAX = 500

    /** The diff size a caller asks for by default, and the most any server returns whatever is asked. */
    const val DIFF_DEFAULT_BYTES = 64 * 1024
    const val DIFF_MAX_BYTES = 256 * 1024
    const val DIFF_TRUNCATED = "... diff truncated"

    const val TOO_OLD = "Cloud Drive is too old for this: update Cloud Drive"

    const val NOT_INSTALLED = "Repositories are held by the Cloud Drive app: install Cloud Drive (Sync, Git)"

    /** The volume kinds, the ids of Drive's GitStorage.Kind. */
    const val VOLUME_STORE = "store"
    const val VOLUME_EMULATED = "emulated"
    const val VOLUME_EXTERNAL = "external"
    val VOLUMES = listOf(VOLUME_STORE, VOLUME_EMULATED, VOLUME_EXTERNAL)

    /** #2153 where a repository came from: the forge host, the owner and the repository name of its git remote. Names only, never a credential. */
    data class Remote(val host: String, val owner: String, val name: String) {
        fun encode(): String = listOf(host, owner, name).joinToString("\t") { it.replace('\t', ' ').replace('\n', ' ') }
        companion object {
            fun decode(text: String?): Remote? = text.orEmpty().split('\t').takeIf { it.size == 3 && it[1].isNotBlank() }?.let { Remote(it[0], it[1], it[2]) }
        }
    }

    /**
     * Pure: the `origin` remote (else the first remote) a `.git/config` text names, as host / owner / name; null when it names none or the URL has no owner.
     * Handles https (user info and port dropped), ssh:// and scp-style `git@host:owner/repo.git`.
     */
    fun parseRemote(config: String): Remote? {
        var remote = ""
        val urls = LinkedHashMap<String, String>()
        for (raw in config.lineSequence()) {
            val l = raw.trim()
            if (l.startsWith("[")) { remote = Regex("""\[remote\s+"([^"]+)"\]""").matchEntire(l)?.groupValues?.get(1).orEmpty(); continue }
            if (remote.isNotEmpty() && l.startsWith("url") && '=' in l) urls.putIfAbsent(remote, l.substringAfter('=').trim())
        }
        val url = (urls["origin"] ?: urls.values.firstOrNull()).orEmpty()
        if (url.isBlank()) return null
        val hostAndPath = if ("://" in url) url.substringAfter("://") else url.substringAfter('@', url).replaceFirst(':', '/')
        val host = hostAndPath.substringBefore('/').substringAfter('@').substringBefore(':')
        val parts = hostAndPath.substringAfter('/', "").removeSuffix("/").removeSuffix(".git").split('/').filter { it.isNotBlank() }
        if (parts.size < 2 || host.isBlank()) return null
        return Remote(host, parts[parts.size - 2], parts.last())
    }

    /** A plain repository name: no path separator, not "." / "..", no control character, bounded. */
    fun validName(name: String?): Boolean {
        val n = name?.trim().orEmpty()
        return n.isNotEmpty() && n.length <= 100 && n != "." && n != ".." &&
            n.none { it == '/' || it == '\\' || it.code < 0x20 }
    }

    /** One repository on one volume, the wire row of [IRepoWorkspace]. */
    data class RepoInfo(
        val name: String,
        val path: String,
        val volume: String,
        val branch: String = "",
        val lastSyncMs: Long = 0,
        val state: String = "",
        val summary: String = "",
    ) {
        fun encode(): String = listOf(name, path, volume, branch, lastSyncMs.toString(), state, summary)
            .joinToString("\t") { it.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ') }

        companion object {
            /** Reads a row without trusting its shape (it crossed a process); null when it has no name or path. */
            fun decode(row: String?): RepoInfo? {
                val f = row?.split('\t') ?: return null
                val name = f.getOrNull(0).orEmpty()
                val path = f.getOrNull(1).orEmpty()
                if (name.isEmpty() || path.isEmpty()) return null
                return RepoInfo(name, path, f.getOrNull(2).orEmpty(), f.getOrNull(3).orEmpty(),
                    f.getOrNull(4)?.toLongOrNull() ?: 0L, f.getOrNull(5).orEmpty(), f.getOrNull(6).orEmpty())
            }

            fun decodeAll(rows: Array<String>?): List<RepoInfo> = rows?.mapNotNull { decode(it) }.orEmpty()
        }
    }

    /** The status letters of [ChangedFile.status]. */
    const val ST_ADDED = "A"
    const val ST_MODIFIED = "M"
    const val ST_DELETED = "D"
    const val ST_RENAMED = "R"
    const val ST_UNTRACKED = "?"

    /** One changed file of one repository, the wire row of [IRepoWorkspace.changedFiles] (v2). */
    data class ChangedFile(
        val relpath: String,
        val status: String,
        val staged: Boolean,
        val added: Int = 0,
        val removed: Int = 0,
    ) {
        fun encode(): String = listOf(relpath, status, if (staged) "1" else "0", added.toString(), removed.toString())
            .joinToString("\t") { it.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ') }

        companion object {
            /** Reads a row without trusting its shape; null when it has no path or an unknown status letter. */
            fun decode(row: String?): ChangedFile? {
                val f = row?.split('\t') ?: return null
                val rel = f.getOrNull(0).orEmpty()
                val st = f.getOrNull(1).orEmpty()
                if (rel.isEmpty() || st !in listOf(ST_ADDED, ST_MODIFIED, ST_DELETED, ST_RENAMED, ST_UNTRACKED)) return null
                return ChangedFile(rel, st, f.getOrNull(2) == "1", f.getOrNull(3)?.toIntOrNull() ?: 0, f.getOrNull(4)?.toIntOrNull() ?: 0)
            }

            fun decodeAll(rows: Array<String>?): List<ChangedFile> = rows?.mapNotNull { decode(it) }.orEmpty()
        }
    }

    /** A repository-relative path a caller may name: not empty, not absolute, no ".." segment, no NUL / control character, bounded. */
    fun validRelPath(rel: String?): Boolean {
        val r = rel.orEmpty()
        return r.isNotEmpty() && r.length <= 1024 && !r.startsWith("/") && !r.contains('\\') &&
            r.none { it.code < 0x20 } && r.split('/').none { it == ".." || it.isEmpty() }
    }

    /** #2091 P2 a path the door may touch: a valid relative path that is not inside `.git` (the repository's own state is never written or read as a file). */
    fun validDoorPath(rel: String?): Boolean = validRelPath(rel) && rel!!.split('/').none { it.equals(".git", ignoreCase = true) }

    /** "" = [content] may be written through the door, else the reason. */
    fun writeRefusal(rel: String?, content: String?): String = when {
        !validDoorPath(rel) -> "not a repository file path"
        content == null -> "no content"
        content.toByteArray(Charsets.UTF_8).size > FILE_MAX_BYTES -> "file too large"
        content.contains('\u0000') -> "not a text file"
        else -> ""
    }

    /** "" = [message] may be a commit message, else the reason. */
    fun commitRefusal(message: String?): String {
        val m = message?.trim().orEmpty()
        return if (m.isEmpty()) "empty commit message" else if (m.length > COMMIT_MESSAGE_MAX) "commit message too long" else ""
    }

    /** One door answer as it crosses the binder: `ok<TAB>text` or `no<TAB>reason`. Never null, never an exception. */
    data class DoorReply(val ok: Boolean, val text: String) {
        fun encode(): String = (if (ok) "ok" else "no") + "\t" + text
        companion object {
            fun ok(text: String = "") = DoorReply(true, text)
            fun no(reason: String) = DoorReply(false, reason)
            /** Reads an answer without trusting its shape (it crossed a process); anything unreadable is a refusal. */
            fun decode(row: String?): DoorReply {
                val r = row.orEmpty()
                val tab = r.indexOf('\t')
                if (tab < 0) return no("unreadable answer")
                return when (r.substring(0, tab)) {
                    "ok" -> ok(r.substring(tab + 1))
                    "no" -> no(r.substring(tab + 1))
                    else -> no("unreadable answer")
                }
            }
        }
    }

    // ---- v4 (#2091 P3): the keys Cloud Me hands to Cloud Drive ----

    /** The kinds of key a hand-over may carry. `token` = a forge token (https), `deploy` = a per-repo deploy key (ssh), `ssh` = the owner's ssh key. */
    const val KEY_TOKEN = "token"
    const val KEY_DEPLOY = "deploy"
    const val KEY_SSH = "ssh"
    val KEY_KINDS = listOf(KEY_TOKEN, KEY_DEPLOY, KEY_SSH)

    /**
     * What Cloud Me hands over: `{"v":1,"token":"...","user":"...","deploy":"-----BEGIN...","ssh":"-----BEGIN..."}`, every kind optional but at least
     * one present. [user] is the https user name for the token (blank = the forge's default). The values are secrets: never print, log or
     * put one in a sentence; [kinds] is what may be said.
     */
    data class KeysHandOver(val token: String, val user: String, val deploy: String, val ssh: String) {
        val kinds: List<String> get() = listOfNotNull(KEY_TOKEN.takeIf { token.isNotBlank() }, KEY_DEPLOY.takeIf { deploy.isNotBlank() }, KEY_SSH.takeIf { ssh.isNotBlank() })
        fun json(): String = org.json.JSONObject().put("v", 1).put("token", token).put("user", user).put("deploy", deploy).put("ssh", ssh).toString()
        companion object {
            fun parse(json: String?): KeysHandOver? = runCatching {
                val o = org.json.JSONObject(json.orEmpty())
                KeysHandOver(o.optString("token"), o.optString("user"), o.optString("deploy"), o.optString("ssh")).takeIf { it.kinds.isNotEmpty() }
            }.getOrNull()
        }
    }

    /** "" = [json] may be handed over, else the reason (no value in it). */
    fun keysRefusal(json: String?): String = when {
        json.isNullOrBlank() -> "no keys"
        json.toByteArray(Charsets.UTF_8).size > KEYS_MAX_BYTES -> "keys larger than ${KEYS_MAX_BYTES} bytes"
        KeysHandOver.parse(json) == null -> "no usable key in the hand-over"
        KeysHandOver.parse(json)!!.let { k -> listOf(k.deploy, k.ssh).any { it.isNotBlank() && !it.contains("PRIVATE KEY") } } -> "an ssh key must be a private key in PEM or OpenSSH form"
        else -> ""
    }

    /** One row of [heldRepos]. */
    data class HeldRepo(val name: String, val cloned: Boolean, val keys: Boolean) {
        fun encode(): String = listOf(name, if (cloned) "1" else "0", if (keys) "1" else "0").joinToString("\t")
        companion object {
            fun decode(row: String?): HeldRepo? = row.orEmpty().split('\t').takeIf { it.size == 3 && validName(it[0]) }?.let { HeldRepo(it[0], it[1] == "1", it[2] == "1") }
            fun decodeAll(rows: Array<String>?): List<HeldRepo> = rows?.mapNotNull { decode(it) }.orEmpty()
        }
    }
}
