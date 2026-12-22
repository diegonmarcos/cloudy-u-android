package com.diegonmarcos.fleet.platform

/**
 * #2216 S4 the documents an app bakes in at build time, asked for by name (promoted from Cloud C3's C3DataSource / C3Doc, #2203 stage B). Screens never read
 * BuildConfig for a document; they ask this. Android: the app's BuildConfig fields (an app wraps them in a [MapDocs] or its own source). Browser: the
 * document bundle the generated web root writes from the SAME build.json parts and data files (cloud-android-web-root.py; privacy guard G6 refuses any
 * fleet-private path), preloaded before the first frame.
 */
interface AppDocs {
    /** The document's text, or null when this build carries no such document. */
    fun document(name: String): String?

    fun require(name: String): String = document(name) ?: error("document $name is not in this build")
}

class MapDocs(private val docs: Map<String, String>) : AppDocs {
    override fun document(name: String): String? = docs[name]
    val names: Set<String> get() = docs.keys
}
