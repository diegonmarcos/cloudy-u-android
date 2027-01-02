package com.diegonmarcos.cloudme

import android.app.Application
import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.height
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.diegonmarcos.superapp.vcard.MOCK_DOC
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
 * #2515 the two universal ID cards of libs:vcard (Cloud Me and Cloud Wallet draw this one declaration). The public side holds every
 * field of the approved mocks with a mock value only: the guard is the parity with the mocks, slot by slot. Real values come only
 * from the served private dataset.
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
    private val dataset = """{"contact":{"tel":"+00 000 000 000"},"ids":{"es":"served-es","br":"served-br"}}"""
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

    // The approved mocks (cloud-me-pvt-tasks #2515, 2515-mock-es-v4.html and 2515-mock-br-v4.html), front and back, as "label|from|value|append".
    // `from` empty = a public value; else the value is the mock's placeholder and the real one is only in the served private dataset.
    private val esFront = listOf(
        "Apellidos / Surname||COELHO MARCOS",
        "Nombre / Name||DIEGO",
        "Sexo / Sex|idFields.es.sex|X",
        "Nacionalidad / Nationality||ESP",
        "Fecha nacimiento / Birth|idFields.es.birthDate|DD MM YYYY",
        "Ciudadanía / Citizenship||Español de Origen",
        "Servicio militar / Military||Teniente|idFields.es.militaryId",
        "DNI / NIE|ids.es|X0000000T",
        "Validez / Expiry|idFields.es.expiry|DD MM YYYY",
        "Núm. soporte / Doc. no.|idFields.es.support|XXX000000",
        "CAN|idFields.es.can|000000",
        "Expedición / Issued|idFields.es.issued|DD MM YYYY",
        "Equipo / Office|idFields.es.office|00000X0X0",
        "Idiomas / Languages||Português · Español · English",
    )
    private val esBack = listOf(
        "DNI · DOMICILIO" to listOf(
            "Lugar nacim.|idFields.es.birthPlace|Ciudad, Provincia",
            "Hijo de|idFields.es.parents|PADRE / MADRE",
            "Domicilio ES · padrón|idFields.es.address|Calle 00, Ciudad",
            "Municipio|idFields.es.municipality|Ciudad · Provincia",
            "Alta padrón|idFields.es.padronSince|DD MM YYYY",
        ),
        "RESIDENCIA · DE" to listOf(
            "Wohnsitz · Anmeldung|idFields.es.residenceAddress|Straße 00, Berlin",
            "Angemeldet seit|idFields.es.anmeldungDate|DD MM YYYY",
            "Steuer-ID|idFields.es.steuerId|00 000 000 000",
            "Sozialvers.-Nr.|idFields.es.svNumber|00 000000 X 000",
            "Krankenkasse|idFields.es.kvnr|KVNR X000000000",
        ),
        "PASAPORTE" to listOf(
            "Número|idFields.es.passportNumber|XXX000000",
            "Tipo · Código|idFields.es.passportType|X · XXX",
            "Expedición|idFields.es.passportIssued|DD MM YYYY",
            "Caducidad|idFields.es.passportExpiry|DD MM YYYY",
        ),
        "CONDUCIR" to listOf(
            "Número|idFields.es.drivingNumber|00000000X",
            "Categorías|idFields.es.drivingCategories|XX · XX",
            "Expedición|idFields.es.drivingIssued|DD MM YYYY",
            "Caducidad|idFields.es.drivingExpiry|DD MM YYYY",
        ),
        "NÁUTICA" to listOf(
            "Título||PER",
            "Número|idFields.es.boatNumber|00000000X",
            "Expedición|idFields.es.boatIssued|DD MM YYYY",
            "Caducidad|idFields.es.boatExpiry|DD MM YYYY",
        ),
        "SANIDAD · FISCAL" to listOf(
            "NASS|idFields.es.nass|00/00000000/00",
            "T. sanitaria|idFields.es.healthCard|XXXX000000000",
            "NIF|idFields.es.nif|00000000X",
            "EHIC · TSE|idFields.es.ehic|80724 0000000000",
            "EHIC validez|idFields.es.ehicExpiry|MM/YY",
            "COVID cert|idFields.es.covidCert|V · 0 doses · YYYY",
        ),
        "EDUCACIÓN" to listOf(
            "Título|idFields.es.degree|Título",
            "Universidad|idFields.es.university|Universidad · año",
            "Homologación ES|idFields.es.homologation|Nº · DD MM YYYY",
            "École 42|idFields.es.school42|Ciudad · cursus",
        ),
        "CONTACTO" to listOf(
            "Email||me@diegonmarcos.com",
            "Teléfono|contact.tel|",
            "Emergencia|idFields.es.emergencyName|Nombre",
            "Tel. emerg.|idFields.es.emergencyTel|+00 000 000",
        ),
    )
    private val brFront = listOf(
        "Nome / Name||DIEGO NEPOMUCENO MARCOS",
        "Sexo / Sex|idFields.br.sex|X",
        "Nacionalidade||BRASILEIRA",
        "Data de nascimento|idFields.br.birthDate|DD/MM/AAAA",
        "Naturalidade|idFields.br.birthPlace|Cidade / UF",
        "Filiação · Pai / Mãe|idFields.br.parents|NOME DO PAI · NOME DA MÃE",
        "CPF · Nº CIN|ids.br|000.000.000-00",
        "Validade / Expiry|idFields.br.expiry|DD/MM/AAAA",
        "RG nº · Órgão/UF|idFields.br.rg|00.000.000-0 · SSP/UF",
        "Expedição / Issued|idFields.br.rgIssued|DD/MM/AAAA",
        "Local de emissão|idFields.br.rgPlace|Cidade / UF",
        "Reservista||Tenente|idFields.br.reservista",
    )
    private val brBack = listOf(
        "ORIGEM · CERTIDÃO" to listOf(
            "Cartório|idFields.br.registry|Nome · Cidade/UF",
            "Livro · Folha|idFields.br.book|A-000 · 000",
            "Termo / Matrícula|idFields.br.term|000000",
            "Estado civil|idFields.br.civilStatus|ESTADO CIVIL",
        ),
        "PASSAPORTE" to listOf(
            "Número|idFields.br.passportNumber|XX000000",
            "Tipo · País|idFields.br.passportType|X · XXX",
            "Expedição|idFields.br.passportIssued|DD/MM/AAAA",
            "Validade|idFields.br.passportExpiry|DD/MM/AAAA",
        ),
        "CNH" to listOf(
            "Registro|idFields.br.cnhNumber|00000000000",
            "Categoria|idFields.br.cnhCategory|XX",
            "1ª habilitação|idFields.br.cnhFirst|DD/MM/AAAA",
            "Validade|idFields.br.cnhExpiry|DD/MM/AAAA",
        ),
        "ELEITOR · MILITAR" to listOf(
            "Título|idFields.br.voterId|000000000000",
            "Zona · Seção|idFields.br.voterZone|000 · 0000",
            "Reservista|idFields.br.reservista|Nº 000000",
            "Patente||Tenente",
        ),
        "SAÚDE · TRABALHO" to listOf(
            "CNS (SUS)|idFields.br.cns|000000000000000",
            "PIS/NIS|idFields.br.pis|00000000000",
            "CTPS|idFields.br.ctps|0000000/000",
            "Tipo sanguíneo|idFields.br.bloodType|X+",
            "CIVP · febre amarela|idFields.br.civp|DD/MM/AAAA",
        ),
        "EDUCAÇÃO · PROFISSÃO" to listOf(
            "Graduação|idFields.br.degree|Curso",
            "Instituição|idFields.br.university|Universidade · ano",
            "CREA / CONFEA|idFields.br.crea|Nº 0000000000 · UF",
            "Diploma · apostila|idFields.br.diploma|Nº · DD/MM/AAAA",
        ),
        "CONTATO" to listOf(
            "Email||me@diegonmarcos.com",
            "Telefone|contact.tel|",
            "Emergência|idFields.br.emergencyName|Nome",
            "Tel. emerg.|idFields.br.emergencyTel|+00 00 0000",
        ),
    )
    // the nine document codes of each v4 mock
    private val docs = mapOf(
        "id-es" to listOf("Verificar|idFields.es.docVerify", "Nacimiento|idFields.es.docBirth", "Pasaporte|idFields.es.docPassport", "Conducir|idFields.es.docLicence", "Náutica|idFields.es.docBoat", "Sanidad|idFields.es.docHealth", "EHIC|idFields.es.docEhic", "Anmeldung|idFields.es.docAnmeldung", "Título|idFields.es.docDegree"),
        "id-br" to listOf("Verificar|idFields.br.docVerify", "Certidão|idFields.br.docBirth", "Passaporte|idFields.br.docPassport", "CNH|idFields.br.docLicence", "Eleitor|idFields.br.docVoter", "SUS|idFields.br.docHealth", "Reservista|idFields.br.docReservist", "CIVP|idFields.br.docCivp", "Diploma|idFields.br.docDegree"),
    )
    private val spec = mapOf("id-es" to (esFront to esBack), "id-br" to (brFront to brBack))
    private val mrz = mapOf(
        "id-es" to listOf("idFields.es.mrz1|IDESPXXX000000000X<<<<<<<<<<<<", "idFields.es.mrz2|YYMMDD0M311231ESP<<<<<<<<<<<0", "idFields.es.mrz3|APELLIDOS<<NOMBRE<<<<<<<"),
        "id-br" to listOf("idFields.br.mrz1|IDBRA000000000<0000000000000<<<<<<", "idFields.br.mrz2|YYMMDD0M311231BRA<<<<<<<<<<<0", "idFields.br.mrz3|SOBRENOME<<NOME<<<<<<<"),
    )

    private fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }
    private fun line(f: JSONObject) = f.getString("label") + "|" + f.optString("from") + "|" + f.optString("value") + (f.optString("append").takeIf { it.isNotEmpty() }?.let { "|$it" } ?: "")

    /** Every slot of the declaration that differs from the approved mocks, and any other string shaped like a secret. */
    private fun leaks(declared: String): List<String> {
        val bad = ArrayList<String>()
        for (card in JSONObject(declared).getJSONArray("ids").objects()) {
            val id = card.getString("id")
            val (front, back) = spec.getValue(id)
            if (card.getJSONArray("front").objects().map(::line) != front) bad.add("$id front")
            if (card.getJSONArray("back").objects().map { c -> c.getString("title") to c.getJSONArray("fields").objects().map(::line) } != back) bad.add("$id back")
            if (card.getJSONArray("mrz").objects().map { it.getString("from") + "|" + it.getString("value") } != mrz.getValue(id)) bad.add("$id mrz")
            if (card.getJSONObject("blood").getString("value") != "X+") bad.add("$id blood")
            if (card.getJSONArray("docs").objects().map(::line) != docs.getValue(id).map { "$it|URL" }) bad.add("$id docs")
            listOf("front", "back", "mrz", "blood", "docs").forEach(card::remove)
            val found = ArrayList<Pair<String, String>>().also { strings(card, "ids", it) }
            found.filterNot { (key, value) ->
                when (key) {
                    "accent", "stripe" -> value.matches(Regex("#[0-9A-F]{6}"))
                    else -> !Regex("\\d{3,}|\\d{2}[./ -]\\d{2}[./ -]\\d{2}|<<|base64|data:").containsMatchIn(value)
                }
            }.forEach { bad.add("$id ${it.first}") }
        }
        return bad
    }

    /** Every `from` path of a card, each served with [value] of it. */
    private fun served(value: (path: String, mock: String) -> String = { path, _ -> "served:$path" }): String {
        val root = JSONObject().put("schemaVersion", 1)
        fun put(path: String, mock: String) {
            val keys = path.split('.')
            var node = root
            for (k in keys.dropLast(1)) node = node.optJSONObject(k) ?: JSONObject().also { node.put(k, it) }
            node.put(keys.last(), value(path, mock))
        }
        for ((_, card) in spec) (card.first + card.second.flatMap { it.second }).map { it.split('|') }.filter { it[1].isNotEmpty() }.forEach { put(it[1], it[2]) }
        for ((_, card) in spec) card.first.map { it.split('|') }.filter { it.size == 4 }.forEach { put(it[3], "number") }
        for (lines in mrz.values) lines.forEach { put(it.substringBefore('|'), it.substringAfter('|')) }
        for (cc in listOf("es", "br")) put("idFields.$cc.blood", "X+")
        for (list in docs.values) list.forEach { put(it.substringAfter('|'), "https://example.invalid/vault/" + it.substringAfter('|')) }
        return root.toString()
    }

    @Test fun `the declaration is the approved mocks, field by field, with only mocks for private values`() {
        assertEquals(emptyList<String>(), leaks(declaration))
        // a real-shaped value in ANY private slot, or an extra public field, is a leak
        for (i in 0..1) {
            val card = JSONObject(declaration).id(i)
            val slots = card.getJSONArray("front").objects() + card.getJSONArray("back").objects().flatMap { it.getJSONArray("fields").objects() }
            for (n in slots.indices.filter { slots[it].has("from") }) {
                val mutant = edit { d ->
                    val c = d.id(i)
                    (c.getJSONArray("front").objects() + c.getJSONArray("back").objects().flatMap { it.getJSONArray("fields").objects() })[n].put("value", "X1234567")
                }
                assertTrue(slots[n].getString("label"), leaks(mutant).isNotEmpty())
            }
            for (key in listOf("signature", "micro")) assertTrue(key, leaks(edit { it.id(i).put(key, "18.07.1990") }).isNotEmpty())
            assertTrue(leaks(edit { it.id(i).getJSONArray("front").put(JSONObject().put("label", "x").put("value", "y")) }).isNotEmpty())
        }
    }

    @Test fun `with every field served the card shows every field of the mock, in its order, and no mock`() {
        val data = served()
        for ((id, card) in spec) {
            val shown = card(id, data = data)
            fun want(line: String) = line.split('|').let { p -> p[0] to (if (p[1].isEmpty()) p[2] else "served:${p[1]}") + if (p.size == 4) " · served:${p[3]}" else "" }
            assertEquals(card.first.map(::want), shown.front())
            val back = shown.identity!!.back
            val titles = card.second.map { it.first }
            assertEquals(titles.dropLast(1) + (if (id == "id-es") "VISAS · ES PASSPORT" else "VISTOS · BR PASSPORT") + titles.last(), back.map { it.title })
            assertEquals(card.second.map { it.second.map(::want) }, back.filterNot { it.title.startsWith("VIS") }.map { c -> c.fields.map { it.label to it.value } })
            assertEquals(mrz.getValue(id).map { "served:" + it.substringBefore('|') }, shown.identity!!.mrz)
            assertEquals("served:idFields.${id.substringAfter('-')}.blood", shown.identity!!.blood)
        }
    }

    @Test fun `until the sync serves a field the card draws its public mock, every slot of the approved mock in its order`() {
        // owner order: the card is the approved mock with default mock data; each user's own data replaces it slot by slot
        val empty = """{"ids":{},"idFields":{"es":{},"br":{}}}"""
        for ((id, card) in spec) {
            for (data in listOf(empty, null)) {
                val shown = card(id, data = data)
                assertEquals(card.first.map { it.split('|') }.map { p -> (if (p[1].isEmpty()) p[0] else p[0] + " · MOCK") to p[2] }, shown.front())
                val back = card.second.map { (title, lines) -> title to lines.map { it.split('|') }.filter { it[2].isNotEmpty() || it[1].isEmpty() }.map { it[0] to it[2] }.filter { it.second.isNotEmpty() } }
                assertEquals(back, shown.identity!!.back.filterNot { it.title.startsWith("VIS") }.map { c -> c.title to c.fields.map { it.label to it.value } })
                assertEquals(mrz.getValue(id).map { it.substringAfter('|') }, shown.identity!!.mrz)
                assertEquals("X+", shown.identity!!.blood)
                assertEquals(docs.getValue(id).map { it.substringBefore('|') to MOCK_DOC + it.substringAfter('|') }, shown.identity!!.docs.map { it.label to it.value })
            }
            // one served slot replaces only its own mock
            val path = card.second.first().second.first().split('|')[1]
            val (cc, key) = path.removePrefix("idFields.").split('.')
            val one = card(id, data = """{"idFields":{"$cc":{"$key":"served-one"}}}""")
            assertEquals("served-one", one.identity!!.back.first().fields.first().value)
            assertEquals(card.second.first().second[1].split('|')[2], one.identity!!.back.first().fields[1].value)
        }
    }

    @Test fun `both backs count the tourist visas of their own passport from the dated dataset`() {
        val visas = JSONObject(declaration).getJSONObject("visas")
        for ((id, passport) in listOf("id-es" to "ES", "id-br" to "BR")) {
            val counts = visas.getJSONObject("counts").getJSONObject(passport)
            fun n(key: String) = "${counts.getInt(key)} destinations"
            assertEquals(
                listOf(
                    "Permanent" to "none on file", "Tourist · visa-free" to n("visaFree"), "Tourist · on arrival" to n("onArrival"), "Tourist · e-visa" to n("eVisa"),
                    "Tourist · ETA" to n("eta"), "Source · as of ${visas.getString("asOf")}" to "Passport Index dataset",
                ),
                card(id).identity!!.back.single { it.title.startsWith("VIS") }.fields.map { it.label to it.value },
            )
        }
    }

    /** One node's pixels: the window drawn into a software bitmap (captureToImage() waits for a hardware redraw Robolectric never delivers), cropped to the node. */
    private fun pixels(tag: String): android.graphics.Bitmap {
        compose.waitForIdle()
        var full: android.graphics.Bitmap? = null
        compose.runOnUiThread {
            val v = compose.activity.window.decorView
            full = android.graphics.Bitmap.createBitmap(v.width.coerceAtLeast(1), v.height.coerceAtLeast(1), android.graphics.Bitmap.Config.ARGB_8888)
            v.draw(android.graphics.Canvas(full!!))
        }
        val b = compose.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInWindow
        return android.graphics.Bitmap.createBitmap(full!!, kotlin.math.round(b.left).toInt(), kotlin.math.round(b.top).toInt(), kotlin.math.round(b.width).toInt(), kotlin.math.round(b.height).toInt())
    }

    @Config(qualifiers = "+xxxhdpi")   // four pixels a dp: each of the thirteen stripes is several pixels tall
    @Test fun `the Sao Paulo flag is the state flag of the approved mock - stripes from black, a red canton with a white disc`() {
        val card = card("id-br")
        compose.setContent { Column(Modifier.verticalScroll(rememberScrollState())) { VCardView(card) } }
        val px = pixels("idcard:flag:sp")
        fun at(x: Float, y: Float) = androidx.compose.ui.graphics.Color(px.getPixel((x * (px.width - 1)).toInt(), (y * (px.height - 1)).toInt()))
        fun near(c: androidx.compose.ui.graphics.Color, r: Float, g: Float, b: Float) = kotlin.math.abs(c.red - r) + kotlin.math.abs(c.green - g) + kotlin.math.abs(c.blue - b) < 0.25f
        assertTrue("canton corner is red", near(at(0.03f, 0.03f), 0xE0 / 255f, 0x1E / 255f, 0x2B / 255f))
        assertTrue("the map of Brazil is blue in the disc", near(at(0.23f, 0.27f), 0f, 0x27 / 255f, 0x76 / 255f))
        assertTrue("the disc is white round the map", near(at(0.23f, 0.115f), 1f, 1f, 1f))
        assertTrue("a gold star in the canton", near(at(0.06f, 0.08f), 1f, 0xCC / 255f, 0x29 / 255f))
        assertTrue("first stripe is black", near(at(0.97f, 1.5f / 26), 0f, 0f, 0f))
        assertTrue("second stripe is white", near(at(0.97f, 3f / 26), 1f, 1f, 1f))
        assertTrue("last stripe is black", near(at(0.5f, 0.985f), 0f, 0f, 0f))
    }

    @Config(qualifiers = "+xxxhdpi")
    @Test fun `the Sao Paulo city flag is the approved mock - the open red cross toward the hoist, flared ends, the disc with the arms`() {
        val card = card("id-br")
        compose.setContent { Column(Modifier.verticalScroll(rememberScrollState())) { VCardView(card) } }
        val px = pixels("idcard:flag:sp-city")
        fun at(x: Float, y: Float) = androidx.compose.ui.graphics.Color(px.getPixel((x * (px.width - 1)).toInt(), (y * (px.height - 1)).toInt()))
        fun near(c: androidx.compose.ui.graphics.Color, r: Float, g: Float, b: Float) = kotlin.math.abs(c.red - r) + kotlin.math.abs(c.green - g) + kotlin.math.abs(c.blue - b) < 0.25f
        val red = Triple(0xD5 / 255f, 0x2B / 255f, 0x1E / 255f)
        assertTrue("the field is white", near(at(0.03f, 0.03f), 1f, 1f, 1f) && near(at(0.75f, 0.25f), 1f, 1f, 1f))
        assertTrue("the upper band of the fly arm is red", near(at(0.75f, 0.43f), red.first, red.second, red.third))
        assertTrue("the arm is open: white between its bands", near(at(0.75f, 0.5f), 1f, 1f, 1f))
        assertTrue("the fly arm ends in a flare", near(at(0.985f, 0.38f), red.first, red.second, red.third))
        assertTrue("the top arm ends in a flare", near(at(0.2f, 0.01f), red.first, red.second, red.third))
        assertTrue("the disc carries the red shield", near(at(0.3125f, 0.52f), 0xC8 / 255f, 0x10 / 255f, 0x2E / 255f))
    }

    @Test fun `the residence flag shows only when it differs from the citizenship`() {
        assertEquals(listOf("eu", "es", "de"), card("id-es").identity!!.flags)
        assertEquals(listOf("br", "sp", "sp-city"), card("id-br").identity!!.flags)
        assertEquals(listOf("eu", "es"), card("id-es", edit { it.id(0).put("residence", "es") }).identity!!.flags)
    }

    @Test fun `a proven permanent right is listed`() {
        val dated = edit { it.id(1).getJSONArray("permanent").put(JSONObject().put("country", "Testland").put("type", "permanent residence").put("since", "2000").put("until", "2001")) }
        assertEquals("Testland · permanent residence" to "since 2000 · until 2001", card("id-br", dated).identity!!.back.single { it.title.startsWith("VIS") }.fields.first().let { it.label to it.value })
    }

    @Test fun `a served document is a real code on the card, and an unserved one is none`() {
        val data = served()
        for ((id, list) in docs) {
            val want = list.map { it.substringBefore('|') to "served:" + it.substringAfter('|') }
            val all = codes(card(id, data = data)).filter { it.section == "document" }
            assertEquals(want, all.map { it.label to it.value })
            for (code in all) assertEquals(code.value, Decoder().decode(QrCode.matrix(code.value)).text)
            // not served: the mock row of the same nine codes, each naming its slot, none a real address
            assertEquals(list.map { it.substringBefore('|') to MOCK_DOC + it.substringAfter('|') }, codes(card(id, data = null)).filter { it.section == "document" }.map { it.label to it.value })
        }
    }

    @Test fun `each side draws its generated map, Spain and Germany marked and Sao Paulo city behind the BR back`() {
        val root = JSONObject(declaration)
        val maps = root.getJSONObject("maps")
        assertEquals(setOf("europe", "spain", "south-america", "sao-paulo"), maps.keys().asSequence().toSet())
        for (name in maps.keys()) for (layer in maps.getJSONArray(name).objects()) assertTrue(name, layer.getString("d").matches(Regex("[MLZhv0-9.,-]+")))
        assertEquals(listOf("europe" to "spain", "south-america" to "sao-paulo"), root.getJSONArray("ids").objects().map { it.getString("frontMap") to it.getString("backMap") })
        val es = card("id-es").identity!!
        val br = card("id-br").identity!!
        assertEquals(listOf(0xFFAA151B, 0xFF444444), es.frontMap.mapNotNull { it.color })   // Spain red, Germany grey
        assertEquals(1, br.backMap.size)   // the city alone: no Brazil map, no inset
        // a real outline, not a dozen hand-drawn points
        for (map in listOf(es.frontMap, es.backMap, br.frontMap, br.backMap)) assertTrue(map.sumOf { layer -> layer.d.count { it == 'L' } } > 60)
    }

    @Test fun `the VCards are what they were without the ID cards`() {
        val without = edit { it.remove("ids"); it.remove("visas"); it.remove("maps") }
        assertEquals(VCards.parse(without, dataset), VCards.parse(declaration, dataset))
        assertEquals(listOf("professional", "personal"), VCards.parse(declaration, dataset).map { it.id })
    }

    @Test fun `every code is real and each Pers page names its card`() {
        for (id in listOf("id-es", "id-br")) {
            val card = card(id)
            val all = codes(card)
            assertEquals(3, all.count { it.section != "document" })
            assertEquals(9, all.count { it.section == "document" })
            for (code in all) assertEquals(code.value, Decoder().decode(QrCode.matrix(code.value)).text)
            val page = JSONArray(BuroLlcTestData.text("ac_cloud-me/data/ui/pers/pers-$id.json")).getJSONObject(0)
            assertEquals("vcard" to id, page.getString("kind") to page.getString("id"))
        }
    }

    @Test fun `the flags sit on one baseline, the residence one smaller, every front field fits, and a tap turns the card`() {
        // the mock's placeholders are as long as real values
        val card = card("id-es", data = served { _, mock -> mock })
        compose.setContent { Column(Modifier.verticalScroll(rememberScrollState())) { VCardView(card) } }
        fun flag(code: String) = compose.onNodeWithTag("idcard:flag:$code", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val (eu, es, de) = listOf(flag("eu"), flag("es"), flag("de"))
        assertEquals(es.height.value, eu.height.value, 0.5f)
        assertEquals(es.height.value * 0.6f, de.height.value, 1f)
        assertEquals(es.bottom.value, eu.bottom.value, 0.5f)
        assertEquals(es.bottom.value, de.bottom.value, 0.5f)
        assertEquals((es.left - eu.right).value, (de.left - es.right).value, 0.5f)
        // measured before the flip: the node carries the rotation, so turned it reports the mirrored corner
        val face = compose.onNodeWithTag("vcard:id-es:card").getUnclippedBoundsInRoot()
        val bottom = face.bottom.value
        for (field in card.identity!!.front) {
            val at = compose.onNodeWithText(field.label.uppercase(), useUnmergedTree = true).getUnclippedBoundsInRoot()
            assertTrue("${field.label} is off the card", at.bottom.value + 12f < bottom)
        }
        compose.onNodeWithText("Português · Español · English", useUnmergedTree = true).assertIsDisplayed()   // the last field
        compose.onNodeWithTag("vcard:id-es:download-all", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithTag("vcard:id-es:card").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("vcard:id-es:download-all", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("VISAS · ES PASSPORT", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("idcard:flag:de", useUnmergedTree = true).assertDoesNotExist()
        // the back: nine document codes in one row, every column side by side, nothing past the card
        val codes = codes(card).filter { it.section == "document" }.map { compose.onNodeWithTag("vcard:id-es:${it.file}", useUnmergedTree = true).getUnclippedBoundsInRoot() }
        assertEquals(9, codes.size)
        val columns = card.identity!!.back.map { compose.onNodeWithTag("idcard:column:${it.title}", useUnmergedTree = true).getUnclippedBoundsInRoot() }
        for ((kind, row) in listOf("code" to codes, "column" to columns)) {
            for (at in row) {
                assertEquals("$kind not in one row", row.first().top.value, at.top.value, 0.5f)
                assertTrue("$kind off the card", at.left.value >= face.left.value && at.right.value <= face.right.value && at.bottom.value <= face.bottom.value)
            }
        }
    }
}
