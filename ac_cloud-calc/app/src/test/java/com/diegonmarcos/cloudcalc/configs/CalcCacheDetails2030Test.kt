package com.diegonmarcos.cloudcalc.configs

import com.diegonmarcos.superapp.fleetconfigs.FleetCacheStores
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
 * #2030 Cloud Calc's Cache & Data: the work section lists each sheet, recording and sound session and the camera photos, and
 * build.json declares Calc's stores in the shape libs:ui-nav-bars bakes. Each check is shown to fail on a mutant: a dropped store,
 * a stray file counted as a sheet, a sound session split in two.
 */
class CalcCacheDetails2030Test {
    @get:Rule val tmp = TemporaryFolder()

    private val mustDeclare = listOf("sheets", "recordings", "sound-sessions", "camera", "latex-share", "ai-sessions")

    private fun stores(): JSONArray {
        val bj = generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, "build.json") }
            .first { it.isFile && it.readText().contains("\"background_network\"") }
        return JSONObject(bj.readText()).getJSONObject("background_network").getJSONArray("stores")
    }

    private fun decls(st: JSONArray) = FleetConfigs.parse(JSONObject().put("cache_stores", st).toString()).cacheStores
    private fun missing(st: JSONArray) = decls(st).map { it.id }.let { ids -> mustDeclare.filter { it !in ids } }

    @Test fun each_sheet_recording_and_sound_session_is_a_line() {
        val sheets = tmp.newFolder("sheets"); val rec = tmp.newFolder("recordings"); val sound = tmp.newFolder("sound"); val cam = tmp.newFolder("camera")
        File(sheets, "Workbook.cloudsheet.json").writeBytes(ByteArray(400)); File(sheets, "notes.txt").writeBytes(ByteArray(9000))
        File(rec, "rec-1.wav").writeBytes(ByteArray(600))
        File(sound, "session-20261203-000000.csv").writeBytes(ByteArray(100)); File(sound, "session-20261203-000000.wav").writeBytes(ByteArray(250))
        File(cam, "last.jpg").writeBytes(ByteArray(50))
        val r = CalcCacheDetails.work(sheets, rec, sound, cam)
        assertEquals(listOf("Recording · rec-1.wav", "Sheet · Workbook", "Sound · session-20261203-000000", "Camera photos"), r.children.map { it.name })
        assertEquals(1400L, r.bytes)            // mutant: notes.txt counted as a sheet would add 9000
        assertEquals(5L, r.files)
        assertEquals(2L, r.children.first { it.name.startsWith("Sound") }.files)   // mutant: csv and wav as two lines
        assertEquals(0L, CalcCacheDetails.work(File(sheets, "x"), File(rec, "x"), File(sound, "x"), File(cam, "x")).bytes)
    }

    @Test fun build_json_declares_calc_stores_with_every_field() {
        val st = stores()
        assertEquals(emptyList<String>(), missing(st))
        val d = decls(st)
        assertEquals(st.length(), d.size)
        assertEquals(d.size, d.map { it.id }.toSet().size)
        assertTrue(d.all { it.what.isNotBlank() && it.refetchCost.isNotBlank() && it.invalidation.isNotBlank() })
        val paths = d.map { it.path }
        for (p in listOf("files/sheets", "files/recordings", "files/sound", "files/camera/last.jpg", "cache/latex"))
            assertTrue("$p is undeclared", paths.any { FleetCacheStores.covers(it, p) })
    }

    @Test fun a_dropped_store_is_caught() {
        val st = stores()
        val mutant = JSONArray().also { a -> (0 until st.length()).map { st.getJSONObject(it) }.filter { it.optString("id") != "sheets" }.forEach { a.put(it) } }
        assertEquals(listOf("sheets"), missing(mutant))
    }
}
