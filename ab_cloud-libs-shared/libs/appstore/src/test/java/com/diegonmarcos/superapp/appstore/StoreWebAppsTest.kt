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
}
