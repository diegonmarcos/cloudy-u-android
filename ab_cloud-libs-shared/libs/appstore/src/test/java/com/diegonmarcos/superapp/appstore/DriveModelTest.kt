package com.diegonmarcos.superapp.appstore

import com.diegonmarcos.superapp.appstore.DriveModel.Cell
import com.diegonmarcos.superapp.appstore.DriveModel.Column
import com.diegonmarcos.superapp.appstore.DriveModel.Kind
import com.diegonmarcos.superapp.appstore.DriveModel.Run
import com.diegonmarcos.superapp.appstore.DriveModel.RunFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2141 Drive: the Processes table's sort (every column, both directions), its two filter segments, the honest "needs <grant>" cells, the parsers and the tiles. */
class DriveModelTest {
    private fun row(name: String, kind: Kind = Kind.PHONE, run: Cell<Run> = Cell.of(Run.RUNNING), total: Cell<Long> = Cell.na(), apk: Cell<Long> = Cell.na(),
                    data: Cell<Long> = Cell.na(), cache: Cell<Long> = Cell.na(), mem: Cell<Long> = Cell.na(), cpu: Cell<Double> = Cell.na(), last: Cell<Long> = Cell.na(),
                    fleet: Boolean = true, state: String = "") =
        DriveModel.Row("$kind:$name", name, kind, "w", fleet, run, state, total, apk, data, cache, mem, "PSS", cpu, last)

    private val rows = listOf(
        row("Bravo", Kind.PHONE, Cell.of(Run.RUNNING), Cell.of(300), Cell.of(100), Cell.of(150), Cell.of(50), Cell.of(900), Cell.of(2.5), Cell.of(1_000)),
        row("alpha", Kind.CLOUD, Cell.of(Run.IDLE), Cell.of(500), Cell.of(400), Cell.of(100), Cell.na(), Cell.na(), Cell.na(), Cell.na(), state = "stopped (on-demand)"),
        row("Charlie", Kind.PHONE, Cell.needs("ADB owner channel"), Cell.needs("usage access"), Cell.needs("usage access"), Cell.needs("usage access"), Cell.needs("usage access"),
            Cell.needs("ADB owner channel"), Cell.needs("ADB owner channel"), Cell.needs("usage access"), fleet = false),
        row("delta", Kind.CLOUD, Cell.of(Run.RUNNING), Cell.of(100), Cell.of(60), Cell.of(40), Cell.na(), Cell.of(700), Cell.of(12.0), Cell.na()),
    )
    private fun names(l: List<DriveModel.Row>) = l.map { it.name }

    @Test fun everyColumnSortsBothWaysWithoutLosingARow() {
        for (c in Column.values()) for (desc in listOf(true, false)) {
            val sorted = DriveModel.sort(rows, c, desc)
            assertEquals("no row lost sorting by $c", rows.map { it.id }.toSet(), sorted.map { it.id }.toSet())
            assertEquals(rows.size, sorted.size)
        }
    }

    @Test fun storageSortsByValueBothWays() {
        assertEquals(listOf("alpha", "Bravo", "delta", "Charlie"), names(DriveModel.sort(rows, Column.TOTAL, true)))
        assertEquals(listOf("delta", "Bravo", "alpha", "Charlie"), names(DriveModel.sort(rows, Column.TOTAL, false)))   // Charlie (needs usage access) sinks both ways
    }

    @Test fun nameSortsCaseInsensitively() {
        assertEquals(listOf("alpha", "Bravo", "Charlie", "delta"), names(DriveModel.sort(rows, Column.NAME, false)))
        assertEquals(listOf("delta", "Charlie", "Bravo", "alpha"), names(DriveModel.sort(rows, Column.NAME, true)))
    }

