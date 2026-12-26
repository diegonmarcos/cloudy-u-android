package com.diegonmarcos.superapp.appstore

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** #2359 Store > Releases > WebApps rows from the SuperApp's IPC answer (the fixture libs:webengine's model test produces). */
class StoreWebAppsTest {
    private val json = listOf("../webengine", "ab_cloud-libs-shared/libs/webengine", "../ab_cloud-libs-shared/libs/webengine")
        .map { File(it, "src/test/resources/webapps-ipc-fixture.json") }.first { it.exists() }.readText()
    private val status = StoreWebApps.parse(json)

    @Test fun `rows carry every column`() {
        val calc = status.rows.first { it.id == "cloud-calc" }
        assertEquals("1.0", calc.version); assertEquals("bbb", calc.commit); assertEquals("2026-12-24T10:00:00Z", calc.publishedAt)
        assertEquals("bbb", calc.cachedCommit); assertEquals(1700000000000, calc.updatedAt)
        assertEquals(1000L, calc.codeBytes); assertEquals(50L, calc.dataBytes); assertEquals(1050L, calc.totalBytes)
        assertEquals(listOf("current", "outdated", "not cached", "not published"), status.rows.map { it.stateLabel })
    }

    @Test fun `the four filters and the header totals`() {
        fun ids(f: Int) = status.rows.filter { StoreWebApps.inFilter(it, f) }.map { it.id }
        assertEquals(4, ids(0).size)
        assertEquals(listOf("cloud-wiki"), ids(1))
        assertEquals(listOf("cloud-nav", "cloud-old"), ids(2))
        assertEquals(listOf("cloud-calc", "cloud-wiki"), ids(3))
        assertEquals("4 apps · cached 2 · outdated 1 · 1957", StoreWebApps.totals(status.rows) { it.toString() })
    }

    @Test fun `WebApps sits right after Libs and no other tab is lost`() {
        val groups = listOf("Apps", "Libs", "Lite-ML", "Tiny-ML")
        val before = StoreStrip.slots(groups, 4, "Ventoy", 3, true, "Fleet Data")
        val after = StoreStrip.slots(groups, 4, "Ventoy", 3, true, "Fleet Data", 1, "WebApps")
        assertEquals(before, after.filter { it.kind != StoreStrip.KIND_WEBAPPS })
        assertTrue(after[2].kind == StoreStrip.KIND_WEBAPPS && after[1].label == "Libs")
    }

    private fun human(n: Long) = "$n KB"

    /** What today's two-line row showed, per app: the baseline of #2454's one-line row. */
    private fun oldFields(r: StoreWebApps.Row): List<String> = listOfNotNull(
        if (r.cached) "●" else "◯", r.id, r.stateLabel,
        if (r.commit.isEmpty()) "not published" else "published ${r.version} ${r.publishedAt.take(10)}",
        if (!r.cached) "not cached" else "cached ${r.cachedCommit.take(8)} T${r.updatedAt}",
        "wasm+assets ${human(r.codeBytes)}", "data ${human(r.dataBytes)}", "total ${human(r.totalBytes)}", "›",
    )

    private fun lost(r: StoreWebApps.Row, shown: String) = oldFields(r).filterNot { it in shown }

    @Test fun `the one-line row and its details keep every field of the two-line row`() {
        status.rows.forEach { r ->
            val cells = StoreWebApps.cells(r, false, ::human)
            assertEquals("every column is filled", StoreWebApps.Col.entries.toList(), StoreWebApps.Col.entries.filter { !cells[it].isNullOrEmpty() })
            val shown = (cells.values + StoreWebApps.details(r, ::human) { "T$it" }).joinToString("\n")
            assertEquals(r.id, emptyList<String>(), lost(r, shown))
            // mutant: a row without its details has lost fields
            assertTrue(lost(r, cells.values.joinToString("\n")).isNotEmpty())
        }
        val calc = StoreWebApps.cells(status.rows.first { it.id == "cloud-calc" }, true, ::human)
        assertEquals("1.0", calc[StoreWebApps.Col.PUB]); assertEquals("12-24", calc[StoreWebApps.Col.DATE])
        assertEquals("bbb", calc[StoreWebApps.Col.CACHED]); assertEquals("1050K", calc[StoreWebApps.Col.TOTAL])
    }

    @Test fun `a value that cannot be read says so, never 0`() {
        val r = StoreWebApps.parse("""{"apps":[{"id":"x","cache_error":"SecurityError","data_error":"","state":"not_cached"}]}""").rows.single()
        val cells = StoreWebApps.cells(r, false, ::human)
        assertEquals("not available", cells[StoreWebApps.Col.STATE])
        assertEquals("n/a", cells[StoreWebApps.Col.WASM]); assertEquals("n/a", cells[StoreWebApps.Col.TOTAL])
        assertTrue(StoreWebApps.details(r, ::human) { "" }.joinToString().contains("not available (SecurityError)"))
        assertTrue(StoreWebApps.totals(listOf(r), ::human).endsWith("1 not available"))
        assertTrue(!StoreWebApps.inFilter(r, 2))
    }

    @Test fun `the header time is the last measurement`() {
        val line = StoreWebApps.measured(7_000_000L, 9_000_000L, { "clock$it" }) { now, at -> "${now - at}s ago" }
        assertEquals("measured clock7000 (2000s ago) · after every web app open", line)
        assertEquals("not measured yet", StoreWebApps.measured(0L, 9L, { "" }) { _, _ -> "" })
    }
}
