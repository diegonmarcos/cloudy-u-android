package com.diegonmarcos.clouddrive.sync

import com.diegonmarcos.clouddrive.Declarations
import com.diegonmarcos.cloudlib.gitui.GitSheet
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #2521 RULE 16 FOR THE ONE PAGE: every control, filter, option, count and action of the top nav it replaces (Me | Cloud, scopes, function tabs and
 * their controls, quick chips, Filters sheet, storage selector, job line, list age, column header) is still offered. The mutants prove a drop is red.
 */
class FieldParity2521Test {
    private val root = File("..").let { if (File(it, "build.json").isFile) it else File(".") }
    private val ui: JsonObject = Json.parseToJsonElement(File(root, "build.json").readText()).jsonObject["ui"]!!.jsonObject
    private val page = Declarations.parseGitPage(ui["sync"]!!.jsonObject["git"])
    private val manage = Declarations.parseManage(ui["manage"]!!.toString())
    private val sheet = GitSheet.parse(ui["git_control_sheet"]!!.jsonObject, "en")
    private val blocks = GitBlocks.parse(page.page)
    private val volumes = (manage.local + manage.cloud).map { it.id }
    private val main = File(root, "app/src/main/java/com/diegonmarcos/clouddrive/sync")
    private val screen = File(main, "GitReposScreen.kt").readText()
    private val shell = File(main, "SyncScreen.kt").readText()

    /** The old top nav, field by field. */
    private val old: Set<String> = buildSet {
        sheet.scopes.forEach { add("scope:" + it.id) }
        sheet.bulkTabs.forEach { t -> add("tab:" + t.id); t.groups.forEach { add("group_of:${t.id}/${it.id}") } }
        sheet.controls(true).forEach { add("control:" + it.id) }
        page.filters.forEach { f -> f.options.forEach { add("filter:${f.id}/${it.id}") } }
        addAll(listOf("quick_rail", "filters_sheet", "clear", "storage_selector"))
    }

    private fun missing(d: GitBlocks.Decl = blocks, filters: List<Declarations.GitFilterDecl> = page.filters, s: GitSheet = sheet) =
        old - GitBlocks.fields(d, filters, s, page.nameFamilies, volumes)

    @Test fun everyFieldOfTheOldTopNavIsOnThePage() {
        assertTrue("enumerated (${old.size})", old.size > 80)
        assertEquals(emptySet<String>(), missing())
    }

    @Test fun theBoxesAreDeclaredInTheOwnersOrderAndEachDrawsItsContent() {
        assertEquals(listOf("source", "status", "filters", "view", "commands"), blocks.boxes.map { it.id })
        for (b in blocks.boxes) assertTrue(b.id, screen.contains("slots[\"${b.id}\"] = {"))
        assertTrue(screen.contains("blocks.boxes.forEach"))
    }

    @Test fun theWidgetsOfTheOldNavAreStillDrawn() {
        for (w in listOf("GitTopNav(navOpen", "GitNavUtility(page.topBar, prefs, storageMenu)", "GitSearchRow(", "QuickFilterRail(", "GitFilterSheet(", "GitJobLine(",
            "SYNC_GIT_LIST_AS_OF", "SYNC_GIT_HANDOFF", "RepoTableHeader(sortColumn", "GitSearchField(", "GitLoginBar(", "storageMenu()")) assertTrue(w, screen.contains(w))
        // Me | Cloud: the accounts of Me, the Cloud public page, in the account row under the source row
        assertTrue(shell.contains("declared.filter { it.id == GitBlocks.PUBLIC_PAGE }") && shell.contains("pages = pages") && shell.contains("pages = accountPages"))
    }

    @Test fun theSourcesAreTheSectionsTheInventoryAndEveryDeclaredVolume() {
        assertEquals(listOf("public", "account", "inventory", "unlisted"), blocks.sources.map { it.id })
        assertTrue(volumes.toString(), volumes.containsAll(listOf("emulated", "termux", "nix", "external", "cloud-s3", "gdrive")))
        val fields = GitBlocks.fields(blocks, page.filters, sheet, page.nameFamilies, volumes)
        for (v in volumes) assertTrue(v, "volume:$v" in fields)
        assertTrue("clone_into" in fields && "merged" in fields)
    }

    @Test fun theNewFieldsAreDeclared() {
        assertEquals(listOf("none", "visibility", "family", "clone", "status", "hub", "lfs", "owner"), blocks.groupBy.map { it.id })
        assertEquals(listOf("dirty", "diverged", "conflict", "no_upstream", "error", "missing"), blocks.reasons.map { it.id })
        for (st in blocks.status + blocks.needsYou!! + blocks.reasons) assertTrue(st.id, page.filters.first { it.id == st.filter }.option(st.option) != null)
    }

    // ── mutants ──
    @Test fun mutantDroppingTheCommandsBoxIsReported() = assertTrue("control:bo.logs" in missing(blocks.copy(boxes = blocks.boxes.filter { it.id != "commands" })))
    @Test fun mutantDroppingTheFiltersBoxIsReported() = assertTrue("quick_rail" in missing(blocks.copy(boxes = blocks.boxes.filter { it.id != "filters" })))
    @Test fun mutantDroppingTheSourceBoxIsReported() = assertTrue("storage_selector" in missing(blocks.copy(boxes = blocks.boxes.filter { it.id != "source" })))
    @Test fun mutantDroppingOneFilterOptionIsReported() =
        assertEquals(setOf("filter:hub/non_hub"), missing(filters = page.filters.map { f -> f.copy(options = f.options.filter { !(f.id == "hub" && it.id == "non_hub") }) }))
    @Test fun mutantDroppingOneControlIsReported() {
        val cut = sheet.copy(bulkTabs = sheet.bulkTabs.map { t -> t.copy(groups = t.groups.map { g -> g.copy(controls = g.controls.filter { it.id != "bo.logs" }) }) })
        assertTrue("control:bo.logs" in missing(s = cut))
    }
}
