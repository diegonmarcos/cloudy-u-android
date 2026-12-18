package com.diegonmarcos.superapp.appstore

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #2141 PARITY: the per-app build history ADDED a card to the app Details sheet and made the GitHub client carry raw reads; it removed nothing.
 * Every field the sheet had before (origin/main a80111b2), every previous block, every public member of [GhActions] the Cloud page and the About card
 * call is still there, and the new card is drawn only with the sheet's own shared building blocks.
 */
class StoreBuildHistoryParityTest {
    private fun src(name: String) = File("src/main/java/com/diegonmarcos/superapp/appstore", name).readText()

    private val previousKv = listOf("ABI", "APK size", "Available built from", "Available versionCode", "Built from", "Compiling time", "First installed", "GHCR page",
        "Installer", "Last updated", "Package", "Published", "Release URL", "Remote digest", "Served by", "Signing cert", "Size", "Status", "Version",
        "minSdk / targetSdk", "sha256", "Build time", "Queued time", "Last successful build")
    private val previousBlocks = listOf("Actions", "Available", "Build", "Installed", "Libs")

    @Test fun everyPreviousSheetFieldAndBlockIsStillThereAndTheHistoryIsAdded() {
        val s = src("ApkDetailSheet.kt")
        val kv = Regex("""Kv\("([^"]+)"""").findAll(s).map { it.groupValues[1] }.toSet()
        val blocks = Regex("""BlockTitle\("([^"]+)"""").findAll(s).map { it.groupValues[1] }.toSet()
        for (k in previousKv) assertTrue("sheet field '$k' was removed", k in kv)
        for (b in previousBlocks) assertTrue("sheet block '$b' was removed", b in blocks)
        assertTrue("Build history" in blocks)
        assertTrue(s.contains("""Kv("cloud-${'$'}id"""))
        // the build card keeps its place and the history comes right after it, before the Actions card
        assertTrue(s.indexOf("BlockTitle(\"Build\")") < s.indexOf("BlockTitle(\"Build history\")"))
        assertTrue(s.indexOf("BlockTitle(\"Build history\")") < s.indexOf("BlockTitle(\"Actions\")"))
    }

    @Test fun theHistoryCardShowsTimeConclusionDurationVersionAndJobsAndEndsInLoadMore() {
        val s = src("ApkDetailSheet.kt")
        val card = s.substring(s.indexOf("BlockTitle(\"Build history\")"), s.indexOf("BlockTitle(\"Actions\")"))
        for (piece in listOf("BuildHistory.whenText(e)", "BuildHistory.summaryText(e)", "for (j in e.jobs)", "BuildHistory.jobText(j)", "StoreStale.line(h, now)", "StoreStale.banner(h, now)"))
            assertTrue("history card lost: $piece", card.contains(piece))
        assertTrue("Load more is the last control of the card, after the rows", card.indexOf("Action(\"Load more\"") > card.indexOf("for (j in e.jobs)"))
        assertTrue(card.contains("\$TAG:history:more"))
        // shared UI only: the card is built from the sheet's own Kv / Action, no widget of its own
        for (banned in listOf("Text(", "Button(", "LazyColumn", "AndroidView", "TextField(", "Box(", "Column(", "Row("))
            assertFalse("history card draws its own $banned", Regex("""(?<![A-Za-z.])${Regex.escape(banned)}""").containsMatchIn(card))
    }

    @Test fun theLogIsReadWithNoCredential() {
        val s = src("StoreBuildHistory.kt")
        assertTrue(s.contains("raw.githubusercontent.com/diegonmarcos/cloudy_db_infra-ops-obsv_configs-sync/main/build-history/v1"))
        for (banned in listOf("Authorization", "githubToken", "Bearer", "ghp_", "setRequestProperty")) assertFalse("the history reader touches a credential: $banned", s.contains(banned))
        assertTrue("the GitHub token is sent to the API host only", src("GhActions.kt").contains("c.url.host == \"api.github.com\""))
    }

    @Test fun theGitHubClientKeepsEveryPublicMemberTheCloudPageAndTheAboutCardCall() {
        val names = GhActions::class.java.declaredMethods.map { it.name }.toSet()
        for (m in listOf("parseTime", "duration", "dateTime", "ago", "buildJobs", "buildTimes", "lastSuccessful", "aboutLine", "aboutText", "moduleDir", "shipWorkflow", "queueOrder",
            "progress", "latestByWorkflow", "buildStatusOf", "filterBuilds", "lastSuccessByWorkflow", "errorLines", "failedStep", "parseRuns", "parseJobs", "parseCommits",
            "parseCommitDetail", "parseTree", "parseFile", "get", "reading", "jobs", "runsByStatus", "recentRuns", "workflowRunsPage", "appendPage", "workflowRuns", "shipRuns",
            "commits", "commitDetail", "tree", "file", "aboutBuild", "jobLogErrors", "jobAnnotations", "quotaLine", "clearBlock"))
            assertTrue("GhActions.$m was removed", names.any { it == m || it.startsWith("$m$") })
        assertEquals("the Commits and Builds views still have their load more", 2, Regex("""store-subrow:(commits|builds):more""").findAll(src("StoreSubRow.kt")).map { it.groupValues[1] }.toSet().size)
    }
}
