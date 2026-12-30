package com.diegonmarcos.cloudcanvas.models

import com.diegonmarcos.superapp.modelcatalogue.ModelCatalogue

/** One image model of the fleet catalogue as the canvas uses it: what a chip shows and what a run is priced by. */
data class ImageModel(val id: String, val name: String, val priceUnit: String?, val outputPrice: Double?)

/** What Cloud Canvas reads of libs:model-catalogue's models/catalogue.json, on the phone and in the browser. */
object ImageModels {
    /** The image models (the Visual Media section); none when the text cannot be read. */
    fun parse(catalogue: String?): List<ImageModel> = runCatching {
        ModelCatalogue.parse(catalogue!!).sections.filter { it.kind == ModelCatalogue.Kind.IMAGE }.flatMap { it.rows }
            .map { ImageModel(it.id, it.name, it.snapshot?.unit?.name?.lowercase(), it.snapshot?.output) }
    }.getOrDefault(emptyList())

    /** The chat completions address the catalogue declares; null when the text cannot be read. */
    fun chatUrl(catalogue: String?): String? = runCatching { ModelCatalogue.parse(catalogue!!).urls.chat }.getOrNull()
}
