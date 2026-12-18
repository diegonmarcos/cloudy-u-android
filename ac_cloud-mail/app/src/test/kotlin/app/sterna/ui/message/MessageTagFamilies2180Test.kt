package app.sterna.ui.message

import app.sterna.core.jmap.model.Mailbox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #2180 the reading panel's FOUR tag families: their order, the state each opens in, that every tag
 * is in exactly one of them, and that a family's pills sit on the SAME line as its title.
 *
 * The decisions are executed (pure functions). The line is held as source, like
 * [MessageTagRowDensityTest]: there is no device in CI, so what is asserted is the structure that
 * makes the title and the pills siblings of one wrapping row, never a pixel.
 */
class MessageTagFamilies2180Test {

    private fun box(id: String, name: String, parentId: String? = null) = Mailbox(id = id, name = name, parentId = parentId)

    /** The owner's real tree after #2180, as the reader receives it. */
    private val tree = listOf(
        box("proj", "00___ \uD83D\uDCC1 PROJ"), box("me", "10    \uD83D\uDC64 Me", "proj"), box("c3", "30 \u2601\uFE0F C3", "proj"),
        box("ci", "41    \u2699\uFE0F CI & CD", "c3"), box("gh", "\uD83D\uDC19 GH Workflows", "ci"),
        box("act", "I___ \u26A1 ACTIONS"), box("q", "Ia \u2753 Questions", "act"),
        box("inf", "II___ \u2139\uFE0F INFOS"), box("al", "IIa \uD83D\uDEA8 Alerts", "inf"),
        box("oth", "III___ \uD83D\uDCE6 OTHERS"), box("o", "IIIa \uD83D\uDCE6 Others", "oth"),
        box("snd", "a___ \uD83D\uDCC7 SENDER"), box("grp", "aa \u2708\uFE0F Travel", "snd"), box("sky", "Skyscanner", "grp"),
        box("mroot", "A___ \uD83D\uDDC2\uFE0F META"),
        box("meta", "F0 \uD83D\uDC65 SENDER", "mroot"), box("fh", "Fh    \u2708\uFE0F Travel", "meta"),
        box("size", "A0 \uD83D\uDCCF SIZE", "mroot"), box("small", "Ac    \uD83D\uDCCF Small (<1MB)", "size"),
        box("inbox", "Inbox"),
    )

    private fun tagsOf(vararg ids: String) =
        messageTags(ids.toSet(), tree, emptyMap(), currentMailboxId = null, nameOf = { it.name })

    @Test fun `a tag is decided by the section title it hangs under`() {
        val by = tagsOf("me", "gh", "q", "al", "o", "sky", "fh", "small", "inbox").associateBy { it.id }
        assertEquals(TagFamily.PROJ, tagFamilyOf(by.getValue("me")))
        assertEquals("a tag two levels under PROJ is still PROJ", TagFamily.PROJ, tagFamilyOf(by.getValue("gh")))
        assertEquals(TagFamily.ACTIONS, tagFamilyOf(by.getValue("q")))
        assertEquals("INFOS tags are content tags, so they ride in the Action family", TagFamily.ACTIONS, tagFamilyOf(by.getValue("al")))
        assertEquals(TagFamily.ACTIONS, tagFamilyOf(by.getValue("o")))
        assertEquals("a sender tag is named after the sender, so only its path says SENDER", TagFamily.SENDER, tagFamilyOf(by.getValue("sky")))
        assertEquals("the F0 sender VIEWS stay META", TagFamily.META, tagFamilyOf(by.getValue("fh")))
        assertEquals(TagFamily.META, tagFamilyOf(by.getValue("small")))
        assertEquals(TagFamily.META, tagFamilyOf(by.getValue("inbox")))
    }

    @Test fun `the sections come in the order Action, Proj, Sender, Meta`() {
        assertEquals(listOf(TagFamily.ACTIONS, TagFamily.PROJ, TagFamily.SENDER, TagFamily.META), TAG_FAMILY_ORDER)
        val sections = tagFamilySections(tagsOf("small", "sky", "me", "q"))
        assertEquals(TAG_FAMILY_ORDER, sections.map { it.family })
    }

