package com.diegonmarcos.clouddrive.workspace

import java.io.File

/**
 * #2435 the PURE half of the `repo` route of Drive's fleet IPC door ([RepoIpc]): which repository and paths it serves, and one file or folder of a clone in the
 * shape of GitHub's `contents` answer (so the asking app parses a clone and the network alike), plus the commit HEAD names. Read-only; no git runs.
 */
object RepoContents {
    /** The repositories and the folders of them this route serves: the ticket system, nothing else. */
    val SERVED = mapOf("cloud-me-pvt-tasks" to listOf("1___BACKLOG___/", "4___ASSETS___/"))
    const val MAX_BYTES = 8 * 1024 * 1024

    /** "" = [rel] of [repo] may be read, else the reason. */
    fun refusal(repo: String, rel: String): String {
        val roots = SERVED[repo] ?: return "not a repository this route serves"
        val parts = rel.split('/')
        return if (roots.none { rel.startsWith(it) } || parts.any { it == ".." || it.equals(".git", ignoreCase = true) }) "not a path this route serves" else ""
    }

    private fun q(s: String) = buildString {
        append('"')
        s.forEach { c -> when { c == '"' || c == '\\' -> { append('\\'); append(c) }; c < ' ' -> append("\\u%04x".format(c.code)); else -> append(c) } }
        append('"')
    }

    /** The answer for [rel] in the clone [root]; null when there is no such file or folder (or it leaves the clone, or is past [MAX_BYTES]). */
    fun answer(root: File, rel: String, webUrl: String): String? {
        val f = RepoDoor.confine(root, rel.trimEnd('/')) ?: return null
        if (f.isDirectory) {
            val kids = f.listFiles()?.filter { it.name != ".git" }?.sortedBy { it.name } ?: return null
            return kids.joinToString(",", """{"type":"dir","entries":[""", "]}") { k ->
                val path = rel.trimEnd('/') + "/" + k.name
                val url = webUrl + "/blob/HEAD/" + path.replace("%", "%25").replace(" ", "%20").replace("#", "%23").replace("?", "%3F")
                """{"type":"${if (k.isDirectory) "dir" else "file"}","name":${q(k.name)},"path":${q(path)},"size":${if (k.isDirectory) 0 else k.length()},"html_url":${q(url)}}"""
            }
        }
        if (!f.isFile || f.length() > MAX_BYTES) return null
        return """{"type":"file","encoding":"base64","content":"${java.util.Base64.getEncoder().encodeToString(f.readBytes())}"}"""
    }

    /** The commit id HEAD of the clone [root] names (loose ref, then packed-refs); "" when unreadable. */
    fun head(root: File): String = runCatching {
        val dot = File(root, ".git")
        val git = if (dot.isFile) File(dot.readText().trim().removePrefix("gitdir:").trim()).let { if (it.isAbsolute) it else File(root, it.path) } else dot
        val head = File(git, "HEAD").readText().trim()
        if (!head.startsWith("ref:")) return@runCatching head
        val ref = head.removePrefix("ref:").trim()
        val loose = File(git, ref)
        if (loose.isFile) loose.readText().trim()
        else File(git, "packed-refs").readLines().firstOrNull { it.endsWith(" $ref") }?.substringBefore(' ').orEmpty()
    }.getOrDefault("")
}
