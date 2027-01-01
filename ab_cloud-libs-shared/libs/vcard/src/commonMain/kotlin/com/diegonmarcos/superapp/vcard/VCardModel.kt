package com.diegonmarcos.superapp.vcard

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** One value of a card: what a row shows, its QR encodes and Copy takes. [group] is the field it sits under. */
data class VCardEntry(val section: String, val group: String, val label: String, val value: String, val kind: String, val icon: String) {
    /** What Open opens; blank = nothing to open (a plain text value). */
    val link: String
        get() = when (kind) {
            "email" -> "mailto:$value"
            "phone" -> "tel:" + value.filterNot { it.isWhitespace() }
            "address" -> "https://www.openstreetmap.org/search?query=" + encode(value)
            "url", "icons" -> value
            else -> ""
        }

    val shown: String get() = value.removePrefix("https://").removePrefix("www.").removeSuffix("/")
}

data class VCardSection(val id: String, val title: String, val entries: List<VCardEntry>)

data class VCardIcon(val color: Long, val path: String)

data class VCard(
    val id: String, val label: String, val title: String, val palette: List<Long>,
    val given: String, val family: String, val titles: List<String>, val work: Boolean,
    val sections: List<VCardSection>, val address: List<String>, val icons: Map<String, VCardIcon>,
    val identity: IdFace? = null,   // #2515 set = an ID card (see IdCards.kt)
) {
    val name: String get() = "$given $family"
    val entries: List<VCardEntry> get() = sections.flatMap { it.entries }

    /** The whole contact, vCard 3.0: what the front QR holds (saved with no network) and contact.vcf. */
    val vcf: String
        get() = buildString {
            append("BEGIN:VCARD\r\nVERSION:3.0\r\n")
            append("N:${escape(family)};${escape(given)};;;\r\nFN:${escape(name)}\r\n")
            if (work && titles.isNotEmpty()) append("TITLE:${escape(titles[0])}\r\n")
            if (work && titles.size > 1) append("ROLE:${escape(titles[1])}\r\n")
            for (e in entries) when (e.kind) {
                "email" -> append("EMAIL;TYPE=${if (work) "WORK" else "PERSONAL"}:${e.value}\r\n")
                "phone" -> append("TEL;TYPE=CELL:${e.value}\r\n")
                "address" -> {
                    val parts = if (address.isNotEmpty()) address else listOf("", e.value.substringBefore(", "), "", "", e.value.substringAfter(", ", ""))
                    append("ADR;TYPE=${if (work) "WORK" else "HOME"}:;;${parts.joinToString(";") { escape(it) }}\r\n")
                }
                "birthday" -> append("BDAY:${e.value}\r\n")
                "company" -> append("ORG:${escape(e.value)}\r\n")
                else -> append("URL;TYPE=${e.label.replace(Regex("[^A-Za-z0-9]+"), "-")}:${e.value}\r\n")
            }
            append("END:VCARD\r\n")
        }
}

private fun escape(s: String) = s.replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,").replace("\n", "\\n")

private fun encode(s: String) = s.encodeToByteArray().joinToString("") {
    val c = it.toInt().toChar()
    if (c.isLetterOrDigit() && it >= 0) c.toString() else "%" + (it.toInt() and 0xFF).toString(16).padStart(2, '0').uppercase()
}

object VCards {
    /** The asset (Android) / web document holding the declaration. */
    const val ASSET = "vcards.json"

    private fun JsonElement?.obj() = this as? JsonObject ?: JsonObject(emptyMap())
    private fun JsonElement?.list() = (this as? JsonArray).orEmpty()
    private fun JsonElement?.text() = (this as? JsonPrimitive)?.content.orEmpty()
    private fun argb(hex: String) = 0xFF000000L or hex.removePrefix("#").toLong(16)

    /**
     * The cards of [declaration], with the private values of [dataset] (the served personal/qrcodes text; null = not served). A value
     * that does not resolve makes no entry: nothing stands in for it.
     */
    fun parse(declaration: String, dataset: String?): List<VCard> {
        val root = Json.parseToJsonElement(declaration).obj()
        val data = dataset?.let { runCatching { Json.parseToJsonElement(it).obj() }.getOrNull() }.obj()
        val contact = data["contact"].obj()
        val addr = contact["address"].obj()
        fun a(k: String) = addr[k].text()
        val street = listOf(a("street"), listOf(a("postalCode"), a("city")).filter { it.isNotBlank() }.joinToString(" "), a("country"))
        fun from(path: String): String = when {
            path == "contact.address" -> street.filter { it.isNotBlank() }.joinToString(", ")
            else -> path.split('.').fold(data as JsonElement?) { node, k -> node.obj()[k] }.text()
        }
        val icons = root["icons"].obj().mapValues { (_, v) -> VCardIcon(argb(v.obj()["color"].text()), v.obj()["path"].text()) }
        return root["cards"].list().map { it.obj() }.map { c ->
            var private = false
            val sections = c["sections"].list().map { it.obj() }.map { s ->
                val id = s["id"].text()
                VCardSection(id, s["title"].text(), s["fields"].list().map { it.obj() }.flatMap { f ->
                    val group = f["label"].text()
                    val kind = f["kind"].text()
                    val items = if (kind == "icons") f["items"].list().map { it.obj() } else listOf(f)
                    items.mapNotNull { i ->
                        val source = i["from"].text()
                        val value = if (source.isNotEmpty()) from(source) else i["value"].text()
                        if (source == "contact.address" && value.isNotBlank()) private = true
                        if (value.isBlank()) null else VCardEntry(id, group, i["label"].text(), value, kind, i["icon"].text())
                    }
                })
            }
            VCard(
                id = c["id"].text(), label = c["label"].text(), title = c["title"].text(), palette = c["palette"].list().map { argb(it.text()) },
                given = c["given"].text(), family = c["family"].text(), titles = c["titles"].list().map { it.text() }, work = c["work"].text() == "true",
                sections = sections, icons = icons,
                address = if (private) listOf(a("street"), a("city"), a("region"), a("postalCode"), a("country")) else emptyList(),
            )
        }
    }
}
