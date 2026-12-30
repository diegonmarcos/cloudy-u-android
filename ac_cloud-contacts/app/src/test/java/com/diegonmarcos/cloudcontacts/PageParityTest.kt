package com.diegonmarcos.cloudcontacts

import com.diegonmarcos.superapp.contacts.RawContact
import com.diegonmarcos.superapp.contacts.MergeEngine
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #2490 field parity with the retired contacts.html (kept verbatim as a fixture): the words, person fields and actions the page drew are
 * read out of the HTML and each must be in the Compose screens that replaced it.
 */
class PageParityTest {
    private val html = File("src/test/resources/contacts-before.html").readText()
    private val kotlin = File("src/commonMain/kotlin").walk().filter { it.extension == "kt" }.joinToString("\n") { it.readText() }

    private fun found(pattern: String, group: Int = 1) = Regex(pattern).findAll(html).map { it.groupValues[group] }.distinct().toList()

    private fun assertDrawn(what: String, words: List<String>) {
        val missing = words.filter { it !in kotlin }
        assertTrue("$what of contacts.html not in the Compose screens: $missing", words.isNotEmpty() && missing.isEmpty())
    }

    @Test fun headingsAndSections() {
        assertDrawn("page titles", found("""<h1[^>]*>([^<]+)</h1>""").filter { it != "About" })
        assertDrawn("section headings", found("""sb-section-heading">([^<']+)<"""))
    }

    @Test fun searchHintsAndButtons() {
        assertDrawn("search placeholders", found("""placeholder="([^"]+)""""))
        assertDrawn("import buttons", found("""data-import="\w+">([^<]+)<"""))
        assertDrawn("permission card", listOf("Merge device contacts", "Grant access") + found("""<span class="import-card-title">([^<]+)<"""))
        assertDrawn("import steps", found("""<li>([^<]+)</li>"""))
    }

    @Test fun emptyStatesAndNotices() {
        assertDrawn(
            "empty states and toasts",
            listOf(
                "No contacts yet", "No matches", "No business contacts", "No people yet", "Try a different search or filter.",
                "Open a contact and tap a group to add or remove it.", "No reachable channels for this contact yet.",
                "Could not read that file", "Added to ", "Removed from ", "Copied", "default group", "Imported sources",
                "app not installed — opens in browser", "connections imported",
            ).onEach { assertTrue("not on the old page: $it", it in html) },
        )
    }

    @Test fun rawValueRows() {
        assertDrawn("raw row labels", found("""rawRowsHtml\('(\w+)'"""))
    }

    @Test fun everyPersonFieldSurvivesTheMerge() {
        val person = MergeEngine.merge(
            listOf(
                RawContact("local", "Ana", listOf("+33 6 12 34 56 78"), listOf("a@x.org"), "Acme", "Engineer", listOf("https://x.org"), mapOf("matrix" to "@a:x")),
                RawContact("linkedin", "Ana", listOf("0612345678")),
            ),
        )
        val row = ContactsData(person, emptyList(), mapOf(person.single().id to setOf("Job")), mapOf("local" to 1, "linkedin" to 1)).rows.single()
        assertEquals("A", row.initials)
        assertEquals(listOf("Job"), row.groups)
        assertEquals(listOf("linkedin", "local"), row.person.sources)
        assertEquals(listOf("+33 6 12 34 56 78"), row.person.phones)
        assertEquals("Acme Engineer", "${row.person.org} ${row.person.title}")
        assertEquals(mapOf("matrix" to "@a:x"), row.person.handles)
    }

    @Test fun vCardFieldsAreRead() {
        val card = "BEGIN:VCARD\r\nVERSION:3.0\r\nFN:Ana Ferreira\r\nTEL;TYPE=CELL:+1 555\r\nEMAIL:a@x.org\r\nORG:Acme;\r\nTITLE:CTO\r\n" +
            "item1.URL:https://x.org\r\nEND:VCARD\r\n"
        assertEquals(
            listOf(RawContact(VCards.SOURCE, "Ana Ferreira", listOf("+1 555"), listOf("a@x.org"), "Acme", "CTO", listOf("https://x.org"))),
            VCards.parse(card),
        )
    }
}
