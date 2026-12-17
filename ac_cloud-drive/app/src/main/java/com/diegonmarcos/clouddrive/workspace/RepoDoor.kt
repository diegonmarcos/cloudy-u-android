package com.diegonmarcos.clouddrive.workspace

import com.diegonmarcos.superapp.repoworkspace.RepoWorkspace
import com.diegonmarcos.superapp.repoworkspace.RepoWorkspace.DoorReply
import java.io.File

/**
 * #2091 P2 THE IPC DOOR of the one holder of the repos (libs:repo-workspace v3: readFile, writeFile, commit, push; status is v1).
 * Cloud Me and Cloud Account read and write repo files through Drive, never through a clone of their own. The platform's check is the
 * manifest's (CONSTELLATION_DATA signature permission); the rules here are pure and JVM-tested: a path is confined to a listed
 * repository's folder, `.git` is never touched, a file is text and bounded, commit and push act on registered clones only.
 * [commit] and [push] are handed Drive's own jobs by the service ([RepoWorkspaceService]); this object never runs git.
 */
object RepoDoor {
    /** The file [rel] of the repository folder [root], or null when it would leave the folder (a symlink or a `..` that survives canonicalisation). */
    fun confine(root: File, rel: String?): File? {
        if (!RepoWorkspace.validDoorPath(rel)) return null
        val base = runCatching { root.canonicalFile }.getOrNull() ?: return null
        val f = runCatching { File(base, rel!!).canonicalFile }.getOrNull() ?: return null
        return if (f.path.startsWith(base.path + File.separator)) f else null
    }

    fun read(rows: List<RepoWorkspace.RepoInfo>, path: String?, rel: String?, maxBytes: Int): DoorReply {
        val p = path.orEmpty().trimEnd('/')
        RepoChanges.reviewRefusal(rows, p).let { if (it.isNotEmpty()) return DoorReply.no(it) }
        val r = rel.orEmpty().trim()
        if (r.isEmpty() || r == "." || r.endsWith("/")) return list(File(p), r.removePrefix("./").trimEnd('/').takeIf { it.isNotEmpty() && it != "." })
        val f = confine(File(p), rel) ?: return DoorReply.no("not a repository file path")
        if (!f.isFile) return DoorReply.no("no such file")
        val cap = maxBytes.coerceIn(1, RepoWorkspace.FILE_MAX_BYTES)
        if (f.length() > cap) return DoorReply.no("file larger than the ${cap} bytes asked for")
        val text = runCatching { f.readText(Charsets.UTF_8) }.getOrElse { return DoorReply.no("unreadable") }
        return if (text.contains('\u0000')) DoorReply.no("not a text file") else DoorReply.ok(text)
    }

    /**
     * #2172 a folder of a listed repository as text, one entry per line: `d<TAB>name` for a folder, `f<TAB>name<TAB>bytes` for a file, folders first then by name; `.git` never
     * listed, at most [LIST_MAX] entries. [sub] null = the repository's top level. Cloud Me derives the sub-pages of its repo viewers from the top level of the fetched tree.
     */
    fun list(root: File, sub: String?): DoorReply {
        val dir = if (sub == null) runCatching { root.canonicalFile }.getOrNull() else confine(root, sub)
        if (dir == null || !dir.isDirectory) return DoorReply.no("no such folder")
        val kids = dir.listFiles()?.filter { it.name != ".git" }?.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() })) ?: return DoorReply.no("unreadable")
        return DoorReply.ok(kids.take(LIST_MAX).joinToString("\n") { if (it.isDirectory) "d\t" + it.name else "f\t" + it.name + "\t" + it.length() })
    }

    const val LIST_MAX = 2000

    fun write(rows: List<RepoWorkspace.RepoInfo>, path: String?, rel: String?, content: String?): DoorReply {
        val p = path.orEmpty().trimEnd('/')
        RepoChanges.reviewRefusal(rows, p).let { if (it.isNotEmpty()) return DoorReply.no(it) }
        RepoWorkspace.writeRefusal(rel, content).let { if (it.isNotEmpty()) return DoorReply.no(it) }
        val f = confine(File(p), rel) ?: return DoorReply.no("not a repository file path")
        return runCatching { f.parentFile?.mkdirs(); f.writeText(content!!, Charsets.UTF_8); DoorReply.ok() }.getOrElse { DoorReply.no("could not write") }
    }

    /** #2153 v5 remoteOf: the git remote of the listed repository [path], read from its own `.git/config` (a name triple, never the URL or its user info). */
    fun remote(rows: List<RepoWorkspace.RepoInfo>, path: String?): DoorReply {
        val p = path.orEmpty().trimEnd('/')
        RepoChanges.reviewRefusal(rows, p).let { if (it.isNotEmpty()) return DoorReply.no(it) }
        val cfg = File(p, ".git/config")
        if (!cfg.isFile) return DoorReply.no("no git config")
        val text = runCatching { cfg.readText(Charsets.UTF_8) }.getOrElse { return DoorReply.no("unreadable") }
        return parseRemote(text)?.let { DoorReply.ok(it.encode()) } ?: DoorReply.no("no remote")
    }

    /**
     * Pure: the `origin` remote (else the first remote) a `.git/config` text names, as host / owner / name; null when it names none or the URL has no owner.
     * Handles https (user info and port dropped), ssh:// and scp-style `git@host:owner/repo.git`.
     */
    fun parseRemote(config: String): RepoWorkspace.Remote? {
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
        return RepoWorkspace.Remote(host, parts[parts.size - 2], parts.last())
    }

    /** "" = the commit job may start on [path] (listed, registered, message ok); else the reason. */
    fun commitRefusal(rows: List<RepoWorkspace.RepoInfo>, registered: Set<String>, path: String?, message: String?): String =
        RepoChanges.handOffRefusal(rows, registered, path).ifEmpty { RepoWorkspace.commitRefusal(message) }
}
