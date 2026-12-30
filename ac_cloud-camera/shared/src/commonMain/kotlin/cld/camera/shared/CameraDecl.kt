package cld.camera.shared

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject

/** One row of res/xml/camera_options.xml: [action] a real control, [builtin] always on, [reason] why the app cannot do it. */
data class OptionRow(val name: String, val action: String, val reason: String, val builtin: String)

data class OptionCategory(val id: String, val title: String, val short: String, val pages: String, val options: List<OptionRow>)

data class Options(val categories: List<OptionCategory>, val zoomPresets: List<Float>) {
    companion object {
        /** The document app/build.gradle derives from res/xml/camera_options.xml. */
        fun parse(json: String): Options {
            val root = Json.parseToJsonElement(json).jsonObject
            val categories = (root["categories"] as? JsonArray).orEmpty().map { it.jsonObject }.map { c ->
                OptionCategory(
                    c.text("id"), c.text("title"), c.text("short"), c.text("pages"),
                    c["options"]?.jsonArray.orEmpty().map { it.jsonObject }.map { OptionRow(it.text("name"), it.text("action"), it.text("reason"), it.text("builtin")) },
                )
            }
            return Options(categories, (root["zoom"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.content?.toFloatOrNull() })
        }

        private fun JsonObject.text(key: String): String = (this[key] as? JsonPrimitive)?.content.orEmpty()
    }
}
