package com.diegonmarcos.cloudbrowser

import com.diegonmarcos.superapp.browser.AcCard
import com.diegonmarcos.superapp.browser.AcKeyProvider
import com.diegonmarcos.superapp.browser.AcLogin
import com.diegonmarcos.superapp.browser.AcSealedBox
import com.diegonmarcos.superapp.browser.AcSecretsJson
import com.diegonmarcos.superapp.browser.AcSource
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

/** #900 encryption round trip: AES-256-GCM, a fresh IV, the record bound in as AAD; secrets are never plaintext in the JSON. */
class AcCryptoTest {

    private val box = AcSealedBox(AcKeyProvider.fixed(ByteArray(32) { it.toByte() }))
    private val other = AcSealedBox(AcKeyProvider.fixed(ByteArray(32) { (it + 1).toByte() }))

    @Test
    fun `seal then open gives the plaintext back, unicode included`() {
        for (s in listOf("hunter2", "p@ss wörd ✓ 日本", "x".repeat(300), "4111 1111 1111 1111")) {
            val sealed = box.seal(s, "cb-ac|login|1|pw")
            assertTrue(AcSealedBox.isSealed(sealed))
            assertFalse("the envelope does not contain the plaintext", sealed.contains(s))
            assertEquals(s, box.open(sealed, "cb-ac|login|1|pw"))
        }
    }

    @Test
    fun `every seal uses a fresh IV, so the same secret never seals the same way twice`() {
        val a = box.seal("same", "aad"); val b = box.seal("same", "aad")
        assertFalse(a == b)
        assertEquals("same", box.open(a, "aad")); assertEquals("same", box.open(b, "aad"))
    }

    @Test
    fun `a blob copied onto another record does not open there`() {
        val sealed = box.seal("secret", "cb-ac|login|A|pw")
        assertNull(box.open(sealed, "cb-ac|login|B|pw"))
        assertNull("another field of the same record", box.open(sealed, "cb-ac|login|A|user"))
        assertEquals("secret", box.open(sealed, "cb-ac|login|A|pw"))
    }

    @Test
    fun `a wrong key, a damaged envelope and plaintext are all refused, never decrypted wrongly`() {
        val sealed = box.seal("secret", "aad")
        assertNull(other.open(sealed, "aad"))
        val flipped = sealed.dropLast(3) + (if (sealed.takeLast(3) == "AAA") "BBB" else "AAA")
        assertNull(box.open(flipped, "aad"))
        assertNull(box.open("ac1.not-base64!.@@", "aad"))
        assertNull("plain text is not an envelope", box.open("secret", "aad"))
        assertEquals("", box.seal("", "aad")); assertEquals("", box.open("", "aad"))
    }

    @Test
    fun `logins at rest hold no plaintext password and round trip`() {
        val logins = listOf(AcLogin("a", "example.com", "ana", "correct horse", "work", AcSource.VAULT, 5), AcLogin("b", "x.org", "", "pw2"))
        val json = AcSecretsJson.loginsToJson(logins, box)
        assertFalse(json.toString().contains("correct horse")); assertFalse(json.toString().contains("pw2"))
        assertTrue("the non-secret parts stay readable for the list", json.toString().contains("example.com"))
        val (back, bad) = AcSecretsJson.loginsFromJson(json, box)
        assertEquals(0, bad)
        assertEquals(logins.map { it.copy(updatedAt = it.updatedAt) }, back)
    }

    private val card = AcCard("c", "Mine", "Ana G", "4111 1111 1111 1111", "01", "2030", "987", AcSource.LOCAL, 1)

