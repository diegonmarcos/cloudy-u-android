package com.diegonmarcos.cgomniverse

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** The facts line of a model's card and of the viewer's header: format, parts and triangles (what the declaration knows). */
fun modelFacts(m: ModelRef): String = buildList {
    add(m.format)
    if (m.parts > 0) add(m.parts.toString() + (if (m.parts == 1) " part" else " parts"))
    if (m.triangles > 0) add(grouped(m.triangles.toLong()) + " triangles")
    add(fixed(m.size / 1048576.0, 1) + " MB")
}.joinToString(" - ")

/** What the viewer page's omniModel(cfg) takes: the GLB address, its SHA-256 and size, the name. */
fun modelConfig(w: World, m: ModelRef): String = JsonObject(mapOf("glb" to JsonPrimitive(m.glb), "sha256" to JsonPrimitive(m.sha256), "size" to JsonPrimitive(m.size), "name" to JsonPrimitive(w.name))).toString()
