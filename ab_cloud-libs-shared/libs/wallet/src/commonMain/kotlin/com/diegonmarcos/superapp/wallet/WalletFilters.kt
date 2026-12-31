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
val vcardKinds = setOf("vcard", "vcard_imported")

fun idCards(cards: List<WalletStore.Card>, filter: CountryFilter): List<WalletStore.Card> =
    cards.filter { (it.category == "id" || it.category == "doc") && filter.accepts(it.country) }

fun vcardCards(cards: List<WalletStore.Card>, filter: CountryFilter): List<WalletStore.Card> =
    cards.filter { it.kind in vcardKinds && filter.accepts(it.country) }
