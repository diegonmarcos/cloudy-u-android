package app.sterna.ui.tags

import app.sterna.core.jmap.model.Mailbox
import app.sterna.ui.inbox.TagReadScope

/**
 * #2183 the three tag pages of the bottom nav (Sender, Proj, Pipes) as DATA, so a test can execute the rule.
 *
 * The pages, their rows and every option are declared in build.json::ui.sections (nav_mode horizontal_two_rows, one `groups[]` entry per
 * row, drawn by the shared NavBarTopSecondRows). This file only says what each declared page id SELECTS: the tags of the #2180 families
 * (`a___ SENDER`, `00___ PROJ`, `I___ ACTIONS`, `II___ INFOS`, `III___ OTHERS`, `IV___ CRM`) by the first word of their folder name
 * ("Ia", "10", "aa", ...), which is the declared code and survives a renamed emoji or title. A tag the server has not shipped yet selects
 * nothing, and the list then shows its empty state: the row is still there.
 */
internal sealed interface TagPick {
    /**
     * The mailboxes whose first word is one of [codes] (and everything filed below them), plus the mailboxes with one of [roles].
     * [codes] names a family title ("a___") or a tag ("Ia"); a family title selects every tag of the family.
     */
    data class Tags(val codes: List<String>, val roles: List<String> = emptyList()) : TagPick

    /** A page's All | Unread | Read row: it narrows the list, it selects no tag. */
    data class Read(val scope: TagReadScope) : TagPick
}

/** One option of a row: the declared page id and what choosing it does. */
internal data class TagOption(val pageId: String, val pick: TagPick)

/** One row of a page: the declared group id, its options in order, and the option that means "no narrowing" in it (null = none). */
internal data class TagRow(val groupId: String, val options: List<TagOption>, val allId: String?) {
    val isReadRow: Boolean get() = options.any { it.pick is TagPick.Read }
}

/** A page of the bar: the declared section id (also its NavHost route) and its rows. The first option of the first row is the page's root. */
internal data class TagPageSpec(val section: String, val rows: List<TagRow>) {
    val rootId: String get() = rows.first().options.first().pageId

    fun option(pageId: String): TagOption? = rows.firstNotNullOfOrNull { r -> r.options.firstOrNull { it.pageId == pageId } }
    fun rowOf(pageId: String): TagRow? = rows.firstOrNull { r -> r.options.any { it.pageId == pageId } }
}

internal object TagPages {
    private fun tags(vararg codes: String, roles: List<String> = emptyList()) = TagPick.Tags(codes.toList(), roles)

    val SENDER = TagPageSpec(
        "sender",
        listOf(
            TagRow(
                "sender-category",
                listOf(
                    TagOption("sender", tags("a___")),
                    TagOption("sender-travel", tags("aa")),
                    TagOption("sender-gov", tags("ab")),
                    TagOption("sender-socials", tags("ac")),
                    TagOption("sender-finance", tags("ad")),
                    TagOption("sender-work", tags("ae")),
                    TagOption("sender-dev", tags("af")),
                    TagOption("sender-shopping", tags("ag")),
                    TagOption("sender-subscriptions", tags("ah")),
                    TagOption("sender-utilities", tags("ai")),
                    TagOption("sender-personal", tags("aj")),
                    TagOption("sender-education", tags("ak")),
                    TagOption("sender-house", tags("al")),
                    TagOption("sender-others", tags("zz")),
                ),
                allId = "sender",
            ),
            TagRow(
                "sender-state",
                listOf(
                    TagOption("sender-state-all", TagPick.Read(TagReadScope.ALL)),
                    TagOption("sender-state-unread", TagPick.Read(TagReadScope.UNREAD)),
                    TagOption("sender-state-read", TagPick.Read(TagReadScope.READ)),
                ),
                allId = "sender-state-all",
            ),
        ),
    )

