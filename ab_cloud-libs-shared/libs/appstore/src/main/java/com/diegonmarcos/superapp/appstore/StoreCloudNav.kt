package com.diegonmarcos.superapp.appstore

import androidx.compose.runtime.Composable

/**
 * #2141 THE CLOUD SECTION'S SUB-PAGES. They are DECLARED in Cloud Store's build.json (ui.sections[cloud].pages) and drawn by the shared top
 * navigation (libs:bottomnav NavDecl + libs:ui-nav-bars, the title "Cloud Store / Cloud / Releases" and its strips), exactly like Phone and
 * Access; this object only names the ids the page reads from [StorePages]:
 *   Releases (the old Cloud page) | Queue (#2337 Download queue and Install queue) | Workflow: Repos, Commits, Actions | Drive: Overview, Processes.
 * It draws NOTHING of its own on a host that draws the strips; a host that does not (SuperApp's embedded Store) gets [Fallback], the Store's
 * own strip builder ([StoreTabs]) over the same declared ids, as the Phone page does.
 */
internal object StoreCloudNav {
    const val SECTION = "cloud"
    const val RELEASES = "releases"
    const val QUEUE = "queue"
    const val WORKFLOW = "workflow"
    const val DRIVE = "drive"
    const val APPS = "apps"
    const val RUNNING = "running"
    const val BUILDS = "builds"
    const val COMMIT = "commit"
    const val REPOS = "repos"
    const val OVERVIEW = "overview"
    const val PROCESSES = "processes"

    /** The top-level sub-pages in order: id to label. */
    val PAGES: List<Pair<String, String>> = listOf(RELEASES to "Releases", QUEUE to "Queue", WORKFLOW to "Workflow", DRIVE to "Drive")
    /** The leaves of each container, in order. */
    val WORKFLOW_PAGES: List<Pair<String, String>> = listOf(APPS to "Apps", RUNNING to "Running", BUILDS to "Builds", COMMIT to "Commit", REPOS to "Repos")
    val DRIVE_PAGES: List<Pair<String, String>> = listOf(OVERVIEW to "Overview", PROCESSES to "Processes")

    /**
     * The page that renders for any declared id or old alias (#2131's ids keep working): the containers open Apps (Workflow) and Overview (Drive);
     * the old Commits view is Commit, the old Actions view is Running (its queue and jobs) with its per-app section now Apps. Unknown = Releases.
     */
    fun resolve(id: String?): String = when (id) {
        RELEASES, QUEUE, APPS, RUNNING, BUILDS, COMMIT, REPOS, OVERVIEW, PROCESSES -> id
        WORKFLOW -> APPS
        "commits" -> COMMIT
        "actions" -> RUNNING
        DRIVE -> OVERVIEW
        else -> RELEASES
    }

    fun isWorkflow(id: String) = WORKFLOW_PAGES.any { it.first == id }
    fun isDrive(id: String) = DRIVE_PAGES.any { it.first == id }

    /** The strips for a host that does not draw the declared pages: the Store's own [StoreTabs] over the same ids. */
    @Composable
    fun Fallback(page: String, onSelect: (String) -> Unit) {
        val groupTab = rememberStoreControls().groupTab
        fun controls(l: List<Pair<String, String>>) = l.map { StoreControls.Control(it.second, "", groupTab) }
        val top = if (isWorkflow(page)) WORKFLOW else if (isDrive(page)) DRIVE else if (page == QUEUE) QUEUE else RELEASES
        StoreTabs.Bar(listOf(controls(PAGES)), PAGES.indexOfFirst { it.first == top }.coerceAtLeast(0)) { onSelect(resolve(PAGES[it].first)) }
        val kids = if (top == WORKFLOW) WORKFLOW_PAGES else if (top == DRIVE) DRIVE_PAGES else emptyList()
        if (kids.isNotEmpty()) StoreTabs.Bar(listOf(controls(kids)), kids.indexOfFirst { it.first == page }.coerceAtLeast(0)) { onSelect(kids[it].first) }
    }
}

/** The host-facing half of [StoreCloudNav]: how a host resolves a Cloud sub-page id (a container or an old alias opens its leaf). */
object StoreCloudPages {
    fun resolve(id: String?): String = StoreCloudNav.resolve(id)
}