    @Test fun memoryCpuApkDataCacheAndLastUsedSortAndSink() {
        assertEquals(listOf("Bravo", "delta"), names(DriveModel.sort(rows, Column.MEMORY, true)).take(2))
        assertEquals(listOf("delta", "Bravo"), names(DriveModel.sort(rows, Column.MEMORY, false)).take(2))
        assertEquals("delta", DriveModel.sort(rows, Column.CPU, true).first().name)
        assertEquals("Bravo", DriveModel.sort(rows, Column.CPU, false).first().name)
        assertEquals("alpha", DriveModel.sort(rows, Column.APK, true).first().name)
        assertEquals("Bravo", DriveModel.sort(rows, Column.DATA, true).first().name)
        assertEquals("Bravo", DriveModel.sort(rows, Column.CACHE, true).first().name)
        assertEquals("Bravo", DriveModel.sort(rows, Column.LAST_USED, true).first().name)
        for (c in listOf(Column.MEMORY, Column.CPU, Column.CACHE, Column.LAST_USED)) for (d in listOf(true, false))
            assertTrue("rows without a value sink for $c desc=$d", DriveModel.sort(rows, c, d).takeLast(2).none { r -> DriveModel.cellText(r, c, 0) != DriveModel.DASH && !DriveModel.cellText(r, c, 0).startsWith("needs ") })
    }

    @Test fun typeAndStateSortTheirSegments() {
        assertEquals(Kind.CLOUD, DriveModel.sort(rows, Column.TYPE, false).first().kind)
        assertEquals(Kind.PHONE, DriveModel.sort(rows, Column.TYPE, true).first().kind)
        assertEquals("alpha", DriveModel.sort(rows, Column.STATE, true).first().name)    // Idle after Running ascending order puts Idle (ordinal 1) first when descending
        assertEquals("Charlie", DriveModel.sort(rows, Column.STATE, true).last().name)   // an unknown state sinks
        assertEquals("Charlie", DriveModel.sort(rows, Column.STATE, false).last().name)
    }

    @Test fun theRunSegmentFiltersAndAnUnknownStateIsInAllOnly() {
        assertEquals(setOf("Bravo", "delta"), names(DriveModel.filter(rows, RunFilter.RUNNING)).toSet())
        assertEquals(setOf("alpha"), names(DriveModel.filter(rows, RunFilter.IDLE)).toSet())
        assertEquals(4, DriveModel.filter(rows, RunFilter.ALL).size)
        assertTrue("Charlie (state needs the ADB owner channel) is neither Running nor Idle", "Charlie" !in names(DriveModel.filter(rows, RunFilter.RUNNING)) + names(DriveModel.filter(rows, RunFilter.IDLE)))
    }

    @Test fun theRunSegmentCombinesWithTheScopeAndTheModelHasOneSource() {
        assertEquals(listOf("Bravo"), names(DriveModel.filter(rows.filter { it.kind == Kind.PHONE }, RunFilter.RUNNING, phoneFleetOnly = true)))
        assertTrue("no Type filter segment in the model", DriveModel::class.java.declaredClasses.none { it.simpleName == "KindFilter" })
    }

    /** Owner order: Drive is this phone only. The page names no cloud source and keeps no cloud state. */
    @Test fun theDrivePageReadsOnlyThisPhone() {
        val t = java.io.File("src/main/java/com/diegonmarcos/superapp/appstore/DrivePage.kt").readText().lines().filter { !it.trimStart().startsWith("*") && !it.trimStart().startsWith("//") && !it.trimStart().startsWith("/*") }.joinToString("\n")
        for (bad in listOf("DriveCloud", "KindFilter", "cloudTiles", "DriveModel.Cloud", "viaTerminal", "CLOUD_REFRESH", "st.cloud")) assertTrue("DrivePage still uses $bad", !t.contains(bad))
        assertTrue(t.contains("DrivePhone.deviceName()"))
    }

    @Test fun thePhoneScopeToggleNarrowsToFleetAppsAndNeverTouchesCloudRows() {
        val fleetOnly = DriveModel.filter(rows, RunFilter.ALL, phoneFleetOnly = true)
        assertTrue("Charlie (not a fleet app) is hidden", "Charlie" !in names(fleetOnly))
        assertTrue(names(fleetOnly).containsAll(listOf("alpha", "delta", "Bravo")))
        assertEquals("the search finds by name or package", listOf("Bravo"), names(DriveModel.filter(rows, RunFilter.ALL, query = "brav")))
    }

