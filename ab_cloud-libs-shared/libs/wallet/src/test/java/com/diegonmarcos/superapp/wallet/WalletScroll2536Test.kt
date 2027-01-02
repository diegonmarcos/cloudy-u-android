package com.diegonmarcos.superapp.wallet

import com.diegonmarcos.superapp.vcard.VCards
import com.diegonmarcos.superapp.vcard.ids
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** #2536 #2537 the lists and rows of the scroll pages: profile rows, event lists, bank pages. Public declarations only. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WalletScroll2536Test {
    private val json = File("../../../ac_cloud-wallet/app/src/main/assets/wallet.json").readText()
    private val cards = WalletStore.parseWalletJsonText(json)
    private val declaration = File("../vcard/src/main/assets/vcards.json").readText()

    @Test
    fun `each autocomplete profile has one card and every field of it is a row`() {
        val all = walletVcards(declaration, null)
        for (id in listOf("id-es", "id-br", "professional", "personal")) {
            val card = all.single { it.id == id }
            val values = vcardRows(card).map { it.value }
            val face = card.identity
            val fields = if (face == null) card.entries.map { it.value } + card.titles + card.name
            else face.front.map { it.value } + face.back.flatMap { c -> c.fields.map { it.value } } + face.mrz
            assertTrue(id, fields.isNotEmpty() && fields.all { it in values })
        }
        assertEquals((VCards.parse(declaration, null) + VCards.ids(declaration, null)).map { it.id }.toSet(), all.map { it.id }.toSet())
    }

    @Test
    fun `the Events pages hold every event once, upcoming before past`() {
        val tickets = eventCards(cards, "tickets")
        val bookings = eventCards(cards, "bookings")
        val passes = eventCards(cards, "passes")
        assertTrue(tickets.isNotEmpty() && bookings.isNotEmpty() && passes.isNotEmpty())
        assertTrue(tickets.all { it.isTicket } && bookings.all { it.isBooking } && passes.all { !it.isTicket && it.kind in setOf("transit", "gym") })
        assertEquals((tickets + bookings + passes).map { it.id }.sorted(), eventCards(cards).map { it.id }.sorted())
        for (list in listOf(tickets, bookings, eventCards(cards))) {
            assertEquals(list.sortedBy { it.isPast }.map { it.id }, list.map { it.id })
            val upcoming = list.filterNot { it.isPast }
            assertEquals(upcoming.sortedBy { it.eventAt }.map { it.id }, upcoming.map { it.id })
        }
    }

    @Test
    fun `an event's table holds every field it has`() {
        for (card in eventCards(cards)) {
            val values = eventRows(card).map { it.value }
            listOf(card.brand, card.kind, card.tagline, card.number, card.barcode, card.eventLocation).filter { it.isNotBlank() }
                .forEach { assertTrue("${card.id}: $it", it in values) }
        }
    }

    @Test
    fun `every declared pay card is on exactly one bank page`() {
        val pages = listOf("Revolut", "Wise", "Santander").map { bankCards(cards, it) }
        assertEquals(payCards(cards).map { it.id }.sorted(), pages.flatten().map { it.id }.sorted())
        // #2537 the declared cards are the owner's Revolut ones: the Wise and Santander pages stay, empty until the owner's own cards sync
        assertTrue(pages.first().isNotEmpty())
        assertEquals(listOf(emptyList<String>(), emptyList()), pages.drop(1).map { p -> p.map { it.id } })
        assertEquals(listOf("Revolut", "PayPal", "Wise"), WalletDecl.account(json).banks)
    }
}
