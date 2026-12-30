package com.diegonmarcos.cloudcontacts

import com.diegonmarcos.superapp.contacts.Channels
import com.diegonmarcos.superapp.contacts.MergeEngine
import com.diegonmarcos.superapp.contacts.RawContact
import com.diegonmarcos.superapp.contacts.SocialImport
import java.security.MessageDigest
import org.junit.Assert.assertEquals
import org.junit.Test

/** #2490 libs:contacts' model moved to commonMain: the same ids, registry fields and import results as the Android-only code gave. */
class ContactsModelKmpTest {
    @Test fun mergedIdIsStillThePlatformMd5() {
        // the id keys the saved group assignments, long and non-ASCII seeds cross the MD5 block padding
        listOf("Ana", "José Müller ☕", "x".repeat(50), "y".repeat(51), "z".repeat(200)).forEach { name ->
            val seed = "email:a@x.org|name:${name.lowercase()}"
            val expected = MessageDigest.getInstance("MD5").digest(seed.toByteArray()).joinToString("") { "%02x".format(it) }.take(12)
            assertEquals(name, expected, MergeEngine.merge(listOf(RawContact("local", name, emails = listOf("a@x.org")))).single().id)
        }
    }

    @Test fun channelRegistryKeepsEveryField() {
        val c = Channels.parse(
            """[{"id":"sms","label":"SMS","kind":"phone","color":"#112233","glyph":"SM","order":3,"package":"p.q","actions":[{"id":"a","label":"Text","uri":"sms:{phone}"}]},
               {"id":"m","package":null}]""",
        )
        assertEquals("sms|SMS|phone|#112233|SM|3|p.q", c[0].run { "$id|$label|$kind|$color|$glyph|$order|$pkg" })
        assertEquals("a|Text|sms:{phone}", c[0].actions.single().run { "$id|$label|$uri" })
        assertEquals(null, c[1].pkg)
    }

    @Test fun socialImportsParseAsBefore() {
        val linkedIn = SocialImport.parse("\uFEFFFirst Name,Last Name,URL,Email Address,Company,Position\nAna,F,https://www.linkedin.com/in/ana,a@x.org,\"Acme, Inc.\",CTO\n")!!
        assertEquals("Ana F|Acme, Inc.|CTO|ana", linkedIn.contacts.single().run { "$name|$org|$title|${handles["linkedin"]}" })
        val instagram = SocialImport.parse(
            """{"relationships_following":[{"title":"bob","string_list_data":[{"href":"https://www.instagram.com/_u/bob","timestamp":1}]},
               {"title":"","string_list_data":[{"href":"https://www.instagram.com/carol/"}]},{"title":"BOB","string_list_data":[]}]}""",
        )!!
        assertEquals(listOf("bob", "carol"), instagram.contacts.map { it.name })
        assertEquals(null, SocialImport.parse("{not json"))
        assertEquals(null, SocialImport.parse("""{"foo":1}"""))
    }
}
