package com.diegonmarcos.superapp.cad

import kotlinx.serialization.json.JsonObject

/** A derived file of a model: the view the app renders (a GLB) or another derivative (IFC). [tool] is its provenance. */
data class ModelView(
    val path: String, val format: String, val size: Long, val sha256: String,
    val tool: String = "", val vertices: Long = -1, val triangles: Long = -1,
    /** A view bundled in the APK (path under assets/): drawn from there, never fetched. Blank = fetched from the originals repo at [path]. */
    val asset: String = "",
    /** #1664 the preview image of the view (path under assets/, a JPEG rendered from the GLB by tools/make-thumbs.mjs); blank = none declared. */
    val thumb: String = "",
)

/** A declared category of the model data (the Model filter): [id] is what a model names, [label] what the filter shows. */
data class ModelCategory(val id: String, val label: String)

data class Model(
    val id: String,
    val name: String,
    val library: String,
    val format: String,
    val path: String,
    val source: String,
    val licence: String,
    val size: Long,
    val sha256: String,
    val view: ModelView?,
    val conversion: String,
    /** #1542 the declared metadata the table and the model page show; every field is optional in the data (blank / -1 = not declared). */
    val category: String = "",
    val software: String = "",
    val updated: String = "",
    val units: String = "",
    val vertices: Long = -1,
    val triangles: Long = -1,
    val bboxMin: List<Double> = emptyList(),
    val bboxMax: List<Double> = emptyList(),
    val materialCount: Int = -1,
    val materials: List<String> = emptyList(),
    val layerCount: Int = -1,
    val layers: List<String> = emptyList(),
    val componentCount: Int = -1,
    val derived: List<ModelView> = emptyList(),
    val log: List<String> = emptyList(),
)

/** models.json of the public LFS repo hardtech-db-models (#1404, schema 2 #1542). An entry missing id/path/format or with no valid sha256 is dropped. */
object ModelManifest {
    private val SHA = Regex("^[0-9a-f]{64}$")

    fun parse(json: String): List<Model> = jsonOrNull(json)?.arr("models").objects().mapNotNull { o ->
        val id = o.str("id"); val path = o.str("path"); val format = o.str("format")
        val sha = o.str("sha256").lowercase()
        if (id.isBlank() || path.isBlank() || format.isBlank() || !SHA.matches(sha)) return@mapNotNull null
        val v = o.obj("view")?.let { view(it) }
        val extra = o.arr("derived").objects().mapNotNull { view(it) }
        val st = o.obj("stats")
        val bb = o.obj("bbox")
        Model(id, o.str("name", id), o.str("library"), CadFormats.normalize(format), path, o.str("source"),
            o.str("licence"), o.long("size"), sha, v, o.str("conversion"),
            category = o.str("category"), software = o.str("software"), updated = o.str("updated"), units = o.str("units"),
            vertices = st?.long("vertices", -1) ?: -1, triangles = st?.long("triangles", -1) ?: -1,
            bboxMin = bb?.arr("min").numbers(), bboxMax = bb?.arr("max").numbers(),
            materialCount = o.int("material_count", -1), materials = o.arr("materials").strings(),
            layerCount = o.int("layer_count", -1), layers = o.arr("layers").strings(),
            componentCount = o.int("component_count", -1), derived = extra, log = o.arr("conversion_log").strings())
    }

    /** The declared categories (the Model filter), in order; none declared = empty (the table then derives them from the models). */
    fun categories(json: String): List<ModelCategory> = jsonOrNull(json)?.arr("categories").objects()
        .filter { it.str("id").isNotBlank() }.map { ModelCategory(it.str("id"), it.str("label", it.str("id"))) }

    private fun view(o: JsonObject): ModelView? {
        // a bundled view names only its asset: that is its path too
        val path = o.str("path").ifBlank { o.str("asset") }
        val vs = o.str("sha256").lowercase()
        return if (path.isBlank() || !SHA.matches(vs)) null
        else ModelView(path, CadFormats.normalize(o.str("format", path.substringAfterLast('.'))), o.long("size"), vs,
            o.str("tool"), o.long("vertices", -1), o.long("triangles", -1), o.str("asset"), o.str("thumb"))
    }
}
