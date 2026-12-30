package com.diegonmarcos.hardtechbiomed

import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.FleetRequest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive

/**
 * #1777 the served content of Hardtech-BioMed: what each tab teaches and which parts of which 3D model it lights. It is DATA read at run time
 * (data/fleet/biomed/content.json, next to the models), never baked into the APK: the guard of runtime data holds. A topic names the parts it
 * highlights by a SPEC (libs:cad-core viewer, `cadHighlight`): a substring of a node's name, or `system:<id>` for every node of a body system.
 * Shared (kotlinx.serialization only), so the parser and the spec rules are unit-tested on the JVM and compile for the web build.
 */
data class Topic(val id: String, val title: String, val text: String, val highlight: List<String>, val isolate: Boolean = false)
data class Group(val id: String, val label: String, val topics: List<Topic>)
data class Layer(val id: String, val label: String, val match: List<String>)
data class ModelRef(val id: String, val file: String, val sha256: String, val size: Long, val licence: String, val credit: String)
data class SceneTab(
    val id: String, val model: String, val title: String, val intro: String,
    val groups: List<Group>, val layers: List<Layer>, val hidden: List<String>,
)
data class BioContent(val models: Map<String, ModelRef>, val tabs: Map<String, SceneTab>, val notice: String)

object BioParse {
    private val SHA = Regex("[0-9a-f]{64}")

    /** The content, or null when [json] is not a content document of schemaVersion 1 (the caller then shows "content unavailable", never a crash). */
    fun parse(json: String): BioContent? {
        val root = parseObject(json) ?: return null
        if (root.long("schemaVersion") != 1L) return null
        val mo = root.obj("models") ?: return null
        val models = mo.keys.mapNotNull { id ->
            val o = mo.obj(id) ?: return@mapNotNull null
            val file = o.str("file"); val sha = o.str("sha256")
            if (file.isBlank() || !SHA.matches(sha)) null
            else id to ModelRef(id, file, sha, o.long("size"), o.str("licence"), o.str("credit"))
        }.toMap()
        val to = root.obj("tabs") ?: return null
        val tabs = to.keys.mapNotNull { id ->
            val o = to.obj(id) ?: return@mapNotNull null
            val model = o.str("model")
            if (model !in models) return@mapNotNull null
            val groups = o.objects("groups").map { g ->
                val topics = g.objects("topics").mapNotNull { t ->
                    val tid = t.str("id"); val title = t.str("title")
                    if (tid.isBlank() || title.isBlank()) null
                    else Topic(tid, title, t.str("text"), t.strings("highlight"), t.bool("isolate"))
                }
                Group(g.str("id"), g.str("label"), topics)
            }
            val layers = o.objects("layers").map { l -> Layer(l.str("id"), l.str("label"), l.strings("match")) }
            id to SceneTab(id, model, o.str("title"), o.str("intro"), groups, layers, o.strings("hidden"))
        }.toMap()
        return BioContent(models, tabs, root.str("notice"))
    }

    private fun array(spec: List<String>): String = JsonArray(spec.map { JsonPrimitive(it) }).toString()

    /** The page call that highlights [spec] (empty clears it); [isolate] hides every other part instead of dimming it. */
    fun highlightJs(spec: List<String>, isolate: Boolean): String =
        "window.cadHighlight&&window.cadHighlight(${array(spec)},'${if (isolate) "isolate" else "dim"}')"

    fun focusJs(spec: List<String>): String = "window.cadFocus&&window.cadFocus(${array(spec)})"
    fun showJs(spec: List<String>, on: Boolean): String = "window.cadShow&&window.cadShow(${array(spec)},$on)"

    /** Every topic id of a tab, in order (the nav-shape test and the parity test read it). */
    fun topicIds(t: SceneTab): List<String> = t.groups.flatMap { g -> g.topics.map { it.id } }
}

/** Run-time fetch of the content document, with an on-device cache (both targets, through the platform's HTTP and files). */
object BioStore {
    const val CONTENT = "content.json"
    private const val CACHED = "biomed-models/$CONTENT"

    /** The content text: fresh from [base] when reachable (and cached), else the cached copy, else null. */
    suspend fun contentText(platform: AppPlatform, base: String): String? {
        val reply = platform.http.send(FleetRequest(base + CONTENT, anonymous = true, timeoutMs = 15000))
        if (reply.ok && BioParse.parse(reply.body) != null) {
            runCatching { platform.files.writeText(CACHED, reply.body) }
            return reply.body
        }
        return runCatching { platform.files.readText(CACHED) }.getOrNull()
    }
}
