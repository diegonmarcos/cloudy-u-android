package com.diegonmarcos.clouddrive.sync

import com.diegonmarcos.cloudlib.gitui.*

import com.diegonmarcos.clouddrive.Declarations
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull

/**
 * #2521 THE ONE PAGE, as data and pure rules: the DECLARATION (build.json ui.sync.git.page), which account a repository belongs to,
 * the merge of the sources, the Status counts and the View Mode grouping. No Android; GitBlocks2521Test runs it on the JVM.
 */
object GitBlocks {
    const val ALL = "all"
    const val NONE = "none"
    /** The public page's id: the declared ui.sections[git].pages "cloud" page (no sign-in). */
    const val PUBLIC_PAGE = "cloud"

    data class Item(val id: String, val label: String)
    data class Account(val id: String, val label: String, val way: String, val provider: String, val icon: String)
    data class Box(val id: String, val mark: String, val title: String, val color: String, val open: Boolean)
    data class Source(val id: String, val label: String, val what: String)
    data class Status(val id: String, val label: String, val filter: String, val option: String, val color: String)
    data class Family(val id: String, val label: String, val all: String, val other: String)
    data class AddWay(val id: String, val label: String, val provider: String)

    data class Decl(
        val title: String, val allSources: String, val allAccounts: String, val addLabel: String, val accounts: List<Account>, val add: List<AddWay>, val boxes: List<Box>,
        val sources: List<Source>, val status: List<Status>, val needsYou: Status?, val reasons: List<Status>, val family: Family?,
        val groupBy: List<Item>, val densities: List<Item>, val runOn: List<Item>,
        val labels: Map<String, String>,
    ) {
        fun label(key: String): String = labels[key] ?: key
    }

