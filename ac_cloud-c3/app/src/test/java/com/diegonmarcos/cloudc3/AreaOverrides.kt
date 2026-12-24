package com.diegonmarcos.cloudc3

import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** #2276 build.json ui.projects_nav.area_overrides applied to a Cloud Me area page, as data/gen_projects_nav.py applies it. */
object AreaOverrides {
    fun apply(area: JsonObject): JsonObject {
        var dir = File("").absoluteFile
        while (dir.parentFile != null && !File(dir, "build.json").isFile) dir = dir.parentFile
        val nav = Json.parseToJsonElement(File(dir, "build.json").readText()).jsonObject["ui"]!!.jsonObject["projects_nav"]!!.jsonObject
        val decl = nav["area_overrides"]!!.jsonObject[area.id()] as? JsonArray ?: return area
        val have = (area["pages"] as? JsonArray).orEmpty().map { it.jsonObject }
        val byId = have.associateBy { it.id() }
        val listed = decl.map { it.jsonObject }.map { JsonObject(byId[it.id()].orEmpty() + it) }
        val ids = listed.map { it.id() }.toSet()
        return JsonObject(area + ("pages" to JsonArray(listed + have.filterNot { it.id() in ids })))
    }

    private fun JsonObject.id() = this["id"]!!.jsonPrimitive.content
}
