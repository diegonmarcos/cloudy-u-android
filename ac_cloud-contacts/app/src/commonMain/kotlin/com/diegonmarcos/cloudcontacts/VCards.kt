package com.diegonmarcos.cloudcontacts

import com.diegonmarcos.superapp.contacts.RawContact

/** Reads vCards (3.0 / 4.0) as the CardDAV server serves them. */
object VCards {
    const val SOURCE = "carddav"

    private fun unescape(s: String) = s.replace("\\n", "\n").replace("\\N", "\n").replace("\\,", ",").replace("\\;", ";").replace("\\\\", "\\")

    fun parse(vcf: String): List<RawContact> {
        val lines = vcf.replace("\r\n", "\n").replace("\n ", "").replace("\n\t", "").split('\n')   // unfold
        val out = ArrayList<RawContact>()
        var card: MutableList<Pair<String, String>>? = null
        for (line in lines) {
            val colon = line.indexOf(':')
            if (colon < 0) continue
            val tag = line.substring(0, colon).substringBefore(';').substringAfterLast('.').uppercase()
            val value = line.substring(colon + 1).trimEnd()
            when (tag) {
                "BEGIN" -> card = ArrayList()
                "END" -> {
                    card?.let { out += contact(it) }
                    card = null
                }
                else -> card?.add(tag to value)
            }
        }
        return out.filter { it.name.isNotBlank() || it.phones.isNotEmpty() || it.emails.isNotEmpty() }
    }

    private fun contact(fields: List<Pair<String, String>>): RawContact {
        fun all(tag: String) = fields.filter { it.first == tag }.map { unescape(it.second) }.filter { it.isNotBlank() }
        val structured = fields.firstOrNull { it.first == "N" }?.second?.split(';').orEmpty()
        val name = all("FN").firstOrNull() ?: listOf(structured.getOrElse(1) { "" }, structured.getOrElse(0) { "" }).joinToString(" ") { unescape(it) }.trim()
        return RawContact(
            source = SOURCE,
            name = name,
            phones = all("TEL").map { it.removePrefix("tel:") },
            emails = all("EMAIL"),
            org = all("ORG").firstOrNull()?.trimEnd(';').orEmpty(),
            title = all("TITLE").firstOrNull().orEmpty(),
            urls = all("URL"),
            rawId = all("UID").firstOrNull().orEmpty(),
        )
    }
}
