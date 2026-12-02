package com.diegonmarcos.superapp.apps

import android.app.Application
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.os.Process
import androidx.test.core.app.ApplicationProvider
import com.diegonmarcos.superapp.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * #2018 Phone > Smart Folders: the groups Dev, Stores, Recent, Meta, Most Used; Cloud Store and Aurora by installer; Recent 28;
 * New Apps moved to Meta; Large by total size; every Top 7 a Top 28, plus Top 28 Background. Each check has its mutation.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PhoneSmartFolders2018Test {
    private val ctx: Application get() = ApplicationProvider.getApplicationContext()
    private val folders get() = PhoneSmartFolders.loadFromBuildConfig()
    private fun f(id: String) = folders.first { it.id == id }
    private fun app(pkg: String, label: String = pkg) = PhoneApp(pkg, null, label, null, Process.myUserHandle())

    @Test fun `the groups are Dev, Stores, Recent, Meta, Most Used, in that order, each run unbroken`() {
        val groups = folders.map { it.group }
        assertEquals(listOf("Dev", "Stores", "Recent", "Meta", "Most Used"), groups.distinct())
        // unbroken: a group never resumes after another one started (the page draws one subhead per group)
        assertEquals(groups.distinct().size, groups.zipWithNext().count { it.first != it.second } + 1)
        assertFalse("the old labels are gone", "Usage" in groups || "Rank" in groups)
        // mutation: a folder declared under another group changes the order check
        val moved = folders.map { if (it.id == "large") it.copy(group = "Stores") else it }.map { it.group }
        assertNotEquals(moved.distinct().size, moved.zipWithNext().count { it.first != it.second } + 1)
    }

    @Test fun `every folder that existed is still declared, under the same id (nothing dropped)`() {
        val before = listOf("samsung", "google", "cloud_apps", "cloud_libs", "google_play", "fdroid", "uptodown", "direct",
            "new_apps", "recent7", "recent48h", "active_apps", "top_opened", "top_battery", "top_time_usage")
        val ids = folders.map { it.id }
        for (id in before) assertTrue("$id is still declared", id in ids)
        assertEquals(before.size + 4, ids.size)
        assertEquals(listOf("cloud_store", "aurora", "large", "top_background"), ids - before.toSet())
    }

    @Test fun `Stores holds Cloud Store and Aurora, matched by installer like the other stores`() {
        assertEquals(listOf("google_play", "fdroid", "uptodown", "cloud_store", "aurora", "direct"), folders.filter { it.group == "Stores" }.map { it.id })
        assertEquals("Cloud Store", f("cloud_store").title); assertEquals("Aurora", f("aurora").title)
        for (id in listOf("cloud_store", "aurora")) assertEquals(f("google_play").rule.type, f(id).rule.type)
        assertEquals(listOf("com.diegonmarcos.cloudstore"), f("cloud_store").rule.values)
        assertTrue(f("aurora").rule.values.contains("com.aurora.store"))
        val spm = shadowOf(ctx.packageManager)
        fun install(pkg: String, installer: String) {
            spm.installPackage(PackageInfo().apply { packageName = pkg; applicationInfo = ApplicationInfo().also { it.packageName = pkg } })
            spm.setInstallSourceInfo(pkg, installer, installer)
        }
        install("org.example.fromcloud", "com.diegonmarcos.cloudstore"); install("org.example.fromaurora", "com.aurora.store")
        install("org.example.byhand", "org.example.filemanager"); install("org.example.fromplay", "com.android.vending")
        fun inFolder(id: String, pkg: String) = f(id).rule.matches(ctx, app(pkg))
        assertTrue(inFolder("cloud_store", "org.example.fromcloud")); assertTrue(inFolder("aurora", "org.example.fromaurora"))
        // mutation: another store's app is in neither
        assertFalse(inFolder("cloud_store", "org.example.fromplay")); assertFalse(inFolder("aurora", "org.example.fromcloud"))
        // nothing falls into nowhere: each app is in exactly one store folder, and an unknown installer is still Direct
        val stores = folders.filter { it.group == "Stores" }
        for (pkg in listOf("org.example.fromcloud", "org.example.fromaurora", "org.example.byhand", "org.example.fromplay"))
            assertEquals("$pkg store folders", 1, stores.count { it.rule.matches(ctx, app(pkg)) })
        assertTrue(inFolder("direct", "org.example.byhand")); assertFalse(inFolder("direct", "org.example.fromcloud")); assertFalse(inFolder("direct", "org.example.fromaurora"))
        // parity with Direct as it was (its known-store list frozen before #2018): whatever it held is now in exactly one store folder
        install("org.example.fromadroid", "com.aurora.adroid")
        val directBefore = PhoneSmartFolders.Rule("install_source_not", listOf("com.android.vending", "com.sec.android.app.samsungapps", "com.uptodown",
            "org.fdroid.fdroid", "com.epicgames.portal", "com.facebook.system"))
        val wasDirect = listOf("org.example.fromcloud", "org.example.fromaurora", "org.example.fromadroid", "org.example.byhand")
        for (pkg in wasDirect) {
            assertTrue("$pkg was in Direct", directBefore.matches(ctx, app(pkg)))
            assertEquals("$pkg lands in exactly one store folder", 1, stores.count { it.rule.matches(ctx, app(pkg)) })
        }
        // every installer Direct knew before is still known to it (an app it excluded is not pulled back in)
        assertTrue(f("direct").rule.values.containsAll(directBefore.values))
        // Cloud Store lists the fleet's own apps too; Cloud Apps and Cloud Libs are unchanged; no other folder opts in
        assertEquals(listOf("cloud_apps", "cloud_libs", "cloud_store"), folders.filter { it.includeConstellation }.map { it.id })
    }

    @Test fun `Recent 28 keeps its id and filter, only its number moved`() {
        val r = f("recent7")
        assertEquals("Recent 28", r.title); assertEquals("Recent", r.group); assertEquals("recent_used", r.rule.type); assertEquals(28, r.rule.limit)
        assertEquals(listOf("recent7", "recent48h", "active_apps"), folders.filter { it.group == "Recent" }.map { it.id })
    }

    @Test fun `Meta holds New Apps (the last 28, newest first) and Large`() {
        assertEquals(listOf("new_apps", "large"), folders.filter { it.group == "Meta" }.map { it.id })
        val n = f("new_apps")
        assertEquals("recently_installed", n.rule.type); assertEquals(28, n.rule.limit)
        val apps = (1..40).map { PhoneApp("p$it", null, "p$it", null, Process.myUserHandle(), firstInstallTime = it.toLong()) }
        val picked = n.select(ctx, apps.shuffled(java.util.Random(7)))
        assertEquals(28, picked.size); assertEquals((40 downTo 13).map { "p$it" }, picked.map { it.packageName })
        assertEquals("largest", f("large").rule.type); assertEquals(28, f("large").rule.limit)
    }

    @Test fun `Large ranks by total size, largest first, the size on each row, the cache not counted twice`() {
        assertEquals(150L, AppSizes.total(100L, 50L))
        val apps = listOf(app("a", "Alpha"), app("b", "Beta"), app("c", "Gamma"), app("d", "Delta"))
        val sizes = mapOf("a" to 10L, "b" to 3_000L, "c" to 200L)   // d: the platform gave no size, so it is not ranked
        val top = AppSizes.largest(apps, sizes, 2) { "$it B" }
        assertEquals(listOf("b", "c"), top.map { it.packageName })
        assertEquals(listOf("Beta\n3000 B", "Gamma\n200 B"), top.map { it.label })
        assertEquals(listOf("b", "c", "a"), AppSizes.largest(apps, sizes, 0) { "" }.map { it.packageName })
        // mutation: other sizes, another order
        assertEquals(listOf("a", "b"), AppSizes.largest(apps, mapOf("a" to 9L, "b" to 3L), 28) { "" }.map { it.packageName })
    }

    @Test fun `without Usage Access, Large and Top 28 Background say so and list nothing`() {
        val ops = shadowOf(ctx.getSystemService(android.app.AppOpsManager::class.java))
        fun grant(mode: Int) = ops.setMode(android.app.AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName, mode)
        grant(android.app.AppOpsManager.MODE_IGNORED)
        assertNull("no grant, no sizes", AppSizes.totals(ctx, listOf(app("a"))))
        for (id in listOf("large", "top_background")) {
            val s = f(id).selectNoted(ctx, listOf(app("a"), app("b")))
            assertTrue(s.apps.isEmpty()); assertEquals(ctx.getString(R.string.smart_folder_needs_usage_access), s.note)
        }
        // mutation: with the grant the sentence is gone (and only what the platform sized is listed)
        grant(android.app.AppOpsManager.MODE_ALLOWED)
        assertEquals("", f("large").selectNoted(ctx, listOf(app("a"))).note)
        grant(android.app.AppOpsManager.MODE_IGNORED)
        // a folder that hides when empty carries no note
        assertEquals("", f("top_opened").selectNoted(ctx, listOf(app("a"))).note)
    }

    @Test fun `Most Used holds four Top 28 folders, Background among them`() {
        val most = folders.filter { it.group == "Most Used" }
        assertEquals(listOf("top_opened", "top_battery", "top_time_usage", "top_background"), most.map { it.id })
        assertEquals(listOf("Top 28 Open", "Top 28 Battery", "Top 28 Time Usage", "Top 28 Background"), most.map { it.title })
        assertTrue(most.all { it.rule.limit == 28 })
        assertFalse("no Top 7 is left", folders.any { it.title.contains("Top 7") || it.rule.limit == 7 })
        val bg = f("top_background")
        assertEquals("top_background", bg.rule.type); assertTrue(bg.rule.windowH > 0)
        assertEquals(listOf("y", "x"), AppBackgroundTime.rank(mapOf("x" to 5L, "y" to 9L, "z" to 0L)))
    }

    @Test fun `a ranked folder without its limit or window is not a folder`() {
        fun one(rule: String) = PhoneSmartFolders.parse("""[{"id":"t","title":"T","group":"G","rule":$rule}]""")
        assertEquals(1, one("""{"type":"largest","limit":28}""").size); assertEquals(0, one("""{"type":"largest"}""").size)
        assertEquals(1, one("""{"type":"top_background","limit":28,"window_h":168}""").size)
        assertEquals(0, one("""{"type":"top_background","limit":28}""").size)
    }
}
