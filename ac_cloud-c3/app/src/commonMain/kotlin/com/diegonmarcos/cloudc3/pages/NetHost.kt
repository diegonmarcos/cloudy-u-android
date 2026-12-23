package com.diegonmarcos.cloudc3.pages

/* #2207 stage B: moved unchanged out of NetViewerFragment.kt (an Android fragment) so the shared routing model that names it compiles on the wasm page. */
fun hostOf(url: String): String = url.trim().substringAfter("://").substringBefore('/').substringBefore(':').lowercase()
