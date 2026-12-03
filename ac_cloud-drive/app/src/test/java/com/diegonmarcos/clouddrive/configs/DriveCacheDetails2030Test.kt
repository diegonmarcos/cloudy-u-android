package com.diegonmarcos.clouddrive.configs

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
 * #2030 Cloud Drive's Cache & Data: the sync-state section lists each file of the sync stores, and build.json declares Drive's stores
 * in the shape libs:ui-nav-bars bakes, covering every folder the sources name. Each check is shown to fail on a mutant: a dropped
 * store, a file outside the sync stores counted, a folder no store covers.
 */
class DriveCacheDetails2030Test {
    @get:Rule val tmp = TemporaryFolder()

    private val mustDeclare = listOf("git-sync", "rclone", "mounts", "unison", "storage", "local-apps", "data-scan", "opened-files")

    private fun stores(): JSONArray {
        val bj = generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, "build.json") }
            .first { it.isFile && it.readText().contains("\"background_network\"") }
        return JSONObject(bj.readText()).getJSONObject("background_network").getJSONArray("stores")
    }

    private fun decls(st: JSONArray) = FleetConfigs.parse(JSONObject().put("cache_stores", st).toString()).cacheStores
    private fun missing(st: JSONArray) = decls(st).map { it.id }.let { ids -> mustDeclare.filter { it !in ids } }

    @Test fun each_sync_file_is_a_line() {
        val files = tmp.newFolder("files")
        File(files, "git-sync").mkdirs(); File(files, "git-sync/repos.json").writeBytes(ByteArray(300)); File(files, "git-sync/history.json").writeBytes(ByteArray(100))
        File(files, "rclone").mkdirs(); File(files, "rclone/jobs.json").writeBytes(ByteArray(50))
        File(files, "unison/arch").mkdirs(); File(files, "unison/arch/a1").writeBytes(ByteArray(70))
        File(files, "crashes").mkdirs(); File(files, "crashes/crash-1.txt").writeBytes(ByteArray(4000))   // not a sync store
        val r = DriveCacheDetails.syncState(files)
        assertEquals(listOf("git-sync/repos.json", "git-sync/history.json", "unison/arch/a1", "rclone/jobs.json"), r.children.map { it.name })
        assertEquals(520L, r.bytes)              // mutant: the crash log counted would add 4000
        assertEquals(4L, r.files)
        assertEquals(0L, DriveCacheDetails.syncState(File(files, "absent")).bytes)
    }

    @Test fun build_json_declares_drive_stores_with_every_field() {
        val st = stores()
        assertEquals(emptyList<String>(), missing(st))
        val d = decls(st)
        assertEquals(st.length(), d.size)
        assertEquals(d.size, d.map { it.id }.toSet().size)
        assertTrue(d.all { it.what.isNotBlank() && it.refetchCost.isNotBlank() && it.invalidation.isNotBlank() })
        val paths = d.map { it.path }
        for (p in listOf("files/git-sync/repos.json", "files/rclone/jobs.json", "files/mounts/mounts.json", "files/unison/pairs.json", "files/cloud-drive-cache", "cache/agents"))
            assertTrue("$p is undeclared", paths.any { FleetCacheStores.covers(it, p) })
        assertTrue(paths.none { FleetCacheStores.covers(it, "files/not-a-store") })   // mutant: an unnamed folder stays undeclared
    }

    @Test fun a_dropped_store_is_caught() {
        val st = stores()
        val mutant = JSONArray().also { a -> (0 until st.length()).map { st.getJSONObject(it) }.filter { it.optString("id") != "unison" }.forEach { a.put(it) } }
        assertEquals(listOf("unison"), missing(mutant))
    }
}
