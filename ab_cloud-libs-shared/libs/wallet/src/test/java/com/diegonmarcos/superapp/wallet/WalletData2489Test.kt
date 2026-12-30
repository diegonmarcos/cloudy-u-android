package com.diegonmarcos.superapp.wallet

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * #2489 the wallet's declared data (ac_cloud-wallet/app/src/main/assets/wallet.json): mock documents, the All / EU / BR filters, a
 * front and back image for every document, the pay cards' private line and the Lnktree VCard records.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WalletData2489Test {
    private val json = File("../../../ac_cloud-wallet/app/src/main/assets/wallet.json").readText()
    private val specimens = Specimens.parse(json)
    private val cards = WalletStore.parseWalletJsonText(json)
    private val documents = cards.filter { it.category == "id" || it.category == "doc" }

    @Test
    fun `the declared documents are EU and BR, each of the owner's list present`() {
        val eu = idCards(cards, CountryFilter.EU).map { it.kind }.toSet()
        val br = idCards(cards, CountryFilter.BR).map { it.kind }.toSet()
        assertTrue("EU lacks one of DNI, driving, passport, birth: $eu",
            eu.containsAll(setOf("id_dni", "id_driving_es", "id_passport_es", "doc_birth_es")))
        assertTrue("BR lacks one of RG, CPF, CNH, passport, birth: $br",
            br.containsAll(setOf("id_cin_br", "id_cpf_br", "id_driving_br", "id_passport_br", "doc_birth_br")))
    }

    @Test
    fun `All holds exactly EU plus BR, and neither filter shows the other country`() {
        val all = idCards(cards, CountryFilter.All)
        val eu = idCards(cards, CountryFilter.EU)
        val br = idCards(cards, CountryFilter.BR)
        assertEquals(all.map { it.id }.toSet(), (eu + br).map { it.id }.toSet())
        assertEquals(all.size, eu.size + br.size)
        assertTrue(eu.none { it.country == "br" })
        assertTrue(br.all { it.country == "br" })
        assertEquals(documents.size, all.size)
    }

    @Test
    fun `VCards hold the business and imported ones and the declared links, under every filter`() {
        val links = LinkVcard.parse("a|VCard Personal|https://x/p;b|VCard Professional|https://x/q").map { it.card() }
        for (filter in CountryFilter.entries) {
            assertEquals(
                listOf("vcard_imported_1", "vcard_profile", "a", "b"),
                vcardCards(cards + links, filter).map { it.id },
            )
        }
        assertTrue(idCards(cards + links, CountryFilter.All).none { it.kind in vcardKinds })
    }

    @Test
    fun `every document carries the owner's name and seeded mock numbers`() {
        for (card in documents) {
            val fields = MockDocument.fields(card.kind, card.id, specimens.holder)
            assertEquals(specimens.holder.surnames, fields["surnames"])
            assertEquals(specimens.holder.given, fields["given"])
            assertEquals("the list number is the generated one: ${card.id}", fields["number"], card.number)
            assertTrue("${card.id} number does not start with the mock zeros: ${card.number}", card.number.contains("000") ||
                card.number.contains("00"))
            if (card.category == "id" && card.kind != "id_tsi") assertTrue(card.tagline, card.tagline.contains(specimens.holder.given))
        }
    }

    @Test
    fun `the same seed gives the same document and another seed another one`() {
        val a = MockDocument.fields("id_dni", "id_es_dni", specimens.holder)
        assertEquals(a, MockDocument.fields("id_dni", "id_es_dni", specimens.holder))
        assertNotEquals(a["number"], MockDocument.fields("id_dni", "id_es_dni", specimens.holder.copy(seed = 1))["number"])
    }

    @Test
    fun `every document kind has a front and a back image, and every field it draws is generated`() {
        for (card in documents) {
            val fields = MockDocument.fields(card.kind, card.id, specimens.holder)
            for (back in listOf(false, true)) {
                val face = specimens.face(card.kind, back)
                val file = File("src/main/assets/${WalletImages.path(face.image)}")
                assertTrue("${card.kind} back=$back: ${file.path} is missing", file.isFile)
                face.fields.filter { it.key != "photo" }.forEach {
                    assertTrue("${card.kind}: no generated field '${it.key}'", fields.containsKey(it.key))
                }
            }
        }
    }

    @Test
    fun `every pay card has its art and no private digits, and the line shows the real state`() {
        val pay = cards.filter { it.network.isNotEmpty() }
        assertEquals(
            listOf("General-Any", "General-Contactless", "General-Online", "General-Physical", "Assets-Any", "Subscriptions-Online"),
            pay.map { it.brand },
        )
        for (card in pay) {
            assertTrue(File("src/main/assets/${WalletImages.path(card.image)}").isFile)
            assertEquals("", card.number)
        }
        val own = pay.first { it.status == "private" }
        val served = PayDetails.parse("""{"cards":[{"id":"${own.id}","last4":"0000","expiry":"01/00"}]}""")
        assertEquals("··0000, 01/00", PayDetails.line(own, served))
        assertEquals("Details not served yet", PayDetails.line(own, null))
        assertEquals("Ready to use", PayDetails.line(pay.first { it.status != "private" }, null))
    }

    @Test
    fun `images are decoded no larger than twice the width they are drawn at`() {
        assertEquals(1, WalletImages.sample(856, 856))
        assertEquals(2, WalletImages.sample(1762, 800))
        assertEquals(4, WalletImages.sample(3200, 800))
        assertEquals(1, WalletImages.sample(100, 800))
        assertFalse(WalletImages.path("x").startsWith("/"))
    }

    @Test
    fun `every declared event kind has its own plain front and back image`() {
        for (card in cards.filter { it.isTicket || it.isBooking || it.category == "pass" }) {
            for (back in listOf(false, true)) {
                assertTrue(File("src/main/assets/${WalletImages.path(plainImageName(card.kind, back))}").isFile)
            }
        }
    }
}
