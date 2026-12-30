package com.diegonmarcos.superapp.cgc

import com.diegonmarcos.superapp.cgc.CgcSpec.Companion.WIRED_KINDS
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/** #2490 the org.json readers and writers as they were before the move to kotlinx.serialization: the oracle of [CgcParityTest]. */
private object Legacy {
        /** Parses the declaration; a malformed document gives an empty spec (the editor then shows nothing rather than crash). */
        fun parse(json: String): CgcSpec {
            val o = runCatching { JSONObject(json) }.getOrNull() ?: return CgcSpec("{}", "", emptyList(), emptyMap(), null, emptyMap())
            val cats = objects(o.optJSONArray("categories")).map { c ->
                val kind = c.optString("kind")
                CgcCategory(
                    id = c.optString("id"),
                    label = c.optString("label"),
                    title = c.optString("title").ifEmpty { c.optString("label") },
                    icon = c.optString("icon"),
                    kind = kind,
                    targets = strings(c.optJSONArray("targets")),
                    options = objects(c.optJSONArray("options")).map { option(it) },
                    soon = c.optBoolean("soon", false) || kind !in WIRED_KINDS,
                )
            }
            val d = o.optJSONObject("default")
            val defaults = cats.associate { c ->
                c.id to (d?.optString(c.id)?.takeIf { id -> c.options.any { it.id == id } } ?: c.options.firstOrNull()?.id.orEmpty())
            }
            val ai = o.optJSONObject("ai")?.let {
                CgcAiDecl(it.optString("id"), it.optString("endpoint"), it.optString("model"), it.optString("key_slot"),
                    it.optString("signup"), it.optString("referer"), it.optString("title"), it.optString("relay_use"))
            }
            val ui = o.optJSONObject("ui")?.let { u -> u.keys().asSequence().filter { !it.startsWith("_") }.associateWith { u.optString(it) } } ?: emptyMap()
            return CgcSpec(o.optJSONObject("scene")?.toString() ?: "{}", o.optString("engine"), cats, defaults, ai, ui)
        }

        private fun option(o: JSONObject): CgcOption {
            val vis = o.optJSONObject("visible")
            val mor = o.optJSONObject("morphs")
            return CgcOption(
                id = o.optString("id"),
                label = o.optString("label"),
                clip = o.optString("clip").ifEmpty { null },
                color = if (o.isNull("color")) null else o.optString("color").ifEmpty { null },
                visible = vis?.keys()?.asSequence()?.associateWith { vis.optBoolean(it) } ?: emptyMap(),
                morphs = mor?.keys()?.asSequence()?.associateWith { mor.optDouble(it, 0.0) } ?: emptyMap(),
                thumb = o.optString("thumb").ifEmpty { null },
            )
        }

        private fun objects(a: JSONArray?): List<JSONObject> = if (a == null) emptyList() else (0 until a.length()).mapNotNull { a.optJSONObject(it) }
        private fun strings(a: JSONArray?): List<String> = if (a == null) emptyList() else (0 until a.length()).map { a.optString(it) }.filter { it.isNotEmpty() }

    /** The scene ops that draw [cfg]: every wired category contributes; a morph category zeroes the blendshapes its other options use. */
    fun ops(spec: CgcSpec, cfg: Map<String, String>, engine: AvatarEngine? = null): JSONObject {
        val out = JSONObject()
        val colors = JSONObject(); val tints = JSONObject(); val visible = JSONObject(); val morphs = JSONObject()
        for (c in spec.categories) {
            if (CgcConfig.soon(c, engine)) continue
            val id = cfg[c.id] ?: spec.defaults[c.id]
            val opt = c.options.firstOrNull { it.id == id } ?: continue
            when (c.kind) {
                CgcSpec.KIND_CLIP -> if (opt.clip != null) out.put("clip", opt.clip)
                CgcSpec.KIND_COLOR, CgcSpec.KIND_TINT -> {
                    val into = if (c.kind == CgcSpec.KIND_COLOR) colors else tints
                    for (t in c.targets) into.put(t, opt.color ?: JSONObject.NULL)
                }
                CgcSpec.KIND_VISIBLE -> for ((t, on) in opt.visible) visible.put(t, on)
                CgcSpec.KIND_BACKGROUND -> out.put("background", JSONObject().put("type", opt.id).also { b -> opt.color?.let { b.put("color", it) } })
                CgcSpec.KIND_MORPH -> {
                    for (o in c.options) for (name in o.morphs.keys) if (!morphs.has(name)) morphs.put(name, 0.0)
                    for ((name, v) in opt.morphs) morphs.put(name, v.coerceIn(0.0, 1.0))
                }
            }
        }
        if (colors.length() > 0) out.put("colors", colors)
        if (tints.length() > 0) out.put("tints", tints)
        if (visible.length() > 0) out.put("visible", visible)
        if (morphs.length() > 0) out.put("morphs", morphs)
        return out
    }

    fun save(cfg: Map<String, String>): String = JSONObject(cfg.toSortedMap() as Map<*, *>).toString()
}

/** #2490 field-equal specs and ops, byte-equal saves, on the fixture and on CG Omniverse's real declaration. */
class CgcParityTest {
    private fun repo(path: String): File = generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, path) }.first { it.exists() }
    private val docs = listOf(Fixture.JSON, repo("ad_CG-Omniverse/data/avatar.json").readText(), "not json", "{}")

    /** org.json values as maps and lists. The consumer compiles this against Android's org.json, which cannot compare documents itself. */
    private fun plain(v: Any?): Any? = when (v) {
        is JSONObject -> v.keys().asSequence().associateWith { plain(v.get(it)) }
        is JSONArray -> (0 until v.length()).map { plain(v.get(it)) }
        is Number -> v.toDouble()
        else -> v
    }

    @Test fun specsReadTheSame() {
        for (doc in docs) {
            val old = Legacy.parse(doc)
            val new = CgcSpec.parse(doc)
            assertEquals(plain(JSONObject(old.scene)), plain(JSONObject(new.scene)))
            assertEquals(old.copy(scene = ""), new.copy(scene = ""))
        }
    }

    @Test fun opsAndSavesAreTheSame() {
        for (doc in docs) {
            val spec = CgcSpec.parse(doc)
            // the defaults, then every option of every category
            val cfgs = listOf(spec.defaults) + spec.categories.flatMap { c -> c.options.map { spec.defaults + (c.id to it.id) } }
            for (cfg in cfgs) {
                for (engine in listOf(null, ModelFileEngine)) {
                    val new = JSONObject(CgcConfig.ops(spec, cfg, engine).toString())
                    assertEquals("$cfg", plain(Legacy.ops(spec, cfg, engine)), plain(new))
                }
                // Android's JSONObject keeps the sorted order it is given; the JVM library this suite runs on does not: same fields, and the order pinned
                val saved = CgcConfig.save(cfg)
                assertEquals(plain(JSONObject(Legacy.save(cfg))), plain(JSONObject(saved)))
                assertEquals(cfg.keys.sorted(), Regex("\"([^\"]*)\":").findAll(saved).map { it.groupValues[1] }.toList())
            }
        }
    }
}
