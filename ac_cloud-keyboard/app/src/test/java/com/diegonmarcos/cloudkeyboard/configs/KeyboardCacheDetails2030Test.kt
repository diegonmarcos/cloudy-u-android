package com.diegonmarcos.cloudkeyboard.configs

import com.diegonmarcos.superapp.fleetconfigs.FleetConfigs
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * #2030 Cloud Keyboard's Cache & Data: the language-data section measures each dictionary language and each voice model, and
 * build.json declares the keyboard's stores (the declaration parses into the shape libs:ui-nav-bars bakes). Each check is shown to
 * fail on a mutant: a dropped store, a loose file counted as a language.
 */
class KeyboardCacheDetails2030Test {
    @get:Rule val tmp = TemporaryFolder()

    private val mustDeclare = listOf("dictionaries", "voice-models", "keyboard-database", "clipboard-files", "keyboard-media", "grabber-shots")

    private fun stores(): JSONArray {
        val bj = generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, "build.json") }
            .first { it.isFile && it.readText().contains("\"background_network\"") }
        return JSONObject(bj.readText()).getJSONObject("background_network").getJSONArray("stores")
    }

    private fun missing(stores: JSONArray): List<String> {
        val ids = FleetConfigs.parse(JSONObject().put("cache_stores", stores).toString()).cacheStores.map { it.id }
        return mustDeclare.filter { it !in ids }
    }

    @Test fun every_dictionary_language_and_voice_model_is_a_line() {
        val dicts = tmp.newFolder("dicts"); val vosk = tmp.newFolder("vosk")
        File(dicts, "en-US").mkdirs(); File(dicts, "en-US/main.dict").writeBytes(ByteArray(700)); File(dicts, "en-US/emoji.dict").writeBytes(ByteArray(100))
        File(dicts, "es").mkdirs(); File(dicts, "es/main.dict").writeBytes(ByteArray(300))
        File(dicts, "fr").mkdirs()                                       // an empty language folder is no line
        File(dicts, "stray.txt").writeBytes(ByteArray(5000))             // a loose file is not a language
        File(vosk, "vosk-model-small-en-us/am").mkdirs(); File(vosk, "vosk-model-small-en-us/am/final.mdl").writeBytes(ByteArray(900))
        val r = KeyboardCacheDetails.languageData(dicts, vosk)
        assertEquals(
            listOf("Voice model · vosk-model-small-en-us", "Dictionary · en-US", "Dictionary · es"),
            r.children.map { it.name },
        )
        assertEquals(2000L, r.bytes)
        assertEquals(4L, r.files)
        // mutant: the loose file counted would add 5000 bytes; absent roots read as empty
        assertTrue(r.children.none { it.name.contains("stray") })
        assertEquals(0L, KeyboardCacheDetails.languageData(File(dicts, "absent"), File(vosk, "absent")).bytes)
    }

    @Test fun build_json_declares_the_keyboard_stores_with_every_field() {
        val st = stores()
        assertEquals(emptyList<String>(), missing(st))
        val decls = FleetConfigs.parse(JSONObject().put("cache_stores", st).toString()).cacheStores
        assertEquals(st.length(), decls.size)
        assertTrue(decls.all { it.what.isNotBlank() && it.refetchCost.isNotBlank() && it.invalidation.isNotBlank() })
        assertEquals("files/vosk", decls.first { it.id == "voice-models" }.path)
        assertEquals("files/dicts", decls.first { it.id == "dictionaries" }.path)
    }

    @Test fun a_dropped_store_is_caught() {
        val st = stores()
        val mutant = JSONArray().also { a -> (0 until st.length()).map { st.getJSONObject(it) }.filter { it.optString("id") != "voice-models" }.forEach { a.put(it) } }
        assertEquals(listOf("voice-models"), missing(mutant))
    }
}
