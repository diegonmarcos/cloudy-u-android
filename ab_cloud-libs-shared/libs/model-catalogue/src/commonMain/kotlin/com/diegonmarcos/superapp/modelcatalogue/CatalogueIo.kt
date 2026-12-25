package com.diegonmarcos.superapp.modelcatalogue

/**
 * The two things [ModelCatalogueRepository] needs from its host, and nothing more: a GET that
 * answers the body of a 2xx (null for anything else, a failure included: the models API needs no
 * key, so no header is ever passed), and a small keyed store for the last prices.
 */
fun interface CatalogueFetch {
    fun get(url: String): String?
}

interface CatalogueStore {
    data class Entry(val body: String, val at: Long)

    fun get(key: String): Entry?
    fun put(key: String, body: String, at: Long)
}
