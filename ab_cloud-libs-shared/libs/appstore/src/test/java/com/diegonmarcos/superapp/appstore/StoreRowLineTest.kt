package com.diegonmarcos.superapp.appstore

import com.diegonmarcos.superapp.updater.FleetIdentity
import java.io.File
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2049 the fleet row line and its rule-16 field parity against the previous row (the 2026-12-04 Store screenshot rows). */
class StoreRowLineTest {

    private val utc = TimeZone.getTimeZone("UTC")

    // 2026-12-04 10:34 UTC as a fleet versionCode: 3,000,000 + minutes since 2026-01-01.
    private val code1034 = 3_000_000L + (java.time.Duration.between(
        java.time.LocalDateTime.of(2026, 1, 1, 0, 0), java.time.LocalDateTime.of(2026, 12, 4, 10, 34)).toMinutes())

    @Test fun rowIsQueueInstallDateVersionSizeInThatOrder() {
        val at = StoreRowLine.builtAtMs(StoreRowLine.Build("0.1.484474 (sha-abcd1234)", code1034, 1L))
        val line = StoreRowLine.row("downloading 42%", "Update available", at, StoreRowLine.version("0.1.484474 (sha-abcd1234)", "0.1.0-dev"), 49_200_000L)
        val tz = TimeZone.getDefault(); TimeZone.setDefault(utc)
        try {
            val l2 = StoreRowLine.row("downloading 42%", "Update available", at, StoreRowLine.version("0.1.484474 (sha-abcd1234)", "0.1.0-dev"), 49_200_000L)
            assertEquals(listOf("downloading 42%", "Update available", "10:34 04-12-26", "v0.1.484474", "49.2 MB"), l2.split(FleetIdentity.SEP))
        } finally { TimeZone.setDefault(tz) }
        assertEquals(5, line.split(FleetIdentity.SEP).size)
        // idle: no queue word at all
        val idle = StoreRowLine.row(null, "Installed", at, "v1.0.1", 1_000L)
        assertEquals(4, idle.split(FleetIdentity.SEP).size)
        assertTrue(idle.startsWith("Installed"))
    }

    @Test fun stampIsHourMinuteDayMonthYear() {
        val ms = java.time.LocalDateTime.of(2026, 12, 4, 10, 34).toInstant(java.time.ZoneOffset.UTC).toEpochMilli()
        assertEquals("10:34 04-12-26", StoreRowLine.stamp(ms, utc))
        assertNull(StoreRowLine.stamp(0L, utc))
    }

    @Test fun dateIsTheBuildsOwnTimeElseInstallElsePublished() {
        val built = StoreRowLine.builtAtMs(StoreRowLine.Build("x", code1034, 5L, 7L))
        assertEquals("10:34 04-12-26", StoreRowLine.stamp(built, utc))
        assertEquals(5L, StoreRowLine.builtAtMs(StoreRowLine.Build("x", 749L, 5L, 7L)))     // an upstream fork's code: install time
        assertEquals(7L, StoreRowLine.builtAtMs(StoreRowLine.Build(publishedAtMs = 7L)))   // not installed: published
    }

    @Test fun queueStatusIsRealJobStateAndNothingWhenIdle() {
        assertEquals("downloading 42% · 12 MB", StoreRowLine.queue("downloading", "downloading 42% · 12 MB", null, false, null))
        assertEquals("installing from cache…", StoreRowLine.queue("installing", "installing from cache…", null, true, null))
        assertEquals("queued", StoreRowLine.queue("queued", "queued", null, false, null))
        assertEquals("failed: cancelled", StoreRowLine.queue("update_available", "cancelled", "install", false, null))
        assertEquals("done", StoreRowLine.queue("installed", "installed", null, false, JobBoard.Row("p", "P", JobBoard.Phase.DONE)))
        assertEquals("failed: 403", StoreRowLine.queue("installed", "installed", null, false, JobBoard.Row("p", "P", JobBoard.Phase.FAILED, reason = "403")))
        assertEquals("cached (ready to install)", StoreRowLine.queue("cached", "cached (ready to install)", null, true, null))
        assertNull(StoreRowLine.queue("installed", "installed", null, false, null))
        assertNull(StoreRowLine.queue(null, null, null, false, null))
    }

    @Test fun versionDropsTheShaSuffixAndSaysWhenUndeclared() {
        assertEquals("v0.1.484474", StoreRowLine.version("0.1.484474 (sha-abcd1234)", "0.1.0-dev"))
        assertEquals("v0.1.0-dev", StoreRowLine.version(null, "0.1.0-dev"))
        assertEquals(FleetIdentity.NO_VERSION, StoreRowLine.version(null, null))
        assertEquals("49.2 MB", StoreRowLine.size(49_200_000L))
        assertEquals(FleetIdentity.NO_SIZE, StoreRowLine.size(0L))
    }