    @Test fun viewIsFilterThenSort() {
        assertEquals(listOf("delta", "Bravo", "alpha", "Charlie"), names(DriveModel.view(rows, RunFilter.ALL, Column.CPU, true)))
    }

    @Test fun aMissingGrantReadsNeedsAndNeverZero() {
        val c = rows.first { it.name == "Charlie" }
        assertEquals("needs usage access", DriveModel.cellText(c, Column.TOTAL, 0))
        assertEquals("needs usage access", DriveModel.cellText(c, Column.APK, 0))
        assertEquals("needs ADB owner channel", DriveModel.cellText(c, Column.MEMORY, 0))
        assertEquals("needs ADB owner channel", DriveModel.cellText(c, Column.CPU, 0))
        assertEquals("needs ADB owner channel", DriveModel.cellText(c, Column.STATE, 0))
        assertEquals("needs usage access", DriveModel.cellText(c, Column.LAST_USED, 0))
        // a real zero is a real zero
        assertEquals("0.0 %", DriveModel.cellText(row("z", cpu = Cell.of(0.0)), Column.CPU, 0))
        // not applicable is a dash
        assertEquals("—", DriveModel.cellText(rows.first { it.name == "alpha" }, Column.CACHE, 0))
    }

    @Test fun cellsPrintUnitsAndTheStateWord() {
        val b = rows.first { it.name == "Bravo" }
        assertEquals("900 B PSS", DriveModel.cellText(b, Column.MEMORY, 0))
        assertEquals("2.5 %", DriveModel.cellText(b, Column.CPU, 0))
        assertEquals("Running", DriveModel.cellText(b, Column.STATE, 0).substringBefore(" ·"))
        assertEquals("Idle · stopped (on-demand)", DriveModel.cellText(rows.first { it.name == "alpha" }, Column.STATE, 0))
        assertEquals("1.50 GB", DriveModel.bytes(1_610_612_736)); assertEquals("12.0 MB", DriveModel.bytes(12_582_912)); assertEquals("3 KB", DriveModel.bytes(3_072))
        assertEquals("1 s ago", DriveModel.cellText(row("l", last = Cell.of(9_000)), Column.LAST_USED, 10_000))
    }

    // ── a fleet app's own report (no ADB) ──

    @Test fun aMembersOwnReportBecomesItsRowsStateMemoryAndCpu() {
        val rep = DriveModel.parseReport("""{"pkg":"w","pid":4000,"pss_kb":110000,"rss_kb":150000,"cpu_pct":12.5,"sample_ms":401,"at":1000}""")!!
        assertEquals(110_000L, rep.pssKb); assertEquals(12.5, rep.cpuPct!!, 0.001)
        val unknown = row("Bravo", Kind.PHONE, Cell.needs("usage access"), mem = Cell.unread("not measured yet"), cpu = Cell.unread("not measured yet"))
        val out = DriveModel.applyReports(listOf(unknown, rows[1]), mapOf("w" to rep))
        assertEquals(DriveModel.Run.RUNNING, out[0].run.v)
        assertEquals(110_000L * 1024, out[0].memory.v); assertEquals("PSS", out[0].memBasis); assertEquals(12.5, out[0].cpu.v!!, 0.001)
        assertEquals("a cloud row is never touched by a phone report", rows[1].id, out[1].id)
        assertEquals("not measured yet", DriveModel.cellText(unknown, Column.MEMORY, 0))
        assertEquals("an unreadable figure says why and is not a zero", "not measured yet", DriveModel.cellText(unknown, Column.CPU, 0))
        assertNull(DriveModel.parseReport("garbage"))
    }

    @Test fun thePhoneCpuTileSumsTheReportsAndSaysItIsTheFleetOnly() {
        val none = DriveModel.phoneCpuTile(emptyList(), 30, 8)
        assertNull(none.percent); assertTrue(none.detail.contains("not measured"))
        val t = DriveModel.phoneCpuTile(listOf(DriveModel.Report("a", 1, 1, 40.0, 0), DriveModel.Report("b", 1, 1, 40.0, 0)), 30, 8)
        assertEquals(10.0, t.percent!!, 0.001)
        assertTrue(t.detail, t.detail.contains("fleet apps only") && t.detail.contains("2 of 30"))
    }

