package com.diegonmarcos.cloudcontacts

import com.diegonmarcos.superapp.contacts.MergeEngine
import com.diegonmarcos.superapp.contacts.RawContact
import java.io.File
import java.security.MessageDigest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2490 the start crash: contacts with no name, phone or email all got the MD5 of "" as their id, and the lazy list refused the repeat. */
class DuplicateKeyTest {
    private fun md5(s: String) = MessageDigest.getInstance("MD5").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }.take(12)

    private val empties = listOf(RawContact("local", "", org = "Acme", rawId = "7"), RawContact("local", "", rawId = "9"))
    private val normal = RawContact("local", "Ana", emails = listOf("a@x.org"), rawId = "1")

    private fun data(raw: List<RawContact>) = ContactsData(MergeEngine.merge(raw), emptyList(), emptyMap(), emptyMap())

    @Test fun emptyContactsGetTheirOwnIdsAndListKeys() {
        val rows = data(empties + normal).rows
        assertEquals(3, rows.size)
        assertEquals("duplicate list key", 3, rows.map { it.key }.toSet().size)
        assertEquals(3, rows.map { it.person.id }.toSet().size)
        assertFalse("an id from empty input", md5("") in rows.map { it.person.id })
    }

    @Test fun contactsWithoutASourceIdAreToldApartByTheirPlace() {
        val rows = data(listOf(RawContact("linkedin", ""), RawContact("linkedin", ""))).rows
        assertEquals(2, rows.map { it.person.id }.toSet().size)
    }

    @Test fun theIdOfAContactThatHadOneIsUnchanged() {
        assertEquals(md5("email:a@x.org|name:ana"), data(empties + normal).rows.single { it.person.name == "Ana" }.person.id)
        assertEquals(md5("phone:612345678"), data(listOf(RawContact("local", "", listOf("+33 6 12 34 56 78"), rawId = "3"))).rows.single().person.id)
    }

    // the old list key was the person id: with a repeated id it repeats, the unique key does not
    @Test fun aRepeatedIdStillGivesUniqueKeys() {
        val one = data(listOf(normal)).rows.single()
        val rows = ContactsData.unique(listOf(one, one, one))
        assertEquals("the old key (the id) repeats here", 1, rows.map { it.person.id }.toSet().size)
        assertEquals(3, rows.map { it.key }.toSet().size)
        assertTrue(
            "the list must be keyed by the unique key",
            "items(list, key = { it.key })" in File("src/commonMain/kotlin/com/diegonmarcos/cloudcontacts/ui/ContactsApp.kt").readText(),
        )
    }
}
