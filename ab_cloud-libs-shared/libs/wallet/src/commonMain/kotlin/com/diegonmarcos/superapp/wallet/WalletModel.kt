package com.diegonmarcos.superapp.wallet

import com.diegonmarcos.superapp.vcard.VCard
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

// #2528 the redesign's declarations (wallet.json `documents`, `account`, `home`) and every table its screens draw. Pure, so the
// field-parity test reads exactly what the screens show.

/** One row of a details table; [value] is what its Copy takes. */
data class DetailRow(val label: String, val value: String)

/** A document with no public specimen, drawn. */
data class DrawnDoc(val colors: List<String>, val head: String, val sub: String, val portrait: Boolean, val labels: List<String>)

/** One of the IDs tab's documents. [blur] is the portrait of the front image as left, top, width, height in percent. */
data class DocDecl(
    val id: String, val country: String, val type: String, val title: String, val scan: String, val records: List<String>,
    val kind: String, val front: String, val back: String, val blur: List<Int>, val drawn: DrawnDoc?,
    val from: Map<String, String>, val issuer: String, val extra: List<Pair<String, String>>,
)

data class QuickId(val label: String, val vcard: String, val document: String)

data class HomeDecl(val vcard: String, val defaultCard: String, val quickIds: List<QuickId>)

/** [banks] are the names the card's tagline lists. */
data class AccountDecl(val title: String, val card: String, val dataset: String, val rows: List<Triple<String, String, String>>, val banks: List<String> = emptyList())

private fun JsonElement?.obj() = this as? JsonObject ?: JsonObject(emptyMap())
private fun JsonElement?.list() = (this as? JsonArray).orEmpty()
private fun JsonElement?.str() = (this as? JsonPrimitive)?.content.orEmpty()

/** A dotted path into the served personal text (personal/qrcodes); blank = not served. Nothing stands in for it here. */
class PrivateValues(served: String?) {
    private val root = served?.let { runCatching { Json.parseToJsonElement(it).jsonObject }.getOrNull() }
    val loaded: Boolean get() = root != null
    operator fun get(path: String): String = path.split('.').fold(root as JsonElement?) { node, k -> node.obj()[k] }.str()
}

object WalletDecl {
    private fun root(walletJson: String) = Json.parseToJsonElement(walletJson).jsonObject

    fun documents(walletJson: String): List<DocDecl> = root(walletJson)["documents"].list().map { it.obj() }.map { d ->
        val image = d["image"].obj()
        val drawn = d["drawn"] as? JsonObject
        DocDecl(
            id = d["id"].str(), country = d["country"].str(), type = d["type"].str(), title = d["title"].str(), scan = d["scan"].str(),
            records = d["records"].list().map { it.str() }, kind = d["kind"].str(), front = image["front"].str(), back = image["back"].str(),
            blur = image["blur"].list().map { it.jsonPrimitive.int },
            drawn = drawn?.let { o ->
                DrawnDoc(o["colors"].list().map { it.str() }, o["head"].str(), o["sub"].str(), o["portrait"].str() == "true", o["labels"].list().map { it.str() })
            },
            from = d["from"].obj().mapValues { it.value.str() }, issuer = d["issuer"].str(),
            extra = d["extra"].list().map { it.jsonArray }.map { it[0].str() to it[1].str() },
        )
    }

    fun home(walletJson: String): HomeDecl {
        val h = root(walletJson)["home"].obj()
        return HomeDecl(h["vcard"].str(), h["defaultCard"].str(), h["quickIds"].list().map { it.obj() }.map { QuickId(it["label"].str(), it["vcard"].str(), it["document"].str()) })
    }

    fun account(walletJson: String): AccountDecl {
        val a = root(walletJson)["account"].obj()
        return AccountDecl(a["title"].str(), a["card"].obj()["id"].str(), a["dataset"].str(), a["rows"].list().map { it.jsonArray }.map { Triple(it[0].str(), it[1].str(), it[2].str()) }, a["card"].obj()["tagline"].str().split(" · "))
    }
}

const val NOT_LOADED = "(private, not loaded)"

/** The documents of one country ("all" = every one), narrowed to [types] when any is chosen. */
fun filterDocuments(documents: List<DocDecl>, country: String, types: Set<String>): List<DocDecl> =
    documents.filter { (country == "all" || it.country == country) && (types.isEmpty() || it.type in types) }

/** Stored id/doc records no declared document shows (an imported wallet.json): they keep their place on the IDs tab. */
fun undeclaredRecords(cards: List<WalletStore.Card>, documents: List<DocDecl>): List<WalletStore.Card> {
    val declared = documents.flatMap { it.records }.toSet()
    return idCards(cards, CountryFilter.All).filter { it.id !in declared }
}

