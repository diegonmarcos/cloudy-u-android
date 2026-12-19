package com.diegonmarcos.cloudc3.cloud

/**
 * #2203 stage B: the documents the app bakes in, asked for by name. The screens and models in the wasm-shared files
 * (data/web_shared.json) never read BuildConfig or android.util.Base64; they ask [C3Data]. One source per target,
 * found through [platformDataSource]: this app declares it in PlatformDataSource.kt (BuildConfig), the wasm page
 * declares the same function in web/src/wasmJsMain (the declared fleet routes, data/routing_decl.json).
 */
enum class C3Doc { CONTAINERS_DECLARED }

interface C3DataSource {
    /** The document's JSON text. */
    fun document(doc: C3Doc): String
}

object C3Data {
    val source: C3DataSource by lazy { platformDataSource() }
    fun document(doc: C3Doc): String = source.document(doc)
}
