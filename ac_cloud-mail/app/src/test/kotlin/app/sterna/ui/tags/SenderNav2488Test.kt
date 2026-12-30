package app.sterna.ui.tags

import app.sterna.core.jmap.model.Mailbox
import com.diegonmarcos.superapp.bottomnav.NavGroup
import com.diegonmarcos.superapp.bottomnav.NavPage
import com.diegonmarcos.superapp.bottomnav.NavSection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #2488 the Sender page's rows are generated from the declared folder tree (sender-tree-2488.txt): four rows in order, every declared
 * sub-category a chip of its own row with its unread/total, nothing listed by hand, and every entry of the hand-made strip it replaces
 * still reachable.
 */
class SenderNav2488Test {
    private val tree: List<SenderFolder> = run {
        val at = arrayOfNulls<String>(4)
        javaClass.getResource("/sender-tree-2488.txt")!!.readText().lines().filter { it.isNotBlank() && !it.startsWith("#") }.mapIndexed { i, line ->
            val (depth, name, unread, total) = line.split("|")
            val d = depth.toInt()
            at[d] = "f$i"
            SenderFolder("f$i", if (d == 0) null else at[d - 1], name, unread.toInt(), total.toInt())
        }
    }
    private val base = NavSection("sender", "Sender", "person", listOf(NavPage("sender", "All", "inbox")))
    private val labels = mapOf("1A" to "Institutions", "1B" to "Cons & Media", "1C" to "Tech & Corp", "1Z" to "People & Unkn")
    private fun generate(folders: List<SenderFolder> = tree) = SenderNav.section(base, folders, labels)

    private val expected = listOf(
        "Institutions" to listOf("sender", "sender-1A1", "sender-1A2", "sender-1A3", "sender-1A4"),
        "Cons & Media" to listOf("sender-1B1", "sender-1B2", "sender-1B3", "sender-1B4"),
        "Tech & Corp" to listOf("sender-1C1", "sender-1C2", "sender-1C3", "sender-1C4"),
        "People & Unkn" to listOf("sender-1Z1", "sender-1Z9"),
    )

    /** What is wrong with [section] against the declared tree; the mutants below must each be caught by it. */
    private fun problems(section: NavSection): List<String> {
        val rows = section.groups.map { it.label to it.pages.map { p -> p.id } }
        return (if (rows == expected) emptyList() else listOf("rows $rows")) +
            (if (section.pages == section.groups.flatMap { it.pages }) emptyList() else listOf("pages differ from the rows"))
    }

    private fun NavSection.withRows(change: (Int, List<NavPage>) -> List<NavPage>): NavSection {
        val g: List<NavGroup> = groups.mapIndexed { i, row -> row.copy(pages = change(i, row.pages)) }
        return copy(groups = g, pages = g.flatMap { it.pages })
    }

    @Test fun `four rows in order, every declared sub-category in its row, All first`() {
        assertEquals(emptyList<String>(), problems(generate()))
    }

    @Test fun `a hand-listed chip, a missing sub-category and a chip in the wrong row are each caught`() {
        val good = generate()
        val hand = good.withRows { i, p -> if (i == 0) p + NavPage("sender-work", "Work", "work") else p }
        val missing = good.withRows { i, p -> if (i == 1) p.dropLast(1) else p }
        val moved = good.groups[0].pages.last()
        val wrongRow = good.withRows { i, p -> if (i == 0) p - moved else if (i == 1) p + moved else p }
        for (mutant in listOf(hand, missing, wrongRow)) assertTrue(problems(mutant).isNotEmpty())
    }

    @Test fun `each chip carries its emoji, name and the unread and total of the folder and everything below it`() {
        val chips = generate().pages.associate { it.id to it.label }
        assertEquals("💰 Finance & Banking 3/76", chips["sender-1A1"])
        assertEquals("🎓 Education & Health", chips["sender-1A4"])
        assertEquals("All ${tree.sumOf { it.unread }}/${tree.sumOf { it.total }}", chips["sender"])
    }

    @Test fun `a newly declared sub-category or row appears without an app change`() {
        val institutions = tree.first { it.name.startsWith("1A___") }.id
        val root = tree.first { it.name.startsWith("10___") }.id
        val more = tree + SenderFolder("n1", institutions, "1A5 🛡️ Insurance") + SenderFolder("n2", root, "1D___ 🚗 Mobility") +
            SenderFolder("n3", "n2", "1D1 🚗 Cars")
        val section = generate(more)
        assertTrue("sender-1A5" in section.groups[0].pages.map { it.id })
        assertEquals(listOf("Institutions", "Cons & Media", "Tech & Corp", "Mobility", "People & Unkn"), section.groups.map { it.label })
        assertEquals(listOf("sender-1D1"), section.groups[3].pages.map { it.id })
    }

    /** Field parity with the hand-made strip before #2488: (its label, the declared code it selected). */
    @Test fun `every entry of the old strip is still a chip`() {
        val old = listOf(
            "Travel" to "1B2", "Gov" to "1A2", "Socials" to "1C2", "Bank/Finance" to "1A1", "Work" to "1C3", "Dev & Tech" to "1C1",
            "Shopping" to "1B1", "Subscriptions" to "1B4", "Utilities" to "1A3", "Personal" to "1Z1", "Education" to "1A4", "House" to "1B3",
            "Own Domains" to "1C4", "Others" to "1Z9",
        )
        val ids = generate().pages.map { it.id }
        assertTrue("sender" in ids)
        for ((label, code) in old) assertTrue("$label is lost", "sender-$code" in ids)
    }

    @Test fun `no non-empty folder can give an empty All, and a pick whose folder is gone falls back to All`() {
        val mailboxes = tree.map { Mailbox(id = it.id, name = it.name, parentId = it.parentId) }
        val spec = TagPages.sender(generate())
        val all = resolveTagIds(TagPageState(spec.rootId).tagPick(spec)!!, mailboxes)
        assertEquals("All is every folder of the family", mailboxes.map { it.id }.toSet(), all.toSet())
        assertEquals(all, resolveTagIds(TagPageState("sender-9Z9").tagPick(spec)!!, mailboxes))
        for (row in spec.rows) for (o in row.options) {
            assertTrue("${o.pageId} selects nothing", resolveTagIds(o.pick as TagPick.Tags, mailboxes).isNotEmpty())
        }
    }

    @Test fun `the flat pre-2214 tree is one row of its own tags, and no tree yet is All alone`() {
        val flat = listOf(SenderFolder("s", null, "a___ 📇 SENDER"), SenderFolder("aa", "s", "aa ✈️ Travel"), SenderFolder("ad", "s", "ad 💰 Finance"))
        assertEquals(listOf(listOf("sender", "sender-aa", "sender-ad")), generate(flat).groups.map { g -> g.pages.map { it.id } })
        assertEquals(listOf("sender"), generate(emptyList()).pages.map { it.id })
    }
}