/** The fields today's info panel lists for a document, with the names the table gives them. */
val mockFieldRows = listOf(
    "sex" to "Sex", "nationality" to "Nationality", "birth" to "Birth", "birthplace" to "Birthplace", "address" to "Address", "support" to "Support",
)

/**
 * The details table of [doc]: Document, Number, Issued, Expiry, Issuer, Holder, then its own fields. A value is the private one
 * (`documents.<id>.<field>`, else the declared path); with none, a stored record shows its seeded mock and says so by [NOT_LOADED] elsewhere.
 */
fun documentRows(doc: DocDecl, cards: List<WalletStore.Card>, holder: MockHolder, values: PrivateValues): List<DetailRow> {
    val records = doc.records.mapNotNull { id -> cards.firstOrNull { it.id == id } }
    val mock = records.firstOrNull()?.let { MockDocument.fields(it.kind, it.id, holder) + ("number" to it.number) }.orEmpty()
    fun value(field: String, path: String, fallback: String?) =
        values["documents.${doc.id}.$field"].ifBlank { if (path.isBlank()) "" else values[path] }.ifBlank { fallback ?: NOT_LOADED }
    val rows = mutableListOf(
        DetailRow("Document", doc.title),
        DetailRow("Number", value("number", doc.from["number"].orEmpty(), mock["number"])),
        DetailRow("Issued", value("issued", doc.from["issued"].orEmpty(), mock["issue"])),
        DetailRow("Expiry", value("expiry", doc.from["expiry"].orEmpty(), mock["expiry"])),
        DetailRow("Issuer", value("issuer", "", doc.issuer.ifBlank { mock["authority"] })),
        DetailRow("Holder", value("holder", "", mock["holder"] ?: "${holder.surnames}, ${holder.given}")),
    )
    val extra = doc.extra.map { (label, path) -> DetailRow(label, values[path].ifBlank { NOT_LOADED }) }
    rows += extra
    if (mock.isNotEmpty()) {
        rows += mockFieldRows.map { (key, label) -> DetailRow(label, values["documents.${doc.id}.$key"].ifBlank { mock.getValue(key) }) }
        rows += DetailRow("Authority", mock.getValue("authority"))
    }
    // a second stored record (the previous passport) keeps its number and dates
    records.drop(1).forEachIndexed { i, card ->
        val other = MockDocument.fields(card.kind, card.id, holder)
        rows += DetailRow("Number (${i + 2})", card.number)
        rows += DetailRow("Issued (${i + 2})", other.getValue("issue"))
        rows += DetailRow("Expiry (${i + 2})", other.getValue("expiry"))
    }
    return rows
}

/** True when [doc] shows at least one private value. */
fun documentLoaded(doc: DocDecl, values: PrivateValues): Boolean =
    (doc.from.values + doc.extra.map { it.second }).any { values[it].isNotBlank() }

/** Every field of a card: a VCard's name, titles and entries; an ID card's front and back fields, blood type and MRZ. */
fun vcardRows(card: VCard): List<DetailRow> {
    val face = card.identity
    if (face == null) {
        val rows = mutableListOf(DetailRow("Name", card.name))
        card.titles.forEachIndexed { i, t -> rows += DetailRow(if (i == 0) "Title" else "Title ${i + 1}", t) }
        rows += card.entries.map { DetailRow(if (it.kind == "icons") it.label else it.group.lowercase().replaceFirstChar(Char::uppercase), it.value) }
        return rows
    }
    val rows = face.front.map { DetailRow(it.label, it.value) }.toMutableList()
    face.back.forEach { column -> rows += column.fields.map { DetailRow("${column.title} · ${it.label}", it.value) } }
    if (face.blood.isNotBlank()) rows += DetailRow("Blood type", face.blood)
    face.mrz.forEachIndexed { i, line -> rows += DetailRow("MRZ ${i + 1}", line) }
    return rows
}

fun copyAll(rows: List<DetailRow>): String = rows.joinToString("\n") { "${it.label}: ${it.value}" }

/** The account's rows: the private value (`account.<key>`), else the declared placeholder. */
fun accountRows(account: AccountDecl, values: PrivateValues): List<DetailRow> =
    account.rows.map { (label, key, mock) -> DetailRow(label, values["${account.dataset}.$key"].ifBlank { mock }) }

