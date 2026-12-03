package com.diegonmarcos.cloudagenda.configs

import com.diegonmarcos.superapp.fleetconfigs.FleetCacheStores
import com.diegonmarcos.superapp.fleetconfigs.FleetConfigs
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #2030 Cloud Tasks' Cache & Data: build.json declares the app's stores (the calendar pages' WebView profile and HTTP cache, the AI
 * chat, the update cache, diagnostics and fleet data) in the shape libs:ui-nav-bars bakes, and each store covers the folder the
 * sources name. Each check is shown to fail on a mutant: a dropped store, a folder no store covers.
 */
class TasksCacheStores2030Test {
    private val mustDeclare = listOf("webview", "webview-http-cache", "ai-sessions", "apk-cache", "crashes", "telemetry")

    private fun stores(): JSONArray {
        val bj = generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, "build.json") }
            .first { it.isFile && it.readText().contains("\"background_network\"") }
        return JSONObject(bj.readText()).getJSONObject("background_network").getJSONArray("stores")
    }

    private fun decls(st: JSONArray) = FleetConfigs.parse(JSONObject().put("cache_stores", st).toString()).cacheStores

    private fun missing(st: JSONArray): List<String> = decls(st).map { it.id }.let { ids -> mustDeclare.filter { it !in ids } }

    @Test fun build_json_declares_the_tasks_stores_with_every_field() {
        val st = stores()
        assertEquals(emptyList<String>(), missing(st))
        val d = decls(st)
        assertEquals(st.length(), d.size)
        assertEquals(d.size, d.map { it.id }.toSet().size)
        assertTrue(d.all { it.what.isNotBlank() && it.refetchCost.isNotBlank() && it.invalidation.isNotBlank() })
    }

    @Test fun the_folders_the_sources_name_are_covered() {
        val paths = decls(stores()).map { it.path }
        for (p in listOf("files/ai-sessions.json", "app_webview/Default/Local Storage", "cache/WebView/Default/HTTP Cache", "no_backup/updater/apk-cache"))
            assertTrue("$p is undeclared", paths.any { FleetCacheStores.covers(it, p) })
        // mutant: a folder no store names stays undeclared
        assertTrue(paths.none { FleetCacheStores.covers(it, "files/not-a-store") })
    }

    @Test fun a_dropped_store_is_caught() {
        val st = stores()
        val mutant = JSONArray().also { a -> (0 until st.length()).map { st.getJSONObject(it) }.filter { it.optString("id") != "webview" }.forEach { a.put(it) } }
        assertEquals(listOf("webview"), missing(mutant))
    }
}
