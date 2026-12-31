package com.diegonmarcos.cgomniverse

import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2490 field parity of the move to kotlinx.serialization: every declared field reaches the shared code as org.json read it. */
class KmpParityTest {
    private fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }

    @Test fun everyFieldOfEveryWorldIsRead() {
        val text = File("../data/store.json").readText()
        val declared = JSONObject(text).getJSONArray("entries").objects()
        val read = Store.parse(text)
        assertTrue(declared.isNotEmpty())
        assertEquals(declared.map { o ->
            val m = o.optJSONObject("model")
            World(
                id = o.getString("id"), name = o.optString("name"), url = o.getString("url"), type = o.optString("type"), dimension = o.optString("dimension"),
                framework = o.optString("framework"),
                stack = o.optJSONArray("stack")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty(),
                vr = o.optBoolean("vr", false), description = o.optString("description"),
                status = LinkStatus.parse(o.optString("status")), checked = o.optString("checked"), wayback = o.optString("wayback"),
                launchQuery = o.optString("launch_query"),
                launchQueryCpu = if (o.has("launch_query_cpu")) o.optString("launch_query_cpu") else null,
                model = m?.let {
                    ModelRef(it.getString("glb"), it.getString("sha256"), it.optLong("size"), it.optString("photo"), it.optString("format"),
                        it.optString("software"), it.optString("units", "m"), it.optInt("parts"), it.optInt("triangles"))
                },
                renderGraceMs = o.optLong("render_grace_s", 0L) * 1000L,
                framable = o.optBoolean("framable", true),
            )
        }, read)
    }

    @Test fun everyFieldOfEveryDeclaredPageEntryIsRead() {
        val stacks = JSONObject(File("../build.json").readText()).getJSONObject("ui").getJSONObject("stacks")
        for (id in stacks.keys()) {
            assertEquals(id, stacks.getJSONArray(id).objects().map {
                Entry(it.optString("kind", Pages.KIND_ENTRY), it.optString("title"), it.optString("subtitle"), it.optString("site"), it.optString("registry"),
                    it.optString("repo"), it.optString("path"), it.optBoolean("planned", false), it.optString("note"))
            }, Pages.entries(stacks.toString(), id))
        }
    }

    @Test fun theStatsAndRenderAnswersReadAsBefore() {
        val js = """{"fps":59.5,"frameMs":16.8,"drawCalls":12,"triangles":3400,"vertices":900,"geometries":4,"textures":2,"gpu":"Adreno","lite":true,"background":"sky","canvas":[1080,2000]}"""
        assertEquals(GraphicsStats.Stats(59.5, 16.8, 12, 3400, 900, 4, 2, "Adreno", "lite bg sky 1080x2000"), GraphicsStats.parseAvatar(js))
        val page = """{"vw":400,"vh":800,"vis":"visible","raf":60,"timer":true,"io":true,"canvases":2,"drawn":1,"blank":1,"unreadable":0,"cw":400,"ch":700,"videos":1,"vready":1,"vframes":30,"verr":0,"imgs":3,"ibroken":1,"gl":1,"gpu":2,"d2":3,"glc":1}"""
        val expected = RenderProbe.Page(400, 800, "visible", 60, true, true, 2, 1, 1, 0, 400, 700, 1, 1, 30, 0, 3, 1, 1, 2, 3, 1)
        assertEquals(expected, RenderProbe.parse(page))
        assertEquals(expected, RenderProbe.parse(JSONObject.quote(page)))
    }

    /** The shared screens ask for strings and colours by name; a name the resources lack is an error only when the page is drawn. */
    @Test fun everyResourceNameTheSharedScreensAskForIsDeclared() {
        val shared = File("src/commonMain/kotlin").walk().filter { it.extension == "kt" }.joinToString("\n") { it.readText() }
        fun declared(file: String, tag: String) = Regex("<$tag name=\"(\\w+)\"").findAll(File("src/main/res/values/$file").readText()).map { it.groupValues[1] }.toSet() + "app_name"
        val strings = declared("strings.xml", "string")
        val vox = Regex("val keys = listOf\\(([^)]*)\\)").find(shared)!!.groupValues[1].let { Regex("\"(\\w+)\"").findAll(it).map { m -> "vox_" + m.groupValues[1] }.toList() }
        val asked = Regex("fleetString\\(\"(\\w+)\"\\)").findAll(shared).map { it.groupValues[1] }.toList() + vox +
            Regex("\"((?:filter|badge)_\\w+)\"").findAll(shared).map { it.groupValues[1] }.toList()
        assertTrue(asked.size > 20)
        assertEquals(emptyList<String>(), asked.filter { it !in strings })
        val colours = declared("colors.xml", "color")
        assertEquals(emptyList<String>(), Regex("fleetColor\\(\"(\\w+)\"\\)").findAll(shared).map { it.groupValues[1] }.filter { it !in colours }.toList())
    }

    @Test fun theApiCommitAnswerReadsAsTheFeedDoes() {
        val api = """{"sha":"085009c8e52acc1469f9cb26914c1a242122c165","commit":{"author":{"date":"2026-11-17T22:26:51Z"},"message":"first line & more\n\nbody"}}"""
        assertEquals(VoxCommit("085009c", "2026-11-17", "first line & more"), Voxelverse.commit(api))
        assertEquals(null, Voxelverse.commit("{}"))
    }
}
