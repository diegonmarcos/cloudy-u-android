package com.diegonmarcos.cloudme

import android.app.Application
import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.test.core.app.ApplicationProvider
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.diegonmarcos.superapp.vcard.QrCode
import com.diegonmarcos.superapp.vcard.VCard
import com.diegonmarcos.superapp.vcard.VCardView
import com.diegonmarcos.superapp.vcard.VCards
import com.diegonmarcos.superapp.vcard.cardZip
import com.diegonmarcos.superapp.vcard.codes
import com.diegonmarcos.superapp.vcard.qrPng
import com.google.zxing.qrcode.decoder.Decoder
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.junit.runners.model.Statement
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayInputStream
import java.util.zip.Inflater
import java.util.zip.ZipInputStream

/**
 * #2514 the two VCards of libs:vcard. Parity: every field of the removed pages (Prof Websites; Pers DMs, Websites and QR Codes) and of the four
 * removed Cloud Wallet cards is on a card. The private values come from the served dataset; the fixture here is made up.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w411dp-h891dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)   // each QR code is one bitmap, which the legacy graphics cannot create
class VCard2514Test {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(TestRule { base, _ ->
        object : Statement() {
            override fun evaluate() {
                val app = ApplicationProvider.getApplicationContext<Application>()
                shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
                base.evaluate()
            }
        }
    }).around(compose)

    private val declaration = BuroLlcTestData.text("ab_cloud-libs-shared/libs/vcard/src/main/assets/vcards.json")
    private val dataset = """{"contact":{"tel":"+00 000 000 000","birthday":"2000-01-02","address":{"street":"Test Street 1","postalCode":"00000","city":"Testcity","country":"Testland"}}}"""
    private fun cards(declared: String = declaration, data: String? = dataset) = VCards.parse(declared, data)
    private fun card(id: String) = cards().single { it.id == id }
    private fun VCard.values() = entries.map { it.value }

    private val lt = "https://linktree.diegonmarcos.com"

    // Pers > DMs (mySocials DM_GROUPS), Pers > Websites, Pers > QR Codes (linktree qrcodes.json) and its VCard page
    private val personal = listOf(
        "me@diegonmarcos.com", "42@diegonmarcos.com", "https://wa.me/34634769833", "https://wa.me/4915176069920", "https://t.me/diegonmarcos",
        "viber://chat?number=%2B4915176069920", "https://matrix.to/#/@diegonmarcos:matrix.org", "https://ig.me/m/diegonmarcos",
        "https://x.com/messages/compose?recipient_id=171055690", "https://linkedin.com/in/diegonmarcos", "https://icq.com/chat", "https://beeper.com",
        lt, "https://diegonmarcos.github.io/mySocials/", "https://diegonmarcos.com", "$lt/vcard-personal.html", "$lt/public/diegonmarcos-contact_photo.vcf",
        "$lt/qrcode.html?vcard=photo", "@diegonmarcos", "+00 000 000 000", "2000-01-02", "Test Street 1, 00000 Testcity, Testland",
    )

    // Prof > Websites and the professional VCard page
    private val professional = listOf(lt, "https://diegonmarcos.com", "https://linkedin.com/in/diegonmarcos", "me@diegonmarcos.com", "$lt/vcard-professional.html", "+00 000 000 000")

    private fun missing(declared: String = declaration): List<String> {
        val all = cards(declared).associate { it.id to it.values().toSet() }
        return personal.filterNot { it in all.getValue("personal") }.map { "personal: $it" } +
            professional.filterNot { it in all.getValue("professional") }.map { "professional: $it" }
    }

    @Test fun `every field of the removed pages is on the matching card`() {
        assertEquals(emptyList<String>(), missing())
        // mutant: a channel taken out of the declaration is named
        assertEquals(listOf("personal: https://icq.com/chat"), missing(declaration.replace("https://icq.com/chat", "")))
    }

    @Test fun `every field of the four removed Wallet cards is on one of the two cards`() {
        // the two records (imported, profile) drew the served contact: name, phone, e-mail, address, Linktree, Telegram, WhatsApp, landing page,
        // birthday, socials handle; the profile card's page added company and titles; the two linked cards were the two VCard pages
        val both = cards().flatMap { it.values() + it.name + it.titles }.toSet()
        for (field in listOf("Diego Coelho Marcos", "+00 000 000 000", "me@diegonmarcos.com", "Test Street 1, 00000 Testcity, Testland", lt, "https://t.me/diegonmarcos",
            "https://wa.me/34634769833", "https://diegonmarcos.com", "2000-01-02", "@diegonmarcos", "LEAFY", "Civil Structural Engineer B.Sc.", "Brazilian/Spanish @ Berlin",
            "Product & Software Engineer", "Venture Capital & Portfolio Management Analyst", "$lt/vcard-personal.html", "$lt/vcard-professional.html")) {
            assertTrue("no card holds $field", field in both)
        }
    }

    @Test fun `no private value is written in the declaration, and an unserved one draws no row`() {
        val public = cards(data = null)
        for (card in public) assertTrue(card.entries.none { it.kind == "phone" || it.kind == "birthday" })
        assertFalse(public.single { it.id == "personal" }.entries.any { it.kind == "address" })
        assertTrue(public.all { c -> c.entries.all { it.value.isNotBlank() } })
    }

    private fun decode(value: String) = Decoder().decode(QrCode.matrix(value)).text

    @Test fun `every code decodes to its value, and the front one is the whole contact`() {
        for (card in cards()) {
            val all = codes(card)
            assertEquals(card.vcf, all.first().value)
            assertEquals(card.entries.size + 1, all.size)
            assertEquals(all.size, all.map { it.file }.toSet().size)
            for (code in all) assertEquals(code.file, code.value, decode(code.value))
            assertTrue(card.vcf.startsWith("BEGIN:VCARD\r\n") && card.vcf.contains("TEL;TYPE=CELL:+00 000 000 000\r\n"))
        }
        assertTrue(card("personal").vcf.contains("ADR;TYPE=HOME:;;Test Street 1;Testcity;;00000;Testland\r\n"))
        assertNotEquals(card("personal").vcf, decode(card("professional").vcf))   // mutant: another card's code is told apart
    }

    @Test fun `the zip holds the vcf, every code as a PNG and the card sides`() {
        val card = card("professional")
        val sides = listOf("card-front.png" to qrPng("front"), "card-back.png" to qrPng("back"))
        val held = linkedMapOf<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(cardZip(card, sides))).use { z -> while (true) { val e = z.nextEntry ?: break; held[e.name] = z.readBytes() } }
        assertEquals(listOf("contact.vcf") + codes(card).map { it.file } + sides.map { it.first }, held.keys.toList())
        assertArrayEquals(card.vcf.encodeToByteArray(), held["contact.vcf"])
        val code = codes(card)[1]
        val png = held.getValue(code.file)
        val m = QrCode.matrix(code.value)
        val side = (m.size + 8) * 8
        fun be32(at: Int) = (0..3).fold(0) { v, i -> (v shl 8) or (png[at + i].toInt() and 0xFF) }
        assertEquals(side, be32(16))
        // signature 8, IHDR 25, then IDAT: length, type, data
        val raw = ByteArray(side * (side * 4 + 1))
        Inflater().apply { setInput(png, 41, be32(33)); var n = 0; while (!finished()) n += inflate(raw, n, raw.size - n); assertEquals(raw.size, n) }
        for (y in m.indices) for (x in m.indices) assertEquals(if (m[y][x]) 0 else 255, raw[((y + 4) * 8 + 4) * (side * 4 + 1) + 1 + ((x + 4) * 8 + 4) * 4].toInt() and 0xFF)
    }

    @Test fun `a tap flips the card to the codes and back`() {
        val card = card("professional")
        compose.setContent { Column(Modifier.verticalScroll(rememberScrollState())) { VCardView(card) } }
        compose.onNodeWithTag("vcard:professional:qr", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithTag("vcard:professional:download-all", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithTag("vcard:professional:card").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Download all", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithTag("vcard:professional:qr", useUnmergedTree = true).assertDoesNotExist()
    }
}
