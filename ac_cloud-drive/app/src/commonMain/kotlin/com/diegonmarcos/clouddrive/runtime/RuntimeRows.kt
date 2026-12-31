package com.diegonmarcos.clouddrive.runtime

import com.diegonmarcos.clouddrive.Declarations
import com.diegonmarcos.clouddrive.sync.GitHubRepos

/**
 * The text of the list rows: a title and its detail lines. Pure, so RuntimeListsTest holds each one to every field its declaration carries.
 */
data class RowText(val title: String, val lines: List<String>)

object RuntimeRows {

    private fun line(vararg parts: String): String = parts.filter { it.isNotBlank() }.joinToString(" · ")

    fun remote(r: Declarations.RemoteDecl): RowText = RowText(
        r.name,
        listOf(
            line(r.type, r.endpoint, r.host),
            r.purpose,
            line(r.status, r.reason),
            line(r.auth, r.notes, if (r.declaredToPhone) "rclone settings declared" else ""),
        ).filter { it.isNotBlank() },
    )

    fun repo(r: Declarations.RepoSotEntry): RowText = RowText(
        r.name,
        listOf(
            line(r.github, if (r.private) "private" else "public", if (r.pending) "pending" else "", if (r.lfs) "LFS" else "", if (r.hub) "hub" else "", if (r.archived) "archived" else ""),
            if (r.renamedFrom.isEmpty()) "" else "was " + r.renamedFrom.joinToString(", "),
        ).filter { it.isNotBlank() },
    )

    /** One public repository of the Git ▸ Cloud list, every field the listing carries. */
    fun hosted(r: GitHubRepos.Repo): RowText = RowText(
        r.name,
        listOf(
            r.description,
            line(r.owner, r.defaultBranch, r.language, "${r.sizeKb} KB", "${r.stars} stars", if (r.fork) "fork" else "", if (r.private) "private" else "public"),
            line("pushed ${r.pushedAt}", "updated ${r.updatedAt}"),
            r.webUrl,
            line(r.cloneUrl, r.sshUrl),
        ).filter { it.isNotBlank() },
    )
}
