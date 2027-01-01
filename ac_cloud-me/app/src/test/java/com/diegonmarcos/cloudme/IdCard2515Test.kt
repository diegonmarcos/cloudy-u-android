package com.diegonmarcos.cloudme

import android.app.Application
import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.diegonmarcos.superapp.vcard.QrCode
import com.diegonmarcos.superapp.vcard.VCard
import com.diegonmarcos.superapp.vcard.VCardView
import com.diegonmarcos.superapp.vcard.VCards
import com.diegonmarcos.superapp.vcard.codes
import com.diegonmarcos.superapp.vcard.ids
import com.google.zxing.qrcode.decoder.Decoder
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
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

/**
 * #2515 the two universal ID cards of libs:vcard. They are public, and only with what the owner made public: the guard below reads
 * every string of `ids` and fails on anything shaped like a document number, a date, an MRZ, a picture or a typed phone. The one
 * exception is each card's own universal ID number (DNI/NIE, CPF), once, on its front.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w411dp-h891dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)   // text has its real size, so a field pushed off the card is red
class IdCard2515Test {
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
    private val dataset = """{"contact":{"tel":"+00 000 000 000"}}"""
    private fun edit(change: (JSONObject) -> Unit) = JSONObject(declaration).also(change).toString()
    private fun JSONObject.id(i: Int) = getJSONArray("ids").getJSONObject(i)
    private fun card(id: String, declared: String = declaration, data: String? = dataset) = VCards.ids(declared, data).single { it.id == id }
    private fun VCard.front() = identity!!.front.map { it.label to it.value }
    private fun VCard.back() = identity!!.back.associate { column -> column.title to column.fields.map { it.label to it.value } }

    private fun strings(node: Any?, key: String, out: MutableList<Pair<String, String>>) {
        when (node) {
            is JSONObject -> node.keys().forEach { strings(node.get(it), it, out) }
            is JSONArray -> (0 until node.length()).forEach { strings(node.get(it), key, out) }
            else -> out.add(key to node.toString())
        }
    }

    // the two numbers the owner made public: card to (label, shape)
    private val public = mapOf("id-es" to ("DNI / NIE" to Regex("[XYZ]\\d{7}[A-Z]|\\d{8}[A-Z]")), "id-br" to ("CPF" to Regex("\\d{3}\\.\\d{3}\\.\\d{3}-\\d{2}")))

    private fun leaks(declared: String): List<String> {
        val cards = JSONObject(declared).getJSONArray("ids")
        for (i in 0 until cards.length()) {
            val (label, shape) = public[cards.getJSONObject(i).getString("id")] ?: continue
            val front = cards.getJSONObject(i).getJSONArray("front")
            val at = (0 until front.length()).firstOrNull { front.getJSONObject(it).getString("label") == label && shape.matches(front.getJSONObject(it).getString("value")) }
            if (at != null) front.remove(at)
        }
        val found = ArrayList<Pair<String, String>>().also { strings(cards, "ids", it) }
        return found.filterNot { (key, value) ->
            when (key) {
                "frontMap", "backMap" -> value.matches(Regex("[MLZ0-9 .,-]+"))
                "accent", "stripe" -> value.matches(Regex("#[0-9A-F]{6}"))
                else -> !Regex("\\d{3,}|\\d{2}[./ -]\\d{2}[./ -]\\d{2}|<<|base64|data:").containsMatchIn(value)
            }
        }.map { it.first }
    }

    @Test fun `no number, date, MRZ, picture or typed phone is in the public ID declaration`() {
        assertEquals(emptyList<String>(), leaks(declaration))
        for (secret in listOf("X1234567", "18.07.1990", "P<BRA<<NAME", "data:image/png;base64,AAAA", "+00 000 000 000")) {
            val mutant = edit { it.id(0).getJSONArray("front").put(JSONObject().put("label", "x").put("value", secret)) }
            assertEquals(secret, listOf("value"), leaks(mutant))
        }
        // a second number under the allowed label, and one card's number on the other card, are still leaks
        for ((i, label, value) in listOf(Triple(0, "DNI / NIE", "X1234567L"), Triple(1, "CPF", "000.000.000-00"), Triple(0, "CPF", "000.000.000-00"))) {
            val mutant = edit { it.id(i).getJSONArray("front").put(JSONObject().put("label", label).put("value", value)) }
            assertEquals(label, listOf("value"), leaks(mutant))
        }
    }

    @Test fun `the cards hold the fields of the approved mocks that are public, and no other`() {
        val es = card("id-es")
        val dni = es.front().toMap().getValue("DNI / NIE")
        assertTrue(public.getValue("id-es").second.matches(dni))
        assertEquals(
            listOf(
                "Apellidos / Surname" to "COELHO MARCOS", "DNI / NIE" to dni, "Nombre / Name" to "DIEGO", "Nacionalidad / Nationality" to "ESP", "Ciudadanía / Citizenship" to "Español de Origen",
                "Servicio militar / Military" to "Teniente", "Idiomas / Languages" to "Português · Español · English",
            ),
            es.front(),
        )
        assertEquals(listOf("NÁUTICA", "RESIDENCIA · DE", "CONTACTO", "VISAS"), es.identity!!.back.map { it.title })
        assertEquals(listOf("Email" to "me@diegonmarcos.com", "Teléfono" to "+00 000 000 000"), es.back()["CONTACTO"])
        assertEquals("Diego Coelho Marcos", es.name)
        val br = card("id-br")
        val cpf = br.front().toMap().getValue("CPF")
        assertTrue(public.getValue("id-br").second.matches(cpf))
        assertEquals(listOf("Nome / Name" to "DIEGO NEPOMUCENO MARCOS", "CPF" to cpf, "Nacionalidade" to "BRASILEIRA", "Reservista" to "Tenente"), br.front())
        assertEquals(listOf("MILITAR", "CONTATO", "VISAS"), br.identity!!.back.map { it.title })
        // unserved: the phone draws no row, nothing stands in for it
        assertEquals(listOf("Email" to "me@diegonmarcos.com"), card("id-es", data = null).back()["CONTACTO"])
    }

    @Test fun `the residence flag shows only when it differs from the citizenship`() {
        assertEquals(listOf("eu", "es", "de"), card("id-es").identity!!.flags)
        assertEquals(listOf("br", "sp"), card("id-br").identity!!.flags)
        assertEquals(listOf("eu", "es"), card("id-es", edit { it.id(0).put("residence", "es") }).identity!!.flags)
    }

    @Test fun `visas list the proven permanent rights and count the tourist ones only from the dated dataset`() {
        val none = edit { it.getJSONObject("visas").put("asOf", "").put("counts", JSONObject()) }
        assertEquals(listOf("Permanent" to "none on file"), card("id-br", none).back()["VISAS"])
        val dated = edit {
            it.getJSONObject("visas").put("asOf", "2000-01-02").put("source", "test").put("counts", JSONObject().put("BR", JSONObject().put("visaFree", 7).put("onArrival", 3).put("eVisa", 2).put("eta", 1)))
            it.id(1).getJSONArray("permanent").put(JSONObject().put("country", "Testland").put("type", "permanent residence").put("since", "2000").put("until", "2001"))
        }
        assertEquals(
            listOf(
                "Testland · permanent residence" to "since 2000 · until 2001", "Tourist · Visa-free" to "7 destinations", "Tourist · On arrival" to "3 destinations",
                "Tourist · e-Visa" to "2 destinations", "Tourist · eTA" to "1 destinations", "Source · as of 2000-01-02" to "test",
            ),
            card("id-br", dated).back()["VISAS"],
        )
    }

    @Test fun `the VCards are what they were without the ID cards`() {
        val without = edit { it.remove("ids"); it.remove("visas") }
        assertEquals(VCards.parse(without, dataset), VCards.parse(declaration, dataset))
        assertEquals(listOf("professional", "personal"), VCards.parse(declaration, dataset).map { it.id })
    }

    @Test fun `every code is real and each Pers page names its card`() {
        for (id in listOf("id-es", "id-br")) {
            val card = card(id)
            val all = codes(card)
            assertEquals(3, all.size)
            for (code in all) assertEquals(code.value, Decoder().decode(QrCode.matrix(code.value)).text)
            val page = JSONArray(BuroLlcTestData.text("ac_cloud-me/data/ui/pers/pers-$id.json")).getJSONObject(0)
            assertEquals("vcard" to id, page.getString("kind") to page.getString("id"))
        }
    }

    @Test fun `the card draws its flags and a tap turns it to the codes and the visas`() {
        val card = card("id-es")
        compose.setContent { Column(Modifier.verticalScroll(rememberScrollState())) { VCardView(card) } }
        compose.onNodeWithTag("idcard:flag:de", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("Español de Origen", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText(card.front().toMap().getValue("DNI / NIE"), useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("Português · Español · English", useUnmergedTree = true).assertIsDisplayed()   // the last field
        compose.onNodeWithTag("vcard:id-es:download-all", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithTag("vcard:id-es:card").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("vcard:id-es:download-all", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("VISAS", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("idcard:flag:de", useUnmergedTree = true).assertDoesNotExist()
    }
}
