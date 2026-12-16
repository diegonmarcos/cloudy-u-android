package com.diegonmarcos.superapp.appstore

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #2131 FIELD PARITY against the version before the second row and the new Build card (origin/main at 314e8af260): nothing was removed.
 * The previous About fields, the previous Cloud page building blocks and the existing feed buttons are listed here as they were; the
 * current source must still carry every one. Reads the sources the way the repo's other guards do (module dir is the working dir).
 */
class StoreSubRowParityTest {
    private fun src(name: String): String {
        val dir = File("src/main/java/com/diegonmarcos/superapp/appstore")
        return File(dir, name).readText()
    }

    /** Every `Kv("...")` and `BlockTitle("...")` of ApkDetailSheet at the previous version, verbatim. */
    private val previousKv = listOf("ABI", "APK size", "Available built from", "Available versionCode", "Built from", "Compiling time", "First installed",
        "GHCR page", "Installed", "Installer", "Last updated", "Package", "Published", "Release URL", "Remote digest", "Served by", "Signing cert", "Size",
        "Status", "Version", "minSdk / targetSdk", "sha256").filter { it != "Installed" }   // "Installed" is a BlockTitle, not a Kv
    private val previousBlocks = listOf("Actions", "Available", "Build", "Installed", "Libs")

    @Test fun everyPreviousAboutFieldIsStillThere() {
        val s = src("ApkDetailSheet.kt")
        val kv = Regex("""Kv\("([^"]+)"""").findAll(s).map { it.groupValues[1] }.toSet()
        val blocks = Regex("""BlockTitle\("([^"]+)"""").findAll(s).map { it.groupValues[1] }.toSet()
        for (k in previousKv) assertTrue("About field '$k' was removed", k in kv)
        for (b in previousBlocks) assertTrue("About block '$b' was removed", b in blocks)
        // and the new ones sit beside "Compiling time" in the Build card
        for (k in listOf("Build time", "Queued time", "Last successful build")) assertTrue("missing new field $k", k in kv)
        assertTrue("the Cloud-id row survives", s.contains("""Kv("cloud-${'$'}id"""))
    }

    @Test fun theFirstRowAndThePageBelowAreUntouched() {
        val s = src("StoreCloudFragment.kt")
        for (piece in listOf("TabBar()", "StoreFeedPanels.Buttons { feedOpen = it }", "FleetPage(ctx, shown.rows", "ventoy.Content(ctx)",
            "StoreFeedPanels.Page(openFeed", "pane(STORE_AUTHORITY", "StoreActivityPanel(", "StoreTally.Area(", "StoreBar.Bar(StoreBar.Verbs("))
            assertTrue("Cloud page piece removed: $piece", s.contains(piece))
    }

    /**
     * #2141 RELEASES IS THE OLD CLOUD PAGE, UNCHANGED. The second row moved out of it into Workflow; nothing else left. Every function the page had
     * before the sub-page row (origin/main 592932da) must still be declared in StoreCloudFragment, in the same file.
     */
    @Test fun releasesKeepsEveryBlockTheCloudPageHad() {
        val s = src("StoreCloudFragment.kt")
        val previousFunctions = listOf("fleetObjects", "applicationOf", "shelfOf", "headingOf", "palette", "onResume", "confirmDowngrade", "Content", "TabBar",
            "hostsStoreProvider", "openDetail", "FleetPage", "RetiredSection", "inFilter", "FleetList", "tallyItems", "summaryOf", "rowUi", "FleetRow", "buildOf",
            "nextUpdateLine", "MigrationArea", "ErrorArea", "dnsPageIntent", "openDnsPage", "FleetDetail", "appNames", "runtimeCallers", "BuildTimeLibs", "SectionHeading",
            "isCollapsed", "setCollapsed", "GroupHeader", "current", "adoptAll", "checkAll", "publishedAtOf", "human", "next", "runStage", "rowAction", "saveToDownloads",
            "publishApk", "dimmed", "clearFreed", "stageVerb", "stop", "updateAll", "downloadAll", "installMissing", "openReplacement", "openApp")
        for (f in previousFunctions) assertTrue("Cloud page function removed: $f", Regex("""fun $f\b""").containsMatchIn(s))
        // the first row and its group strip are drawn exactly where they were: under the caption, before the page below
        assertTrue(s.lastIndexOf("StoreCaption((tabs.map") < s.lastIndexOf("            TabBar()"))
        assertTrue(s.lastIndexOf("            TabBar()") < s.indexOf("FleetPage(ctx, shown.rows"))
        // the status read of every app is still the one pass
        assertTrue(s.contains("StoreChecks.status(ctx, app, force)"))
    }

    /** #2141 the sub-pages are DECLARED in Cloud Store's build.json for the shared top navigation; the page draws no row of its own. */
    @Test fun theCloudSubPagesAreDeclaredNotDrawn() {
        assertEquals(listOf("Releases", "Workflow", "Drive"), StoreCloudNav.PAGES.map { it.second })
        assertEquals(listOf("releases", "workflow", "drive"), StoreCloudNav.PAGES.map { it.first })
        assertEquals(listOf("repos", "commits", "actions"), StoreCloudNav.WORKFLOW_PAGES.map { it.first })
        assertEquals(listOf("overview", "processes"), StoreCloudNav.DRIVE_PAGES.map { it.first })
        val ui = org.json.JSONObject(File("../../../ac_cloud-store/build.json").readText()).getJSONObject("ui")
        val cloud = (0 until ui.getJSONArray("sections").length()).map { ui.getJSONArray("sections").getJSONObject(it) }.first { it.getString("id") == "cloud" }
        val pages = cloud.getJSONArray("pages")
        assertEquals(listOf("releases", "workflow", "drive"), (0 until pages.length()).map { pages.getJSONObject(it).getString("id") })
        fun kids(i: Int) = pages.getJSONObject(i).optJSONArray("pages")?.let { a -> (0 until a.length()).map { a.getJSONObject(it).getString("id") } }.orEmpty()
        assertEquals(listOf("repos", "commits", "actions"), kids(1)); assertEquals(listOf("overview", "processes"), kids(2))
        val f = src("StoreCloudFragment.kt")
        assertTrue("the page follows the host's navigation through StorePages", f.contains("StorePages.observe(StoreCloudNav.SECTION"))
        assertTrue(f.contains("StoreSubRow.Page(cloudPage") && f.contains("DrivePage.Content(drive"))
        assertFalse("no in-page tab row", f.contains("StoreSubRow.SecondRow(") || f.contains("StoreCloudNav.Bar("))
        assertFalse("the Role.Tab row is gone from the workflow views", src("StoreSubRow.kt").contains("Role.Tab"))
    }

    /** Old deep links keep working: a container or an alias opens its leaf, anything unknown opens Releases. */
    @Test fun aliasesResolveToTheirLeaf() {
        assertEquals("actions", StoreCloudNav.resolve("workflow")); assertEquals("overview", StoreCloudNav.resolve("drive"))
        for (id in listOf("releases", "repos", "commits", "actions", "overview", "processes")) assertEquals(id, StoreCloudNav.resolve(id))
        assertEquals("releases", StoreCloudNav.resolve(null)); assertEquals("releases", StoreCloudNav.resolve("nonsense"))
        assertEquals("actions", StoreCloudPages.resolve("workflow"))
    }

    @Test fun workflowKeepsEveryFeatureOfTheSecondRow() {
        val s = src("StoreSubRow.kt")
        for (piece in listOf("ReposView()", "CommitsView()", "ActionsView(apps)", "ScopeChips(apps)", "QueueSection(", "RunningSection(", "AppsSection(", "RunErrors(",
            "store-subrow:scope:all", "store-subrow:actions:refresh", "store-subrow:repos:refresh", "store-subrow:commits:refresh", "store-subrow:commits:more",
            "store-subrow:preview:open", "store-subrow:commit:open", "store-subrow:run:open", "tap for errors", "load more", "open on GitHub", "refresh"))
            assertTrue("Workflow lost: $piece", s.contains(piece))
    }

    /** #2141 EVERY remote view is stale-while-revalidate: its reads go through GhActions.reading (disk first, then live), and none draws a bare error. */
    @Test fun everyWorkflowViewReadsThroughTheStoredCopy() {
        val s = src("StoreSubRow.kt")
        assertTrue(s.contains("GhActions.reading(true, f)") && s.contains("GhActions.reading(false, f)"))
        assertEquals("Repos tree, file preview, commits, commit detail, queue/run snapshot, failed jobs: six views, six Stale lines", 6,
            Regex("""Stale\((tree|preview|feed|detail|got), "store-subrow""").findAll(s).count() + (if (s.contains("StoreStale.banner(load.s, now)")) 1 else 0))
        assertFalse("no view draws a bare error any more", Regex("""\.error\?\.let \{ SubNotice""").containsMatchIn(s))
    }

    @Test fun theFeedDeclarationsAreStillServedAndReadable() {
        val s = src("FeedViewer.kt")
        for (piece in listOf("fleet/appstore-feeds", "fun load(feed: Feed)", "fleetBearer", "LEG_FALLBACK")) assertTrue(piece, s.contains(piece))
    }

    @Test fun theSecondRowHasExactlyReposCommitsActions() {
        assertEquals(listOf("Repos", "Commits", "Actions"), StoreSubRow.TABS.map { it.second })
        assertEquals(listOf("repos", "commits", "actions"), StoreSubRow.TABS.map { it.first })
    }
}