    /** `ac1.<12-byte iv, 16 base64 chars>.<base64 ciphertext+tag>` that opens back to [plain] for this record's [field]. */
    private fun assertSealed(o: JSONObject, field: String, plain: String) {
        val v = o.getString(field)
        assertTrue("$field is a sealed envelope", Regex("ac1\\.[A-Za-z0-9+/]{16}\\.[A-Za-z0-9+/]+").matches(v))
        val (iv, ct) = v.removePrefix(AcSealedBox.PREFIX).split('.').map { Base64.getDecoder().decode(it) }
        assertEquals("$field nonce", 12, iv.size)
        assertEquals("$field ciphertext + tag", plain.toByteArray().size + 16, ct.size)
        assertEquals("$field opens back", plain, box.open(v, AcSecretsJson.aad("card", card.id, field)))
    }

    /**
     * No secret text in any name or value, sealed envelopes aside: their base64 is random and may spell "987"
     * by chance. Only a value that really opens for its field is set aside, so a clear one is searched.
     */
    private fun assertNoSecretInClear(o: JSONObject) {
        for (k in o.keys()) {
            val v = o.get(k).toString()
            val sealed = AcSealedBox.isSealed(v) && box.open(v, AcSecretsJson.aad("card", card.id, k)) != null
            val clear = if (sealed) k else "$k=$v"
            for (secret in listOf("4111", "1111 1111", "987")) assertFalse("$secret in clear in $k", clear.contains(secret))
        }
    }

    /** The only clear fields are these, with exactly these values: last4 is all that is left of the number. */
    private fun assertClearFields(o: JSONObject) {
        val clear = mapOf("id" to "c", "label" to "Mine", "holder" to "Ana G", "last4" to "1111", "exp_m" to "01",
            "exp_y" to "2030", "source" to AcSource.LOCAL.wire, "updated" to "1")
        assertEquals(clear, o.keys().asSequence().filter { it != "num" && it != "cvc" }.associateWith { o.get(it).toString() })
    }

    @Test
    fun `cards at rest hold neither the number nor the code in clear, only the last four`() {
        val json = AcSecretsJson.cardsToJson(listOf(card), box)
        val stored = JSONArray(json.toString()).getJSONObject(0)
        assertSealed(stored, "num", card.number)
        assertSealed(stored, "cvc", card.cvc)
        assertClearFields(stored)
        assertNoSecretInClear(stored)
        val (back, bad) = AcSecretsJson.cardsFromJson(json, box)
        assertEquals(0, bad); assertEquals(listOf(card), back)
        assertNotNull(back.single().brand())
    }

    @Test
    fun `the at-rest card checks go red when a secret is stored in clear or unsealed`() {
        val good = AcSecretsJson.cardsToJson(listOf(card), box).getJSONObject(0).toString()
        fun mutant(edit: JSONObject.() -> Unit) = JSONObject(good).apply(edit)
        fun red(what: String, check: () -> Unit) = assertTrue(what, runCatching(check).exceptionOrNull() is AssertionError)

        for ((field, plain) in listOf("num" to card.number, "cvc" to card.cvc)) {
            val unsealed = listOf("in clear" to plain, "prefixed, not sealed" to AcSealedBox.PREFIX + plain)
            for ((what, v) in unsealed) {
                val m = mutant { put(field, v) }
                red("$field $what: envelope check") { assertSealed(m, field, plain) }
                red("$field $what: substring check") { assertNoSecretInClear(m) }
            }
        }
        val dropped = mutant { put("num", card.number); put("cvc", card.cvc) }
        red("sealing dropped: envelope check") { assertSealed(dropped, "num", card.number) }
        red("sealing dropped: substring check") { assertNoSecretInClear(dropped) }
        val extra = mutant { put("number", card.number) }
        red("an extra clear field: field check") { assertClearFields(extra) }
        red("an extra clear field: substring check") { assertNoSecretInClear(extra) }
    }

    @Test
    fun `records the key cannot open are skipped and counted, not returned or deleted`() {
        val json = AcSecretsJson.loginsToJson(listOf(AcLogin("a", "example.com", "ana", "pw")), box)
        val (back, bad) = AcSecretsJson.loginsFromJson(json, other)
        assertEquals(0, back.size); assertEquals(1, bad)
        assertEquals("the stored array itself is untouched", 1, json.length())
    }
}