    /** The screenshot's rows, old line vs new row + detail: nothing lost (rule 16). */
    @Test fun fieldParityAgainstThePreviousRow() {
        data class Case(val declName: String?, val declCode: Long, val build: Long, val name: String?, val bytes: Long, val marker: String)
        val cases = listOf(
            Case("0.1.0-dev", 1, 3483853, "0.1.0-dev (sha-1234abcd)", 49_200_000, " · silent"),
            Case(null, 0, 202606022, "1.12.3 (sha-1234abcd)", 111_600_000, " · silent"),        // cloud-matrix: version not declared
            Case("0.29.0", 172, 172, null, 142_800_000, " · prompts"),
            Case(null, 0, 1, null, 264_500_000, ""),                                              // cloud-office: apk build 1
        )
        for (c in cases) {
            val old = listOf("installed", FleetIdentity.of(fakeApp(c.declName, c.declCode), installed(c.name ?: "x", c.build, c.bytes), FleetIdentity.SCAN))
                .joinToString(FleetIdentity.SEP) + c.marker
            val row = StoreRowLine.row(null, "Installed", 0L, StoreRowLine.version(c.name, c.declName), c.bytes)
            val detail = StoreRowLine.moved(c.declName, c.declCode, c.build, "abcdef012345", c.marker)
            assertEquals("lost: " + StoreRowLine.parity(old, row, detail) + " in $old", emptyList<String>(), StoreRowLine.parity(old, row, detail))
            // the moved fields are off the row
            assertTrue(row, !row.contains("declared code") && !row.contains("apk build") && !row.contains("silent") && !row.contains("prompts"))
        }
    }

    /** Mutations: a detail line that drops a moved field must break parity. */
    @Test fun parityCatchesADroppedField() {
        val old = "installed  ·  v0.1.0-dev (declared code 1, apk build 3483853)  ·  size 49.2 MB · silent"
        val row = StoreRowLine.row(null, "Installed", 0L, "v0.1.484474", 49_200_000)
        val full = StoreRowLine.moved("0.1.0-dev", 1, 3483853, null, " · silent")
        assertEquals(emptyList<String>(), StoreRowLine.parity(old, row, full))
        assertEquals(listOf("declared code 1"), StoreRowLine.parity(old, row, full.replace("declared code 1", "")))
        assertEquals(listOf("apk build 3483853"), StoreRowLine.parity(old, row, full.replace("apk build 3483853", "")))
        assertEquals(listOf("silent"), StoreRowLine.parity(old, row, full.replace("next update silent", "")))
        assertEquals(listOf("49.2 MB"), StoreRowLine.parity(old, row.replace("49.2 MB", ""), full))
    }

    // source-level: the fragment draws the row from StoreRowLine and the detail keeps the moved line and the old status
    @Test fun fragmentUsesTheLineAndKeepsTheMovedFieldsInTheDetail() {
        val f = listOf("src/main/java/com/diegonmarcos/superapp/appstore/StoreCloudFragment.kt",
            "ab_cloud-libs-shared/libs/appstore/src/main/java/com/diegonmarcos/superapp/appstore/StoreCloudFragment.kt").map(::File).first { it.isFile }
        val s = f.readText()
        assertTrue(s.contains("StoreRowLine.row(") && s.contains("StoreRowLine.queue("))
        assertTrue(s.contains("store-detail-moved:") && s.contains("StoreRowLine.moved(") && s.contains("store-detail-status:"))
        assertTrue("the row no longer appends the marker", !s.contains("ui.meta + marker"))
        assertTrue("the detail still gets the marker", s.contains("FleetDetail(ctx, app, ui, stg, build, marker)"))
    }

    private fun fakeApp(name: String?, code: Long) = com.diegonmarcos.superapp.updater.Fleet.App(
        id = "a", label = "A", pkg = "p", altId = null, registry = "", namespace = "", image = "", tag = "latest", asset = "",
        assets = emptyMap(), releaseUrl = "", repoUrl = "", ghcrPage = "", blocked = false, kind = "app",
        declaredVersionName = name, declaredVersionCode = code)

    private fun installed(name: String, code: Long, bytes: Long) =
        com.diegonmarcos.superapp.updater.Fleet.State.Installed(name, code, "", bytes)
}
