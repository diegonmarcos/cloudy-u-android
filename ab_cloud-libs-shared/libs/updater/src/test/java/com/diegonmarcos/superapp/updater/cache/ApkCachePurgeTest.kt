package com.diegonmarcos.superapp.updater.cache

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * #2038 D: the APK cache in no_backup kept every download until the device proved it installed and evicted only above a bound derived
 * from free storage (1 to 8 GiB), so about 1.5 GB of installed APKs stayed in Cloud Me's Data. These fixtures pin the purge that runs on
 * every app start: installed, superseded, a second pending copy and corrupt files go, one pending build per package stays, a resumable
 * .part stays, and the declared bound holds.
 */
class ApkCachePurgeTest {
    @get:Rule val tmp = TemporaryFolder()
    private val dir by lazy { tmp.newFolder("apk-cache") }
    private var clock = 1_800_000_000_000L

    /** A cached APK of [size] bytes with the record [ApkCache.keep] writes ([recordedSize] = the length it verified at, null = an old record). */
    private fun apk(name: String, pkg: String, code: Long, size: Int = 1000, recordedSize: Long? = size.toLong(), age: Long = 0): File {
        val f = File(dir, name); f.writeBytes(ByteArray(size) { 1 }); f.setLastModified(clock - age)
        ApkCache.writeRecord(f, ApkCache.Record(pkg, code, "ab".repeat(32), null, recordedSize))
        return f
    }
    private fun file(name: String, size: Int = 500, age: Long = 0) = File(dir, name).apply { writeBytes(ByteArray(size)); setLastModified(clock - age) }
    private fun entries() = (dir.listFiles() ?: emptyArray()).filter { it.isFile && !it.name.endsWith(".record") }.map { ApkCache.entry(it) }.sortedBy { it.file.name }
    private fun plan(bound: Long = Long.MAX_VALUE, landed: Set<String> = emptySet(), unparseable: Set<String> = emptySet()) =
        ApkCache.purgePlan(entries(), bound, { it.file.name in landed }) { it.file.name in unparseable }.associate { it.first.file.name to it.second }

    @Test fun `the record round-trips its size, and a record an older build wrote reads with no size`() {
        val f = apk("a.apk", "p.a", 7, size = 1234)
        val r = ApkCache.record(f)!!
        assertEquals("p.a", r.pkg); assertEquals(7L, r.versionCode); assertEquals(1234L, r.size)
        File(dir, "a.apk.record").writeText("p.a\n7\n${"ab".repeat(32)}\n")
        assertEquals(null, ApkCache.record(f)!!.size)
    }

    @Test fun `an installed APK is deleted, a pending one of another package stays`() {
        apk("store.apk", "c.store", 10); apk("me.apk", "c.me", 20)
        val p = plan(landed = setOf("store.apk"))
        assertEquals(setOf("store.apk"), p.keys); assertTrue(p["store.apk"]!!.startsWith("installed"))
    }

    @Test fun `a build superseded by a newer cached one of the same package is deleted, the newest stays`() {
        apk("me-1.apk", "c.me", 1, age = 3000); apk("me-2.apk", "c.me", 2, age = 2000); apk("me-3.apk", "c.me", 3, age = 1000)
        val p = plan()
        assertEquals(setOf("me-1.apk", "me-2.apk"), p.keys); assertTrue(p.values.all { it.startsWith("superseded") })
    }

    @Test fun `at most one pending build per package - of two at the same versionCode the most recent stays`() {
        apk("fork-old.apk", "c.fork", 5, age = 60_000); apk("fork-new.apk", "c.fork", 5, age = 0)
        assertEquals(setOf("fork-old.apk"), plan().keys)
    }

    @Test fun `a newer pending build is not deleted because an older one of its package is installed`() {
        apk("me-1.apk", "c.me", 1, age = 5000); apk("me-2.apk", "c.me", 2)
        val p = plan(landed = setOf("me-1.apk"))
        assertEquals(setOf("me-1.apk"), p.keys); assertTrue(p["me-1.apk"]!!.startsWith("installed"))
    }

    @Test fun `a corrupt file is deleted - its length differs from the length it verified at, or an apk with no record will not parse`() {
        apk("cut.apk", "c.cut", 1, size = 400, recordedSize = 1000)
        apk("old-record.apk", "c.old", 1, recordedSize = null)     // an older record: no size to compare, not judged corrupt
        file("junk.apk"); file("sidecar-1.sha256")
        val p = plan(unparseable = setOf("junk.apk"))
        assertEquals(setOf("cut.apk", "junk.apk"), p.keys); assertTrue(p.values.all { it.startsWith("corrupt") })
    }

    @Test fun `a part whose download finished is deleted, a resumable part stays`() {
        apk("done.apk", "c.done", 1); file("done.apk.part"); file("halfway.apk.part")
        assertEquals(setOf("done.apk.part"), plan().keys)
    }

    @Test fun `the declared bound holds - the oldest pending builds go first, the most recent download stays even alone over the bound`() {
        apk("a.apk", "c.a", 1, size = 1000, age = 3000); apk("b.apk", "c.b", 1, size = 1000, age = 2000); apk("c.apk", "c.c", 1, size = 1000, age = 1000)
        assertEquals("under the bound nothing pending goes", emptySet<String>(), plan(bound = 3000).keys)
        assertEquals(setOf("a.apk"), plan(bound = 2500).keys)
        assertEquals("exactly at the bound after one eviction: it stops there", setOf("a.apk"), plan(bound = 2000).keys)
        assertEquals(setOf("a.apk", "b.apk"), plan(bound = 500).keys)
    }

    @Test fun `the phone's shape - many installed builds of the fleet and one pending - leaves only the pending one`() {
        // what the owner's phone held: the APK of every update the Store and the updater installed, kept "until proven installed"
        val installed = (1..30).map { apk("fleet-app$it-release.apk", "c.app$it", 100L + it, size = 50_000).name }.toSet()
        apk("fleet-app1-old.apk", "c.app1", 50, size = 50_000, age = 10_000)
        apk("update-me.apk", "c.me", 300, size = 50_000)
        val p = plan(landed = installed)
        assertEquals(installed + "fleet-app1-old.apk", p.keys)
        assertEquals(listOf("update-me.apk"), entries().map { it.file.name } - p.keys)
    }

    @Test fun `purge deletes what the plan names, with the record, and nothing else`() {
        val a = apk("a.apk", "c.a", 1, age = 1000); val b = apk("b.apk", "c.a", 2)
        for ((e, _) in ApkCache.purgePlan(entries(), Long.MAX_VALUE, { false })) ApkCache.drop(e.file)
        assertTrue(!a.exists() && !File(dir, "a.apk.record").exists()); assertTrue(b.exists() && File(dir, "b.apk.record").exists())
    }
}