    // ── cloud ──

    private val cloudJson = """{"generated_at":"2026-12-16T09:00:00Z","vms":[
      {"vm":"oci-apps","reachable":true,"cpu_pct":50.0,"cpu_cores":4,"mem_used_bytes":3000000000,"mem_total_bytes":8000000000,"disk_used_bytes":40000000000,"disk_total_bytes":100000000000,"containers":[
        {"name":"db","run":"running","state":"running","image_bytes":399000000,"writable_bytes":1000000,"volume_bytes":2500000000,"mem_bytes":1610612736,"cpu_pct":12.25},
        {"name":"emb","run":"idle","state":"stopped (on-demand)","image_bytes":2000000000,"writable_bytes":0,"volume_bytes":0,"mem_bytes":null,"cpu_pct":null},
        {"name":"mystery","run":"running","state":"running","image_bytes":null,"writable_bytes":null,"volume_bytes":null,"mem_bytes":null,"cpu_pct":null}]},
      {"vm":"gcp-x","reachable":false,"error":"ssh: timeout","cpu_pct":null,"cpu_cores":null,"mem_used_bytes":null,"mem_total_bytes":null,"disk_used_bytes":null,"disk_total_bytes":null,"containers":[]}]}"""

    @Test fun theCloudAnswerBecomesRowsWithRealValuesOnly() {
        val c = DriveModel.parseCloud(cloudJson)
        assertEquals(3, c.rows.size)
        val db = c.rows.first { it.name == "db" }
        assertEquals(Kind.CLOUD, db.kind); assertEquals(Run.RUNNING, db.run.v)
        assertEquals(2_501_000_000L, db.data.v); assertEquals(399_000_000L, db.apk.v); assertEquals(2_900_000_000L, db.total.v)
        assertEquals(12.25, db.cpu.v!!, 0.0001); assertEquals(1_610_612_736L, db.memory.v)
        assertNull("a container has no cache figure", db.cache.v)
        val emb = c.rows.first { it.name == "emb" }
        assertEquals(Run.IDLE, emb.run.v); assertEquals("stopped (on-demand)", emb.stateText)
        assertNull("an idle container holds no memory, it is not 0", emb.memory.v)
        val mystery = c.rows.first { it.name == "mystery" }
        assertNull("a figure the server could not read is unknown, never 0", mystery.total.v)
        assertNull(mystery.memory.v)
    }

    @Test fun cloudTilesSumTheReachableVmsAndSayHowManyAnswered() {
        val tiles = DriveModel.cloudTiles(DriveModel.parseCloud(cloudJson))
        val storage = tiles.first { it.id == "cloud-storage" }; val mem = tiles.first { it.id == "cloud-memory" }; val cpu = tiles.first { it.id == "cloud-cpu" }
        assertEquals(40.0, storage.percent!!, 0.001); assertEquals(37.5, mem.percent!!, 0.001); assertEquals(50.0, cpu.percent!!, 0.001)
        assertTrue(storage.detail, storage.detail.contains("1 of 2 VMs answered") && storage.detail.contains("1 unreachable"))
        assertEquals("40 %", storage.headline())
    }

    @Test fun aTileWithoutNumbersSaysWhatItNeeds() {
        val t = DriveModel.Tile("phone-cpu", "CPU", Kind.PHONE, null, null, null, "ADB owner channel", "")
        assertEquals("needs ADB owner channel", t.headline())
        assertNotNull(DriveModel.tile("s", "Storage", Kind.PHONE, 50, 200).percent)
        assertEquals(25.0, DriveModel.tile("s", "Storage", Kind.PHONE, 50, 200).percent!!, 0.0001)
        assertNull(DriveModel.tile("s", "Storage", Kind.PHONE, null, 200).percent)
    }

    @Test fun theColumnsAreExactlyTheOrdersListAndLastUsed() {
        assertEquals(listOf("Name", "Type", "State", "Storage", "APK / image", "Data", "Cache", "Memory", "CPU %", "Last used"), Column.values().map { it.label })
        assertEquals(listOf("All", "Running", "Idle"), RunFilter.values().map { it.label })
    }
}

