package com.diegonmarcos.cloudnews

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** #2540 nothing Cloud News showed before the redesign is gone: test/field-parity-2540.json, the rule of test/field-parity-2540.py. */
class FieldParity2540Test {
    private val inventory = Json.parseToJsonElement(File("../test/field-parity-2540.json").readText()) as JsonObject
    private val sources = File("src/commonMain/kotlin/com/diegonmarcos/cloudnews").listFiles().orEmpty().filter { it.extension == "kt" }
        .associate { it.nameWithoutExtension to it.readText().replace(Regex("""(?m)^\s*(//|\*|/\*).*$"""), "") }
    private val build = File("../build.json").readText()

    private fun JsonElement?.obj() = this as? JsonObject ?: JsonObject(emptyMap())
    private fun JsonElement?.list() = (this as? JsonArray).orEmpty()
    private fun JsonElement?.text() = (this as? JsonPrimitive)?.content.orEmpty()

    private fun missing(src: Map<String, String>, buildText: String): List<String> {
        val every = src.values.joinToString("\n")
        val ui = Json.parseToJsonElement(buildText).obj()["ui"].obj()["sections"].list().map { it.obj() }.associateBy { it["id"].text() }
        val moved = inventory["moved"].obj()
        val out = mutableListOf<String>()
        inventory["consts"].list().map { it.obj() }.forEach { c ->
            val owner = c["object"].text()
            val name = c["name"].text()
            val key = "$owner.$name"
            if (key in moved) {
                if (moved[key].obj()["to"].text() !in buildText) out += "moved word $key"
            } else if ("const val $name = \"${c["value"].text()}\"" !in every) {
                out += "word $key"
            } else if (c["used"].text() == "true" && !Regex("""\b$owner\.$name\b""").containsMatchIn(every)) {
                out += "unused word $key"
            }
        }
        inventory["tabs"].obj().forEach { (tab, rows) ->
            val text = inventory["files"].obj()[tab].list().joinToString("\n") { src[it.text()].orEmpty() }
            rows.obj()["literals"].list().map { it.text() }.forEach { if ("\"$it\"" !in text && "\"$it\"" !in buildText) out += "$tab text $it" }
            rows.obj()["controls"].list().map { it.text() }.forEach { if (it !in text) out += "$tab control $it" }
        }
        inventory["nav"].list().map { it.obj() }.forEach { s ->
            val id = s["section"].text()
            val now = ui[id]
            if (now == null || now["label"].text() != s["label"].text()) out += "page $id"
            else if (!now["pages"].list().map { it.obj()["id"].text() }.containsAll(s["pages"].list().map { it.text() })) out += "configs page of $id"
        }
        return out
    }

    private fun mutant(file: String, old: String, new: String): List<String> =
        missing(sources + (file to sources.getValue(file).replace(old, new)), build)

    @Test fun `every word, control and page is still there`() {
        assertEquals(emptyList<String>(), missing(sources, build))
    }

    @Test fun `each kind of loss is caught`() {
        assertTrue("word", mutant("FeedData", "const val LOAD_MORE = \"Load more\"", "").isNotEmpty())
        assertTrue("undrawn word", mutant("FeedScreen", "FeedText.LOAD_MORE", "\"\"").isNotEmpty())
        assertTrue("action", mutant("FeedCards", "actions.addToCalendar(", "ignore(").isNotEmpty())
        assertTrue("saved word", mutant("SavedScreen", "SavedText.PICK_DAY", "\"\"").isNotEmpty())
        assertTrue("configs call", mutant("ConfigsScreen", "\"removeTopic\"", "\"x\"").isNotEmpty())
        assertTrue("media word", mutant("MediaScreen", "MediaText.RETRY", "\"\"").isNotEmpty())
        assertTrue("events control", mutant("EventsScreen", "BasicTextField(", "Nothing(").isNotEmpty())
        assertTrue("page", missing(sources, build.replace("\"id\": \"saved\",", "\"id\": \"kept\",")).isNotEmpty())
        assertTrue("configs page", missing(sources, build.replace("{\"id\": \"apify\", \"label\": \"Apify\", \"icon\": \"cloud\"},", "")).isNotEmpty())
    }
}