    val PROJ = TagPageSpec(
        "proj",
        listOf(
            TagRow(
                "proj-project",
                listOf(
                    TagOption("proj", tags("00___")),
                    TagOption("proj-me", tags("10")),
                    TagOption("proj-work", tags("20")),
                    TagOption("proj-c3", tags("30")),
                    TagOption("proj-others", tags("90")),
                ),
                allId = "proj",
            ),
            TagRow(
                "proj-info",
                listOf(
                    TagOption("proj-info-all", tags("IIa", "IIb", "IIc", "IIIa")),
                    TagOption("proj-newsletters", tags("IIc")),
                    TagOption("proj-alerts", tags("IIa")),
                    TagOption("proj-informs", tags("IIb")),
                    TagOption("proj-info-others", tags("IIIa")),
                ),
                allId = "proj-info-all",
            ),
            TagRow(
                "proj-bulk",
                listOf(
                    TagOption("proj-bulk-all", tags("IIIb", roles = listOf("junk"))),
                    TagOption("proj-ads", tags("IIIb")),
                    TagOption("proj-spam", tags(roles = listOf("junk"))),
                ),
                allId = "proj-bulk-all",
            ),
        ),
    )

    val PIPES = TagPageSpec(
        "pipes",
        listOf(
            TagRow(
                "pipes-actions",
                listOf(
                    TagOption("pipes", tags("Ia")),
                    TagOption("pipes-waiting", tags("Ib")),
                    TagOption("pipes-done", tags("Ic")),
                ),
                allId = null,
            ),
            TagRow(
                "pipes-crm",
                listOf(
                    TagOption("pipes-lead", tags("IVa")),
                    TagOption("pipes-proposed", tags("IVb")),
                    TagOption("pipes-neg", tags("IVc")),
                    TagOption("pipes-closed", tags("IVd")),
                ),
                allId = null,
            ),
        ),
    )

    /** The pages in the order the bar draws them. */
    val ALL: List<TagPageSpec> = listOf(SENDER, PROJ, PIPES)

    fun of(section: String): TagPageSpec? = ALL.firstOrNull { it.section == section }
}

/** The word a folder name starts with: "Ia ❓ Questions" is "Ia", "10    👤 Me" is "10", "a___ 📇 SENDER" is "a___". */
internal fun tagCode(name: String): String = name.trimStart().takeWhile { !it.isWhitespace() }

/**
 * The mailbox ids [pick] selects among [mailboxes]: every mailbox whose [tagCode] is one of the pick's codes or whose role is one of its
 * roles, and everything filed below those. A family title therefore selects the whole family. No match = an empty list (the tag is not
 * on the server yet), never an error.
 */
internal fun resolveTagIds(pick: TagPick.Tags, mailboxes: List<Mailbox>): List<String> {
    val byParent = mailboxes.groupBy { it.parentId }
    val roots = mailboxes.filter { m ->
        tagCode(m.name) in pick.codes || (m.role?.trim()?.lowercase()?.let { it in pick.roles } == true)
    }
    val out = LinkedHashSet<String>()
    fun add(m: Mailbox) {
        if (out.add(m.id)) byParent[m.id].orEmpty().forEach(::add)
    }
    roots.forEach(::add)
    return out.toList()
}

/**
 * What a page shows after the reader picked [pageId]: the active tag pick ([TagPageState.active], the last tag option tapped, the page's
 * root at first) and the read scope. The rows are ONE selection group for tags, so only one tag option is on at a time; a row without
 * the active option shows its own "All" as on; the read row is independent of them.
 */
internal data class TagPageState(val active: String, val read: TagReadScope = TagReadScope.ALL) {
    /** Every page id drawn as selected, for the shared strip's [selectedIds]. */
    fun selectedIds(spec: TagPageSpec): Set<String> = buildSet {
        add(active)
        for (row in spec.rows) {
            if (row.isReadRow) {
                row.options.firstOrNull { (it.pick as? TagPick.Read)?.scope == read }?.let { add(it.pageId) }
            } else if (row.options.none { it.pageId == active }) {
                row.allId?.let { add(it) }
            }
        }
    }

    /** The state after [pageId] is tapped. Tapping an "All" of a tag row means that row's whole family: the root pick of that option. */
    fun picked(spec: TagPageSpec, pageId: String): TagPageState {
        val option = spec.option(pageId) ?: return this
        return when (val pick = option.pick) {
            is TagPick.Read -> copy(read = pick.scope)
            is TagPick.Tags -> copy(active = pageId)
        }
    }

    fun tagPick(spec: TagPageSpec): TagPick.Tags? = spec.option(active)?.pick as? TagPick.Tags
}
