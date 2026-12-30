package com.diegonmarcos.superapp.cgc

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * The editor's configuration (one option id per category) and how it becomes scene ops for cgc.js's apply():
 *   {"clip": id, "colors": {target: hex|null}, "tints": {target: hex|null}, "visible": {target: bool}, "morphs": {name: 0..1}, "background": {type: solid|gradient|stars|studio, color?}}.
 * Pure (kotlinx.serialization), so the JVM suite holds every rule; .github/workflows/cg-omniverse-avatar-proof.yml plants mutants in it.
 */
object CgcConfig {
    /** [saved] (a JSON object of category to option id, or anything else) made whole against [spec]: every category, every id declared. */
    fun load(spec: CgcSpec, saved: String?): Map<String, String> {
        val o = saved?.let { jsonOrNull(it) }
        return spec.categories.associate { c ->
            val id = o?.str(c.id)
            c.id to (if (id != null && c.options.any { it.id == id }) id else spec.defaults[c.id].orEmpty())
        }
    }

    fun save(cfg: Map<String, String>): String = JsonObject(cfg.keys.sorted().associateWith { JsonPrimitive(cfg.getValue(it)) }).toString()

    /** [cfg] with [category] set to [id]; an undeclared category or option, or a category not wired yet, leaves it unchanged. */
    fun set(spec: CgcSpec, cfg: Map<String, String>, category: String, id: String, engine: AvatarEngine? = null): Map<String, String> {
        val c = spec.category(category) ?: return cfg
        if (soon(c, engine)) return cfg
        return if (c.options.any { it.id == id }) cfg + (category to id) else cfg
    }

    /** True when [c] has no engine yet: declared soon or of an unwired kind (CgcSpec folds both into soon), or a kind [engine] cannot draw. */
    fun soon(c: CgcCategory, engine: AvatarEngine? = null): Boolean =
        c.soon || (engine != null && c.kind !in engine.kinds)

    /** The scene ops that draw [cfg]: every wired category contributes; a morph category zeroes the blendshapes its other options use. */
    fun ops(spec: CgcSpec, cfg: Map<String, String>, engine: AvatarEngine? = null): JsonObject {
        val out = LinkedHashMap<String, JsonElement>()
        val colors = LinkedHashMap<String, JsonElement>(); val tints = LinkedHashMap<String, JsonElement>()
        val visible = LinkedHashMap<String, JsonElement>(); val morphs = LinkedHashMap<String, JsonElement>()
        for (c in spec.categories) {
            if (soon(c, engine)) continue
            val id = cfg[c.id] ?: spec.defaults[c.id]
            val opt = c.options.firstOrNull { it.id == id } ?: continue
            when (c.kind) {
                CgcSpec.KIND_CLIP -> if (opt.clip != null) out["clip"] = JsonPrimitive(opt.clip)
                CgcSpec.KIND_COLOR, CgcSpec.KIND_TINT -> {
                    val into = if (c.kind == CgcSpec.KIND_COLOR) colors else tints
                    for (t in c.targets) into[t] = opt.color?.let { JsonPrimitive(it) } ?: JsonNull
                }
                CgcSpec.KIND_VISIBLE -> for ((t, on) in opt.visible) visible[t] = JsonPrimitive(on)
                CgcSpec.KIND_BACKGROUND -> out["background"] = JsonObject(buildMap { put("type", JsonPrimitive(opt.id)); opt.color?.let { put("color", JsonPrimitive(it)) } })
                CgcSpec.KIND_MORPH -> {
                    for (o in c.options) for (name in o.morphs.keys) if (name !in morphs) morphs[name] = JsonPrimitive(0.0)
                    for ((name, v) in opt.morphs) morphs[name] = JsonPrimitive(v.coerceIn(0.0, 1.0))
                }
            }
        }
        if (colors.isNotEmpty()) out["colors"] = JsonObject(colors)
        if (tints.isNotEmpty()) out["tints"] = JsonObject(tints)
        if (visible.isNotEmpty()) out["visible"] = JsonObject(visible)
        if (morphs.isNotEmpty()) out["morphs"] = JsonObject(morphs)
        return JsonObject(out)
    }
}