/** #2141 the Drive declaration is a served dataset (no APK asset), in the manifest at tier 3, and the real parser accepts the served file. */
class DriveServedDatasetTest {
    private val fleet = java.io.File("../../../data/fleet")

    @Test fun theDeclarationIsServedNotBaked() {
        assertTrue("appstore-drive.json is an APK asset", !java.io.File("src/main/assets/appstore-drive.json").exists())
        val j = org.json.JSONObject(java.io.File(fleet, "appstore-drive.json").readText())
        assertEquals(1, j.getInt("schemaVersion"))
        val m = org.json.JSONObject(java.io.File(fleet, "manifest.json").readText()).getJSONObject("shared").getJSONObject("appstore-drive")
        assertEquals(3, m.getInt("tier"))
        val d = DriveCloud.parseDecl(j.toString())
        assertEquals("/fleet/resources", d.path)
        assertTrue("mesh first", !d.bases.first().bearer && d.bases.first().url.startsWith("http://"))
        assertTrue("the public leg is the only one that gets the bearer", d.bases.filter { it.bearer }.all { it.url.startsWith("https://") })
        assertEquals(DriveCloud.DATASET, "appstore-drive")
        // the legs, in the order the phone's WireGuard profile can use them: mesh name, wg-public address, wg0 address (no bearer), then the public route (bearer)
        assertEquals(listOf("http://c3-infra-api.mesh.diegonmarcos.com:8081", "http://10.1.0.4:8081", "http://10.0.0.6:8081", "https://c3-pvt.diegonmarcos.com/c3-infra-api"), d.bases.map { it.url })
        assertEquals(listOf(false, false, false, true), d.bases.map { it.bearer })
        // the fallbacks are fleet terminals over the fleet IPC door, in order, running terminal/exec
        assertEquals(listOf("cld.termux", "cld.termux.nix"), d.fallbacks.map { it.pkg }); assertTrue(d.fallbacks.all { it.op == "terminal/exec" })
        // the terminal fetches the no-bearer legs only (a bearer never goes into a shell command line)
        val cmd = DriveCloud.terminalCommand(d)
        assertEquals(3, Regex("curl").findAll(cmd).count()); assertTrue(!cmd.contains("c3-pvt") && !cmd.contains("Authorization"))
        // the nsc lists the address legs in cleartext
        val nsc = java.io.File("../../../ac_cloud-store/app/src/main/res/xml/network_security_config.xml").readText()
        assertTrue(nsc.contains("<domain>10.1.0.4</domain>") && nsc.contains("<domain>10.0.0.6</domain>") && nsc.contains("c3-infra-api.mesh.diegonmarcos.com"))
    }

    @Test fun aTerminalAnswerIsReadFromItsStdoutOnly() {
        assertEquals("""{"vms":[]}""", DriveCloud.terminalOutput("""{"ok":true,"exit":0,"stdout":"{\"vms\":[]}\n","stderr":""}"""))
        assertNull(DriveCloud.terminalOutput("""{"ok":false,"exit":22,"stdout":"","stderr":"curl: (22)"}"""))
        assertNull(DriveCloud.terminalOutput("""{"ok":true,"stdout":"not json"}"""))
        assertNull(DriveCloud.terminalOutput("garbage"))
    }

    /** #2141 no ADB: the Drive page reads no shell. */
    @Test fun theDriveSourcesCallNoShellAndNoAdb() {
        for (f in listOf("DrivePhone.kt", "DrivePage.kt", "DriveModel.kt", "DriveCloud.kt")) {
            val t = java.io.File("src/main/java/com/diegonmarcos/superapp/appstore/$f").readText().lines().filter { !it.trimStart().startsWith("*") && !it.trimStart().startsWith("//") && !it.trimStart().startsWith("/*") }.joinToString("\n")
            for (bad in listOf("ShellClient", "ShellResult", "dumpsys", "ps -A", "top -b", "ADB owner")) assertTrue("$f still uses $bad", !t.contains(bad))
        }
        assertTrue(java.io.File("../devtools/src/main/java/com/diegonmarcos/superapp/devtools/ProcessSelf.kt").exists())
    }
}
