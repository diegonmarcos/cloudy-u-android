package com.diegonmarcos.cloudlib.gitrepos

import kotlinx.serialization.Serializable

/** #579 one line of the sync history log ([SyncHistory] keeps it in a file on the device). */
@Serializable
data class SyncEvent(
    val epochSeconds: Long,
    val repoId: String,
    val repoName: String,
    /** "manual" | "scheduled" */
    val trigger: String,
    val ok: Boolean,
    val summary: String,
    val details: String = "",
) {
    val conflicted: Boolean get() = !ok && summary.contains("conflict", ignoreCase = true)
}
