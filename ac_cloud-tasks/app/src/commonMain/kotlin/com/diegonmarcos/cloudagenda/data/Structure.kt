package com.diegonmarcos.cloudagenda.data

import kotlinx.serialization.json.JsonObject

/** #2475 where the private vault rows stand; [note] is what a tab shows while it has none. */
enum class VaultState(val note: String) {
    LOADING("Loading your vault folders from cloud-me-api."),
    READY(""),
    EMPTY("cloud-me-api holds no vault folders yet. Nothing is shown until it does."),
    ERROR("The vault folders could not be read from cloud-me-api. Check Cloud Account and the network, then retry."),
}

/** A node of one tab's tree: a folder, an area, a project, a family. Only the items under a node are mock. */
data class Node(val label: String, val children: List<Node> = emptyList())

/**
 * #1461 THE structure of the Tasks tabs, read from Cloud Me's own declaration and never retyped here. Cloud Me > Tasks is
 * Inboxes | Backlogs (| RoadMaps) | Library | Projects; this reads the same three sources it does:
 *  - vault-rows.json (the notes vault's numbered folders: each row's chips and their sub-folders), #2475 private: VaultSync fetches it,
 *  - build.json::ui.sections[tasks] (the declared pages that lead a row: Due leads Backlogs, Tree leads RoadMaps; the group labels),
 *    baked into an asset by app/build.gradle from ac_cloud-me/build.json,
 *  - data/repos/repos.outline.json (the fleet registry: areas shown in lnktree > projects > families).
 * Pure parsing; no clock, no views.
 */
class Structure(private val trees: Map<String, List<Node>>, val vault: VaultState = VaultState.READY) {
    /** The top-level nodes of [kind] (inboxes, backlogs, library, projects), in declared order. */
    fun tree(kind: String): List<Node> = trees[kind].orEmpty()

    /** Every node of [kind] as its path from the root, parents before children. */
    fun paths(kind: String): List<List<String>> {
        val out = ArrayList<List<String>>()
        fun walk(n: Node, up: List<String>) { val p = up + n.label; out += listOf(p); n.children.forEach { walk(it, p) } }
        tree(kind).forEach { walk(it, emptyList()) }
        return out
    }

    companion object {
        const val OUTLINE = "repos.outline.json"
        const val DECL = "cloud-me-tasks.json"
        val EMPTY = Structure(emptyMap())

        private fun chip(o: JsonObject): Node = Node(o.optString("label"), o.optArray("children").objects().map { chip(it) })

        private fun row(vaultRows: String, id: String): List<Node> =
            dataObject(vaultRows).optArray("rows").objects().firstOrNull { it.optString("id") == id }
                ?.optArray("chips").objects().map { chip(it) }

        private fun label(o: JsonObject) = o.optString("label").ifBlank { o.optString("name") }

        private fun families(n: JsonObject): List<Node> =
            n.optArray("children").objects().filter { it.optString("kind") == "family" }.map { Node(label(it), families(it)) }

        /** The registry areas Cloud Me shows in lnktree > Proj (show_in lists lnktree), each with its projects and their families. */
        fun projects(outline: String): List<Node> =
            dataObject(outline).optArray("areas").objects()
                .filter { a -> "lnktree" in a.optArray("show_in").strings() }
                .map { a -> Node(label(a), a.optArray("children").objects().filter { it.optString("kind") == "project" }.map { Node(label(it), families(it)) }) }

        /** The declared pages that lead [groupId] in the tasks section of a build.json (or its baked subset), by label. */
        private fun lead(decl: String, groupId: String): Pair<String, List<Node>> {
            val ui = dataObject(decl).optObject("ui") ?: return groupId to emptyList()
            val sectionId = ui.optObject("vault_rows")?.optString("section").orEmpty().ifBlank { "tasks" }
            val s = ui.optArray("sections").objects().firstOrNull { it.optString("id") == sectionId } ?: return groupId to emptyList()
            val g = s.optArray("groups").objects().firstOrNull { it.optString("id") == groupId } ?: return groupId to emptyList()
            val pages = s.optArray("pages").objects()
            val ids = g.optArray("pages").strings()
            return g.optString("label", groupId) to ids.mapNotNull { id -> pages.firstOrNull { it.optString("id") == id }?.let { Node(it.optString("label")) } }
        }

        fun parse(vaultRows: String, outline: String, decl: String, vault: VaultState = VaultState.READY): Structure {
            val (_, backlogLead) = lead(decl, "backlogs")
            val (roadmapsLabel, roadmapLead) = lead(decl, "roadmaps")
            return Structure(mapOf(
                "inboxes" to row(vaultRows, "inboxes"),
                // Backlogs: the declared lead page (Due) and the backlog folders, then the RoadMaps group with its own lead page (Tree) and folders.
                "backlogs" to backlogLead + row(vaultRows, "backlogs") + Node(roadmapsLabel, roadmapLead + row(vaultRows, "roadmaps")),
                "library" to row(vaultRows, "library"),
                "projects" to projects(outline),
            ), vault)
        }

    }
}
