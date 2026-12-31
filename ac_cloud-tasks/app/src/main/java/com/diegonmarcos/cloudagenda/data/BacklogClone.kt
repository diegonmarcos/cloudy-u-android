package com.diegonmarcos.cloudagenda.data

import android.content.Context
import com.diegonmarcos.superapp.repoworkspace.RepoWorkspaceClient
import java.io.File

// The APK's half of the backlog (commonMain BacklogData.kt): the clone on this phone.

/** Reads a clone of cloud-me-pvt-tasks: every ticket JSON and the 4___ASSETS___ tree. Never throws; an unreadable clone says why. */
fun Backlog.readClone(root: File): BacklogSnapshot {
    val tasks = File(root, TASKS_DIR)
    if (!tasks.isDirectory) return BacklogSnapshot(origin = root.path, reason = "The clone has no $TASKS_DIR (or the app may not read it).")
    val tickets = tasks.listFiles().orEmpty().filter { it.isDirectory }.flatMap { d -> d.listFiles { f -> f.name.endsWith(".json") }.orEmpty().toList() }
        .mapNotNull { f -> runCatching { parse(f.readText()) }.getOrNull() }.sortedByDescending { it.num }
    val assetsRoot = File(root, ASSETS_DIR)
    val assets = if (!assetsRoot.isDirectory) emptyList() else assetsRoot.walkTopDown().filter { it.isFile }.take(5000).map {
        assetEntry(it.relativeTo(assetsRoot).invariantSeparatorsPath, it.length(), it.lastModified())
    }.toList()
    return BacklogSnapshot(tickets, assets, root.path)
}

/**
 * The real source: the clone of cloud-me-pvt-tasks that Cloud Drive keeps (found through libs:repo-workspace, the fleet's one contract for where
 * a repository is; the backlog is private, so it is never baked into this APK). The debug build falls back to its FAKE fixture so the pages draw
 * on an emulator without Drive; a release build says exactly what is missing.
 */
class DriveBacklogSource(private val context: Context) : BacklogSource {
    override fun load(): BacklogSnapshot {
        val client = RepoWorkspaceClient(context)
        val reason: String
        if (!client.isServingAppInstalled()) reason = "Cloud Drive is not installed: it keeps the clone of $REPO."
        else {
            val path = client.findRepo(Backlog.REPO).firstOrNull()?.path
            if (path == null) reason = "Cloud Drive has no clone of $REPO (Sync > Git > Clone)."
            else {
                val snap = Backlog.readClone(File(path))
                if (snap.tickets.isNotEmpty() || snap.assets.isNotEmpty()) return snap
                reason = snap.reason ?: "The clone holds no tickets."
            }
        }
        return runCatching { Backlog.parseFixture(context.assets.open(Backlog.FIXTURE).bufferedReader().use { it.readText() }).copy(reason = "$reason Showing the debug fixture.") }
            .getOrElse { BacklogSnapshot(reason = reason) }
    }

    private companion object { const val REPO = Backlog.REPO }
}