/** The EPC069-12 SEPA credit transfer code of the account. */
fun epcPayload(account: AccountDecl, values: PrivateValues): String {
    val rows = account.rows.map { it.second }.zip(accountRows(account, values).map { it.value }).toMap()
    return listOf("BCD", "002", "1", "SCT", rows["bic"].orEmpty(), rows["holder"].orEmpty(), rows["iban"].orEmpty().replace(" ", ""), "", "", "", "").joinToString("\n")
}

/** A one-page text PDF, ASCII only (other Latin-1 letters as octal escapes), so the same string is the file and the share. */
fun textPdf(title: String, rows: List<DetailRow>): String {
    fun escaped(s: String) = s.map { c ->
        when {
            c == '(' || c == ')' || c == '\\' -> "\\$c"
            c.code in 32..126 -> c.toString()
            c.code in 160..255 -> "\\" + c.code.toString(8)
            c == '·' -> "-"
            else -> "?"
        }
    }.joinToString("")
    val content = buildString {
        append("BT /F1 16 Tf 50 790 Td (${escaped(title)}) Tj /F1 10 Tf 0 -12 Td\n")
        rows.take(48).forEach { append("0 -15 Td (${escaped(it.label + ": " + it.value)}) Tj\n") }
        append("ET")
    }
    val objects = listOf(
        "<< /Type /Catalog /Pages 2 0 R >>",
        "<< /Type /Pages /Kids [3 0 R] /Count 1 >>",
        "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Resources << /Font << /F1 4 0 R >> >> /Contents 5 0 R >>",
        "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding >>",
        "<< /Length ${content.length} >>\nstream\n$content\nendstream",
    )
    val out = StringBuilder("%PDF-1.4\n")
    val offsets = objects.mapIndexed { i, body ->
        val at = out.length
        out.append("${i + 1} 0 obj\n$body\nendobj\n")
        at
    }
    val xref = out.length
    out.append("xref\n0 ${objects.size + 1}\n0000000000 65535 f \n")
    offsets.forEach { out.append(it.toString().padStart(10, '0') + " 00000 n \n") }
    out.append("trailer\n<< /Size ${objects.size + 1} /Root 1 0 R >>\nstartxref\n$xref\n%%EOF\n")
    return out.toString()
}

private val months = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")

/** Year, month, day of a served date (DD/MM/YYYY, DD MM YYYY, DD.MM.YYYY, YYYY-MM-DD, DD MON YYYY); null when it is not one. */
fun parseDate(text: String): Triple<Int, Int, Int>? {
    val parts = text.trim().split(Regex("[ ./-]+")).filter { it.isNotEmpty() }
    if (parts.size < 3) return null
    fun month(s: String) = s.toIntOrNull() ?: months.indexOf(s.take(3).lowercase()).takeIf { it >= 0 }?.plus(1)
    val iso = parts[0].length == 4
    val year = (if (iso) parts[0] else parts.last()).toIntOrNull() ?: return null
    val day = (if (iso) parts[2] else parts[0]).toIntOrNull() ?: return null
    val month = month(parts[1]) ?: return null
    return if (year > 1900 && month in 1..12 && day in 1..31) Triple(year, month, day) else null
}

/** The documents whose served expiry is within a year of [today] (or past), with the months left; mock dates never warn. */
fun expiring(documents: List<DocDecl>, values: PrivateValues, today: Triple<Int, Int, Int>): List<Pair<DocDecl, Int>> = documents.mapNotNull { doc ->
    val served = values["documents.${doc.id}.expiry"].ifBlank { doc.from["expiry"]?.let { values[it] }.orEmpty() }
    val (y, m, d) = parseDate(served) ?: return@mapNotNull null
    val left = (y - today.first) * 12 + (m - today.second) - (if (d < today.third) 1 else 0)
    if (left < 12) doc to left else null
}.sortedBy { it.second }

private fun two(n: Int) = n.toString().padStart(2, '0')

/** A calendar file of one ticket; [start] is "YYYYMMDDTHHMMSS", local time. */
fun ics(id: String, title: String, place: String, start: String): String {
    fun text(s: String) = s.replace("\\", "\\\\").replace(",", "\\,").replace(";", "\\;")
    return listOf(
        "BEGIN:VCALENDAR", "VERSION:2.0", "PRODID:-//cloud-wallet//EN", "BEGIN:VEVENT", "UID:$id@cloud-wallet", "DTSTAMP:$start",
        "DTSTART:$start", "SUMMARY:${text(title)}", "LOCATION:${text(place)}", "END:VEVENT", "END:VCALENDAR",
    ).joinToString("\r\n", postfix = "\r\n")
}

fun icsStamp(year: Int, month: Int, day: Int, time: String): String = "$year${two(month)}${two(day)}T${time.replace(":", "")}00"
