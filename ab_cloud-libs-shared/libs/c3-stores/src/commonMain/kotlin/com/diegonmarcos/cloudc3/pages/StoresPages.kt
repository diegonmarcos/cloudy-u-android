package com.diegonmarcos.cloudc3.pages

import com.diegonmarcos.cloudc3.cloud.C3Data
import com.diegonmarcos.cloudc3.cloud.C3Doc
import com.diegonmarcos.superapp.updater.report.PhoneStoreReport

/** #2168 #2490 which sources each Stores page reads and the board it draws over their answers: one list and one builder for the APK and the web build. */
object StoresPages {
    /** What a page's sources and board depend on besides the answers themselves. */
    class In(
        val page: String, val wfIn: StoresBoard.WorkflowsIn, val flow: OrchFlow.Decl, val commitRepos: List<String>, val commitPages: Int, val shipKey: String,
        val loadedRepos: List<String>, val vms: List<String>, val limit: Int, val older: Boolean, val searching: Boolean, val opened: List<String>,
    )

    fun keys(i: In, reads: Map<String, StoresBoard.Read>): List<String> = with(i) {
        when (page) {
            "workflows" -> StoresBoard.workflowSources(wfIn).map { it.second }
            "actions" -> StoresBoard.actionSources(wfIn).map { it.second } + DeployActions.sources(DeployActions.parse(C3Data.document(C3Doc.DEPLOY_ENGINES)))   // #2464 the build watcher's run lists
            "commits" -> commitRepos.flatMap { r -> (1..commitPages).map { StoresBoard.commits(r, it, flow.commitPageSize) } } + shipKey + opened
            "queues" -> listOf(shipKey, StoresBoard.CI_QUEUES)
            "builds" -> StoresBoard.workflowSources(wfIn).map { it.second } + shipKey + (if (older) listOf(StoresBoard.SHIP_RUNS) else emptyList())   // #2208 the per-repo history moved here, then the per-service builds
            "releases" -> loadedRepos.map { StoresBoard.releases(it) } + StoresBoard.PHONES
            "bin" -> loadedRepos.map { StoresBoard.releasesAll(it) }
            "images" -> listOf(shipKey) + vms.map { StoresBoard.installed(it) } + opened
            // #2219 the manifest first, the shards it names after it; #2274 the text shards while searching, then the files of the opened tickets
            "tickets_summary", "tickets_hold", "tickets_backlog", "tickets_history", "tickets_open", "tickets_all", "tickets_owner", "tickets_phone", "tickets_done" -> StoresTickets.keys(reads[StoresTickets.MANIFEST]?.body, page.removePrefix("tickets_"), searching) + StoresTickets.RUN_KEYS + opened
            in StoresRoadmap.PAGES -> StoresTickets.keys(reads[StoresTickets.MANIFEST]?.body, "history", false) + StoresTickets.RUN_KEYS + opened
            "agents_active", "agents_idle", "agents_history" -> listOf(StoresAgents.SOURCE)
            "memory" -> listOf(StoresMemory.SCHEMA, StoresMemory.ENTRIES)
            else -> emptyList()
        }
    }

    fun board(i: In, reads: Map<String, StoresBoard.Read>, feed: ShipProgress.Feed?, phones: Map<String, PhoneStoreReport.Report>, now: Long): StoresBoard.Board = with(i) {
        when (page) {
            "workflows" -> StoresBoard.workflows(wfIn, reads, now)
            "actions" -> StoresBoard.actionsBoard(wfIn, reads, now, StoresDecls.ciTaxonomy)
            "commits" -> StoresBoard.commitsBoard(reads, feed, now, commitRepos, commitPages, flow.commitPageSize, flow.commitPagesMax)
            "queues" -> StoresBoard.queuesBoard(feed, reads[shipKey], now, shipKey, reads[StoresBoard.CI_QUEUES])
            "builds" -> {
                // #2208 the per-repo history that was Workflows, as it was, then the per-service Ship builds under it
                val moved = StoresBoard.workflows(wfIn, reads, now)
                val svc = StoresBoard.buildsBoard(feed, reads[shipKey], shipKey, reads[StoresBoard.SHIP_RUNS], now, older, limit)
                val asWorkflowState = mapOf("building" to "running", "queued" to "queued", "failed" to "failed", "pushed" to "success")
                moved.copy(page = "builds", headline = moved.headline + "  ·  " + svc.headline, rows = moved.rows + svc.rows.map { it.copy(group = "Service builds", state = asWorkflowState[it.state] ?: "idle") }, more = svc.more, note = svc.note)
            }
            "releases" -> StoresBoard.releasesBoard(loadedRepos, declaredRepos(), reads, phones, now)
            "bin" -> StoresBoard.binBoard(loadedRepos, reads, now)
            "images" -> {
                val inst = vms.mapNotNull { id -> StoresHostApi.parseInstalled(reads[StoresBoard.installed(id)]?.body ?: "")?.let { id to it } }.toMap()
                StoresBoard.imagesBoard(StoresPipeline.imageBinaries(StoresLive.decls(), feed, inst), packages(), reads, listOf("/ship/progress" to shipKey) + vms.map { "$it installed" to StoresBoard.installed(it) }, now)
            }
            "tickets_summary", "tickets_hold", "tickets_backlog", "tickets_history", "tickets_open", "tickets_all", "tickets_owner", "tickets_phone", "tickets_done" -> StoresTickets.board(page.removePrefix("tickets_"), reads, now)
            in StoresRoadmap.PAGES -> StoresRoadmap.board(page.removePrefix("roadmap_"), reads, now)
            "agents_active", "agents_idle", "agents_history" -> StoresAgents.board(page.removePrefix("agents_"), reads, now)
            "memory" -> StoresMemory.board(reads, now)
            else -> StoresBoard.Board(page, "Unknown Stores page $page", emptyList(), emptyList(), StoresBoard.Stamp(0L, emptyList(), false))
        }
    }

    private fun declaredRepos(): List<String> = StoresDecls.containerProjects.repos.map { it.name }.filter { it !in StoresNet.RELEASE_REPOS }.distinct()

    private fun packages(): List<OrchRegistries.Pkg> = OrchRegistries.packages(ContainersSource.current().entries.map { it.image }, StoresDecls.containerProjects.repos.filter { it.role == "repo" }.map { it.name })
}
