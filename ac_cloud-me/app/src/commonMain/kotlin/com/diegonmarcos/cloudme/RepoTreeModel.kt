package com.diegonmarcos.cloudme

import kotlinx.serialization.json.JsonObject

/**
 * #1298 Lnktree > Proj: the account's repository registry as a tree, areas -> projects -> [subcategories ->]
 * families -> repos. Nothing here is typed by hand: the outline is libs:repos' repos.outline.json (derived from
 * git-repos-master repos-github.json by libs/repos/sync.sh --refresh-outline), shipped as the asset of the same name,
 * and which chip is which area is build.json::ui.repo_tree. Pure model; RepoTreeScreen draws it.
 */
data class RepoLeaf(
    val code: String,
    /** The GitHub repository name. */
    val name: String,
    val url: String,
    val private: Boolean,
    val description: String,
)

/** One node of the outline. A container has [children]; a repo leaf has [repo] and no children. */
data class RepoNode(
    val code: String,
    val kind: String,
    val label: String,
    val icon: String = "",
    val description: String = "",
    val children: List<RepoNode> = emptyList(),
    val repo: RepoLeaf? = null,
    /** The registry's area flag `show_in` (consumer surfaces that list this area); empty off an area. */
    val showIn: Set<String> = emptySet(),
) {
    val isContainer: Boolean get() = children.isNotEmpty()

    /** Every container code below and including this node, depth-first. */
    fun containerCodes(): List<String> =
        if (!isContainer) emptyList() else listOf(code) + children.flatMap { it.containerCodes() }

    /** Every repo leaf below this node. */
    fun leaves(): List<RepoLeaf> = repo?.let { listOf(it) } ?: children.flatMap { it.leaves() }
}

object RepoOutline {
    const val SCHEMA = "cloud-repos-outline/v1"

    /** The areas of an outline text; a wrong schema or malformed text is an empty list, never a crash. */
    fun parse(text: String): List<RepoNode> = runCatching {
        val o = parseJson(text) as JsonObject
        if (o.str("_schema") != SCHEMA) return emptyList()
        o.objs("areas").map(::node)
    }.getOrDefault(emptyList())

    private fun node(o: JsonObject): RepoNode {
        val kids = o.objs("children").map(::node)
        val repos = o.objs("repos").map { r ->
            val leaf = RepoLeaf(r.str("code"), r.str("name"), r.str("url"), r.str("private") == "true", r.str("description"))
            RepoNode(leaf.code, "repo", leaf.name, description = leaf.description, repo = leaf)
        }
        return RepoNode(
            o.str("code"), o.str("kind"), o.str("label").ifBlank { o.str("name") },
            o.str("icon"), o.str("description"), kids + repos,
            showIn = o.list("show_in").map { it.text }.toSet(),
        )
    }
}

/** build.json::ui.repo_tree, plus the fleet apps (constellation repo_url -> package) app/build.gradle adds. */
data class RepoTreeConfig(
    val group: String,
    val outlineAsset: String,
    /** Area page id -> registry area code, in declared (registry) order. */
    val areas: List<Pair<String, String>>,
    val fleetApps: Map<String, String>,
) {
    fun areaCodeFor(pageId: String): String? = areas.firstOrNull { it.first == pageId }?.second

    /** The areas the full tree shows: the outline's own, as the registry flags them (`show_in` has [SURFACE]); no label is overridden here. */
    fun shown(outline: List<RepoNode>): List<RepoNode> = outline.filter { SURFACE in it.showIn }

    /** One area's tree (its projects), or empty when the outline lacks it. */
    fun area(outline: List<RepoNode>, code: String): RepoNode? = shown(outline).firstOrNull { it.code == code }

    /** What tapping a leaf does: the fleet app built from that repo, else its GitHub page. */
    fun target(leaf: RepoLeaf): RepoTarget =
        fleetApps[leaf.url.trimEnd('/')]?.let { RepoTarget.App(it, leaf.url) } ?: RepoTarget.Url(leaf.url)

    companion object {
        /** The registry `show_in` value of the areas Lnktree > Proj lists. */
        const val SURFACE = "lnktree"

        fun parse(o: JsonObject): RepoTreeConfig = RepoTreeConfig(
            group = o.str("group"),
            outlineAsset = o.str("outline_asset").ifEmpty { "repos.outline.json" },
            areas = o.objs("areas").map { it.str("page") to it.str("code") },
            fleetApps = o.objs("fleet_apps").associate { it.str("url").trimEnd('/') to it.str("package") },
        )
    }
}

sealed class RepoTarget {
    data class App(val pkg: String, val fallbackUrl: String) : RepoTarget()
    data class Url(val url: String) : RepoTarget()
}

/** A visible row of the tree: the node and how deep it sits under the shown roots. */
data class RepoRow(val node: RepoNode, val depth: Int, val open: Boolean)

/**
 * The expand/collapse state of the tree: the set of OPEN container codes. Codes are the registry's (1, 1.2, 1.2.1 ...),
 * unique across the outline, so one set serves every area page and the full tree alike, and it survives a restart
 * through [RepoTreeStore].
 */
class RepoTreeModel(initial: Set<String> = emptySet()) {
    var expanded: Set<String> = initial
        private set

    fun isOpen(code: String): Boolean = code in expanded
    fun toggle(code: String) { expanded = if (code in expanded) expanded - code else expanded + code }
    fun expandAll(roots: List<RepoNode>) { expanded = expanded + roots.flatMap { it.containerCodes() } }
    fun collapseAll(roots: List<RepoNode>) { expanded = expanded - roots.flatMap { it.containerCodes() }.toSet() }

    /** The rows on screen: every root, and the children of each open container, depth-first. */
    fun rows(roots: List<RepoNode>): List<RepoRow> = buildList {
        fun walk(n: RepoNode, depth: Int) {
            val open = n.isContainer && isOpen(n.code)
            add(RepoRow(n, depth, open))
            if (open) n.children.forEach { walk(it, depth + 1) }
        }
        roots.forEach { walk(it, 0) }
    }
}

