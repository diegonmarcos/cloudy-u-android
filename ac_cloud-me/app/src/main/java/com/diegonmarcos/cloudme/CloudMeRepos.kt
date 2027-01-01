package com.diegonmarcos.cloudme

import android.content.Context
import org.json.JSONObject

/**
 * #2172 the Cloud Me repos, declared ONCE in build.json::ui.cloud_me_repos (app/build.gradle writes it to the `cloud-me-repos.json` asset). Every private section of Cloud Me is the VIEWER of one
 * of these repos, Profile > Repos > Cloud Me is the filter that lists them, and Lnktree stays ONLINE (public). The repo NAMES are read only from here, so renaming a repo
 * (`cloud-me-pvt-vault` to `cloud-me_vault`) is the one-line change of `repo` in build.json; `target` is the name the owner chose, `prefixes` what the Cloud Me filter matches.
 */
object CloudMeRepos {
    /** One bar section that views a repo, and the top-level folder of the repo it maps onto (blank = the section is online or has no folder yet). */
    data class SectionMap(val section: String, val folder: String)

    /** One of the five repos: [role] is lnktree | buro | vault | data | configs, [repo] the name in use today, [target] the name the owner wants, [online] = fetched online, not read from the phone, [packsRole]/[packsFile] = the role whose repo holds this repo's Buro packs.json and its path there (blank = this repo, the default path). */
    data class Role(val role: String, val label: String, val repo: String, val target: String, val isPrivate: Boolean, val online: Boolean, val sections: List<SectionMap>, val packsRole: String = "", val packsFile: String = "")

    data class Decl(val prefixes: List<String>, val roles: List<Role>)

    fun parse(json: String): Decl {
        val o = JSONObject(json)
        val pre = o.optJSONArray("prefixes")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()
        val rs = o.optJSONArray("roles")?.let { a ->
            (0 until a.length()).map { i ->
                val r = a.getJSONObject(i)
                val secs = r.optJSONArray("sections")?.let { s -> (0 until s.length()).map { j -> s.getJSONObject(j).let { SectionMap(it.optString("section"), it.optString("folder")) } } }.orEmpty()
                Role(r.optString("role"), r.optString("label"), r.optString("repo"), r.optString("target"), r.optString("visibility") != "public", r.optBoolean("online", false), secs, r.optJSONObject("packs")?.optString("role").orEmpty(), r.optJSONObject("packs")?.optString("file").orEmpty())
            }
        }.orEmpty()
        return Decl(pre, rs)
    }

    @Volatile private var cached: Decl? = null

    /** The declaration read so far (null until [load] or [install] ran): the pure rules that have no Context (BuroPacks.repoOf) read it. */
    val installed: Decl? get() = cached

    /** Hands the declaration to the process (the app reads the asset through [load]; a JVM test installs build.json's). */
    fun install(d: Decl) { cached = d }

    /** The declaration of the running app (the asset), read once. */
    fun load(ctx: Context): Decl = cached ?: runCatching { parse(ctx.assets.open("cloud-me-repos.json").bufferedReader().use { it.readText() }) }.getOrDefault(Decl(emptyList(), emptyList())).also { cached = it }

    /** The Cloud Me filter: a repo whose name starts with a declared prefix, or is a role's repo or target name. */
    fun matches(d: Decl, name: String): Boolean = d.prefixes.any { name.startsWith(it) } || d.roles.any { it.repo == name || it.target == name }

    fun roleOf(d: Decl, name: String): Role? = d.roles.firstOrNull { it.repo == name || it.target == name }

    fun role(d: Decl, role: String): Role? = d.roles.firstOrNull { it.role == role }

    /** The role whose viewer a bar section belongs to (`id` is Vault's, `text` Data's...), or null. */
    fun roleOfSection(d: Decl, section: String): Role? = d.roles.firstOrNull { r -> r.sections.any { it.section == section } }
}

/** #2172 the rules of Profile > Repos: the groups of a list, in the order they are shown, which are open, and the two sub-pages (All, Cloud Me). No cap: every row of a group is a row. */
object ReposView {
    /** Private first (the owner reads these), then Public, then Local only. */
    val ORDER = listOf(ProfileScan.Visibility.PRIVATE, ProfileScan.Visibility.PUBLIC, ProfileScan.Visibility.LOCAL)

    /** Private and Local only are open on arrival, Public is folded. */
    fun openByDefault(v: ProfileScan.Visibility): Boolean = v != ProfileScan.Visibility.PUBLIC

    data class Group(val visibility: ProfileScan.Visibility, val rows: List<ProfileScan.RepoEntry>, val open: Boolean)

    /** The non-empty groups of [rows], [ORDER]ed, each holding ALL its rows (a group never takes rows from another, nothing is cut). */
    fun groups(rows: List<ProfileScan.RepoEntry>): List<Group> =
        ORDER.mapNotNull { v -> rows.filter { it.visibility == v }.takeIf { it.isNotEmpty() }?.let { Group(v, it, openByDefault(v)) } }

    /** The sub-pages of Repos: `all` (every repo) and `cloudme` (only the Cloud Me repos). */
    fun subpage(rows: List<ProfileScan.RepoEntry>, page: String, d: CloudMeRepos.Decl): List<ProfileScan.RepoEntry> =
        if (page == "cloudme") rows.filter { CloudMeRepos.matches(d, it.name) } else rows

    /** One line per declared role for the Cloud Me page: the repo in use, whether the scan found it, and where it stands. */
    data class RoleLine(val role: CloudMeRepos.Role, val entry: ProfileScan.RepoEntry?)

    fun roleLines(rows: List<ProfileScan.RepoEntry>, d: CloudMeRepos.Decl): List<RoleLine> = d.roles.map { r -> RoleLine(r, rows.firstOrNull { it.name == r.repo || it.name == r.target }) }
}
