package com.diegonmarcos.superapp.wallet

/** #2489 the All / EU / BR filter of IDs and VCards: a card with no country shows under every filter. */
enum class CountryFilter(val label: String) {
    All("All"),
    EU("EU"),
    BR("BR"),
    ;

    fun accepts(country: String): Boolean = this == All || country.isEmpty() || (country == "br") == (this == BR)
}

/** The kinds the VCards tab holds (the IDs tab holds categories id and doc). */
val vcardKinds = setOf("vcard", "vcard_imported", "vcard_link")

fun idCards(cards: List<WalletStore.Card>, filter: CountryFilter): List<WalletStore.Card> =
    cards.filter { (it.category == "id" || it.category == "doc") && filter.accepts(it.country) }

fun vcardCards(cards: List<WalletStore.Card>, filter: CountryFilter): List<WalletStore.Card> =
    cards.filter { it.kind in vcardKinds && filter.accepts(it.country) }

/** A VCard declared by Cloud Me's Lnktree > Connect pages (baked by the host from that one declaration). */
data class LinkVcard(val id: String, val label: String, val url: String) {
    fun card() = WalletStore.Card(
        id = id, kind = "vcard_link", brand = label, tagline = url, accent = 0xFF312E81L, barcode = url,
    )

    companion object {
        /** `id|label|url` records joined by `;`. */
        fun parse(declared: String): List<LinkVcard> = declared.split(';').mapNotNull { record ->
            val parts = record.split('|')
            if (parts.size == 3) LinkVcard(parts[0], parts[1], parts[2]) else null
        }
    }
}
