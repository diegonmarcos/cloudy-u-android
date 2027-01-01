package com.diegonmarcos.clouddrive.sync

import com.diegonmarcos.clouddrive.Declarations
import com.diegonmarcos.clouddrive.manage.VolumeOverview
import com.diegonmarcos.clouddrive.manage.VolumeProbe
import java.io.File

/**
 * #2521 the SOURCE row: every storage volume the declared ui.manage.overview (local and cloud) names, detected by Manage's own
 * [VolumeProbe] and [VolumeOverview.rootsOf], each with the repositories its git folder holds. Nothing here names a volume.
 */
object GitSources {
    data class Volume(
        val id: String, val label: String, val icon: String,
        /** The storage the page's git runs on for this volume; null = none (a fleet app's home, a cloud mount). */
        val kind: GitStorage.Kind?,
        val mounted: Boolean, val state: String, val repos: List<File> = emptyList(), val cloud: Boolean = false,
    )

    /** [storeRoot] is where the terminal home's repositories live (the shared store). */
    fun volumes(local: List<Declarations.ManageSource>, cloud: List<Declarations.ManageSource>, probe: VolumeProbe, storeRoot: File?): List<Volume> {
        fun at(id: String, label: String, s: Declarations.ManageSource, kind: GitStorage.Kind?, root: File?, missing: String): Volume {
            val ok = root != null && root.isDirectory && root.canRead()
            return Volume(id, label, s.icon, kind, ok, if (ok) "mounted" else missing, if (ok) GitStorage.repos(GitStorage.gitFolder(root)) else emptyList())
        }
        return local.flatMap { s ->
            when (s.kind) {
                VolumeOverview.KIND_EXTERNAL -> probe.externalDrives().map { d -> at("${s.id}:${d.id}", d.label, s, GitStorage.Kind.EXTERNAL, File(d.path), "not readable") }
                    .ifEmpty { listOf(Volume(s.id, s.label, s.icon, GitStorage.Kind.EXTERNAL, false, "not plugged")) }
                VolumeOverview.KIND_TERMINAL_HOME -> listOf(at(s.id, s.label, s, GitStorage.Kind.STORE, storeRoot, "not reachable"))
                VolumeOverview.KIND_EMULATED -> listOf(at(s.id, s.label, s, GitStorage.Kind.EMULATED, VolumeOverview.rootsOf(s, probe).firstOrNull(), "not available"))
                else -> listOf(at(s.id, s.label, s, null, VolumeOverview.rootsOf(s, probe).firstOrNull(), "not readable"))
            }
        } + cloud.map { Volume(it.id, it.label, it.icon, null, false, "cloud mount, read-only", cloud = true) }
    }

    /** The source that stands for a storage the selector picked (Cloud-Store = All sources). */
    fun idOf(kind: GitStorage.Kind, volumes: List<Volume>): String = if (kind == GitStorage.Kind.STORE) GitBlocks.ALL else volumes.firstOrNull { it.kind == kind }?.id ?: GitBlocks.ALL
}
