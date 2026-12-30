package com.diegonmarcos.superapp.cgc

import kotlinx.serialization.json.JsonObject

/**
 * One card of a category. What it does depends on the category's [CgcCategory.kind]:
 * clip plays [clip]; color sets [color] (null = the model's own) on the category's targets; visible applies [visible]
 * (target to shown); morph applies [morphs] (blendshape to 0..1). [thumb] is an asset path the card shows, [color] also tints it.
 */
data class CgcOption(
    val id: String,
    val label: String,
    val clip: String? = null,
    val color: String? = null,
    val visible: Map<String, Boolean> = emptyMap(),
    val morphs: Map<String, Double> = emptyMap(),
    val thumb: String? = null,
)

/**
 * One category of the editor (a bottom-bar icon). [kind] is clip | color | tint | visible | morph | background, or anything else for a category
 * no engine draws yet; [engine] names the AvatarEngine capability it needs ("" = none). [targets] are the meshes, materials or
 * nodes a color/tint category paints. [soon] marks a category declared but not wired: its cards show "coming soon".
 */
data class CgcCategory(
    val id: String,
    val label: String,
    val title: String,
    val icon: String,
    val kind: String,
    val targets: List<String>,
    val options: List<CgcOption>,
    val soon: Boolean,
)

/**
 * The OpenRouter connector's declaration (data, never code): where to send, which model, the key's slot. [relayUse] (#2217 A5)
 * is the Decisions Engine relay use that makes the call first (the engine holds the key and tries the C3 ML Routing gateway
 * before OpenRouter); blank keeps the person's own key as the only road.
 */
data class CgcAiDecl(
    val id: String,
    val endpoint: String,
    val model: String,
    val keySlot: String,
    val signup: String,
    val referer: String,
    val title: String,
    val relayUse: String = "",
)

/** The whole declaration: the scene config cgc.js boots from, the engine id, the categories, the defaults and the AI connector. */
data class CgcSpec(
    val scene: String,
    val engine: String,
    val categories: List<CgcCategory>,
    val defaults: Map<String, String>,
    val ai: CgcAiDecl?,
    val ui: Map<String, String>,
) {
    fun category(id: String): CgcCategory? = categories.firstOrNull { it.id == id }

    /** A UI string declared under "ui" ([fallback] when absent): the editor's chrome names nothing in Kotlin. */
    fun text(key: String, fallback: String = key): String = ui[key] ?: fallback

    companion object {
        const val KIND_CLIP = "clip"
        const val KIND_COLOR = "color"
        const val KIND_TINT = "tint"
        const val KIND_VISIBLE = "visible"
        const val KIND_MORPH = "morph"
        /** The 3D backdrop: each option id is a cgc.js background type (solid | gradient | stars | studio), [CgcOption.color] its colour. */
        const val KIND_BACKGROUND = "background"
        val WIRED_KINDS = setOf(KIND_CLIP, KIND_COLOR, KIND_TINT, KIND_VISIBLE, KIND_MORPH, KIND_BACKGROUND)

        /** Parses the declaration; a malformed document gives an empty spec (the editor then shows nothing rather than crash). */
        fun parse(json: String): CgcSpec {
            val o = jsonOrNull(json) ?: return CgcSpec("{}", "", emptyList(), emptyMap(), null, emptyMap())
            val cats = o.arr("categories").objects().map { c ->
                val kind = c.str("kind")
                CgcCategory(
                    id = c.str("id"),
                    label = c.str("label"),
                    title = c.str("title").ifEmpty { c.str("label") },
                    icon = c.str("icon"),
                    kind = kind,
                    targets = c.arr("targets").strings().filter { it.isNotEmpty() },
                    options = c.arr("options").objects().map { option(it) },
                    soon = c.bool("soon") || kind !in WIRED_KINDS,
                )
            }
            val d = o.obj("default")
            val defaults = cats.associate { c ->
                c.id to (d?.str(c.id)?.takeIf { id -> c.options.any { it.id == id } } ?: c.options.firstOrNull()?.id.orEmpty())
            }
            val ai = o.obj("ai")?.let {
                CgcAiDecl(it.str("id"), it.str("endpoint"), it.str("model"), it.str("key_slot"),
                    it.str("signup"), it.str("referer"), it.str("title"), it.str("relay_use"))
            }
            val ui = o.obj("ui")?.let { u -> u.keys.filter { !it.startsWith("_") }.associateWith { u.str(it) } } ?: emptyMap()
            return CgcSpec(o.obj("scene")?.toString() ?: "{}", o.str("engine"), cats, defaults, ai, ui)
        }

        private fun option(o: JsonObject): CgcOption {
            val vis = o.obj("visible")
            val mor = o.obj("morphs")
            return CgcOption(
                id = o.str("id"),
                label = o.str("label"),
                clip = o.str("clip").ifEmpty { null },
                color = if (o.isNull("color")) null else o.str("color").ifEmpty { null },
                visible = vis?.keys?.associateWith { vis.bool(it) } ?: emptyMap(),
                morphs = mor?.keys?.associateWith { mor.str(it).toDoubleOrNull() ?: 0.0 } ?: emptyMap(),
                thumb = o.str("thumb").ifEmpty { null },
            )
        }
    }
}