    private fun JsonObject.s(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull.orEmpty()
    private fun objs(e: JsonElement?) = (e as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()
    private fun status(o: JsonObject) = Status(o.s("id"), o.s("label"), o.s("filter"), o.s("option"), o.s("color"))

    fun parse(o: JsonObject): Decl = Decl(
        o.s("title"), o.s("all_sources"), o.s("all_accounts"), o.s("add_label"),
        objs(o["accounts"]).map { Account(it.s("id"), it.s("label"), it.s("way"), it.s("provider"), it.s("icon")) },
        objs(o["add"]).map { AddWay(it.s("id"), it.s("label"), it.s("provider")) },
        objs(o["boxes"]).map { Box(it.s("id"), it.s("mark"), it.s("title"), it.s("color"), (it["open"] as? JsonPrimitive)?.booleanOrNull ?: false) },
        objs(o["sources"]).map { Source(it.s("id"), it.s("label"), it.s("what")) },
        objs(o["status"]).map(::status),
        (o["needs_you"] as? JsonObject)?.let(::status),
        objs((o["needs_you"] as? JsonObject)?.get("reasons")).map(::status),
        (o["family"] as? JsonObject)?.let { Family(it.s("id"), it.s("label"), it.s("all"), it.s("other")) },
        objs(o["group_by"]).map { Item(it.s("id"), it.s("label")) },
        objs(o["densities"]).map { Item(it.s("id"), it.s("label")) },
        objs(o["run_on"]).map { Item(it.s("id"), it.s("label")) },
        (o["labels"] as? JsonObject)?.let { l -> l.keys.associateWith { l.s(it) } }.orEmpty(),
    )

    /** The Family filter, built from the declared name families: all, one per family, Other. */
    fun familyFilter(f: Family?, families: List<String>): Declarations.GitFilterDecl? = f?.let {
        Declarations.GitFilterDecl(
            f.id, f.label,
            listOf(Declarations.GitFilterOptionDecl(RepoFilters.ALL, f.all)) + families.map { Declarations.GitFilterOptionDecl(it, it, prefix = it) } +
                Declarations.GitFilterOptionDecl("other", f.other, notPrefixes = families),
        )
    }

    fun familyOf(name: String, families: List<String>, other: String): String = families.firstOrNull { name.startsWith(it) } ?: other

    /** The account a clone no listing named belongs to: by its remote's provider, else the first of [accounts] (never hidden). */
    fun accountOfUrl(url: String, hosts: Map<String, String>, accounts: List<String>): String {
        val id = RepoProvider.idOf(url, hosts)
        return accounts.firstOrNull { it == id } ?: accounts.firstOrNull().orEmpty()
    }

    /** "Everything below reads only that account": All accounts keeps every row. */
    fun <T> ofAccount(rows: List<T>, account: String, accountOf: (T) -> String): List<T> = if (account == ALL) rows else rows.filter { accountOf(it) == account }

    /** The merged list: every listed row, then the public rows no listing named, then the disk's rows neither named. */
    fun <T> merge(listed: List<T>, public: List<T>, disk: List<T>, name: (T) -> String): List<T> {
        val named = listed.map(name).toSet()
        val pub = public.filter { name(it) !in named }
        val all = named + pub.map(name)
        return listed + pub + disk.filter { name(it) !in all }
    }

    /** One Status row's count: the rows its declared option matches (archived rows only count in a row of the archived filter). */
    fun count(row: Status, filters: List<Declarations.GitFilterDecl>, facts: List<RepoFilters.Facts>): Int {
        val option = filters.firstOrNull { it.id == row.filter }?.option(row.option) ?: return 0
        val base = if (option.archived != null) facts else facts.filter { !it.archived }
        return base.count { RepoFilters.matches(option, it) }
    }

    /** The View Mode group a row falls in; "" = no grouping. */
    fun group(by: String, f: RepoFilters.Facts, owner: String, families: List<String>, other: String): String = when (by) {
        "visibility" -> when (f.isPrivate) { true -> "Private"; false -> "Public"; null -> "Unknown visibility" }
        "family" -> familyOf(f.name, families, other)
        "clone" -> if (f.cloned) "Cloned" else "Not cloned"
        "status" -> f.status?.name?.lowercase()?.replace('_', ' ') ?: "unknown"
        "hub" -> if (f.hub == true) "Hub" else "Not a hub"
        "lfs" -> when (f.lfs) { true -> "LFS"; false -> "Normal"; null -> "Unknown" }
        "owner" -> owner
        else -> ""
    }

    /** The signed-in state of one account as the bar prints it. */
    data class Login(val account: String, val label: String, val user: String, val signedIn: Boolean, val method: String, val scopes: String = "", val checked: String = "", val error: String = "", val needsLogin: Boolean = true)

    fun loginLine(l: Login): String = if (!l.needsLogin) "${l.label}: no sign-in needed" else listOf(
        l.label + (if (l.user.isBlank()) "" else " @" + l.user), if (l.signedIn) "Signed in" else "Signed out",
        if (l.signedIn) l.method else l.error, if (l.scopes.isBlank()) "" else "scopes " + l.scopes, if (l.checked.isBlank()) "" else "checked " + l.checked,
    ).filter { it.isNotBlank() }.joinToString(" · ")

    /** gh's own `auth status` JSON names the token's scopes; "" when it does not. */
    fun ghScopes(output: String): String = Regex("\"scopes\"\\s*:\\s*\"([^\"]*)\"").find(output)?.groupValues?.get(1).orEmpty()

    /**
     * #2521 EVERY FIELD THE PAGE OFFERS, off the declarations the boxes are drawn from: a box that is not declared draws nothing,
     * so its fields are gone here too (FieldParity2521Test).
     */
    fun fields(d: Decl, filters: List<Declarations.GitFilterDecl>, sheet: GitSheet, families: List<String>, volumes: List<String>): Set<String> {
        val out = LinkedHashSet<String>()
        val boxes = d.boxes.map { it.id }.toSet()
        if ("source" in boxes) { d.sources.forEach { out += "source:" + it.id }; volumes.forEach { out += "volume:$it" }; out += listOf("storage_selector", "clone_into", "merged") }
        if ("status" in boxes) (d.status + listOfNotNull(d.needsYou) + d.reasons).forEach { out += "status:" + it.id }
        if ("filters" in boxes) {
            out += listOf("search", "filters_sheet", "clear", "quick_rail")
            (filters + listOfNotNull(familyFilter(d.family, families))).forEach { f -> f.options.forEach { out += "filter:${f.id}/${it.id}" } }
        }
        if ("view" in boxes) { d.groupBy.forEach { out += "group:" + it.id }; d.densities.forEach { out += "density:" + it.id }; out += listOf("sort", "columns", "expand_all", "collapse_all") }
        if ("commands" in boxes) {
            (sheet.scopes.map { it.id } + d.runOn.map { it.id }).forEach { out += "scope:$it" }
            sheet.bulkTabs.forEach { t -> out += "tab:" + t.id; t.groups.forEach { g -> out += "group_of:${t.id}/${g.id}" } }
            sheet.controls(true).forEach { out += "control:" + it.id }
        }
        return out
    }
}
