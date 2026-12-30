package app.sterna.ui.tags

import com.diegonmarcos.superapp.bottomnav.NavGroup
import com.diegonmarcos.superapp.bottomnav.NavPage
import com.diegonmarcos.superapp.bottomnav.NavSection

/**
 * #2488 the Sender page's rows, GENERATED from the mailbox tree the server creates from its one declaration
 * (user-comm_tools-stalwart mail-rules-general.json `folder_children` under `10___ SENDER`). No category is listed here: a folder
 * declared under `1A___`..`1Z___` is a chip the next time the folder list is read.
 *
 *  - a child of the root whose code ends in `___` is one ROW, its own children are that row's chips, both in code order;
 *  - a child that is a tag itself (the flat pre-#2214 tree, or a tag declared straight under the root) goes in a trailing row;
 *  - All is the first chip of the first row.
 */

/** A mailbox as the nav reads it. */
data class SenderFolder(val id: String, val parentId: String?, val name: String, val unread: Int = 0, val total: Int = 0)

object SenderNav {
    const val ALL: String = "sender"
    /** The declared code of the sender root folder, the pre-#2214 one behind it (rollback). */
    val ROOTS: List<String> = listOf("10___", "a___")

    fun pageId(code: String): String = "$ALL-$code"

    /** The code a chip selects: the root codes for All. */
    fun codesOf(pageId: String): List<String> = if (pageId == ALL) ROOTS else listOf(pageId.removePrefix("$ALL-"))

    private fun code(name: String): String = name.trimStart().takeWhile { !it.isWhitespace() }
    private fun title(name: String): String = name.trimStart().dropWhile { !it.isWhitespace() }.trim().ifEmpty { name.trim() }

    /**
     * [base] (the declared Sender section: label, icon, background, mode) with its pages and row groups generated from [folders].
     * [rowLabels] are the declared short names of the rows by code without `___`; a row not named there shows its folder's title.
     */
    fun section(base: NavSection, folders: List<SenderFolder>, rowLabels: Map<String, String>): NavSection {
        val byParent = folders.groupBy { it.parentId }
        fun sorted(parent: String) = byParent[parent].orEmpty().sortedBy { code(it.name) }
        fun counts(label: String, roots: List<SenderFolder>): String {
            val seen = HashSet<String>()
            var unread = 0
            var total = 0
            fun add(f: SenderFolder) {
                if (!seen.add(f.id)) return
                unread += f.unread
                total += f.total
                byParent[f.id].orEmpty().forEach(::add)
            }
            roots.forEach(::add)
            return if (total == 0 && unread == 0) label else "$label $unread/$total"
        }
        fun chip(f: SenderFolder) = NavPage(pageId(code(f.name)), counts(title(f.name), listOf(f)), "folder", emojiOnly = true)

        val roots = folders.filter { code(it.name) in ROOTS }
        val children = roots.flatMap { sorted(it.id) }
        val (headers, loose) = children.partition { code(it.name).endsWith("___") }
        val rows = headers.map { h ->
            val key = code(h.name).removeSuffix("___")
            val label = rowLabels[key] ?: title(h.name).dropWhile { !it.isLetter() }
            NavGroup("$ALL-row-$key", label, sorted(h.id).map(::chip))
        } + listOfNotNull(loose.takeIf { it.isNotEmpty() }?.let { NavGroup("$ALL-row-other", base.label, it.map(::chip)) })
        val declaredAll = base.pages.firstOrNull { it.id == ALL } ?: NavPage(ALL, "All", "inbox")
        val all = declaredAll.copy(label = counts(declaredAll.label, roots))
        val first = rows.firstOrNull() ?: NavGroup("$ALL-row-all", base.label, emptyList())
        val groups = listOf(first.copy(pages = listOf(all) + first.pages)) + rows.drop(1)
        return base.copy(pages = groups.flatMap { it.pages }, groups = groups)
    }
}
