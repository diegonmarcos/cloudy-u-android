package com.diegonmarcos.superapp.wallet

import com.diegonmarcos.superapp.vcard.VCards
import com.diegonmarcos.superapp.vcard.ids
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * #2528 field parity with the wallet before the redesign (ac_cloud-wallet/test/wallet-before-2528.json): every stored record is on a
 * tab, every field of every document and VCard is a row of a table. Read through the very functions the screens draw. SYNTHETIC only.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WalletParity2528Test {
    private val json = File("../../../ac_cloud-wallet/app/src/main/assets/wallet.json").readText()
    private val before = WalletStore.parseWalletJsonText(File("../../../ac_cloud-wallet/test/wallet-before-2528.json").readText())
    private val cards = WalletStore.parseWalletJsonText(json)
    private val documents = WalletDecl.documents(json)
    private val holder = Specimens.parse(json).holder
    private val declaration = File("../vcard/src/main/assets/vcards.json").readText()
    private val none = PrivateValues(null)

    /** Synthetic served values for every path the declarations read. */
    private val served: String = run {
        val idKeys = Regex("\"idFields\\.(es|br)\\.(\\w+)\"").findAll(declaration + json).map { it.groupValues[1] to it.groupValues[2] }.toSet()
        val fields = listOf("es", "br").joinToString(",") { c ->
            "\"$c\":{" + idKeys.filter { it.first == c }.joinToString(",") { "\"${it.second}\":\"served-${it.second}\"" } + "}"
        }
        """{"ids":{"es":"served-es","br":"served-br"},"idFields":{$fields},"contact":{"tel":"+00 000","birthday":"1990-01-01","address":{"street":"S 1","city":"C"}}}"""
    }

    @Test
    fun `the redesign declares 25 official documents and no universal card`() {
        assertEquals(mapOf("eu" to 2, "es" to 10, "de" to 4, "br" to 9), documents.groupingBy { it.country }.eachCount())
        assertEquals(25, documents.map { it.id }.toSet().size)
        assertTrue(documents.none { it.id.startsWith("id-") })
        assertEquals(setOf("ID", "Licences", "Health", "Civil", "Tax"), documents.map { it.type }.toSet())
    }

    /** The records the owner ordered off the wallet. */
    private val removed = setOf("vcard_imported_1", "vcard_profile", "card_general_contactless")
    private val shown = WalletStore.curated(json, cards)
    /** The mock cards declared since the redesign: none (#2537 the invented Wise and Santander cards were ordered off). */
    private val added = emptyList<String>()

    @Test
    fun `every record of the old wallet is on a tab, but the three ordered off`() {
        val onIds = documents.flatMap { it.records } + undeclaredRecords(shown, documents).map { it.id }
        val onEvents = shown.filter { it.isTicket || it.isBooking || it.kind in setOf("transit", "gym") }.map { it.id }
        val reachable = (onIds + onEvents + vcardCards(shown, CountryFilter.All).map { it.id } + payCards(shown).map { it.id }).toSet()
        assertEquals(emptyList<String>(), before.map { it.id }.filter { it !in reachable && it !in removed })
        assertEquals(emptyList<String>(), shown.map { it.id }.filter { it in removed })
        assertEquals(listOf("account_transfer") + payCards(before).map { it.id }.filter { it !in removed } + added, payCards(shown).map { it.id })
    }

    @Test
    fun `an install seeded before loses the three, gains the account card once and keeps its own`() {
        val own = WalletStore.Card(id = "own", kind = "debit", brand = "Own", tagline = "", accent = 0)
        val once = WalletStore.curated(json, before + own)
        assertEquals(listOf("account_transfer") + before.map { it.id }.filter { it !in removed } + "own" + added, once.map { it.id })
        assertEquals(once, WalletStore.curated(json, once))
    }

    @Test
    fun `the Account Transfer card lists every provider, empty until served`() {
        val account = WalletDecl.account(json)
        assertEquals("Account Transfer", account.title)
        assertEquals("account_transfer", account.card)
        val labels = listOf("Revolut · Revtag", "Revolut · link", "PayPal · email", "PayPal · link", "Wise · email", "Wise · Wisetag", "Wise · account")
        val empty = accountRows(account, none).associate { it.label to it.value }
        labels.forEach { assertEquals(it, "", empty[it]) }
        val full = accountRows(account, PrivateValues("""{"account":{"paypal":{"email":"p@example.test"}}}""")).associate { it.label to it.value }
        assertEquals("p@example.test", full["PayPal · email"])
    }

    @Test
    fun `every field the old info panel listed for a document is a row of its table`() {
        for (card in before.filter { it.category == "id" || it.category == "doc" }) {
            val doc = documents.first { card.id in it.records }
            val rows = documentRows(doc, cards, holder, none)
            val values = rows.map { it.value }.toSet()
            val mock = MockDocument.fields(card.kind, card.id, holder)
            assertTrue("${card.id}: number", card.number in values)
            if (doc.records.first() == card.id) {
                for (key in listOf("holder", "sex", "nationality", "birth", "birthplace", "issue", "expiry", "address", "authority", "support")) {
                    // the declared issuer names the authority; the mock one stays on its own row
                    assertTrue("${card.id}: $key is in no row: $rows", mock.getValue(key) in values)
                }
            }
        }
    }

    @Test
    fun `every field of every vCard is a row, with and without the served data`() {
        for (dataset in listOf(null, served)) {
            val all = walletVcards(declaration, dataset)
            assertEquals(listOf("personal", "professional", "id-es", "id-br"), all.map { it.id })
            for (card in VCards.parse(declaration, dataset)) {
                val values = vcardRows(card).map { it.value }
                (card.entries.map { it.value } + card.titles + card.name).forEach { assertTrue("${card.id}: $it", it in values) }
            }
            for (card in VCards.ids(declaration, dataset)) {
                val face = card.identity!!
                val values = vcardRows(card).map { it.value }
                (face.front.map { it.value } + face.back.flatMap { c -> c.fields.map { it.value } } + face.mrz).forEach { assertTrue("${card.id}: $it", it in values) }
            }
        }
    }

    @Test
    fun `every filter shows its cards`() {
        val all = walletVcards(declaration, null)
        assertEquals(listOf("personal"), filterVcards(all, "personal").map { it.id })
        assertEquals(listOf("professional"), filterVcards(all, "pro").map { it.id })
        assertEquals(listOf("id-es", "id-br"), filterVcards(all, "ids").map { it.id })
        assertEquals(documents.size, filterDocuments(documents, "all", emptySet()).size)
        assertEquals(listOf("de_steuer", "de_sv"), filterDocuments(documents, "de", setOf("Tax")).map { it.id })
    }

    @Test
    fun `the private value wins over the mock, and nothing served shows only mocks`() {
        val dni = documents.first { it.id == "es_dni" }
        assertEquals("served-es", documentRows(dni, cards, holder, PrivateValues(served)).first { it.label == "Number" }.value)
        assertTrue(documentRows(dni, cards, holder, none).first { it.label == "Number" }.value.startsWith("0000"))
        assertEquals("XID", documentRows(dni, cards, holder, PrivateValues("""{"documents":{"es_dni":{"number":"XID"}}}""")).first { it.label == "Number" }.value)
        assertTrue(!documentLoaded(dni, none))
        val account = WalletDecl.account(json)
        assertEquals("LT00 0000 0000 0000 0000", accountRows(account, none).first().value)
        assertTrue(epcPayload(account, none).startsWith("BCD\n002\n1\nSCT\n"))
    }

    @Test
    fun `every image the documents name exists, and every portrait is blurred`() {
        for (doc in documents) {
            listOf(doc.front, doc.back).filter { it.isNotEmpty() }.forEach { assertTrue("${doc.id}: $it", File("src/main/assets/${WalletImages.path(it)}").isFile) }
            assertTrue("${doc.id} has neither a specimen nor a drawing", doc.front.isNotEmpty() || doc.drawn != null)
        }
        assertTrue(documents.filter { it.id in setOf("es_dni", "es_passport", "es_driving", "br_rg", "br_cnh", "br_passport", "es_tsi") }.all { it.blur.size == 4 })
        assertEquals("es_birth_literal", documents.first { it.id == "es_birth" }.front)
    }

    @Test
    fun `quick ids and the default card name things that exist`() {
        val home = WalletDecl.home(json)
        assertTrue(shown.any { it.id == home.defaultCard })
        val vcards = walletVcards(declaration, null).map { it.id }
        assertTrue(home.vcard in vcards)
        home.quickIds.forEach { q -> assertTrue(q.label, q.vcard in vcards || documents.any { it.id == q.document }) }
    }

    @Test
    fun `dates parse, expiry warns only from served values, and the PDF is ASCII`() {
        assertEquals(Triple(2027, 3, 5), parseDate("05 MAR 2027"))
        assertEquals(Triple(2027, 3, 5), parseDate("2027-03-05"))
        assertEquals(Triple(2027, 3, 5), parseDate("05/03/2027"))
        assertEquals(null, parseDate("DD MM YYYY"))
        val soon = expiring(documents, PrivateValues("""{"documents":{"br_passport":{"expiry":"01/05/2027"}}}"""), Triple(2027, 1, 1))
        assertEquals(listOf("br_passport" to 4), soon.map { it.first.id to it.second })
        assertTrue(expiring(documents, none, Triple(2027, 1, 1)).isEmpty())
        val pdf = textPdf("Náutica · PER", listOf(DetailRow("A", "(1)")))
        assertTrue(pdf.startsWith("%PDF-") && pdf.all { it.code < 128 })
        assertTrue(Json.parseToJsonElement(json).jsonObject.getValue("documents").jsonArray.all { "title" in it.jsonObject && it.jsonObject.getValue("id").jsonPrimitive.content.isNotEmpty() })
    }
}
