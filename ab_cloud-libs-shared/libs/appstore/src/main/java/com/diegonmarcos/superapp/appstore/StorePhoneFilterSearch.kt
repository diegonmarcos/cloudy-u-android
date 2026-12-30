package com.diegonmarcos.superapp.appstore

// #1791 the live-search half of [StorePhoneFilter]: it names the search sources and results, which are the phone's.

/** The search source id an entry is installed by: the listing store it came from (fdroid | play | github), as before the catalogue. */
fun StorePhoneFilter.resultSource(e: StoreCatalogue.Entry): String = e.get("source_listed").ifBlank { StoreSearchPage.PLAY }

/** A catalogue entry as a search result (the same row, tile and verbs as any hit). */
fun StorePhoneFilter.result(e: StoreCatalogue.Entry): StoreSuggest.Result =
    StoreSuggest.Result("cat:${e.pkg}", e.pkg, e.name, e.developer.ifBlank { e.get("licence_spdx") }, listOf(resultSource(e)), e.get("licence") == "open",
        e.storeUrl, e.apk.ifBlank { e.storeUrl }, e.icon)

/** The catalogue-style source of a live hit (it carries no catalogue row): Aurora is Play's anonymous session, the Phone page's only Play searcher. */
private fun StorePhoneFilter.sourceOfHit(r: StoreSuggest.Result): String = when (r.primary) {
    SourceResolver.KIND_FDROID, SourceResolver.KIND_IZZY -> "fdroid"
    StoreSearchPage.PLAY -> "aurora"
    else -> "other"
}

/** Whether a live search hit passes [s]: its catalogue row when it has one, else what its sources can say. */
fun StorePhoneFilter.matchesHit(cat: StoreCatalogue.Catalogue, byPkg: Map<String, StoreCatalogue.Entry>, r: StoreSuggest.Result, s: StorePhoneFilter.State, isOpen: (StoreSuggest.Result) -> Boolean): Boolean {
    byPkg[r.pkg]?.let { return matches(cat, it, s) }
    return cat.rows.all { row ->
        val v = s.of(row.id)
        if (v == ALL) true else when (row.field) {
            "licence" -> v == if (isOpen(r)) "open" else "closed"
            "source" -> v == sourceOfHit(r) || (v == "playstore" && sourceOfHit(r) == "aurora")
            else -> false
        }
    }
}

private val ALL_SOURCES = setOf(StoreSearchPage.DECLARED, SourceResolver.KIND_FDROID, SourceResolver.KIND_IZZY, StoreSearchPage.GITHUB, StoreSearchPage.PLAY)

/** The Phone search sources worth running for [s]; the declared list always runs (the user's own apps). Never empty. */
fun StorePhoneFilter.sources(s: StorePhoneFilter.State): Set<String> {
    var out = ALL_SOURCES
    when (s.of("licence")) {
        "open" -> out = out - StoreSearchPage.PLAY
        "closed" -> out = out - setOf(SourceResolver.KIND_FDROID, SourceResolver.KIND_IZZY, StoreSearchPage.GITHUB)
    }
    when (s.of("source")) {
        "fdroid" -> out = out - setOf(StoreSearchPage.GITHUB, StoreSearchPage.PLAY)
        "aurora", "playstore" -> out = out - setOf(SourceResolver.KIND_FDROID, SourceResolver.KIND_IZZY, StoreSearchPage.GITHUB)
        "other" -> out = out - setOf(SourceResolver.KIND_FDROID, SourceResolver.KIND_IZZY, StoreSearchPage.PLAY)
    }
    if (s.of("play_integrity") !in setOf(ALL, "none")) out = out - setOf(SourceResolver.KIND_FDROID, SourceResolver.KIND_IZZY, StoreSearchPage.GITHUB)
    return out + StoreSearchPage.DECLARED
}

/** The picks a subpage opens with: Open source and Non open source are the licence row, Games the category row, Play Integrity none (grouped by tier). */
fun StorePhoneFilter.preset(sub: String): StorePhoneFilter.State = when (sub) {
    StorePhoneSearch.OPEN -> StorePhoneFilter.State(mapOf("licence" to "open"))
    StorePhoneSearch.CLOSED -> StorePhoneFilter.State(mapOf("licence" to "closed"))
    StorePhoneSearch.GAMES -> StorePhoneFilter.State(mapOf("category" to "games"))
    else -> StorePhoneFilter.State()
}