    @Test fun `default state - Action and Proj open, Sender and Meta collapsed`() {
        assertTrue(tagFamilyExpandedByDefault(TagFamily.ACTIONS))
        assertTrue(tagFamilyExpandedByDefault(TagFamily.PROJ))
        assertFalse(tagFamilyExpandedByDefault(TagFamily.SENDER))
        assertFalse(tagFamilyExpandedByDefault(TagFamily.META))
    }

    @Test fun `every tag is in exactly one family, and an empty family is not a section`() {
        val tags = tagsOf("me", "gh", "q", "al", "sky", "fh", "inbox")
        val sections = tagFamilySections(tags)
        assertEquals(tags.map { it.id }.sorted(), sections.flatMap { it.tags }.map { it.id }.sorted())
        assertTrue(tagFamilySections(emptyList()).isEmpty())
        assertEquals(listOf(TagFamily.SENDER), tagFamilySections(tagsOf("sky")).map { it.family })
    }

    @Test fun `every family has an emoji and the four are distinct`() {
        val emoji = TAG_FAMILY_ORDER.map { tagFamilyEmoji(it) }
        assertTrue(emoji.all { it.isNotBlank() })
        assertEquals(4, emoji.toSet().size)
    }

    @Test fun `the older two-section split is untouched - details still print Project and Meta`() {
        val sections = tagSections(tagsOf("me", "inbox"))
        assertEquals(listOf(TagSectionKind.PROJECT, TagSectionKind.META), sections.map { it.kind })
        assertTrue(tagSectionExpandedByDefault(TagSectionKind.PROJECT))
        assertFalse(tagSectionExpandedByDefault(TagSectionKind.META))
    }

    // ---- chips inline with the title ------------------------------------------------------------

    @Test fun `the title is the first child of the existing MessageTagRow flow row, so the chips sit on the title's line`() {
        val section = topLevel("private fun MessageTagSection(")
        assertEquals("the section reuses the existing strip once", 1, Regex("MessageTagRow\\(tags\\)").findAll(section).count())
        assertTrue(section.contains("LocalTagRowLead provides lead"))
        assertTrue(section.contains(".clickable(onClick = onToggle)"))
        val strip = topLevel("private fun MessageTagRow(")
        assertEquals("exactly one FlowRow holds the title AND the pills", 1, Regex("FlowRow\\(").findAll(strip).count())
        val lead = strip.indexOf("LocalTagRowLead.current?.invoke()")
        val pills = strip.indexOf("TagPill(tag)")
        assertTrue("the title is drawn before the pills inside that FlowRow", lead in 0 until pills)
    }

    @Test fun `the section is not a title row over a second pill block`() {
        val sections = topLevel("private fun MessageTagSections(")
        assertFalse("the section must not wrap title and pills in a Column", sections.contains("Column("))
    }

    @Test fun `every pill is still drawn - the shared TagPill, nothing capped`() {
        val section = topLevel("private fun MessageTagSection(")
        val strip = topLevel("private fun MessageTagRow(")
        assertTrue(strip.contains("for (tag in tags) {"))
        listOf("take(", "drop(", "maxLines", "filter", "distinct").forEach { assertFalse("`$it` can keep a tag off screen", section.contains(it) || strip.contains(it)) }
    }

    @Test fun `the section titles carry the family emoji and a translated title`() {
        val section = topLevel("private fun MessageTagSection(")
        assertTrue(section.contains("tagFamilyEmoji(family)"))
        listOf("message_tags_actions", "message_tags_project", "message_tags_sender", "message_tags_meta")
            .forEach { assertTrue("$it missing from the section", section.contains("R.string.$it")) }
    }

    private companion object {
        const val UI = "app/src/main/kotlin/app/sterna/ui/message"

        val ROOT: File by lazy {
            generateSequence(File("").absoluteFile) { it.parentFile }
                .firstOrNull { File(it, "$UI/MessageScreen.kt").isFile }
                ?: error("cannot locate $UI/MessageScreen.kt from ${File("").absolutePath}")
        }

        val SCREEN: String by lazy { File(ROOT, "$UI/MessageScreen.kt").readText() }

        fun topLevel(declaration: String): String {
            val start = SCREEN.indexOf(declaration)
            check(start >= 0) { "$declaration is gone from MessageScreen.kt" }
            val end = SCREEN.indexOf("\n}\n", start)
            check(end > start) { "cannot find the end of $declaration" }
            return SCREEN.substring(start, end)
        }
    }
}
