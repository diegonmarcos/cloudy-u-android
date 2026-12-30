package com.diegonmarcos.superapp.cad

import com.diegonmarcos.superapp.cad.CadLibraries.CORE_ROWS
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** #2490 the org.json readers as they were before the move to kotlinx.serialization: the oracle of [ParityTest]. */
private object Legacy {
    fun libraries(json: String): List<CadLibrary> {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return emptyList()
        return root.keys().asSequence().filterNot { it.startsWith("_") }.mapNotNull { id ->
            val o = root.optJSONObject(id) ?: return@mapNotNull null
            val fa = o.optJSONArray("formats")
            val formats = (0 until (fa?.length() ?: 0)).mapNotNull { fa!!.optJSONObject(it) }.map { f ->
                val e = f.optJSONArray("ext")
                LibFormat((0 until (e?.length() ?: 0)).map { e!!.optString(it) }, f.optString("label"), f.optString("purpose"))
            }
            val c = o.optJSONObject("core")
            CadLibrary(id, o.optString("title", id), o.optString("subtitle"), o.optString("default_model"), formats,
                CORE_ROWS.associateWith { c?.optString(it).orEmpty() })
        }.toList()
    }

    private val SHA = Regex("^[0-9a-f]{64}$")

    fun parse(json: String): List<Model> {
        val arr = runCatching { JSONObject(json).optJSONArray("models") }.getOrNull() ?: return emptyList()
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.mapNotNull { o ->
            val id = o.optString("id"); val path = o.optString("path"); val format = o.optString("format")
            val sha = o.optString("sha256").lowercase()
            if (id.isBlank() || path.isBlank() || format.isBlank() || !SHA.matches(sha)) return@mapNotNull null
            val v = o.optJSONObject("view")?.let { view(it) }
            val extra = o.optJSONArray("derived")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let { j -> view(j) } } }.orEmpty()
            val st = o.optJSONObject("stats")
            val bb = o.optJSONObject("bbox")
            Model(id, o.optString("name", id), o.optString("library"), CadFormats.normalize(format), path, o.optString("source"),
                o.optString("licence"), o.optLong("size"), sha, v, o.optString("conversion"),
                category = o.optString("category"), software = o.optString("software"), updated = o.optString("updated"), units = o.optString("units"),
                vertices = st?.optLong("vertices", -1) ?: -1, triangles = st?.optLong("triangles", -1) ?: -1,
                bboxMin = nums(bb?.optJSONArray("min")), bboxMax = nums(bb?.optJSONArray("max")),
                materialCount = o.optInt("material_count", -1), materials = strs(o.optJSONArray("materials")),
                layerCount = o.optInt("layer_count", -1), layers = strs(o.optJSONArray("layers")),
                componentCount = o.optInt("component_count", -1), derived = extra, log = strs(o.optJSONArray("conversion_log")))
        }
    }

    /** The declared categories (the Model filter), in order; none declared = empty (the table then derives them from the models). */
    fun categories(json: String): List<ModelCategory> {
        val arr = runCatching { JSONObject(json).optJSONArray("categories") }.getOrNull() ?: return emptyList()
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.filter { it.optString("id").isNotBlank() }
            .map { ModelCategory(it.optString("id"), it.optString("label", it.optString("id"))) }
    }

    private fun view(o: JSONObject): ModelView? {
        // a bundled view names only its asset: that is its path too
        val j = if (o.optString("path").isBlank() && o.optString("asset").isNotBlank()) JSONObject(o.toString()).put("path", o.optString("asset")) else o
        val vs = j.optString("sha256").lowercase()
        return if (j.optString("path").isBlank() || !SHA.matches(vs)) null
        else ModelView(j.optString("path"), CadFormats.normalize(j.optString("format", j.optString("path").substringAfterLast('.'))), j.optLong("size"), vs,
            j.optString("tool"), j.optLong("vertices", -1), j.optLong("triangles", -1), j.optString("asset"), j.optString("thumb"))
    }

    private fun strs(a: org.json.JSONArray?): List<String> = (0 until (a?.length() ?: 0)).map { a!!.optString(it) }
    private fun nums(a: org.json.JSONArray?): List<Double> = (0 until (a?.length() ?: 0)).map { a!!.optDouble(it) }
}

/** #2490 field-equal: what the app's real documents read as, before and after. */
class ParityTest {
    private fun repo(path: String): File = generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, path) }.first { it.exists() }
    private val manifest = repo("ad_Hardtech-CAD/app/src/main/assets/cad/models.json").readText()
    private val build = JSONObject(repo("ad_Hardtech-CAD/build.json").readText())

    /** A derived view, a bundled one, missing and null fields, numbers written as text. */
    private val edge = """{"categories":[{"id":"a"},{"id":""},{"id":"b","label":"Bee"}],"models":[
      {"id":"x","path":"p/x.STP","format":"STP","sha256":"${"A".repeat(64)}","size":"12","source":null,"stats":{"vertices":3},
       "bbox":{"min":[0,1.5,"2"],"max":[1,2,3]},"materials":["m",2],"material_count":"2","view":{"asset":"cad/x.glb","sha256":"${"b".repeat(64)}"},
       "derived":[{"path":"d/x.ifc","sha256":"${"c".repeat(64)}"},{"path":"bad"}],"conversion_log":["one"]},
      {"id":"y","path":"y.glb","format":"glb","sha256":"short"}, 7]}"""

    @Test fun manifestAndCategoriesReadTheSame() {
        for (doc in listOf(manifest, edge, "not json", "[]", "{}")) {
            assertEquals(Legacy.parse(doc), ModelManifest.parse(doc))
            assertEquals(Legacy.categories(doc), ModelManifest.categories(doc))
        }
        assertTrue("the bundled manifest has models", ModelManifest.parse(manifest).isNotEmpty())
    }

    @Test fun librariesReadTheSame() {
        val doc = build.getJSONObject("ui").getJSONObject("libraries").toString()
        // org.json's JVM object has no key order, Android's and kotlinx's keep the document's
        assertEquals(Legacy.libraries(doc).sortedBy { it.id }, CadLibraries.parse(doc).sortedBy { it.id })
        assertTrue(CadLibraries.parse(doc).isNotEmpty())
    }
}
