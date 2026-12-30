package com.diegonmarcos.superapp.cad


/** One format row of a library page: its extensions (the first names the format), a label and a one-line purpose. */
data class LibFormat(val exts: List<String>, val label: String, val purpose: String) {
    val formats: Set<String> get() = exts.map(CadFormats::normalize).toSet()
}

/** A library page's declaration (build.json::ui.libraries[id]): formats, the Core Difference values, the default model. */
data class CadLibrary(
    val id: String,
    val title: String,
    val subtitle: String,
    val defaultModel: String,
    val formats: List<LibFormat>,
    val core: Map<String, String>,
)

object CadLibraries {
    /** The Core Difference rows, in order (keys of each library's `core`). */
    val CORE_ROWS = listOf("geometry", "need", "standards")

    fun parse(json: String): List<CadLibrary> {
        val root = jsonOrNull(json) ?: return emptyList()
        return root.keys.filterNot { it.startsWith("_") }.mapNotNull { id ->
            val o = root.obj(id) ?: return@mapNotNull null
            val formats = o.arr("formats").objects().map { f -> LibFormat(f.arr("ext").strings(), f.str("label"), f.str("purpose")) }
            val c = o.obj("core")
            CadLibrary(id, o.str("title", id), o.str("subtitle"), o.str("default_model"), formats,
                CORE_ROWS.associateWith { c?.str(it).orEmpty() })
        }
    }

    /** The model a page opens first: the declared default, only if it belongs to this library. */
    fun defaultModel(lib: CadLibrary, models: List<Model>): Model? =
        models.firstOrNull { it.id == lib.defaultModel && it.library == lib.id }

    /** The library's models of one format row (original format, not the derived view). */
    fun modelsOf(lib: CadLibrary, f: LibFormat, models: List<Model>): List<Model> =
        models.filter { it.library == lib.id && it.format in f.formats }
}
