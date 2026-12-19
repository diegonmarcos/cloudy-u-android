package com.diegonmarcos.cloudc3.cloud

import com.diegonmarcos.cloudc3.BuildConfig
import com.diegonmarcos.cloudc3.Declarations

/** #2203 the Android source of [C3Data]: the documents baked into BuildConfig at build time, unchanged. The wasm page declares its own platformDataSource(). */
fun platformDataSource(): C3DataSource = object : C3DataSource {
    override fun document(doc: C3Doc): String = when (doc) {
        C3Doc.CONTAINERS_DECLARED -> Declarations.decodeChunks(BuildConfig.CONTAINERS_DECLARED_B64)
    }
}
