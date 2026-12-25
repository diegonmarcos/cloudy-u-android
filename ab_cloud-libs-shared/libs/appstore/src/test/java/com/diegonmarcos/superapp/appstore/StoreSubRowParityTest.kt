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
        assertEquals(listOf("Releases", "Queue", "Workflow", "Drive"), StoreCloudNav.PAGES.map { it.second })
        assertEquals(listOf("releases", "queue", "workflow", "drive"), StoreCloudNav.PAGES.map { it.first })
        assertEquals(listOf("apps", "running", "builds", "commit", "repos"), StoreCloudNav.WORKFLOW_PAGES.map { it.first })
        assertEquals(listOf("overview", "processes"), StoreCloudNav.DRIVE_PAGES.map { it.first })
        val ui = org.json.JSONObject(File("../../../ac_cloud-store/build.json").readText()).getJSONObject("ui")
        val cloud = (0 until ui.getJSONArray("sections").length()).map { ui.getJSONArray("sections").getJSONObject(it) }.first { it.getString("id") == "cloud" }
        val pages = cloud.getJSONArray("pages")
        assertEquals(listOf("releases", "queue", "workflow", "drive"), (0 until pages.length()).map { pages.getJSONObject(it).getString("id") })
        fun kids(i: Int) = pages.getJSONObject(i).optJSONArray("pages")?.let { a -> (0 until a.length()).map { a.getJSONObject(it).getString("id") } }.orEmpty()
        assertEquals(listOf("apps", "running", "builds", "commit", "repos"), kids(2)); assertEquals(listOf("overview", "processes"), kids(3))
        val f = src("StoreCloudFragment.kt")
        assertTrue("the page follows the host's navigation through StorePages", f.contains("StorePages.observe(StoreCloudNav.SECTION"))
        assertTrue(f.contains("StoreSubRow.Page(cloudPage") && f.contains("DrivePage.Content(drive"))
        assertFalse("no in-page tab row", f.contains("StoreSubRow.SecondRow(") || f.contains("StoreCloudNav.Bar("))
        assertFalse("the Role.Tab row is gone from the workflow views", src("StoreSubRow.kt").contains("Role.Tab"))
    }

    /** Old deep links keep working: a container or an alias opens its leaf, anything unknown opens Releases. */
    @Test fun aliasesResolveToTheirLeaf() {
        assertEquals("apps", StoreCloudNav.resolve("workflow")); assertEquals("overview", StoreCloudNav.resolve("drive"))
        for (id in listOf("releases", "queue", "apps", "running", "builds", "commit", "repos", "overview", "processes")) assertEquals(id, StoreCloudNav.resolve(id))
        // the #2131 ids still open their successor: Commits is Commit, Actions is Running
        assertEquals("commit", StoreCloudNav.resolve("commits")); assertEquals("running", StoreCloudNav.resolve("actions"))
        assertEquals("releases", StoreCloudNav.resolve(null)); assertEquals("releases", StoreCloudNav.resolve("nonsense"))
        assertEquals("apps", StoreCloudPages.resolve("workflow"))
    }

    /**
     * #2141 THE MAPPING of every #2131 view onto the Workflow pages, and the Commits TABLE. The previous parity test pinned strings that were
     * not the table, so removing it passed. This one pins what the owner sees: the declared Commits feed TABLE (StoreFeedTable: sort, group,
     * filter; the feed page) is drawn by Workflow > Commit, and every view of the old second row has a home.
     */
    @Test fun everyOldViewHasAHomeAndTheCommitsTableIsInCommit() {
        val sub = src("StoreSubRow.kt")
        val mapping = mapOf(
            "Repos (tree, file preview)" to "REPOS -> ReposView()",
            "Commits (feed, detail, diff stats)" to "COMMIT -> { CommitTable(); CommitsView() }",
            "Commits TABLE (the declared feed, sortable, groupable, filterable)" to "StoreFeedPanels.Page(\"commits\", onBack = {}, back = false)",
            "Actions > queue and running jobs" to "RUNNING -> { QueueSection(snap, clock, open); RunningSection(snap, clock, open) }",
            "Actions > per-app latest Ship run, with errors" to "AppsSection(apps, snap, shipRows, clock, open)",
            "Builds (new feed with filters)" to "BUILDS -> BuildsSection(apps, snap, open)")
        for ((what, needle) in mapping) assertTrue("$what lost its home: $needle", sub.contains(needle))
        val table = src("StoreFeedTable.kt")
        for (f in listOf("fun sort(", "fun group(", "fun filter(", "fun columns(", "fun categories(", "fun Table(")) assertTrue("the feed table lost $f", table.contains(f))
        val panels = src("StoreFeedPanels.kt")
        assertTrue(panels.contains("StoreFeedTable.Table(feed, l.entries"))
        assertTrue("the Commits and CI-CD tables still open from Releases' feed buttons", src("StoreCloudFragment.kt").contains("StoreFeedPanels.Buttons { feedOpen = it }"))
        // columns of the table, unchanged
        assertEquals(listOf("Repo", "Time", "Name", "Description"), Regex("""Col\(Key\.\w+, "([^"]+)", Kind\.\w+\)""").findAll(table).map { it.groupValues[1] }.take(4).toList())
    }

    @Test fun theBuildsFeedFiltersByStatusWorkflowAndDate() {
        fun run(id: Long, status: String, concl: String?, wf: String, created: Long) = GhActions.Run(id, id, "Ship", "t", status, concl, "push", "abcdef0", ".github/workflows/$wf", created, created + 5, created + 60, "u")
        val runs = listOf(run(1, "completed", "success", "ship-a.yml", 1000), run(2, "completed", "failure", "ship-b.yml", 2000), run(3, "in_progress", null, "ship-a.yml", 3000),
            run(4, "queued", null, "ship-b.yml", 4000), run(5, "completed", "cancelled", "ship-a.yml", 500))
        assertEquals(listOf(4L, 3L, 2L, 1L, 5L), GhActions.filterBuilds(runs, GhActions.BuildStatus.ALL, null, 0).map { it.id })
        assertEquals(listOf(2L, 5L), GhActions.filterBuilds(runs, GhActions.BuildStatus.FAILED, null, 0).map { it.id }.sortedBy { it })
        assertEquals(listOf(1L), GhActions.filterBuilds(runs, GhActions.BuildStatus.SUCCESS, null, 0).map { it.id })
        assertEquals(listOf(3L), GhActions.filterBuilds(runs, GhActions.BuildStatus.RUNNING, null, 0).map { it.id })
        assertEquals(listOf(4L), GhActions.filterBuilds(runs, GhActions.BuildStatus.QUEUED, null, 0).map { it.id })
        assertEquals(listOf(3L, 1L, 5L), GhActions.filterBuilds(runs, GhActions.BuildStatus.ALL, "ship-a.yml", 0).map { it.id })
        assertEquals(listOf(4L, 3L), GhActions.filterBuilds(runs, GhActions.BuildStatus.ALL, null, 2500).map { it.id })
        assertEquals(setOf("ship-a.yml", "ship-b.yml"), GhActions.lastSuccessByWorkflow(runs + run(6, "completed", "success", "ship-b.yml", 100)).keys)
    }

    @Test fun workflowKeepsEveryFeatureOfTheSecondRow() {
        val s = src("StoreSubRow.kt")
        for (piece in listOf("ReposView()", "CommitsView()", "ActionsView(apps, id)", "ScopeChips(apps)", "QueueSection(", "RunningSection(", "AppsSection(", "RunErrors(",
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
        assertEquals(listOf("Apps", "Running", "Builds", "Commit", "Repos"), StoreSubRow.TABS.map { it.second })
        assertEquals(listOf("apps", "running", "builds", "commit", "repos"), StoreSubRow.TABS.map { it.first })
    }
}
