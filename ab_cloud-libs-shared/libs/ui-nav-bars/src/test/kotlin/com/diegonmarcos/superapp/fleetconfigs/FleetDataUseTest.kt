package com.diegonmarcos.superapp.fleetconfigs

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * #2039 Configs > Cache & Data: Data use (the BackgroundNet ledger, format v1, read without libs:core), each store's last refresh
 * result, per-store Clear (what it deletes, where it is not offered, links never followed) and the exports carrying both.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FleetDataUseTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun decl(id: String, metered: String = "never", store: String = "") = BgNetJobDecl(id, metered, 0, 0, 0, store, "why $id", "app")
    private fun store(id: String, path: String, refetch: String = "Each file again.") = CacheStoreDecl(id, id, path, "", refetch, "", true)

    private fun ledger(dir: File) {
        File(dir, FleetDataUse.FILE).writeText(
            FleetDataUse.HEADER + "\n" +
                "2026-12-04\tsync\tunmetered\t100\t10\t2\t0\t1764800000000\t\n" +
                "2026-12-04\tsync\tmetered\t0\t0\t1\t3\t1764800100000\tmetered network: unmetered Wi-Fi only\n" +
                "2026-12-01\tsync\tmetered\t40\t0\t1\t0\t1764500000000\t\n" +
                "2026-11-30\tsync\tunmetered\t999\t0\t1\t0\t1764400000000\t\n" +
                "2026-12-04\tgone\tunmetered\t5\t0\t1\t0\t1764800000000\t\n" +
                "broken line\n",
        )
        File(dir, FleetDataUse.STORES).writeText(FleetDataUse.STORES_HEADER + "\npins\t1764800000000\trefused\t0\tsync\tmetered network\n")
    }

    @Test fun everyDeclaredJobIsListedWithTodayAndTheMonthPerNetwork() {
        val dir = tmp.newFolder("bgnet")
        ledger(dir)
        val lines = FleetDataUse.summary(listOf(decl("sync", store = "pins"), decl("idle")), FleetDataUse.rows(dir), "2026-12-04")
        assertEquals(listOf("sync", "idle", "gone"), lines.map { it.id })
        val sync = lines[0]
        assertEquals(110L, sync.today.unmetered)
        assertEquals(0L, sync.today.metered)
        assertEquals(110L, sync.month.unmetered)
        assertEquals("November is not this month", 40L, sync.month.metered)
        assertEquals(4, sync.month.runs)
        assertEquals(3, sync.month.refused)
        assertEquals("metered network: unmetered Wi-Fi only", sync.lastRefusal)
        assertEquals("a declared job that never ran shows zeros", 0L, lines[1].month.total)
        assertNull("an id the build no longer declares is still listed", lines[2].job)
        assertEquals(115L, FleetDataUse.total(lines, month = false).total)
        assertEquals("refused", FleetDataUse.stores(dir).getValue("pins").result)
        assertEquals(listOf("sync"), FleetDataUse.jobsOf("pins", listOf(decl("sync", store = "pins"), decl("idle"))).map { it.id })
    }

    @Test fun noLedgerReadsAsNothing() {
        val dir = tmp.newFolder("none")
        assertTrue(FleetDataUse.rows(dir).isEmpty())
        assertTrue(FleetDataUse.stores(dir).isEmpty())
    }

    @Test fun clearIsNotOfferedWhereItWouldBreakTheApp() {
        assertEquals(FleetStoreClear.NOT_OFFERED_OPEN, FleetStoreClear.notOffered(store("db", "databases/mail.db")))
        assertEquals(FleetStoreClear.NOT_OFFERED_OPEN, FleetStoreClear.notOffered(store("p", "shared_prefs/x.xml")))
        assertEquals(FleetStoreClear.NOT_OFFERED_WEBVIEW, FleetStoreClear.notOffered(store("w", "app_webview")))
        assertEquals(FleetStoreClear.NOT_OFFERED_TOP, FleetStoreClear.notOffered(store("f", "files")))
        assertNull(FleetStoreClear.notOffered(store("t", "files/tiles")))
        assertNull(FleetStoreClear.notOffered(store("s", "cache/sound*.wav")))
        assertTrue(FleetStoreClear.irreplaceable(store("u", "files/sheets", "Not refetchable: the user's own work.")))
        assertFalse(FleetStoreClear.irreplaceable(store("t", "files/tiles")))
    }

    @Test fun clearDeletesWhatThePathNamesAndNeverFollowsALink() {
        val data = tmp.newFolder("data")
        val tiles = File(data, "files/tiles").apply { mkdirs() }
        File(tiles, "a.pbf").writeText("x")
        File(tiles, "sub").mkdirs(); File(tiles, "sub/b.pbf").writeText("y")
        val outside = tmp.newFolder("outside")
        File(outside, "keep.txt").writeText("keep")
        java.nio.file.Files.createSymbolicLink(File(tiles, "link").toPath(), outside.toPath())
        val keep = File(data, "files/other.txt").apply { writeText("other") }
        assertEquals(3, FleetStoreClear.clear(FleetCacheStores.resolve("files/tiles", data)))
        assertTrue("the folder itself stays", tiles.isDirectory)
        assertEquals(0, tiles.listFiles()!!.size)
        assertTrue("a link's target is never touched", File(outside, "keep.txt").isFile)
        assertTrue("a sibling is not touched", keep.isFile)
        val cache = File(data, "cache").apply { mkdirs() }
        File(cache, "sound1.wav").writeText("1"); File(cache, "sound2.wav").writeText("2"); File(cache, "other.bin").writeText("3")
        assertEquals(2, FleetStoreClear.clear(FleetCacheStores.resolve("cache/sound*.wav", data)))
        assertTrue(File(cache, "other.bin").isFile)
        assertEquals(0, FleetStoreClear.clear(null))
    }

    @Test fun theExportsCarryDataUseAndTheLastRefresh() {
        val dir = tmp.newFolder("bgnet2")
        ledger(dir)
        val use = FleetDataUse.summary(listOf(decl("sync", store = "pins")), FleetDataUse.rows(dir), "2026-12-04")
        val results = FleetDataUse.stores(dir)
        val st = store("pins", "files/pins")
        val row = CacheRow(CacheRowSpec(FleetCacheStores.rowId("pins"), "pins", CacheKind.STORES, "files/pins", CacheLoader { CacheReading(0, 0, 0) }), CacheRowState.Reading(null))
        val meta = FleetCacheReport.Meta("App", "com.x", "1", "abc", 1_764_800_000_000L)
        val md = FleetCacheReport.markdown(meta, listOf(row), listOf(st), use, results)
        assertTrue(md, md.contains("## Data use (background jobs)"))
        assertTrue(md, md.contains("| sync | never |"))
        assertTrue(md, md.contains("Last refresh per store"))
        val js = JSONObject(FleetCacheReport.json(meta, listOf(row), listOf(st), use, results))
        assertEquals("sync", js.getJSONArray("data_use").getJSONObject(0).getString("job"))
        assertEquals(40L, js.getJSONArray("data_use").getJSONObject(0).getJSONObject("month").getLong("metered"))
        assertEquals("refused", js.getJSONArray("rows").getJSONObject(0).getJSONObject("last_refresh").getString("result"))
        assertFalse("the old call shape still works", FleetCacheReport.markdown(meta, listOf(row), listOf(st)).contains("Data use"))
    }
}
