package com.diegonmarcos.superapp.fleetlogcat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FleetLogcatModelTest {
    private val lines = """
        --------- beginning of main
        12-19 10:00:00.001 10123  100  101 I ActivityManager: started
        12-19 10:00:01.002 10123  100  101 E MyTag: boom
        12-19 10:00:02.003 10456  200  201 W Other: careful
    """.trimIndent()

    @Test fun parsesRecordsAndKeepsSeparatorsAsNonRecords() {
        val r = LogcatModel.parse(lines)
        assertEquals(4, r.size)
        assertEquals(' ', r[0].level); assertEquals(-1, r[0].uid)
        assertEquals(10123, r[1].uid); assertEquals('I', r[1].level); assertEquals("ActivityManager", r[1].tag)
        assertEquals('E', r[2].level)
    }

    @Test fun filtersByLevelTagAndQueryAndOnlyRecordsWhenAFilterIsSet() {
        val r = LogcatModel.parse(lines)
        assertEquals(4, LogcatModel.filter(r, 'V', "", "").size)
        assertEquals(listOf('E'), LogcatModel.filter(r, 'E', "", "").map { it.level })
        assertEquals(listOf("MyTag"), LogcatModel.filter(r, 'V', "mytag", "").map { it.tag })
        assertEquals(1, LogcatModel.filter(r, 'V', "", "careful").size)
    }

    @Test fun clearIsAMarkInTheStream() {
        val r = LogcatModel.parse(lines)
        assertEquals(1, LogcatModel.afterMark(r, r[2].raw).size)
        assertEquals("a mark the ring dropped shows all", 4, LogcatModel.afterMark(r, "gone").size)
    }

    @Test fun theExportIsOneTitledBlockPerApp() {
        val r = LogcatModel.parse(lines)
        val out = LogcatModel.combine(listOf("A (a.pkg)" to r.take(2), "B (b.pkg)" to r.drop(3)))
        assertTrue(out.startsWith("===== A (a.pkg) (2 lines) ====="))
        assertTrue(out.contains("===== B (b.pkg) (1 lines) ====="))
    }

    @Test fun theFleetAppsComeFirstThenAToZ() {
        val o = FleetLogcat.order(listOf(FleetLogcat.App("Zed", "org.z", 1), FleetLogcat.App("Cloud Mail", "com.diegonmarcos.mail", 2), FleetLogcat.App("Alpha", "org.a", 3)))
        assertEquals(listOf("Cloud Mail", "Alpha", "Zed"), o.map { it.label })
    }

    @Test fun aLongShareIsCutToTheTailAndSaysSo() {
        val s = LogcatModel.shareable("x".repeat(300_000), 1000)
        assertTrue(s.startsWith("[tail: last 1000 of 300000 chars]"))
    }
}
