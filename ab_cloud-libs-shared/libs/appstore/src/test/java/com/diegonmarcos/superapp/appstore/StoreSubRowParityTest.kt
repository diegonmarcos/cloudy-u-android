package com.diegonmarcos.superapp.appstore

import org.junit.Assert.assertEquals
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
        // the second row sits right under the first
        assertTrue(s.indexOf("StoreSubRow.SecondRow(subOpen)") > s.indexOf("            TabBar()"))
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
