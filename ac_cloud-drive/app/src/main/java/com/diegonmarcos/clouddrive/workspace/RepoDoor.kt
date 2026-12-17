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
        val f = confine(File(p), rel) ?: return DoorReply.no("not a repository file path")
        if (!f.isFile) return DoorReply.no("no such file")
        val cap = maxBytes.coerceIn(1, RepoWorkspace.FILE_MAX_BYTES)
        if (f.length() > cap) return DoorReply.no("file larger than the ${cap} bytes asked for")
        val text = runCatching { f.readText(Charsets.UTF_8) }.getOrElse { return DoorReply.no("unreadable") }
        return if (text.contains('\u0000')) DoorReply.no("not a text file") else DoorReply.ok(text)
    }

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
        return RepoWorkspace.parseRemote(text)?.let { DoorReply.ok(it.encode()) } ?: DoorReply.no("no remote")
    }

    /** "" = the commit job may start on [path] (listed, registered, message ok); else the reason. */
    fun commitRefusal(rows: List<RepoWorkspace.RepoInfo>, registered: Set<String>, path: String?, message: String?): String =
        RepoChanges.handOffRefusal(rows, registered, path).ifEmpty { RepoWorkspace.commitRefusal(message) }
}
